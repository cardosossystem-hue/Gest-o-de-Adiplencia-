create table if not exists public.organization_plans (
 id uuid primary key default gen_random_uuid(),
 organization_id uuid not null references public.organizations(id) on delete cascade,
 plan_code text not null check (plan_code in ('bronze','prata','ouro')),
 plan_name text not null,
 monthly_amount numeric(12,2) not null default 0 check (monthly_amount >= 0),
 max_dependents integer not null default 0 check (max_dependents >= 0),
 benefits text not null default '',
 active boolean not null default true,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 unique (organization_id, plan_code)
);
alter table public.organization_plans enable row level security;
grant select, insert, update on public.organization_plans to authenticated;
create policy organization_plans_read_member on public.organization_plans for select to authenticated using ((select private.is_org_member(organization_id)));
create policy organization_plans_insert_admin on public.organization_plans for insert to authenticated with check ((select private.has_org_role(organization_id, array['admin','manager']::text[])));
create policy organization_plans_update_admin on public.organization_plans for update to authenticated using ((select private.has_org_role(organization_id, array['admin','manager']::text[]))) with check ((select private.has_org_role(organization_id, array['admin','manager']::text[])));
create or replace function private.seed_organization_plans()
returns trigger language plpgsql security invoker set search_path = public, private
as $$
begin
 insert into public.organization_plans (organization_id, plan_code, plan_name, monthly_amount, max_dependents, benefits)
 values
 (new.id,'bronze','Bronze',0,5,''),
 (new.id,'prata','Prata',0,10,''),
 (new.id,'ouro','Ouro',0,15,'')
 on conflict (organization_id,plan_code) do nothing;
 return new;
end;
$$;
drop trigger if exists seed_organization_plans_after_insert on public.organizations;
create trigger seed_organization_plans_after_insert after insert on public.organizations
for each row execute function private.seed_organization_plans();
insert into public.organization_plans (organization_id,plan_code,plan_name,monthly_amount,max_dependents,benefits)
select o.id,p.plan_code,p.plan_name,p.monthly_amount,p.max_dependents,''
from public.organizations o
cross join (values ('bronze','Bronze',40::numeric,5),('prata','Prata',50::numeric,10),('ouro','Ouro',65::numeric,15)) as p(plan_code,plan_name,monthly_amount,max_dependents)
where o.trade_name='PaxVigiense'
on conflict (organization_id,plan_code) do update
set plan_name=excluded.plan_name, monthly_amount=excluded.monthly_amount, max_dependents=excluded.max_dependents;
alter table public.contracts add column if not exists plan_terms_snapshot text not null default '';
