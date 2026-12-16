create or replace function public.collector_create_contract(
  p_organization_id uuid,
  p_customer jsonb,
  p_plan_code text,
  p_adhesion_fee numeric,
  p_contract_date date,
  p_first_due_date date,
  p_payment_method text default null
) returns jsonb
language plpgsql
security definer
set search_path = pg_catalog, public, private
as $$
declare
  v_user uuid := auth.uid();
  v_customer_id uuid;
  v_contract_id uuid;
  v_contract_number bigint;
  v_plan public.organization_plans%rowtype;
  v_monthly numeric(14,2);
  v_name text;
  v_cpf text;
  v_phone text;
  v_address text;
  v_number text;
  v_neighborhood text;
  v_city text;
  v_postal text;
begin
  if v_user is null then raise exception 'Sessão inválida.' using errcode='42501'; end if;
  if not exists (
    select 1 from public.organization_members m
    where m.organization_id=p_organization_id and m.user_id=v_user
      and m.active is true and m.role='collector'
  ) then raise exception 'Somente cobradores ativos desta empresa podem criar contratos.' using errcode='42501'; end if;
  if not private.organization_subscription_allows(p_organization_id) then
    raise exception 'A assinatura da empresa não permite novas operações.' using errcode='42501';
  end if;
  v_name := nullif(btrim(p_customer->>'full_name'),'');
  v_cpf := regexp_replace(coalesce(p_customer->>'cpf',''), '\D','','g');
  v_phone := nullif(btrim(p_customer->>'phone'),'');
  v_address := nullif(btrim(p_customer->>'address_line'),'');
  v_number := nullif(btrim(p_customer->>'address_number'),'');
  v_neighborhood := nullif(upper(regexp_replace(btrim(coalesce(p_customer->>'neighborhood','')), '\s+',' ','g')),'');
  v_city := nullif(upper(regexp_replace(btrim(coalesce(p_customer->>'city','')), '\s+',' ','g')),'');
  v_postal := regexp_replace(coalesce(p_customer->>'postal_code',''), '\D','','g');
  if v_name is null or length(v_cpf)<>11 or v_phone is null or v_address is null
    or v_number is null or v_neighborhood is null or v_city is null or length(v_postal)<>8 then
    raise exception 'Preencha nome, CPF, telefone, endereço, número, bairro, cidade e CEP corretamente.';
  end if;
  if p_contract_date is null or p_first_due_date is null or p_first_due_date < p_contract_date then
    raise exception 'Datas do contrato ou primeiro vencimento inválidas.';
  end if;
  perform pg_advisory_xact_lock(hashtextextended(p_organization_id::text, 0));
  select * into v_plan from public.organization_plans
    where organization_id=p_organization_id and plan_code=p_plan_code and active=true
    limit 1;
  if not found or v_plan.monthly_amount <= 0 then
    raise exception 'Plano indisponível ou sem valor mensal configurado.';
  end if;
  if exists(select 1 from public.customers where organization_id=p_organization_id and cpf_normalized=v_cpf) then
    raise exception 'Já existe um cliente cadastrado com este CPF nesta empresa.';
  end if;
  select coalesce(max(contract_number),0)+1 into v_contract_number
    from public.customers where organization_id=p_organization_id;
  insert into public.customers (
    organization_id, contract_number, full_name, cpf_normalized, rg, birth_date,
    phone, email, address_line, address_number, complement, neighborhood, city,
    state, postal_code, notes
  ) values (
    p_organization_id, v_contract_number, v_name, v_cpf,
    nullif(btrim(p_customer->>'rg'),''), nullif(p_customer->>'birth_date','')::date,
    v_phone, nullif(btrim(p_customer->>'email'),''), v_address, v_number,
    nullif(btrim(p_customer->>'complement'),''), v_neighborhood, v_city,
    nullif(upper(btrim(p_customer->>'state')),''), v_postal,
    nullif(btrim(p_customer->>'notes'),'')
  ) returning id into v_customer_id;
  v_monthly := v_plan.monthly_amount;
  insert into public.contracts (
    organization_id, customer_id, plan_code, monthly_amount, plan_terms_snapshot,
    adhesion_fee, seller_user_id, contract_date, first_due_date, payment_method
  ) values (
    p_organization_id, v_customer_id, v_plan.plan_code, v_monthly, v_plan.benefits,
    greatest(coalesce(p_adhesion_fee,0),0), v_user, p_contract_date, p_first_due_date,
    nullif(btrim(p_payment_method),'')
  ) returning id into v_contract_id;
  insert into public.installments (
    organization_id, contract_id, installment_number, due_date, amount, status
  )
  select p_organization_id, v_contract_id, n,
    (p_first_due_date + make_interval(months => n-1))::date, v_monthly, 'pending'
  from generate_series(1,12) as n;
  return jsonb_build_object(
    'customer_id',v_customer_id,'contract_id',v_contract_id,
    'contract_number',v_contract_number,'plan_code',v_plan.plan_code,
    'monthly_amount',v_monthly,'installments_created',12,'status','em_carencia'
  );
end;
$$;
revoke all on function public.collector_create_contract(uuid,jsonb,text,numeric,date,date,text) from public, anon;
grant execute on function public.collector_create_contract(uuid,jsonb,text,numeric,date,date,text) to authenticated;
