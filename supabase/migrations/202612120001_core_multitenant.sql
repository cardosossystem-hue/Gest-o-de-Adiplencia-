-- APIPAX: base inicial multiempresa. Revisar em ambiente de desenvolvimento antes de produção.
-- Nenhuma chave secreta deve ser armazenada neste arquivo.

create extension if not exists pgcrypto;

create table if not exists public.organizations (
  id uuid primary key default gen_random_uuid(),
  legal_name text,
  trade_name text not null,
  cnpj text,
  email text,
  phone text,
  address jsonb not null default '{}'::jsonb,
  pix_key text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.user_profiles (
  user_id uuid primary key references auth.users(id) on delete cascade,
  full_name text not null,
  platform_role text not null default 'user' check (platform_role in ('user','platform_moderator')),
  created_at timestamptz not null default now()
);

create table if not exists public.organization_members (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  user_id uuid not null references auth.users(id) on delete cascade,
  role text not null check (role in ('admin','manager','employee','collector')),
  permissions jsonb not null default '{}'::jsonb,
  active boolean not null default true,
  created_at timestamptz not null default now(),
  unique (organization_id, user_id)
);

create table if not exists public.customers (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  contract_number bigint not null,
  full_name text not null,
  cpf_normalized text not null,
  rg text not null,
  birth_date date not null,
  phone text not null,
  email text,
  address_line text not null,
  address_number text not null,
  complement text,
  neighborhood text not null,
  city text not null,
  state text,
  postal_code text not null,
  alternate_contact text,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (organization_id, contract_number),
  unique (organization_id, cpf_normalized)
);

create table if not exists public.contracts (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  customer_id uuid not null references public.customers(id) on delete restrict,
  plan_code text not null check (plan_code in ('ouro','prata','bronze')),
  monthly_amount numeric(12,2) not null check (monthly_amount >= 0),
  adhesion_fee numeric(12,2) not null default 0 check (adhesion_fee >= 0),
  seller_user_id uuid references auth.users(id) on delete set null,
  contract_date date not null,
  first_due_date date not null,
  first_paid_at date,
  payment_method text check (payment_method in ('office','carnet_pix','collector')),
  status text not null default 'em_carencia' check (status in ('em_carencia','ativo_em_dia','suspenso','cancelado')),
  canceled_at timestamptz,
  cancellation_reason text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.dependents (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  contract_id uuid not null references public.contracts(id) on delete restrict,
  full_name text not null,
  cpf_normalized text,
  rg text,
  birth_date date,
  relationship text not null,
  created_at timestamptz not null default now()
);

create unique index if not exists dependents_org_cpf_unique
  on public.dependents (organization_id, cpf_normalized)
  where cpf_normalized is not null and cpf_normalized <> '';

create table if not exists public.installments (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  contract_id uuid not null references public.contracts(id) on delete restrict,
  installment_number integer not null check (installment_number > 0),
  due_date date not null,
  amount numeric(12,2) not null check (amount >= 0),
  status text not null default 'pending' check (status in ('pending','paid','waived','settled')),
  created_at timestamptz not null default now(),
  unique (contract_id, installment_number)
);

create table if not exists public.payments (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  installment_id uuid not null references public.installments(id) on delete restrict,
  amount numeric(12,2) not null check (amount >= 0),
  payment_method text not null,
  paid_at timestamptz not null default now(),
  received_by uuid references auth.users(id) on delete set null,
  external_reference text,
  created_at timestamptz not null default now()
);

create table if not exists public.audit_logs (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  actor_user_id uuid references auth.users(id) on delete set null,
  action text not null,
  entity_type text not null,
  entity_id uuid,
  reason text,
  before_data jsonb,
  after_data jsonb,
  created_at timestamptz not null default now()
);

create index if not exists organization_members_user_idx on public.organization_members(user_id, organization_id) where active;
create index if not exists customers_org_name_idx on public.customers(organization_id, full_name);
create index if not exists contracts_org_status_idx on public.contracts(organization_id, status);
create index if not exists installments_org_due_idx on public.installments(organization_id, due_date, status);
create index if not exists audit_logs_org_created_idx on public.audit_logs(organization_id, created_at desc);

-- RLS: isolamento por associação ativa à empresa. Autorização de ações finas deve ser ampliada por permissões.
alter table public.organizations enable row level security;
alter table public.user_profiles enable row level security;
alter table public.organization_members enable row level security;
alter table public.customers enable row level security;
alter table public.contracts enable row level security;
alter table public.dependents enable row level security;
alter table public.installments enable row level security;
alter table public.payments enable row level security;
alter table public.audit_logs enable row level security;

create policy "members read own organizations" on public.organizations
for select to authenticated
using (exists (select 1 from public.organization_members m where m.organization_id = id and m.user_id = (select auth.uid()) and m.active));

create policy "users read own profile" on public.user_profiles
for select to authenticated using (user_id = (select auth.uid()));

create policy "users read own organization memberships" on public.organization_members
for select to authenticated
using (user_id = (select auth.uid()));

create policy "tenant members manage customers" on public.customers
for all to authenticated
using (exists (select 1 from public.organization_members m where m.organization_id = customers.organization_id and m.user_id = (select auth.uid()) and m.active))
with check (exists (select 1 from public.organization_members m where m.organization_id = customers.organization_id and m.user_id = (select auth.uid()) and m.active));

create policy "tenant members manage contracts" on public.contracts
for all to authenticated
using (exists (select 1 from public.organization_members m where m.organization_id = contracts.organization_id and m.user_id = (select auth.uid()) and m.active))
with check (exists (select 1 from public.organization_members m where m.organization_id = contracts.organization_id and m.user_id = (select auth.uid()) and m.active));

create policy "tenant members manage dependents" on public.dependents
for all to authenticated
using (exists (select 1 from public.organization_members m where m.organization_id = dependents.organization_id and m.user_id = (select auth.uid()) and m.active))
with check (exists (select 1 from public.organization_members m where m.organization_id = dependents.organization_id and m.user_id = (select auth.uid()) and m.active));

create policy "tenant members manage installments" on public.installments
for all to authenticated
using (exists (select 1 from public.organization_members m where m.organization_id = installments.organization_id and m.user_id = (select auth.uid()) and m.active))
with check (exists (select 1 from public.organization_members m where m.organization_id = installments.organization_id and m.user_id = (select auth.uid()) and m.active));

create policy "tenant members manage payments" on public.payments
for all to authenticated
using (exists (select 1 from public.organization_members m where m.organization_id = payments.organization_id and m.user_id = (select auth.uid()) and m.active))
with check (exists (select 1 from public.organization_members m where m.organization_id = payments.organization_id and m.user_id = (select auth.uid()) and m.active));

create policy "tenant members read audit logs" on public.audit_logs
for select to authenticated
using (exists (select 1 from public.organization_members m where m.organization_id = audit_logs.organization_id and m.user_id = (select auth.uid()) and m.active));

-- Inserts de audit log serão feitos por fluxo de backend/trigger confiável; não há policy pública de escrita.
