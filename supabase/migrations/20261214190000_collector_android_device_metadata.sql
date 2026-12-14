alter table public.collector_locations
  add column if not exists device_id text,
  add column if not exists device_model text,
  add column if not exists battery_percent smallint,
  add column if not exists is_mocked boolean not null default false;

alter table public.collector_locations
  drop constraint if exists collector_locations_battery_percent_check;
alter table public.collector_locations
  add constraint collector_locations_battery_percent_check
  check (battery_percent is null or battery_percent between 0 and 100);

create index if not exists collector_locations_device_time_idx
  on public.collector_locations (organization_id, device_id, recorded_at desc);

comment on column public.collector_locations.device_id is 'Identificador aleatório persistente da instalação do aplicativo corporativo; não é IMEI nem identificador de publicidade.';
comment on column public.collector_locations.device_model is 'Modelo do smartphone corporativo que enviou a localização.';
comment on column public.collector_locations.battery_percent is 'Percentual de bateria informado pelo Android no momento do registro.';
comment on column public.collector_locations.is_mocked is 'Indica se o Android marcou a coordenada como localização simulada.';

create table if not exists public.collector_devices (
 id uuid primary key default gen_random_uuid(),
 organization_id uuid not null references public.organizations(id) on delete cascade,
 collector_user_id uuid not null,
 device_id text not null,
 device_model text not null,
 official_whatsapp text,
 active boolean not null default true,
 registered_at timestamptz not null default now(),
 last_seen_at timestamptz not null default now(),
 unique (organization_id, device_id),
 constraint collector_devices_member_fk foreign key (organization_id,collector_user_id)
   references public.organization_members(organization_id,user_id) on delete cascade
);
create index if not exists collector_devices_collector_idx
 on public.collector_devices(organization_id,collector_user_id,active);
alter table public.collector_devices enable row level security;
drop policy if exists collector_devices_read on public.collector_devices;
create policy collector_devices_read on public.collector_devices for select to authenticated
 using (private.has_org_permission(organization_id,'GPS') or collector_user_id=(select auth.uid()));
drop policy if exists collector_devices_register_own on public.collector_devices;
create policy collector_devices_register_own on public.collector_devices for insert to authenticated
 with check (
  collector_user_id=(select auth.uid()) and exists (
   select 1 from public.organization_members m
   where m.organization_id=collector_devices.organization_id
     and m.user_id=(select auth.uid()) and m.active and m.role='collector'
  )
 );
drop policy if exists collector_devices_update_office on public.collector_devices;
create policy collector_devices_update_office on public.collector_devices for update to authenticated
 using (private.has_org_permission(organization_id,'GPS'))
 with check (private.has_org_permission(organization_id,'GPS'));
revoke all on table public.collector_devices from anon;
grant select,insert,update on table public.collector_devices to authenticated;
