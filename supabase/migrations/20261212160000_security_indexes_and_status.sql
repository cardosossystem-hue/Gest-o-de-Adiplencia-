-- APIPAX: hardening adicional após os primeiros advisors.

-- Função preexistente no projeto estava exposta como SECURITY DEFINER pela Data API.
revoke execute on function public.rls_auto_enable() from public, anon, authenticated;

-- Índices para chaves estrangeiras usadas em joins e políticas.
create index if not exists organization_members_user_id_idx
  on public.organization_members(user_id);
create index if not exists contracts_org_customer_idx
  on public.contracts(organization_id, customer_id);
create index if not exists contracts_org_seller_idx
  on public.contracts(organization_id, seller_user_id);
create index if not exists dependents_org_contract_idx
  on public.dependents(organization_id, contract_id);
create index if not exists installments_org_contract_idx
  on public.installments(organization_id, contract_id);
create index if not exists payments_org_installment_idx
  on public.payments(organization_id, installment_id);
create index if not exists payments_received_by_idx
  on public.payments(received_by);
create index if not exists audit_logs_actor_idx
  on public.audit_logs(actor_user_id);

-- Bonificação (waived) não equivale a mensalidade paga para encerrar carência.
create or replace view public.contracts_with_status
with (security_invoker = true)
as
select
  c.*,
  case
    when c.status = 'cancelado' then 'cancelado'
    when coalesce(s.overdue_count, 0) >= 3 then 'suspenso'
    when c.first_paid_at is not null
      and current_date >= c.first_paid_at + 90
      and coalesce(s.first_three_paid, 0) = 3
      then 'ativo_em_dia'
    else 'em_carencia'
  end as effective_status
from public.contracts c
left join lateral (
  select
    count(*) filter (
      where i.status = 'pending' and i.due_date < current_date
    ) as overdue_count,
    count(*) filter (
      where i.installment_number <= 3
        and i.status in ('paid','settled')
    ) as first_three_paid
  from public.installments i
  where i.organization_id = c.organization_id
    and i.contract_id = c.id
) s on true;
