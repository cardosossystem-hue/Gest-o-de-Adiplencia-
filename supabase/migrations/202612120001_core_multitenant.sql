-- APIPAX: núcleo multiempresa com integridade referencial e RLS.
-- Aplicar somente no projeto APIPAX de desenvolvimento. Nenhuma chave secreta neste arquivo.

create extension if not exists pgcrypto;

create schema if not exists private;
revoke all on schema private from public, anon, authenticated;
grant usage on schema private to authenticated;

create table public.organizations (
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

create table public.user_profiles (
  user_id uuid primary key references auth.users(id) on delete cascade,
  full_name text not null,
  platform_role text not null default 'user'
    check (platform_role in ('user','platform_moderator')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table public.organization_members (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  user_id uuid not null references auth.users(id) on delete cascade,
  role text not null check (role in ('admin','manager','employee','collector')),
  permissions jsonb not null default '{}'::jsonb,
  active boolean not null default true,
  created_at timestamptz not null default now(),
  unique (organization_id, user_id),
  unique (organization_id, id)
);

create table public.customers (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  contract_number bigint not null check (contract_number > 0),
  full_name text not null,
  cpf_normalized text,
  rg text,
  birth_date date,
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
  unique (organization_id, id),
  unique (organization_id, contract_number)
);

create unique index customers_org_cpf_unique
  on public.customers (organization_id, cpf_normalized)
  where cpf_normalized is not null and cpf_normalized <> '';

create index customers_org_name_idx
  on public.customers (organization_id, full_name);

create or replace function private.prevent_contract_number_change()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if new.contract_number is distinct from old.contract_number then
    raise exception 'O número do contrato não pode ser alterado.';
  end if;
  return new;
end;
$$;

revoke all on function private.prevent_contract_number_change() from public, anon, authenticated;
create trigger customers_contract_number_immutable
before update on public.customers
for each row execute function private.prevent_contract_number_change();

create table public.contracts (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  customer_id uuid not null,
  plan_code text not null check (plan_code in ('ouro','prata','bronze')),
  monthly_amount numeric(12,2) not null check (monthly_amount >= 0),
  adhesion_fee numeric(12,2) not null default 0 check (adhesion_fee >= 0),
  seller_user_id uuid,
  contract_date date not null,
  first_due_date date not null,
  first_paid_at date,
  payment_method text check (payment_method in ('office','carnet_pix','collector')),
  status text not null default 'em_carencia'
    check (status in ('em_carencia','ativo_em_dia','suspenso','cancelado')),
  canceled_at timestamptz,
  cancellation_reason text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (organization_id, id),
  foreign key (organization_id, customer_id)
    references public.customers (organization_id, id) on delete restrict,
  foreign key (organization_id, seller_user_id)
    references public.organization_members (organization_id, user_id) on delete restrict
);

create index contracts_org_status_idx
  on public.contracts (organization_id, status);

create table public.dependents (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  contract_id uuid not null,
  full_name text not null,
  cpf_normalized text,
  rg text,
  birth_date date,
  relationship text not null,
  created_at timestamptz not null default now(),
  foreign key (organization_id, contract_id)
    references public.contracts (organization_id, id) on delete restrict
);

create unique index dependents_org_cpf_unique
  on public.dependents (organization_id, cpf_normalized)
  where cpf_normalized is not null and cpf_normalized <> '';

create table public.installments (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  contract_id uuid not null,
  installment_number integer not null check (installment_number > 0),
  due_date date not null,
  amount numeric(12,2) not null check (amount >= 0),
  status text not null default 'pending'
    check (status in ('pending','paid','waived','settled')),
  created_at timestamptz not null default now(),
  unique (contract_id, installment_number),
  unique (organization_id, id),
  foreign key (organization_id, contract_id)
    references public.contracts (organization_id, id) on delete restrict
);

create index installments_org_due_idx
  on public.installments (organization_id, due_date, status);

create table public.payments (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references public.organizations(id) on delete restrict,
  installment_id uuid not null,
  amount numeric(12,2) not null check (amount > 0),
  payment_method text not null
    check (payment_method in ('office','carnet_pix','collector','cash','pix','debit','credit','other')),
  paid_at timestamptz not null default now(),
  received_by uuid references auth.users(id) on delete set null,
  external_reference text,
  created_at timestamptz not null default now(),
  foreign key (organization_id, installment_id)
    references public.installments (organization_id, id) on delete restrict
);

create table public.audit_logs (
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

create index audit_logs_org_created_idx
  on public.audit_logs (organization_id, created_at desc);

-- Funções internas de autorização: não expostas no schema público.
create or replace function private.is_org_member(_org_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
    from public.organization_members m
    where m.organization_id = _org_id
      and m.user_id = (select auth.uid())
      and m.active
  );
$$;

create or replace function private.has_org_role(_org_id uuid, _roles text[])
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
    from public.organization_members m
    where m.organization_id = _org_id
      and m.user_id = (select auth.uid())
      and m.active
      and m.role = any(_roles)
  );
$$;

revoke all on function private.is_org_member(uuid) from public, anon;
revoke all on function private.has_org_role(uuid, text[]) from public, anon;
grant execute on function private.is_org_member(uuid) to authenticated;
grant execute on function private.has_org_role(uuid, text[]) to authenticated;

-- Uma baixa financeira integral atualiza a parcela. Pagamentos excedentes são rejeitados.
create or replace function private.sync_installment_payment_status()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_total numeric(12,2);
  v_amount numeric(12,2);
  v_installment_number integer;
  v_contract_id uuid;
begin
  select i.amount, i.installment_number, i.contract_id
    into v_amount, v_installment_number, v_contract_id
  from public.installments i
  where i.id = new.installment_id
    and i.organization_id = new.organization_id;

  select coalesce(sum(p.amount), 0) into v_total
  from public.payments p
  where p.installment_id = new.installment_id
    and p.organization_id = new.organization_id;

  if v_total > v_amount then
    raise exception 'A soma dos pagamentos ultrapassa o valor da parcela.';
  end if;

  update public.installments
  set status = case when v_total >= v_amount then 'paid' else 'pending' end
  where id = new.installment_id
    and organization_id = new.organization_id;

  if v_installment_number = 1 and v_total >= v_amount then
    update public.contracts
    set first_paid_at = coalesce(first_paid_at, new.paid_at::date),
        updated_at = now()
    where id = v_contract_id
      and organization_id = new.organization_id;
  end if;

  insert into public.audit_logs (
    organization_id, actor_user_id, action, entity_type, entity_id,
    after_data
  ) values (
    new.organization_id, (select auth.uid()), 'payment_recorded',
    'installment', new.installment_id,
    jsonb_build_object(
      'payment_id', new.id,
      'amount', new.amount,
      'payment_method', new.payment_method,
      'paid_at', new.paid_at
    )
  );

  return new;
end;
$$;

revoke all on function private.sync_installment_payment_status() from public, anon, authenticated;

-- Impede mover registros de uma empresa para outra por UPDATE.
create or replace function private.prevent_organization_id_change()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if new.organization_id is distinct from old.organization_id then
    raise exception 'organization_id não pode ser alterado.';
  end if;
  return new;
end;
$$;

revoke all on function private.prevent_organization_id_change() from public, anon, authenticated;

create trigger memberships_org_immutable before update on public.organization_members
for each row execute function private.prevent_organization_id_change();
create trigger customers_org_immutable before update on public.customers
for each row execute function private.prevent_organization_id_change();
create trigger contracts_org_immutable before update on public.contracts
for each row execute function private.prevent_organization_id_change();
create trigger dependents_org_immutable before update on public.dependents
for each row execute function private.prevent_organization_id_change();
create trigger installments_org_immutable before update on public.installments
for each row execute function private.prevent_organization_id_change();
create trigger payments_org_immutable before update on public.payments
for each row execute function private.prevent_organization_id_change();
create trigger audit_logs_org_immutable before update on public.audit_logs
for each row execute function private.prevent_organization_id_change();

create trigger payments_sync_installment_status
after insert on public.payments
for each row execute function private.sync_installment_payment_status();

-- Situação efetiva calculada no banco: 3 vencidas = suspenso;
-- ativo somente com 90 dias desde a primeira mensalidade paga E 3 primeiras quitadas.
-- Cancelamento manual prevalece e permanece separado da suspensão.
create view public.contracts_with_status
with (security_invoker = true)
as
select
  c.*,
  case
    when c.status = 'cancelado' then 'cancelado'
    when coalesce(s.overdue_count, 0) >= 3 then 'suspenso'
    when c.first_paid_at is not null
      and current_date >= c.first_paid_at + 90
      and coalesce(s.first_three_cleared, 0) = 3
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
        and i.status in ('paid','settled','waived')
    ) as first_three_cleared
  from public.installments i
  where i.organization_id = c.organization_id
    and i.contract_id = c.id
) s on true;

-- RLS em todas as tabelas expostas.
alter table public.organizations enable row level security;
alter table public.user_profiles enable row level security;
alter table public.organization_members enable row level security;
alter table public.customers enable row level security;
alter table public.contracts enable row level security;
alter table public.dependents enable row level security;
alter table public.installments enable row level security;
alter table public.payments enable row level security;
alter table public.audit_logs enable row level security;

create policy organizations_read_member
on public.organizations for select to authenticated
using ((select private.is_org_member(id)));

create policy organizations_update_admin
on public.organizations for update to authenticated
using ((select private.has_org_role(id, array['admin'])))
with check ((select private.has_org_role(id, array['admin'])));

create policy profiles_read_self
on public.user_profiles for select to authenticated
using (user_id = (select auth.uid()));

-- Perfil é somente leitura no cliente nesta etapa; role de plataforma nunca é editável pelo próprio usuário.

create policy memberships_read_self_or_admin
on public.organization_members for select to authenticated
using (
  user_id = (select auth.uid())
  or (select private.has_org_role(organization_id, array['admin','manager']))
);

create policy memberships_insert_admin
on public.organization_members for insert to authenticated
with check ((select private.has_org_role(organization_id, array['admin'])));

create policy memberships_update_admin
on public.organization_members for update to authenticated
using ((select private.has_org_role(organization_id, array['admin'])))
with check ((select private.has_org_role(organization_id, array['admin'])));

create policy memberships_delete_admin
on public.organization_members for delete to authenticated
using ((select private.has_org_role(organization_id, array['admin'])));

create policy customers_read_member
on public.customers for select to authenticated
using ((select private.is_org_member(organization_id)));

create policy customers_insert_member
on public.customers for insert to authenticated
with check ((select private.is_org_member(organization_id)));

create policy customers_update_member
on public.customers for update to authenticated
using ((select private.is_org_member(organization_id)))
with check ((select private.is_org_member(organization_id)));

create policy contracts_read_member
on public.contracts for select to authenticated
using ((select private.is_org_member(organization_id)));

create policy contracts_insert_member
on public.contracts for insert to authenticated
with check ((select private.is_org_member(organization_id)));

create policy contracts_update_manager
on public.contracts for update to authenticated
using ((select private.has_org_role(organization_id, array['admin','manager'])))
with check ((select private.has_org_role(organization_id, array['admin','manager'])));

create policy dependents_read_member
on public.dependents for select to authenticated
using ((select private.is_org_member(organization_id)));

create policy dependents_insert_member
on public.dependents for insert to authenticated
with check ((select private.is_org_member(organization_id)));

create policy dependents_update_member
on public.dependents for update to authenticated
using ((select private.is_org_member(organization_id)))
with check ((select private.is_org_member(organization_id)));

create policy dependents_delete_manager
on public.dependents for delete to authenticated
using ((select private.has_org_role(organization_id, array['admin','manager'])));

create policy installments_read_member
on public.installments for select to authenticated
using ((select private.is_org_member(organization_id)));

create policy installments_insert_manager
on public.installments for insert to authenticated
with check ((select private.has_org_role(organization_id, array['admin','manager'])));

create policy payments_read_member
on public.payments for select to authenticated
using ((select private.is_org_member(organization_id)));

create policy payments_insert_finance
on public.payments for insert to authenticated
with check ((select private.has_org_role(organization_id, array['admin','manager','employee'])));

create policy audit_logs_read_manager
on public.audit_logs for select to authenticated
using ((select private.has_org_role(organization_id, array['admin','manager'])));

-- Escrita de auditoria fica restrita a triggers e fluxos confiáveis do backend.

-- Supabase passou a exigir concessões explícitas para tabelas novas no Data API.
revoke all on all tables in schema public from anon;
grant usage on schema public to authenticated;
grant select on public.user_profiles to authenticated;
grant select, update (legal_name, trade_name, cnpj, email, phone, address, pix_key, updated_at)
  on public.organizations to authenticated;
grant select, insert, update, delete on public.organization_members to authenticated;
grant select, insert, update on public.customers to authenticated;
grant select, insert, update on public.contracts to authenticated;
grant select, insert, update, delete on public.dependents to authenticated;
grant select, insert on public.installments to authenticated;
grant select, insert on public.payments to authenticated;
grant select on public.audit_logs to authenticated;
grant select on public.contracts_with_status to authenticated;
