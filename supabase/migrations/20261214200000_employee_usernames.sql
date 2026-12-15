alter table public.user_profiles add column if not exists username text;
create unique index if not exists user_profiles_username_lower_uidx
  on public.user_profiles (lower(username))
  where username is not null and length(trim(username)) > 0;
