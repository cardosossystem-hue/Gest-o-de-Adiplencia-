do $$
begin
  if exists (
    select 1 from pg_constraint
    where conrelid='public.user_profiles'::regclass
      and conname='user_profiles_platform_role_check'
  ) then
    alter table public.user_profiles drop constraint user_profiles_platform_role_check;
  end if;
  alter table public.user_profiles
    add constraint user_profiles_platform_role_check
    check (platform_role = any (array['user'::text,'platform_moderator'::text,'super_admin'::text]));
end $$;

insert into public.user_profiles (user_id,full_name,platform_role)
select id,'Admin Master — CardososSystem','super_admin'
from auth.users
where lower(email)='cardosossystem@gmail.com' and email_confirmed_at is not null
on conflict (user_id) do update
set full_name='Admin Master — CardososSystem',
    platform_role='super_admin',
    updated_at=now();

create or replace function private.organization_subscription_allows(p_organization_id uuid)
returns boolean
language sql
stable
security definer
set search_path to 'pg_catalog','public','private'
as $function$
  select coalesce((
    select s.status='exempt'
      or (s.status='active' and (
        s.manual_access_override
        or (s.due_date is not null
          and (now() at time zone 'America/Sao_Paulo')::date < (s.due_date + 7))
      ))
    from public.platform_subscriptions s
    where s.organization_id=p_organization_id
  ),false);
$function$;

create or replace function private.refresh_platform_notifications()
returns void
language plpgsql
security definer
set search_path to 'pg_catalog','public','private'
as $function$
declare
  v_today date := (now() at time zone 'America/Sao_Paulo')::date;
begin
  update public.platform_subscriptions s
     set status='blocked', updated_at=now()
   where s.status='active'
     and not s.manual_access_override
     and s.due_date is not null
     and s.due_date <= v_today - 7;

  insert into public.platform_notifications (organization_id,event_type,title,message,due_date)
  select s.organization_id,
    case when s.due_date-v_today=3 then 'due_in_3'
         when s.due_date-v_today=0 then 'due_today'
         when s.due_date-v_today between -6 and -1 then 'overdue_'||abs(s.due_date-v_today)::text
         else 'blocked_day_7' end,
    case when s.due_date-v_today=3 then 'Vencimento próximo'
         when s.due_date-v_today=0 then 'Mensalidade vence hoje'
         when s.due_date-v_today<0 and s.due_date-v_today>-7 then 'Vencido (pagamento em atraso)'
         else 'Acesso bloqueado' end,
    case when s.due_date-v_today=3 then 'Faltam apenas 3 dias para o vencimento da mensalidade do APIPAX.'
         when s.due_date-v_today=0 then 'A mensalidade do APIPAX vence hoje.'
         when s.due_date-v_today<0 and s.due_date-v_today>-7 then
           'Vencido (pagamento em atraso): '||abs(s.due_date-v_today)::text||
           case when abs(s.due_date-v_today)=1 then ' dia em atraso.' else ' dias em atraso.' end
         else 'Acesso bloqueado automaticamente no sétimo dia de atraso. Somente o Admin Master pode liberar.' end,
    s.due_date
  from public.platform_subscriptions s
  where s.status in ('active','blocked')
    and s.due_date is not null
    and not s.manual_access_override
    and (s.due_date-v_today=3 or s.due_date-v_today=0
      or s.due_date-v_today between -6 and -1 or s.due_date-v_today<=-7)
  on conflict (organization_id,event_type,due_date) do nothing;
end;
$function$;
