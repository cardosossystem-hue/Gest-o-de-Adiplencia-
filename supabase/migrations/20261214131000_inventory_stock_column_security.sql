revoke insert, update on public.inventory_products from authenticated;
grant insert (organization_id,supplier_id,sku,name,category,description,unit,cost_price,sale_price,minimum_stock,active) on public.inventory_products to authenticated;
grant update (supplier_id,sku,name,category,description,unit,cost_price,sale_price,minimum_stock,active,updated_at) on public.inventory_products to authenticated;
