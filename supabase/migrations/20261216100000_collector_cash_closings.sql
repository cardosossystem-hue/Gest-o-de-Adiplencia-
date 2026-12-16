create table if not exists public.collector_cash_closings (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete cascade,
  collector_user_id uuid not null references auth.users(id) on delete cascade,
  opened_at timestamptz not null,
  closed_at timestamptz not null default now(),
  receipt_count integer not null default 0 check (receipt_count >= 0),
  total_amount numeric(14,2) not null default 0 check (total_amount >= 0),
  cash_amount numeric(14,2) not null default 0 check (cash_amount >= 0),
  pix_amount numeric(14,2) not null default 0 check (pix_amount >= 0),
  debit_amount numeric(14,2) not null default 0 check (debit_amount >= 0),
  credit_amount numeric(14,2) not null default 0 check (credit_amount >= 0),
  other_amount numeric(14,2) not null default 0 check (other_amount >= 0),
  declared_cash_amount numeric(14,2),
  notes text,
  created_at timestamptz not null default now(),
  constraint collector_cash_closings_period_valid check (closed_at >= opened_at),
  constraint collector_cash_closings_declared_nonnegative check (declared_cash_amount is null or declared_cash_amount >= 0)
);
create index if not exists collector_cash_closings_owner_period_idx
  on public.collector_cash_closings (organization_id, collector_user_id, closed_at desc);
alter table public.collector_cash_closings enable row level security;
drop policy if exists collector_cash_closings_read_own on public.collector_cash_closings;
create policy collector_cash_closings_read_own on public.collector_cash_closings
for select to authenticated
using (
  collector_user_id = (select auth.uid())
  and exists (
    select 1 from public.organization_members m
    where m.organization_id = collector_cash_closings.organization_id
      and m.user_id = (select auth.uid()) and m.active and m.role = 'collector'
  )
  and private.organization_subscription_allows(organization_id)
);
drop policy if exists collector_cash_closings_insert_own on public.collector_cash_closings;
create policy collector_cash_closings_insert_own on public.collector_cash_closings
for insert to authenticated
with check (
  collector_user_id = (select auth.uid())
  and exists (
    select 1 from public.organization_members m
    where m.organization_id = collector_cash_closings.organization_id
      and m.user_id = (select auth.uid()) and m.active and m.role = 'collector'
  )
  and private.organization_subscription_allows(organization_id)
);
grant select, insert on public.collector_cash_closings to authenticated;
