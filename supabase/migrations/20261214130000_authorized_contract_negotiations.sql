create table if not exists public.contract_negotiations (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete cascade,
  contract_id uuid not null references public.contracts(id) on delete cascade,
  terms text not null,
  status text not null default 'active' check (status in ('active','fulfilled','closed')),
  authorized_by uuid not null references auth.users(id),
  authorized_at timestamptz not null default now(),
  created_at timestamptz not null default now()
);
create unique index if not exists contract_negotiations_one_active on public.contract_negotiations(contract_id) where status='active';
create index if not exists contract_negotiations_org_contract on public.contract_negotiations(organization_id,contract_id,authorized_at desc);
alter table public.contract_negotiations enable row level security;
create policy "contract_negotiations_select_member" on public.contract_negotiations for select to authenticated using (private.is_org_member(organization_id));
create policy "contract_negotiations_insert_authorized" on public.contract_negotiations for insert to authenticated with check (private.has_org_role(organization_id,array['admin','manager']));
create or replace function public.authorize_contract_negotiation(p_contract_id uuid,p_terms text)
returns uuid language plpgsql security invoker set search_path=public,pg_temp as $$
declare v_contract public.contracts%rowtype; v_id uuid;
begin
 if auth.uid() is null then raise exception 'Sessão não autenticada.'; end if;
 if length(trim(coalesce(p_terms,'')))<8 then raise exception 'Descreva os termos da negociação.'; end if;
 select * into v_contract from public.contracts where id=p_contract_id for update;
 if not found then raise exception 'Contrato não encontrado ou sem permissão.'; end if;
 if not private.has_org_role(v_contract.organization_id,array['admin','manager']) then raise exception 'Somente administrador ou gerente pode autorizar negociação.'; end if;
 if v_contract.status='cancelado' then raise exception 'Contrato cancelado não pode receber negociação de suspensão.'; end if;
 update public.contract_negotiations set status='closed' where contract_id=p_contract_id and organization_id=v_contract.organization_id and status='active';
 insert into public.contract_negotiations(organization_id,contract_id,terms,authorized_by) values(v_contract.organization_id,p_contract_id,trim(p_terms),auth.uid()) returning id into v_id;
 update public.contracts set suspended_at=null,updated_at=now() where id=p_contract_id and organization_id=v_contract.organization_id;
 return v_id;
end; $$;
revoke all on function public.authorize_contract_negotiation(uuid,text) from public,anon;
grant execute on function public.authorize_contract_negotiation(uuid,text) to authenticated;
create or replace function private.track_contract_suspension()
returns trigger language plpgsql security definer set search_path=pg_catalog,public as $$
declare v_overdue_after bigint; v_was_overdue boolean;
begin
 if old.status='pending' and new.status in ('paid','settled') then
  v_was_overdue:=old.due_date<current_date;
  select count(*) into v_overdue_after from public.installments i where i.organization_id=new.organization_id and i.contract_id=new.contract_id and i.status='pending' and i.due_date<current_date;
  if v_overdue_after=0 then
   update public.contracts set suspended_at=null,updated_at=now() where id=new.contract_id and organization_id=new.organization_id;
   update public.contract_negotiations set status='fulfilled' where contract_id=new.contract_id and organization_id=new.organization_id and status='active';
  elsif v_was_overdue and (v_overdue_after+1)>=3 then
   update public.contracts set suspended_at=coalesce(suspended_at,now()),updated_at=now() where id=new.contract_id and organization_id=new.organization_id;
  end if;
 end if;
 return new;
end; $$;
revoke all on function private.track_contract_suspension() from public,anon,authenticated;
create or replace view public.contracts_with_status as
select c.id,c.organization_id,c.customer_id,c.plan_code,c.monthly_amount,c.adhesion_fee,c.seller_user_id,c.contract_date,c.first_due_date,c.first_paid_at,c.payment_method,c.status,c.canceled_at,c.cancellation_reason,c.created_at,c.updated_at,
case when c.status='cancelado' then 'cancelado'
when coalesce(s.overdue_count,0)>0 and s.negotiation_active then 'em_negociacao'
when coalesce(s.overdue_count,0)>=3 then 'suspenso'
when c.suspended_at is not null and coalesce(s.overdue_count,0)>0 then 'suspenso'
when c.first_paid_at is not null and current_date >= (c.first_paid_at+90) and coalesce(s.first_three_paid,0)=3 then 'ativo_em_dia'
else 'em_carencia' end as effective_status
from public.contracts c
left join lateral (select count(*) filter(where i.status='pending' and i.due_date<current_date) as overdue_count,
count(*) filter(where i.installment_number<=3 and i.status in ('paid','settled')) as first_three_paid,
exists(select 1 from public.contract_negotiations n where n.contract_id=c.id and n.organization_id=c.organization_id and n.status='active') as negotiation_active
from public.installments i where i.organization_id=c.organization_id and i.contract_id=c.id) s on true;