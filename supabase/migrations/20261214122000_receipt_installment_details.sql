
create or replace function public.record_installments_payment(
  p_installment_ids uuid[],
  p_payment_method text,
  p_paid_at timestamptz default now(),
  p_external_reference text default null
) returns jsonb
language plpgsql
security invoker
set search_path = public, pg_temp
as $$
declare
  v_count integer;
  v_org uuid;
  v_contract uuid;
  v_customer uuid;
  v_customer_name text;
  v_contract_number integer;
  v_total numeric(12,2);
  v_receipt public.payment_receipts%rowtype;
  v_company jsonb;
begin
  if auth.uid() is null then raise exception 'Sessão não autenticada.'; end if;
  if p_payment_method not in ('office','carnet_pix','collector','cash','pix','debit','credit','other') then
    raise exception 'Forma de pagamento inválida.';
  end if;
  if p_installment_ids is null or cardinality(p_installment_ids) < 1 or cardinality(p_installment_ids) > 12 then
    raise exception 'Selecione de 1 a 12 mensalidades.';
  end if;
  if cardinality(p_installment_ids) <> (select count(distinct x) from unnest(p_installment_ids) x) then
    raise exception 'Há mensalidades repetidas na seleção.';
  end if;
  perform 1 from public.installments i where i.id = any(p_installment_ids) order by i.id for update;
  select count(*), sum(i.amount) into v_count, v_total
    from public.installments i where i.id = any(p_installment_ids);
  if v_count <> cardinality(p_installment_ids) then raise exception 'Uma ou mais mensalidades não foram encontradas.'; end if;
  if (select count(distinct i.organization_id) from public.installments i where i.id = any(p_installment_ids)) <> 1
     or (select count(distinct i.contract_id) from public.installments i where i.id = any(p_installment_ids)) <> 1 then
    raise exception 'Selecione mensalidades de um único contrato.';
  end if;
  select i.organization_id, i.contract_id into v_org, v_contract
    from public.installments i where i.id = any(p_installment_ids) limit 1;
  if not private.has_org_role(v_org, array['admin','manager','employee']) then
    raise exception 'Usuário sem permissão para registrar pagamentos.';
  end if;
  if exists (select 1 from public.installments i where i.id = any(p_installment_ids) and i.status <> 'pending') then
    raise exception 'Uma ou mais mensalidades já foram pagas. Atualize a tela e confira a seleção.';
  end if;
  select c.customer_id, cu.full_name, cu.contract_number
    into v_customer, v_customer_name, v_contract_number
    from public.contracts c join public.customers cu on cu.id = c.customer_id
   where c.id = v_contract and c.organization_id = v_org;
  if v_customer is null then raise exception 'Contrato/cliente não encontrado.'; end if;
  select jsonb_build_object(
    'legal_name', o.legal_name, 'trade_name', o.trade_name, 'cnpj', o.cnpj,
    'email', o.email, 'phone', o.phone, 'address', o.address, 'pix_key', o.pix_key
  ) into v_company from public.organizations o where o.id = v_org;
  insert into public.payment_receipts (
    organization_id, customer_id, contract_id, customer_name, contract_number,
    company_snapshot, payment_method, paid_at, total_amount, received_by
  ) values (
    v_org, v_customer, v_contract, v_customer_name, v_contract_number,
    coalesce(v_company, '{}'::jsonb), p_payment_method, coalesce(p_paid_at, now()), v_total, auth.uid()
  ) returning * into v_receipt;
  insert into public.payments (
    organization_id, installment_id, amount, payment_method, paid_at,
    received_by, external_reference, receipt_id
  )
  select i.organization_id, i.id, i.amount, p_payment_method, coalesce(p_paid_at, now()),
         auth.uid(), p_external_reference, v_receipt.id
    from public.installments i where i.id = any(p_installment_ids);
  update public.installments set status = 'paid'
   where id = any(p_installment_ids) and organization_id = v_org;
  return jsonb_build_object(
    'receipt_id', v_receipt.id, 'receipt_number', v_receipt.receipt_number,
    'organization_id', v_org, 'customer_id', v_customer, 'contract_id', v_contract,
    'customer_name', v_customer_name, 'contract_number', v_contract_number,
    'company', coalesce(v_company, '{}'::jsonb), 'payment_method', p_payment_method,
    'paid_at', coalesce(p_paid_at, now()), 'total_amount', v_total,
    'installment_count', v_count, 'installment_ids', to_jsonb(p_installment_ids),
    'installments', (select coalesce(jsonb_agg(jsonb_build_object('number', i.installment_number, 'due_date', i.due_date, 'amount', i.amount) order by i.installment_number), '[]'::jsonb) from public.installments i where i.id = any(p_installment_ids))
  );
end;
$$;
grant execute on function public.record_installments_payment(uuid[],text,timestamptz,text) to authenticated;
