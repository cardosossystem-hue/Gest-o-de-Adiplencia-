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
