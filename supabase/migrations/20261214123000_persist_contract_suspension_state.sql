alter table public.contracts
  add column if not exists suspended_at timestamptz;

create or replace function private.track_contract_suspension()
returns trigger
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
declare
  v_overdue_after bigint;
  v_was_overdue boolean;
begin
  if old.status = 'pending' and new.status in ('paid','settled') then
    v_was_overdue := old.due_date < current_date;
    select count(*) into v_overdue_after
      from public.installments i
     where i.organization_id = new.organization_id
       and i.contract_id = new.contract_id
       and i.status = 'pending'
       and i.due_date < current_date;

    if v_overdue_after = 0 then
      update public.contracts
         set suspended_at = null, updated_at = now()
       where id = new.contract_id and organization_id = new.organization_id;
    elsif v_was_overdue and (v_overdue_after + 1) >= 3 then
      update public.contracts
         set suspended_at = coalesce(suspended_at, now()), updated_at = now()
       where id = new.contract_id and organization_id = new.organization_id;
    end if;
  end if;
  return new;
end;
$$;

revoke all on function private.track_contract_suspension() from public, anon, authenticated;
drop trigger if exists installments_track_contract_suspension on public.installments;
create trigger installments_track_contract_suspension
after update of status on public.installments
for each row execute function private.track_contract_suspension();

create or replace view public.contracts_with_status as
select c.id, c.organization_id, c.customer_id, c.plan_code, c.monthly_amount,
       c.adhesion_fee, c.seller_user_id, c.contract_date, c.first_due_date,
       c.first_paid_at, c.payment_method, c.status, c.canceled_at,
       c.cancellation_reason, c.created_at, c.updated_at,
       case
         when c.status = 'cancelado' then 'cancelado'
         when coalesce(s.overdue_count, 0) >= 3 then 'suspenso'
         when c.suspended_at is not null and coalesce(s.overdue_count, 0) > 0 then 'suspenso'
         when c.first_paid_at is not null
           and current_date >= (c.first_paid_at + 90)
           and coalesce(s.first_three_paid, 0) = 3 then 'ativo_em_dia'
         else 'em_carencia'
       end as effective_status
from public.contracts c
left join lateral (
  select count(*) filter (where i.status = 'pending' and i.due_date < current_date) as overdue_count,
         count(*) filter (where i.installment_number <= 3 and i.status in ('paid','settled')) as first_three_paid
  from public.installments i
  where i.organization_id = c.organization_id and i.contract_id = c.id
) s on true;
