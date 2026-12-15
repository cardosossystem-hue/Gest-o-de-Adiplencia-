import { createClient } from "npm:@supabase/supabase-js@2";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};
const reply = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { ...cors, "Content-Type": "application/json" } });
const MASTER_EMAIL = "cardosossystem@gmail.com";

function todayBrazil() {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "America/Sao_Paulo", year: "numeric", month: "2-digit", day: "2-digit",
  }).formatToParts(new Date());
  const p = Object.fromEntries(parts.map(x => [x.type, x.value]));
  return `${p.year}-${p.month}-${p.day}`;
}
function dayDiff(a: string, b: string) {
  return Math.round((Date.parse(a + "T12:00:00Z") - Date.parse(b + "T12:00:00Z")) / 86400000);
}
function alertFor(sub: any, today: string) {
  if (!sub?.due_date) return null;
  const delta = dayDiff(sub.due_date, today);
  if (delta === 3) return { event_type: "due_in_3", title: "Vencimento próximo", message: "Faltam apenas 3 dias para o vencimento da mensalidade do APIPAX." };
  if (delta === 0) return { event_type: "due_today", title: "Mensalidade vence hoje", message: "A mensalidade do APIPAX vence hoje." };
  if (delta < 0 && delta > -7) {
    const late = Math.abs(delta);
    return { event_type: "overdue_" + late, title: "Vencido (pagamento em atraso)", message: `Vencido (pagamento em atraso): ${late} ${late === 1 ? "dia" : "dias"} em atraso.` };
  }
  if (delta <= -7 && !sub.manual_access_override) return { event_type: "blocked_day_7", title: "Acesso bloqueado", message: "Acesso bloqueado automaticamente no sétimo dia de atraso. Somente o Admin Master pode liberar." };
  return null;
}
function effectiveStatus(sub: any, today: string) {
  if (!sub) return "unconfigured";
  if (sub.status === "exempt") return "exempt";
  if (sub.status !== "active") return sub.status;
  if (sub.manual_access_override) return "active";
  if (sub.due_date && dayDiff(sub.due_date, today) <= -7) return "blocked";
  return "active";
}
Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return reply({ error: "Método não permitido." }, 405);
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? Deno.env.get("SUPABASE_SECRET_KEY") ?? "";
  if (!url || !key) return reply({ error: "Configuração administrativa indisponível." }, 500);
  const token = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  if (!token) return reply({ error: "Sessão não autenticada." }, 401);
  const admin = createClient(url, key, { auth: { persistSession: false, autoRefreshToken: false } });
  const { data: auth, error: authErr } = await admin.auth.getUser(token);
  if (authErr || !auth.user) return reply({ error: "Sessão inválida ou expirada." }, 401);
  const user = auth.user;
  let body: any;
  try { body = await req.json(); } catch { return reply({ error: "Solicitação inválida." }, 400); }
  const action = String(body?.action ?? "");
  const { data: profile } = await admin.from("user_profiles").select("full_name,platform_role").eq("user_id", user.id).maybeSingle();

  if (action === "bootstrap_admin") {
    if ((user.email ?? "").toLowerCase() !== MASTER_EMAIL || !user.email_confirmed_at) {
      return reply({ error: "A conta precisa ser cardosossystem@gmail.com e ter o e-mail confirmado." }, 403);
    }
    const { error } = await admin.from("user_profiles").upsert({
      user_id: user.id,
      full_name: profile?.full_name || "Admin Master — CardososSystem",
      platform_role: "super_admin",
    }, { onConflict: "user_id" });
    if (error) return reply({ error: "Não foi possível habilitar o perfil Master: " + error.message }, 500);
    return reply({ success: true, platform_role: "super_admin" });
  }

  const isMaster = (user.email ?? "").toLowerCase() === MASTER_EMAIL && profile?.platform_role === "super_admin";
  const today = todayBrazil();

  async function ensureAlert(orgId: string, sub: any) {
    const a = alertFor(sub, today);
    if (!a) return;
    await admin.from("platform_notifications").upsert({
      organization_id: orgId, event_type: a.event_type, title: a.title,
      message: a.message, due_date: sub.due_date,
    }, { onConflict: "organization_id,event_type,due_date", ignoreDuplicates: true });
  }
  async function writeAudit(actionName: string, orgId: string | null, reason: string | null, metadata: any = {}) {
    await admin.from("platform_admin_audit").insert({
      actor_user_id: user.id, organization_id: orgId, action: actionName, reason, metadata,
    });
  }
  async function memberOrg() {
    const { data } = await admin.from("organization_members").select("organization_id")
      .eq("user_id", user.id).eq("active", true).maybeSingle();
    return data?.organization_id ?? null;
  }

  if (action === "tenant_status" || action === "tenant_notifications") {
    const orgId = await memberOrg();
    if (!orgId) return reply({ error: "Empresa não identificada." }, 403);
    const { data: sub } = await admin.from("platform_subscriptions").select("*").eq("organization_id", orgId).maybeSingle();
    if (!sub) return reply({ allowed: false, status: "unconfigured", message: "Assinatura do sistema não configurada. Entre em contato com a CardososSystem." });
    await ensureAlert(orgId, sub);
    const status = effectiveStatus(sub, today);
    const late = sub.due_date ? Math.max(0, -dayDiff(sub.due_date, today)) : 0;
    const { data: notifications } = await admin.from("platform_notifications").select("*")
      .eq("organization_id", orgId).order("created_at", { ascending: false }).limit(30);
    return reply({
      allowed: ["active", "exempt"].includes(status),
      status, days_overdue: late, due_date: sub.due_date, plan_name: sub.plan_name,
      monthly_amount: sub.monthly_amount, message: status === "blocked"
        ? "Acesso bloqueado por atraso na mensalidade do sistema. Procure a CardososSystem para regularizar."
        : status === "paused" ? "Acesso pausado pelo administrador do sistema."
        : status === "blocked" ? "Acesso bloqueado." : "",
      notifications: notifications ?? [],
    });
  }

  if (!isMaster) return reply({ error: "Acesso exclusivo do Admin Master." }, 403);

  if (action === "list") {
    const { data: orgs, error } = await admin.from("organizations")
      .select("id,legal_name,trade_name,cnpj,email,phone,address,pix_key,created_at").order("created_at", { ascending: false });
    if (error) return reply({ error: error.message }, 500);
    const items = await Promise.all((orgs ?? []).map(async (org: any) => {
      const [{ data: sub }, { count }] = await Promise.all([
        admin.from("platform_subscriptions").select("*").eq("organization_id", org.id).maybeSingle(),
        admin.from("organization_members").select("id", { count: "exact", head: true }).eq("organization_id", org.id).eq("active", true),
      ]);
      if (sub) await ensureAlert(org.id, sub);
      const s = effectiveStatus(sub, today);
      return { ...org, subscription: sub, status: s, active_users: count ?? 0,
        days_overdue: sub?.due_date ? Math.max(0, -dayDiff(sub.due_date, today)) : 0,
        days_to_due: sub?.due_date ? Math.max(0, dayDiff(sub.due_date, today)) : 99999,
        has_due_date: !!sub?.due_date };
    }));
    const { data: notices } = await admin.from("platform_notifications").select("*")
      .is("read_at", null).order("created_at", { ascending: false }).limit(100);
    const companyNames = new Map(items.map((item: any) => [item.id, item.trade_name]));
    const enrichedNotices = (notices ?? []).map((notice: any) => ({
      ...notice, organizations: { trade_name: companyNames.get(notice.organization_id) ?? "Empresa" },
    }));
    return reply({ companies: items, notifications: enrichedNotices });
  }

  if (action === "create_company") {
    const trade = String(body?.trade_name ?? "").trim();
    const ownerName = String(body?.owner_name ?? "").trim();
    const email = String(body?.owner_email ?? "").trim().toLowerCase();
    const companyEmail = String(body?.email ?? "").trim().toLowerCase();
    const password = String(body?.password ?? "");
    const due = String(body?.due_date ?? "");
    const startDate = String(body?.start_date ?? today);
    const amount = Number(body?.monthly_amount ?? 0);
    const cnpj = String(body?.cnpj ?? "").replace(/\D/g, "");
    const phone = String(body?.phone ?? "").replace(/\D/g, "");
    const street = String(body?.street ?? "").trim();
    const addressNumber = String(body?.address_number ?? "").trim();
    const neighborhood = String(body?.neighborhood ?? "").trim();
    const city = String(body?.city ?? "").trim();
    const state = String(body?.state ?? "").trim();
    const postalCode = String(body?.postal_code ?? "").replace(/\D/g, "");
    if (trade.length < 2 || String(body?.legal_name ?? "").trim().length < 2 || cnpj.length !== 14 || phone.length < 8 || !street || !addressNumber || !neighborhood || !city || state.length !== 2 || postalCode.length !== 8 || ownerName.length < 2 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(companyEmail) || password.length < 8 || !/^\d{4}-\d{2}-\d{2}$/.test(due) || !/^\d{4}-\d{2}-\d{2}$/.test(startDate) || !Number.isFinite(amount) || amount < 0) {
      return reply({ error: "Informe empresa, responsável, e-mail, senha (mínimo 8 caracteres), valor e vencimento válidos." }, 400);
    }
    const { data: createdUser, error: userError } = await admin.auth.admin.createUser({
      email, password, email_confirm: true, user_metadata: { full_name: ownerName, organization_name: trade },
    });
    if (userError || !createdUser.user) return reply({ error: userError?.message ?? "Não foi possível criar o login." }, 400);
    let orgId: string | null = null;
    try {
      const { data: org, error: orgError } = await admin.from("organizations").insert({
        trade_name: trade, legal_name: String(body?.legal_name ?? "").trim() || null,
        cnpj: String(body?.cnpj ?? "").trim() || null, email: companyEmail,
        phone: String(body?.phone ?? "").trim() || null,
        address: {
          street: String(body?.street ?? "").trim(), number: String(body?.address_number ?? "").trim(),
          complement: String(body?.address_complement ?? "").trim(), neighborhood: String(body?.neighborhood ?? "").trim(),
          city: String(body?.city ?? "").trim(), state: String(body?.state ?? "").trim().toUpperCase(),
          postal_code: String(body?.postal_code ?? "").replace(/\D/g, ""),
        },
        pix_key: String(body?.pix_key ?? "").trim() || null,
      }).select("id").single();
      if (orgError || !org) throw orgError ?? new Error("Não foi possível criar a empresa.");
      orgId = org.id;
      const { error: profileError } = await admin.from("user_profiles").upsert({
        user_id: createdUser.user.id, full_name: ownerName, platform_role: "user",
      }, { onConflict: "user_id" });
      if (profileError) throw profileError;
      const { error: memberError } = await admin.from("organization_members").insert({
        organization_id: orgId, user_id: createdUser.user.id, role: "manager", permissions: [], active: true,
      });
      if (memberError) throw memberError;
      const { error: subError } = await admin.from("platform_subscriptions").insert({
        organization_id: orgId, plan_name: String(body?.plan_name ?? "APIPAX"),
        monthly_amount: amount, start_date: startDate, due_date: due, billing_email: String(body?.billing_email ?? companyEmail).trim().toLowerCase(), status: "active",
      });
      if (subError) throw subError;
      await writeAudit("company_created", orgId, null, { trade_name: trade, owner_email: email, due_date: due, monthly_amount: amount });
      return reply({ success: true, organization_id: orgId, owner_email: email });
    } catch (e) {
      if (orgId) await admin.from("organizations").delete().eq("id", orgId);
      await admin.auth.admin.deleteUser(createdUser.user.id);
      return reply({ error: e instanceof Error ? e.message : "Falha ao cadastrar empresa." }, 500);
    }
  }

  if (action === "update_company") {
    const orgId = String(body?.organization_id ?? "");
    if (!orgId) return reply({ error: "Empresa não identificada." }, 400);
    const { error: orgError } = await admin.from("organizations").update({
      trade_name: String(body?.trade_name ?? "").trim(),
      legal_name: String(body?.legal_name ?? "").trim() || null,
      cnpj: String(body?.cnpj ?? "").trim() || null,
      email: String(body?.email ?? "").trim() || null,
      phone: String(body?.phone ?? "").trim() || null,
      address: body?.address ?? {
        street: String(body?.street ?? "").trim(), number: String(body?.address_number ?? "").trim(),
        complement: String(body?.address_complement ?? "").trim(), neighborhood: String(body?.neighborhood ?? "").trim(),
        city: String(body?.city ?? "").trim(), state: String(body?.state ?? "").trim().toUpperCase(),
        postal_code: String(body?.postal_code ?? "").replace(/\D/g, ""),
      },
      pix_key: String(body?.pix_key ?? "").trim() || null,
    }).eq("id", orgId);
    if (orgError) return reply({ error: orgError.message }, 400);
    const subPatch: any = {};
    if (body?.monthly_amount !== undefined) subPatch.monthly_amount = Number(body.monthly_amount);
    if (body?.start_date !== undefined) subPatch.start_date = body.start_date || null;
    if (body?.due_date !== undefined) subPatch.due_date = body.due_date || null;
    if (body?.plan_name !== undefined) subPatch.plan_name = String(body.plan_name);
    if (body?.billing_email !== undefined) subPatch.billing_email = String(body.billing_email).trim().toLowerCase();
    if (body?.notes !== undefined) subPatch.notes = String(body.notes);
    subPatch.updated_at = new Date().toISOString();
    const { error: subError } = await admin.from("platform_subscriptions").update(subPatch).eq("organization_id", orgId);
    if (subError) return reply({ error: subError.message }, 400);
    await writeAudit("company_updated", orgId, String(body?.reason ?? "") || null, subPatch);
    return reply({ success: true });
  }

  if (action === "set_status") {
    const orgId = String(body?.organization_id ?? "");
    const status = String(body?.status ?? "");
    const reason = String(body?.reason ?? "").trim();
    if (!orgId || !["active", "paused", "blocked", "exempt"].includes(status)) return reply({ error: "Status inválido." }, 400);
    if (status !== "active" && status !== "exempt" && reason.length < 4) return reply({ error: "Informe o motivo da pausa ou bloqueio." }, 400);
    const { error } = await admin.from("platform_subscriptions").update({ status, manual_access_override: status === "active", updated_at: new Date().toISOString() }).eq("organization_id", orgId);
    if (error) return reply({ error: error.message }, 400);
    await writeAudit("subscription_" + status, orgId, reason || null);
    return reply({ success: true });
  }

  if (action === "create_charge") {
    const orgId = String(body?.organization_id ?? "");
    const description = String(body?.description ?? "Mensalidade APIPAX").trim();
    const amount = Number(body?.amount ?? 0);
    const due = String(body?.due_date ?? "");
    const method = String(body?.payment_method ?? "both");
    const pixKey = String(body?.pix_key ?? "").trim();
    const pixCopy = String(body?.pix_copy_paste ?? "").trim();
    const boletoUrl = String(body?.boleto_url ?? "").trim();
    let boletoUrlIsSafe = true;
    if (boletoUrl) { try { boletoUrlIsSafe = new URL(boletoUrl).protocol === "https:"; } catch { boletoUrlIsSafe = false; } }
    if (!orgId || !description || !Number.isFinite(amount) || amount <= 0 || !/^\d{4}-\d{2}-\d{2}$/.test(due) || !["pix","boleto","both"].includes(method) || !boletoUrlIsSafe) {
      return reply({ error: "Informe descrição, valor, vencimento e forma de pagamento válidos." }, 400);
    }
    if ((method === "pix" && !pixKey && !pixCopy) || (method === "boleto" && !boletoUrl) || (method === "both" && !pixKey && !pixCopy && !boletoUrl)) {
      return reply({ error: "Informe uma chave ou código Pix e/ou o link do boleto." }, 400);
    }
    const [{ data: org }, { data: sub }] = await Promise.all([
      admin.from("organizations").select("id,trade_name").eq("id", orgId).maybeSingle(),
      admin.from("platform_subscriptions").select("id").eq("organization_id", orgId).maybeSingle(),
    ]);
    if (!org) return reply({ error: "Empresa não encontrada." }, 404);
    const { data: chargeRow, error: chargeError } = await admin.from("platform_billing_charges").insert({
      organization_id: orgId, subscription_id: sub?.id ?? null, description, amount, due_date: due,
      payment_method: method, pix_key: pixKey || null, pix_copy_paste: pixCopy || null,
      boleto_url: boletoUrl || null, created_by: user.id,
    }).select("id").single();
    if (chargeError || !chargeRow) return reply({ error: chargeError?.message ?? "Não foi possível registrar a cobrança." }, 400);
    const metadata = { charge_id: chargeRow.id, amount, due_date: due, description, payment_method: method, pix_key: pixKey || null, pix_copy_paste: pixCopy || null, boleto_url: boletoUrl || null, document_type: String(body?.document_type ?? ""), document_number: String(body?.document_number ?? ""), month_reference: String(body?.month_reference ?? ""), issue_date: new Date().toISOString().slice(0,10), issuer: body?.issuer && typeof body.issuer === "object" ? body.issuer : null, payer: body?.payer && typeof body.payer === "object" ? body.payer : null };
    const { error: noticeError } = await admin.from("platform_notifications").insert({
      organization_id: orgId, event_type: "billing_charge_" + chargeRow.id, title: "Nova cobrança da assinatura APIPAX",
      message: "Foi disponibilizada uma cobrança de R$ " + amount.toFixed(2).replace(".", ",") + " com vencimento em " + due + ".",
      due_date: due, metadata,
    });
    if (noticeError) {
      await admin.from("platform_billing_charges").delete().eq("id", chargeRow.id);
      return reply({ error: noticeError.message }, 400);
    }
    await writeAudit("subscription_charge_sent", orgId, null, metadata);
    return reply({ success: true, charge_id: chargeRow.id });
  }

  if (action === "record_payment") {
    const orgId = String(body?.organization_id ?? "");
    const nextDue = String(body?.next_due_date ?? "");
    const reference = String(body?.payment_reference ?? "").trim();
    if (!orgId || !/^\d{4}-\d{2}-\d{2}$/.test(nextDue)) return reply({ error: "Informe a próxima data de vencimento." }, 400);
    const { data: currentSub } = await admin.from("platform_subscriptions").select("due_date").eq("organization_id", orgId).maybeSingle();
    const { error } = await admin.from("platform_subscriptions").update({
      status: "active", manual_access_override: false, due_date: nextDue, last_paid_at: new Date().toISOString(),
      payment_reference: reference || null, updated_at: new Date().toISOString(),
    }).eq("organization_id", orgId);
    if (error) return reply({ error: error.message }, 400);
    if (currentSub?.due_date) {
      const { data: paidCharges } = await admin.from("platform_billing_charges").update({
        status: "paid", paid_at: new Date().toISOString(), updated_at: new Date().toISOString(),
      }).eq("organization_id", orgId).eq("due_date", currentSub.due_date).eq("status", "pending").select("id");
      for (const charge of paidCharges ?? []) {
        const { data: notices } = await admin.from("platform_notifications").select("id,metadata")
          .eq("event_type", "billing_charge_" + charge.id);
        for (const notice of notices ?? []) {
          await admin.from("platform_notifications").update({
            metadata: { ...(notice.metadata ?? {}), status: "paid" }, read_at: new Date().toISOString(),
          }).eq("id", notice.id);
        }
      }
    }
    await writeAudit("subscription_payment_recorded", orgId, null, { next_due_date: nextDue, payment_reference: reference });
    return reply({ success: true });
  }

  if (action === "mark_read") {
    const id = String(body?.notification_id ?? "");
    if (!id) return reply({ error: "Aviso não identificado." }, 400);
    if (!isMaster) {
      const orgId = await memberOrg();
      const { data: ownNotice } = await admin.from("platform_notifications").select("id").eq("id", id).eq("organization_id", orgId).maybeSingle();
      if (!ownNotice) return reply({ error: "Aviso não encontrado." }, 404);
    }
    const { error } = await admin.from("platform_notifications").update({ read_at: new Date().toISOString() }).eq("id", id);
    if (error) return reply({ error: error.message }, 400);
    return reply({ success: true });
  }
  return reply({ error: "Ação desconhecida." }, 400);
});