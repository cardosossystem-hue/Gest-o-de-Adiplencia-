import { createClient } from "npm:@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

async function allocateUsername(admin: any, fullName: string, userId: string): Promise<string> {
  const base = fullName.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase()
    .replace(/[^a-z0-9]+/g, ".").replace(/^\.|\.$/g, "").slice(0, 28) || "funcionario";
  for (let attempt = 1; attempt <= 1000; attempt++) {
    const candidate = attempt === 1 ? base : `${base.slice(0, 24)}.${attempt}`;
    const { data: taken } = await admin.from("user_profiles").select("user_id").ilike("username", candidate).maybeSingle();
    if (taken && taken.user_id !== userId) continue;
    const { error } = await admin.from("user_profiles").update({ username: candidate }).eq("user_id", userId);
    if (!error) return candidate;
    if (error.code !== "23505") throw error;
  }
  throw new Error("Não foi possível gerar um nome de usuário exclusivo.");
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "Método não permitido." }, 405);

  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? Deno.env.get("SUPABASE_SECRET_KEY") ?? "";
  if (!url || !serviceKey) return json({ error: "Configuração segura de autenticação indisponível no servidor." }, 500);

  const authHeader = req.headers.get("Authorization") ?? "";
  const token = authHeader.replace(/^Bearer\s+/i, "");
  if (!token || token === authHeader) return json({ error: "Sessão não autenticada." }, 401);

  const admin = createClient(url, serviceKey, { auth: { persistSession: false, autoRefreshToken: false } });
  const { data: authData, error: authError } = await admin.auth.getUser(token);
  if (authError || !authData.user) return json({ error: "Sessão inválida ou expirada." }, 401);
  const callerId = authData.user.id;

  let body: any;
  try { body = await req.json(); } catch { return json({ error: "Corpo da solicitação inválido." }, 400); }
  const action = String(body?.action ?? "");
  const organizationId = String(body?.organization_id ?? "");
  if (!organizationId) return json({ error: "Empresa não identificada." }, 400);

  const { data: callerMembership, error: membershipError } = await admin
    .from("organization_members")
    .select("id, role, active")
    .eq("organization_id", organizationId)
    .eq("user_id", callerId)
    .eq("active", true)
    .maybeSingle();

  if (membershipError || !callerMembership || !["admin", "manager"].includes(callerMembership.role)) {
    return json({ error: "Você não tem permissão para administrar os acessos desta empresa." }, 403);
  }

  const requestedRole = String(body?.role ?? "employee");
  const allowedRoles = callerMembership.role === "admin"
    ? ["manager", "employee", "collector"]
    : ["employee", "collector"];

  if (action === "list") {
    const { data: members, error } = await admin
      .from("organization_members")
      .select("id, user_id, role, permissions, active, created_at")
      .eq("organization_id", organizationId)
      .neq("role", "admin")
      .order("created_at", { ascending: true });
    if (error) return json({ error: "Não foi possível carregar a equipe." }, 500);

    const employees = await Promise.all((members ?? []).map(async (member) => {
      const [{ data: userResult }, { data: profile }] = await Promise.all([
        admin.auth.admin.getUserById(member.user_id),
        admin.from("user_profiles").select("full_name, username").eq("user_id", member.user_id).maybeSingle(),
      ]);
      let username = profile?.username ?? "";
      if (!username) {
        try { username = await allocateUsername(admin, profile?.full_name ?? userResult?.user?.user_metadata?.full_name ?? "funcionario", member.user_id); }
        catch { username = ""; }
      }
      return {
        id: member.id,
        user_id: member.user_id,
        name: profile?.full_name ?? userResult?.user?.user_metadata?.full_name ?? "",
        username,
        email: userResult?.user?.email ?? "",
        role: member.role,
        permissions: Array.isArray(member.permissions) ? member.permissions : [],
        active: member.active,
        created_at: member.created_at,
      };
    }));
    return json({ employees });
  }

  if (action === "create") {
    if (!allowedRoles.includes(requestedRole)) return json({ error: "Cargo não permitido para este administrador." }, 403);
    const name = String(body?.name ?? "").trim();
    const email = String(body?.email ?? "").trim().toLowerCase();
    const password = String(body?.password ?? "");
    const permissions = requestedRole === "collector" ? [] : (Array.isArray(body?.permissions) ? body.permissions.filter((p: unknown) => typeof p === "string").slice(0, 30) : []);
    if (name.length < 2) return json({ error: "Informe o nome completo do funcionário." }, 400);
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return json({ error: "Informe um e-mail válido para o login." }, 400);
    if (password.length < 8) return json({ error: "A senha deve ter pelo menos 8 caracteres." }, 400);

    const baseUsername = name.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase().replace(/[^a-z0-9]+/g, ".").replace(/^\.|\.$/g, "").slice(0, 28) || "funcionario";
    let username = baseUsername;
    for (let suffix = 2; suffix < 10000; suffix++) {
      const { data: taken } = await admin.from("user_profiles").select("user_id").ilike("username", username).maybeSingle();
      if (!taken) break;
      username = `${baseUsername.slice(0, 24)}.${suffix}`;
    }
    const { data: usernameTaken } = await admin.from("user_profiles").select("user_id").ilike("username", username).maybeSingle();
    if (usernameTaken) return json({ error: "Não foi possível gerar um nome de usuário exclusivo. Tente novamente." }, 409);

    const { data: created, error: createError } = await admin.auth.admin.createUser({
      email,
      password,
      email_confirm: true,
      user_metadata: { full_name: name, organization_id: organizationId },
    });
    if (createError || !created.user) return json({ error: createError?.message ?? "Não foi possível criar o login." }, 400);

    const userId = created.user.id;
    const { error: profileError } = await admin.from("user_profiles").upsert({
      user_id: userId, full_name: name, username, platform_role: "user",
    }, { onConflict: "user_id" });
    if (profileError) {
      await admin.auth.admin.deleteUser(userId);
      return json({ error: "O login foi iniciado, mas não foi possível criar o perfil: " + profileError.message }, 500);
    }

    const { data: member, error: insertError } = await admin.from("organization_members").insert({
      organization_id: organizationId,
      user_id: userId,
      role: requestedRole,
      permissions,
      active: true,
    }).select("id").single();

    if (insertError) {
      await admin.auth.admin.deleteUser(userId);
      return json({ error: insertError.message.includes("organization_id_user_id") ? "Este usuário já está vinculado a esta empresa." : "Não foi possível vincular o funcionário à empresa: " + insertError.message }, 400);
    }
    return json({ success: true, employee: { id: member.id, user_id: userId, name, username, email, role: requestedRole, permissions, active: true } }, 201);
  }

  if (action === "update") {
    const memberId = String(body?.member_id ?? "");
    if (!memberId) return json({ error: "Funcionário não identificado." }, 400);
    const { data: target, error: targetError } = await admin.from("organization_members")
      .select("id, user_id, role").eq("id", memberId).eq("organization_id", organizationId).maybeSingle();
    if (targetError || !target || target.user_id === callerId || target.role === "admin") return json({ error: "Funcionário não encontrado ou alteração não permitida." }, 404);
    if (callerMembership.role === "manager" && !["employee", "collector"].includes(target.role)) return json({ error: "Gerentes só podem administrar funcionários e cobradores." }, 403);
    if (!allowedRoles.includes(requestedRole)) return json({ error: "Cargo não permitido." }, 403);

    const name = String(body?.name ?? "").trim();
    const permissions = requestedRole === "collector" ? [] : (Array.isArray(body?.permissions) ? body.permissions.filter((p: unknown) => typeof p === "string").slice(0, 30) : []);
    const active = body?.active !== false;
    const password = String(body?.password ?? "");
    if (password && password.length < 8) return json({ error: "A nova senha deve ter pelo menos 8 caracteres." }, 400);

    const { error: updateError } = await admin.from("organization_members").update({
      role: requestedRole, permissions, active,
    }).eq("id", memberId).eq("organization_id", organizationId);
    if (updateError) return json({ error: updateError.message }, 400);

    if (name.length >= 2) {
      const { error: profileError } = await admin.from("user_profiles").upsert({ user_id: target.user_id, full_name: name, platform_role: "user" }, { onConflict: "user_id" });
      if (profileError) return json({ error: "Permissões salvas, mas não foi possível atualizar o nome: " + profileError.message }, 500);
      const { error: metaError } = await admin.auth.admin.updateUserById(target.user_id, { user_metadata: { full_name: name, organization_id: organizationId } });
      if (metaError) return json({ error: "Perfil salvo, mas não foi possível atualizar os dados de autenticação: " + metaError.message }, 500);
    }
    if (password) {
      const { error: passwordError } = await admin.auth.admin.updateUserById(target.user_id, { password });
      if (passwordError) return json({ error: "Dados salvos, mas não foi possível alterar a senha: " + passwordError.message }, 400);
    }
    return json({ success: true });
  }

  return json({ error: "Operação desconhecida." }, 400);
});
