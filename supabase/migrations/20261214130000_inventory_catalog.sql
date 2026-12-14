create or replace function private.has_org_permission(_org_id uuid, _module text)
returns boolean language sql stable security definer set search_path = ''
as $$ select exists (select 1 from public.organization_members m where m.organization_id=_org_id and m.user_id=(select auth.uid()) and m.active and (m.role in ('admin','manager') or coalesce(m.permissions,'[]'::jsonb) ? _module)); $$;
grant usage on schema private to authenticated;
grant execute on function private.has_org_permission(uuid,text) to authenticated;

create table if not exists public.inventory_suppliers (
 id uuid primary key default gen_random_uuid(), organization_id uuid not null references public.organizations(id) on delete cascade,
 name text not null, contact_name text, phone text, email text, document text, address text, notes text,
 active boolean not null default true, created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
 unique (organization_id,id)
);
create index if not exists inventory_suppliers_org_name_idx on public.inventory_suppliers(organization_id,name);

create table if not exists public.inventory_products (
 id uuid primary key default gen_random_uuid(), organization_id uuid not null references public.organizations(id) on delete cascade,
 supplier_id uuid, sku text, name text not null, category text not null default 'Geral', description text, unit text not null default 'un',
 cost_price numeric(12,2) not null default 0 check(cost_price>=0), sale_price numeric(12,2) not null default 0 check(sale_price>=0),
 current_stock numeric(12,3) not null default 0 check(current_stock>=0), minimum_stock numeric(12,3) not null default 0 check(minimum_stock>=0),
 active boolean not null default true, created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
 unique (organization_id,id)
);
create index if not exists inventory_products_org_name_idx on public.inventory_products(organization_id,name);
create index if not exists inventory_products_org_category_idx on public.inventory_products(organization_id,category);
alter table public.inventory_products drop constraint if exists inventory_products_supplier_fk;
alter table public.inventory_products drop constraint if exists inventory_products_supplier_org_fk;
alter table public.inventory_products add constraint inventory_products_supplier_org_fk foreign key(organization_id,supplier_id) references public.inventory_suppliers(organization_id,id) on delete restrict;

create table if not exists public.inventory_movements (
 id uuid primary key default gen_random_uuid(), organization_id uuid not null references public.organizations(id) on delete cascade,
 product_id uuid not null, movement_type text not null check(movement_type in ('entry','exit','adjustment')),
 quantity numeric(12,3) not null check(quantity>0), previous_stock numeric(12,3) not null, new_stock numeric(12,3) not null,
 reason text, reference text, created_by uuid, created_at timestamptz not null default now(),
 constraint inventory_movements_product_fk foreign key(product_id) references public.inventory_products(id) on delete restrict
);
create index if not exists inventory_movements_org_created_idx on public.inventory_movements(organization_id,created_at desc);
create index if not exists inventory_movements_product_idx on public.inventory_movements(product_id,created_at desc);

create or replace function private.apply_inventory_movement()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare v_stock numeric(12,3); v_new_stock numeric(12,3);
begin
 if (select auth.uid()) is null or not private.has_org_permission(new.organization_id,'Estoque') then raise exception 'Sem permissão para movimentar o estoque desta empresa.'; end if;
 select p.current_stock into v_stock from public.inventory_products p where p.id=new.product_id and p.organization_id=new.organization_id for update;
 if not found then raise exception 'Produto não encontrado nesta empresa.'; end if;
 if new.movement_type='entry' then v_new_stock:=v_stock+new.quantity;
 elsif new.movement_type='exit' then v_new_stock:=v_stock-new.quantity;
 else v_new_stock:=new.quantity; end if;
 if v_new_stock<0 then raise exception 'Estoque insuficiente. Saldo atual: %.',v_stock; end if;
 update public.inventory_products set current_stock=v_new_stock,updated_at=now() where id=new.product_id and organization_id=new.organization_id;
 new.previous_stock:=v_stock; new.new_stock:=v_new_stock; new.created_by:=(select auth.uid()); return new;
end; $$;
drop trigger if exists inventory_movement_apply on public.inventory_movements;
create trigger inventory_movement_apply before insert on public.inventory_movements for each row execute function private.apply_inventory_movement();

alter table public.inventory_suppliers enable row level security;
alter table public.inventory_products enable row level security;
alter table public.inventory_movements enable row level security;
drop policy if exists inventory_suppliers_read on public.inventory_suppliers;
create policy inventory_suppliers_read on public.inventory_suppliers for select to authenticated using(private.has_org_permission(organization_id,'Estoque'));
drop policy if exists inventory_suppliers_insert on public.inventory_suppliers;
create policy inventory_suppliers_insert on public.inventory_suppliers for insert to authenticated with check(private.has_org_permission(organization_id,'Estoque'));
drop policy if exists inventory_suppliers_update on public.inventory_suppliers;
create policy inventory_suppliers_update on public.inventory_suppliers for update to authenticated using(private.has_org_permission(organization_id,'Estoque')) with check(private.has_org_permission(organization_id,'Estoque'));
drop policy if exists inventory_suppliers_delete on public.inventory_suppliers;
create policy inventory_suppliers_delete on public.inventory_suppliers for delete to authenticated using(private.has_org_permission(organization_id,'Estoque'));
drop policy if exists inventory_products_read on public.inventory_products;
create policy inventory_products_read on public.inventory_products for select to authenticated using(private.has_org_permission(organization_id,'Estoque'));
drop policy if exists inventory_products_insert on public.inventory_products;
create policy inventory_products_insert on public.inventory_products for insert to authenticated with check(private.has_org_permission(organization_id,'Estoque'));
drop policy if exists inventory_products_update on public.inventory_products;
create policy inventory_products_update on public.inventory_products for update to authenticated using(private.has_org_permission(organization_id,'Estoque')) with check(private.has_org_permission(organization_id,'Estoque'));
drop policy if exists inventory_products_delete on public.inventory_products;
create policy inventory_products_delete on public.inventory_products for delete to authenticated using(private.has_org_permission(organization_id,'Estoque'));
drop policy if exists inventory_movements_read on public.inventory_movements;
create policy inventory_movements_read on public.inventory_movements for select to authenticated using(private.has_org_permission(organization_id,'Estoque'));
drop policy if exists inventory_movements_insert on public.inventory_movements;
create policy inventory_movements_insert on public.inventory_movements for insert to authenticated with check(private.has_org_permission(organization_id,'Estoque'));
grant select,insert,update,delete on public.inventory_suppliers,public.inventory_products to authenticated;
grant select,insert on public.inventory_movements to authenticated;