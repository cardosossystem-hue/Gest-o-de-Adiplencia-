create policy "installments_update_finance"
on public.installments
for update
to authenticated
using (private.has_org_role(organization_id, array['admin','manager','employee']))
with check (private.has_org_role(organization_id, array['admin','manager','employee']));

create or replace function private.set_contract_first_paid_at()
returns trigger
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
declare
  v_contract_id uuid;
  v_installment_number integer;
begin
  select i.contract_id, i.installment_number
    into v_contract_id, v_installment_number
  from public.installments i
  where i.id = new.installment_id
    and i.organization_id = new.organization_id;

  if v_installment_number = 1 then
    update public.contracts
       set first_paid_at = coalesce(first_paid_at, new.paid_at::date),
           updated_at = now()
     where id = v_contract_id
       and organization_id = new.organization_id;
  end if;
  return new;
end;
$$;

revoke all on function private.set_contract_first_paid_at() from public, anon, authenticated;

drop trigger if exists payments_set_first_paid_at on public.payments;
create trigger payments_set_first_paid_at
after insert on public.payments
for each row execute function private.set_contract_first_paid_at();

create or replace function public.record_installment_payment(
  p_installment_id uuid,
  p_payment_method text,
  p_paid_at timestamptz default now(),
  p_external_reference text default null
)
returns uuid
language plpgsql
security invoker
set search_path = public, pg_temp
as $$
declare
  v_installment public.installments%rowtype;
  v_payment_id uuid;
begin
  if auth.uid() is null then
    raise exception 'Sessão não autenticada.';
  end if;

  if p_payment_method not in ('office','carnet_pix','collector','cash','pix','debit','credit','other') then
    raise exception 'Forma de pagamento inválida.';
  end if;

  select * into v_installment
    from public.installments
   where id = p_installment_id
   for update;

  if not found then
    raise exception 'Parcela não encontrada ou sem permissão.';
  end if;

  if not private.has_org_role(v_installment.organization_id, array['admin','manager','employee']) then
    raise exception 'Usuário sem permissão para registrar pagamentos.';
  end if;

  if v_installment.status <> 'pending' then
    raise exception 'Esta parcela não está pendente; o pagamento não foi duplicado.';
  end if;

  insert into public.payments (
    organization_id, installment_id, amount, payment_method,
    paid_at, received_by, external_reference
  ) values (
    v_installment.organization_id, v_installment.id, v_installment.amount,
    p_payment_method, coalesce(p_paid_at, now()), auth.uid(), p_external_reference
  ) returning id into v_payment_id;

  update public.installments
     set status = 'paid'
   where id = v_installment.id
     and organization_id = v_installment.organization_id;

  return v_payment_id;
end;
$$;

revoke all on function public.record_installment_payment(uuid,text,timestamptz,text) from public, anon;
grant execute on function public.record_installment_payment(uuid,text,timestamptz,text) to authenticated;
