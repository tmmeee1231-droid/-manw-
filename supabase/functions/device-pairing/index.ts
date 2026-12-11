import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { ...cors, "Content-Type": "application/json" } });
const encoder = new TextEncoder();

function hex(bytes: Uint8Array): string {
  return [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
}
async function sha256(value: string): Promise<string> {
  return hex(new Uint8Array(await crypto.subtle.digest("SHA-256", encoder.encode(value))));
}
function randomCode(): string {
  const limit = Math.floor(0x100000000 / 100000000) * 100000000;
  let n = 0;
  do { n = crypto.getRandomValues(new Uint32Array(1))[0]; } while (n >= limit);
  return String(n % 100000000).padStart(8, "0");
}
function randomToken(): string {
  return btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(32))))
    .replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}
function validId(value: string): boolean {
  return /^[A-Za-z0-9_-]{12,128}$/.test(value);
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);

  const url = Deno.env.get("SUPABASE_URL");
  const anon = Deno.env.get("SUPABASE_ANON_KEY");
  const service = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!url || !anon || !service) return json({ error: "Server configuration incomplete" }, 500);

  const admin = createClient(url, service, { auth: { persistSession: false, autoRefreshToken: false } });
  try {
    const body = await req.json();
    const action = String(body.action || "");

    if (action === "claim_code") {
      const code = String(body.code || "");
      const deviceName = String(body.device_name || "جهاز كيلوا").trim();
      const installId = String(body.install_id || "");
      if (!/^\d{8}$/.test(code) || !validId(installId) || !deviceName || deviceName.length > 80) {
        return json({ error: "بيانات الربط غير صحيحة" }, 400);
      }
      const deviceToken = randomToken();
      const { data, error } = await admin.rpc("killua_claim_pairing_code", {
        p_code_hash: await sha256(code),
        p_device_name: deviceName,
        p_install_id: installId,
        p_device_token_hash: await sha256(deviceToken),
      });
      if (error) return json({ error: "تعذر إكمال طلب الربط" }, 500);
      if (!data) return json({ error: "الرمز غير صالح أو منتهي أو مستخدم" }, 400);
      return json({ ok: true, device_id: data, device_token: deviceToken, status: "pending_approval" });
    }

    const bearer = req.headers.get("Authorization") || "";
    const token = bearer.replace(/^Bearer\s+/i, "");
    if (!token) return json({ error: "سجّل الدخول أولاً" }, 401);
    const userClient = createClient(url, anon, {
      global: { headers: { Authorization: `Bearer ${token}` } },
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const { data: authData, error: authError } = await userClient.auth.getUser(token);
    if (authError || !authData.user) return json({ error: "جلسة الدخول غير صالحة" }, 401);
    const ownerId = authData.user.id;

    if (action === "create_code") {
      const code = randomCode();
      const { error } = await admin.from("killua_pairing_codes").insert({
        owner_id: ownerId,
        code_hash: await sha256(code),
        expires_at: new Date(Date.now() + 5 * 60_000).toISOString(),
      });
      if (error) return json({ error: "تعذر إنشاء رمز الربط" }, 500);
      return json({ ok: true, code, expires_in_seconds: 300 });
    }

    if (action === "list_devices") {
      const { data, error } = await admin.from("killua_devices")
        .select("id,device_name,status,created_at,approved_at,last_seen_at")
        .eq("owner_id", ownerId).order("created_at", { ascending: false });
      if (error) return json({ error: "تعذر تحميل الأجهزة" }, 500);
      return json({ ok: true, devices: data || [] });
    }

    if (action === "approve_device" || action === "revoke_device") {
      const deviceId = String(body.device_id || "");
      if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(deviceId)) {
        return json({ error: "معرّف الجهاز غير صحيح" }, 400);
      }
      const approved = action === "approve_device";
      const { data, error } = await admin.from("killua_devices").update({
        status: approved ? "approved" : "revoked",
        approved_at: approved ? new Date().toISOString() : null,
      }).eq("id", deviceId).eq("owner_id", ownerId)
        .select("id,status").maybeSingle();
      if (error) return json({ error: "تعذر تحديث حالة الجهاز" }, 500);
      if (!data) return json({ error: "الجهاز غير موجود في حسابك" }, 404);
      return json({ ok: true, device: data });
    }

    return json({ error: "إجراء غير معروف" }, 400);
  } catch {
    return json({ error: "طلب غير صالح" }, 400);
  }
});
