import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });

const encoder = new TextEncoder();
const ITERATIONS = 310_000;
const MAX_FAILURES = 5;
const LOCK_MINUTES = 15;

function toBase64(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary);
}

function fromBase64(value: string): Uint8Array {
  const binary = atob(value);
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}

async function derive(password: string, salt: Uint8Array): Promise<Uint8Array> {
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(password),
    "PBKDF2",
    false,
    ["deriveBits"],
  );
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt, iterations: ITERATIONS },
    key,
    256,
  );
  return new Uint8Array(bits);
}

function constantTimeEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!supabaseUrl || !anonKey || !serviceKey) {
    return json({ error: "Server configuration incomplete" }, 500);
  }

  const admin = createClient(supabaseUrl, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  try {
    const body = await req.json();
    const action = String(body.action || "");
    const deviceId = String(body.device_id || "");
    const password = String(body.password || "");

    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(deviceId)) {
      return json({ error: "Invalid request" }, 400);
    }

    if (action === "set") {
      if (password.length < 12 || password.length > 128) {
        return json({ error: "Password must be 12–128 characters" }, 400);
      }

      const bearer = req.headers.get("Authorization") || "";
      const token = bearer.replace(/^Bearer\\s+/i, "");
      if (!token) return json({ error: "Sign-in required" }, 401);

      const userClient = createClient(supabaseUrl, anonKey, {
        global: { headers: { Authorization: `Bearer ${token}` } },
        auth: { persistSession: false, autoRefreshToken: false },
      });
      const { data: userData, error: userError } = await userClient.auth.getUser(token);
      if (userError || !userData.user) return json({ error: "Sign-in required" }, 401);

      const { data: device, error: deviceError } = await admin
        .from("devices")
        .select("id, owner_id, status")
        .eq("id", deviceId)
        .eq("owner_id", userData.user.id)
        .maybeSingle();

      if (deviceError) return json({ error: "Could not verify device ownership" }, 500);
      if (!device || device.status !== "approved") {
        return json({ error: "Device must be approved by its owner first" }, 403);
      }

      const salt = crypto.getRandomValues(new Uint8Array(16));
      const derived = await derive(password, salt);
      const { error: saveError } = await admin.from("device_credentials").upsert({
        device_id: deviceId,
        password_hash: toBase64(derived),
        password_salt: toBase64(salt),
        hash_algorithm: "PBKDF2-SHA256",
        hash_iterations: ITERATIONS,
        failed_attempts: 0,
        locked_until: null,
        password_changed_at: new Date().toISOString(),
      }, { onConflict: "device_id" });

      if (saveError) return json({ error: "Could not save device password" }, 500);
      return json({ ok: true, message: "Device password saved" });
    }

    if (action === "verify") {
      if (password.length < 1 || password.length > 128) {
        return json({ error: "Invalid device credentials" }, 401);
      }

      const { data: device, error: deviceError } = await admin
        .from("devices")
        .select("id, status")
        .eq("id", deviceId)
        .maybeSingle();

      if (deviceError) return json({ error: "Verification unavailable" }, 500);
      if (!device || device.status !== "approved") {
        return json({ error: "Invalid device credentials" }, 401);
      }

      const { data: record, error: recordError } = await admin
        .from("device_credentials")
        .select("password_hash,password_salt,hash_iterations,failed_attempts,locked_until")
        .eq("device_id", deviceId)
        .maybeSingle();

      if (recordError) return json({ error: "Verification unavailable" }, 500);
      if (!record) return json({ error: "Device password not configured" }, 404);

      if (record.locked_until && new Date(record.locked_until).getTime() > Date.now()) {
        return json({ error: "Too many attempts. Try again later." }, 429);
      }

      const salt = fromBase64(record.password_salt);
      const expected = fromBase64(record.password_hash);
      const actual = await derive(password, salt);
      if (!constantTimeEqual(actual, expected)) {
        const attempts = record.locked_until ? 0 : Number(record.failed_attempts || 0);
        const nextAttempts = attempts + 1;
        const lockedUntil = nextAttempts >= MAX_FAILURES
          ? new Date(Date.now() + LOCK_MINUTES * 60_000).toISOString()
          : null;
        await admin.from("device_credentials").update({
          failed_attempts: nextAttempts >= MAX_FAILURES ? 0 : nextAttempts,
          locked_until: lockedUntil,
        }).eq("device_id", deviceId);
        return json({ error: "Invalid device credentials" }, 401);
      }

      await admin.from("device_credentials").update({
        failed_attempts: 0,
        locked_until: null,
      }).eq("device_id", deviceId);
      return json({ ok: true, verified: true });
    }

    return json({ error: "Unknown action" }, 400);
  } catch {
    return json({ error: "Invalid request" }, 400);
  }
});
