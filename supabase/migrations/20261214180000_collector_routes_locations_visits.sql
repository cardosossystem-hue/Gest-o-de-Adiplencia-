create table if not exists public.collector_routes (
 id uuid primary key default gen_random_uuid(),
 organization_id uuid not null references public.organizations(id) on delete cascade,
 collector_user_id uuid not null,
 route_date date not null default current_date,
 title text not null,
 neighborhoods text[] not null default '{}',
 streets text[] not null default '{}',
 status text not null default 'planned',
 notes text,
 created_by uuid references auth.users(id) on delete set null,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 unique (organization_id,id),
 constraint collector_routes_status_check check(status in ('planned','in_progress','completed','canceled')),
 constraint collector_routes_collector_fk foreign key (organization_id,collector_user_id) references public.organization_members(organization_id,user_id)
);
create index if not exists collector_routes_org_date_idx on public.collector_routes(organization_id,route_date desc);
create index if not exists collector_routes_collector_date_idx on public.collector_routes(organization_id,collector_user_id,route_date desc);
create table if not exists public.collector_locations (
 id uuid primary key default gen_random_uuid(),
 organization_id uuid not null references public.organizations(id) on delete cascade,
 collector_user_id uuid not null,
 latitude double precision not null,
 longitude double precision not null,
 accuracy_m double precision,
 recorded_at timestamptz not null default now(),
 source text not null default 'mobile',
 created_at timestamptz not null default now(),
 constraint collector_locations_lat_check check(latitude between -90 and 90),
 constraint collector_locations_lng_check check(longitude between -180 and 180),
 constraint collector_locations_accuracy_check check(accuracy_m is null or accuracy_m>=0),
 constraint collector_locations_member_fk foreign key (organization_id,collector_user_id) references public.organization_members(organization_id,user_id)
);
create index if not exists collector_locations_latest_idx on public.collector_locations(organization_id,collector_user_id,recorded_at desc);
create table if not exists public.collector_visits (
 id uuid primary key default gen_random_uuid(),
 organization_id uuid not null references public.organizations(id) on delete cascade,
 route_id uuid not null,
 collector_user_id uuid not null,
 customer_id uuid,
 visit_status text not null default 'pending',
 scheduled_at timestamptz,
 visited_at timestamptz,
 notes text,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 unique (organization_id,id),
 constraint collector_visits_status_check check(visit_status in ('pending','visited','no_answer','rescheduled','refused')),
 constraint collector_visits_route_fk foreign key (organization_id,route_id) references public.collector_routes(organization_id,id) on delete cascade,
 constraint collector_visits_collector_fk foreign key (organization_id,collector_user_id) references public.organization_members(organization_id,user_id),
 constraint collector_visits_customer_fk foreign key (organization_id,customer_id) references public.customers(organization_id,id)
);
create index if not exists collector_visits_route_idx on public.collector_visits(organization_id,route_id,scheduled_at);
create index if not exists collector_visits_collector_idx on public.collector_visits(organization_id,collector_user_id,visit_status);
alter table public.collector_routes enable row level security;
alter table public.collector_locations enable row level security;
alter table public.collector_visits enable row level security;
drop policy if exists collector_routes_read on public.collector_routes;
create policy collector_routes_read on public.collector_routes for select to authenticated using (private.has_org_permission(organization_id,'GPS') or collector_user_id=(select auth.uid()));
drop policy if exists collector_routes_insert on public.collector_routes;
create policy collector_routes_insert on public.collector_routes for insert to authenticated with check (private.has_org_permission(organization_id,'GPS') and created_by=(select auth.uid()));
drop policy if exists collector_routes_update on public.collector_routes;
create policy collector_routes_update on public.collector_routes for update to authenticated using (private.has_org_permission(organization_id,'GPS')) with check (private.has_org_permission(organization_id,'GPS'));
drop policy if exists collector_routes_delete on public.collector_routes;
create policy collector_routes_delete on public.collector_routes for delete to authenticated using (private.has_org_permission(organization_id,'GPS'));
drop policy if exists collector_locations_read on public.collector_locations;
create policy collector_locations_read on public.collector_locations for select to authenticated using (private.has_org_permission(organization_id,'GPS'));
drop policy if exists collector_locations_insert_own on public.collector_locations;
create policy collector_locations_insert_own on public.collector_locations for insert to authenticated with check (
 collector_user_id=(select auth.uid()) and exists (
  select 1 from public.organization_members m
  where m.organization_id=collector_locations.organization_id
   and m.user_id=(select auth.uid()) and m.active and m.role='collector'
 )
);
drop policy if exists collector_visits_read on public.collector_visits;
create policy collector_visits_read on public.collector_visits for select to authenticated using (private.has_org_permission(organization_id,'GPS') or collector_user_id=(select auth.uid()));
drop policy if exists collector_visits_insert on public.collector_visits;
create policy collector_visits_insert on public.collector_visits for insert to authenticated with check (
 (private.has_org_permission(organization_id,'GPS') or collector_user_id=(select auth.uid()))
 and exists (select 1 from public.collector_routes r where r.id=route_id and r.organization_id=collector_visits.organization_id and r.collector_user_id=collector_visits.collector_user_id)
);
drop policy if exists collector_visits_update on public.collector_visits;
create policy collector_visits_update on public.collector_visits for update to authenticated using (private.has_org_permission(organization_id,'GPS') or collector_user_id=(select auth.uid())) with check (private.has_org_permission(organization_id,'GPS') or collector_user_id=(select auth.uid()));
drop policy if exists collector_visits_delete on public.collector_visits;
create policy collector_visits_delete on public.collector_visits for delete to authenticated using (private.has_org_permission(organization_id,'GPS'));
revoke all on table public.collector_routes,public.collector_locations,public.collector_visits from anon;
grant select,insert,update,delete on public.collector_routes to authenticated;
grant select,insert on public.collector_locations to authenticated;
grant select,insert,update,delete on public.collector_visits to authenticated;
drop policy if exists memberships_read_gps_collectors on public.organization_members;
create policy memberships_read_gps_collectors on public.organization_members for select to authenticated using (role='collector' and active and private.has_org_permission(organization_id,'GPS'));
drop policy if exists profiles_read_gps_collectors on public.user_profiles;
create policy profiles_read_gps_collectors on public.user_profiles for select to authenticated using (
 exists (select 1 from public.organization_members m where m.user_id=user_profiles.user_id and m.role='collector' and m.active and private.has_org_permission(m.organization_id,'GPS'))
);
