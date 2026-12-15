alter table public.platform_subscriptions
  add column if not exists start_date date;
update public.platform_subscriptions
set start_date = coalesce(start_date, created_at::date, current_date)
where start_date is null;
alter table public.platform_subscriptions
  alter column start_date set default current_date,
  alter column start_date set not null;

alter table public.platform_notifications
  add column if not exists metadata jsonb not null default '{}'::jsonb;

create table if not exists public.platform_billing_charges (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete cascade,
  subscription_id uuid references public.platform_subscriptions(id) on delete set null,
  description text not null default 'Mensalidade APIPAX',
  amount numeric(12,2) not null check (amount >= 0),
  due_date date not null,
  payment_method text not null check (payment_method in ('pix','boleto','both')),
  pix_key text,
  pix_copy_paste text,
  boleto_url text,
  status text not null default 'pending' check (status in ('pending','paid','canceled')),
  sent_at timestamptz not null default now(),
  paid_at timestamptz,
  created_by uuid,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists platform_billing_charges_org_due_idx
  on public.platform_billing_charges (organization_id, due_date desc);
create index if not exists platform_billing_charges_status_idx
  on public.platform_billing_charges (status, due_date);

alter table public.platform_billing_charges enable row level security;
drop policy if exists platform_billing_charges_deny_client_access on public.platform_billing_charges;
create policy platform_billing_charges_deny_client_access
  on public.platform_billing_charges for all using (false) with check (false);
revoke all on public.platform_billing_charges from anon, authenticated;
grant all on public.platform_billing_charges to service_role;
