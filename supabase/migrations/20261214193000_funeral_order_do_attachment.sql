alter table public.funeral_orders
  add column if not exists do_number text,
  add column if not exists do_image_path text;

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('funeral-do-documents','funeral-do-documents',false,10485760,array['image/jpeg','image/png','image/webp'])
on conflict (id) do update set public=false, file_size_limit=10485760, allowed_mime_types=array['image/jpeg','image/png','image/webp'];

drop policy if exists "funeral_do_upload_org_permission" on storage.objects;
create policy "funeral_do_upload_org_permission"
on storage.objects for insert to authenticated
with check (
  bucket_id = 'funeral-do-documents'
  and case
    when (storage.foldername(name))[1] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
    then private.has_org_permission(((storage.foldername(name))[1])::uuid, 'Atendimento funerário')
    else false
  end
);

drop policy if exists "funeral_do_read_org_permission" on storage.objects;
create policy "funeral_do_read_org_permission"
on storage.objects for select to authenticated
using (
  bucket_id = 'funeral-do-documents'
  and case
    when (storage.foldername(name))[1] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
    then private.has_org_permission(((storage.foldername(name))[1])::uuid, 'Atendimento funerário')
    else false
  end
);

drop policy if exists "funeral_do_delete_org_permission" on storage.objects;
create policy "funeral_do_delete_org_permission"
on storage.objects for delete to authenticated
using (
  bucket_id = 'funeral-do-documents'
  and case
    when (storage.foldername(name))[1] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
    then private.has_org_permission(((storage.foldername(name))[1])::uuid, 'Atendimento funerário')
    else false
  end
);
