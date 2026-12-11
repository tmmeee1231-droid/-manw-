# KILLUA Supabase setup

This folder contains migrations and Edge Functions for the existing KILLUA Supabase project.

## Secure pairing (new)

Run `migrations/20261211_killua_pairing.sql` in the Supabase SQL Editor.
It creates isolated `killua_pairing_codes` and `killua_devices` tables and
an atomic one-time claim function. It does not modify the legacy
`profiles`, `devices`, `pairing_codes`, or `device_sessions` tables,
and it does not use the separate PostgreSQL schema under `server/`.

Pairing flow:
1. The owner signs in to Supabase Auth and requests an 8-digit code.
2. The code expires after five minutes and is stored only as a SHA-256 hash.
3. The target app submits the code, a generated installation ID, and a device
   name. The server atomically consumes the code, creates a `pending` device,
   and returns a random device token once. The app must store that token in
   Android Keystore-backed storage; this client storage step is not implemented yet.
4. The owner lists devices and explicitly approves or revokes a device.

The pairing Edge Function source is
`functions/device-pairing/index.ts`. Deploy it with:

```sh
supabase login
supabase link --project-ref jxfddexgywjnivghndpj
supabase db push
supabase functions deploy device-pairing --no-verify-jwt
```

The function validates Supabase Auth access tokens itself for owner actions.
Only `claim_code` is public because the target device has not signed in yet.
The service-role key stays inside Supabase Edge Function secrets and must
never be placed in GitHub Pages, browser JavaScript, or the Android APK.

**Important:** enable **Anonymous Sign-Ins** in Supabase Auth settings. The
static dashboard creates a Supabase anonymous owner session automatically;
that session is tied to this browser profile, so clearing site data or changing
browser can lose access to that owner's devices. Add rate-limiting / abuse
protection at the edge before exposing public pairing to untrusted traffic.
The `client.html` page is only a browser-based pairing smoke test, not the
Android app. Pairing alone does not start screen sharing or remote control.

## Per-device password storage (legacy preparation)

Run `migrations/20261211_device_credentials.sql` only if you still intend
to use the existing legacy `public.devices` table for device credentials.
That migration depends on the old table's UUID primary key.

The `device-credentials` Edge Function supports:
- `action: "set"`: requires a valid Supabase user access token, confirms
  ownership in the legacy `devices` table and requires status `approved`.
- `action: "verify"`: checks a password without returning its hash or salt.

Passwords are 12–128 characters and are hashed with PBKDF2-SHA256 and a
per-device random salt. Deploy with:

```sh
supabase functions deploy device-credentials --no-verify-jwt
```

Do not run `server/schema.sql` against Supabase. It belongs to a separate
standalone PostgreSQL backend.

## Current implementation status

The pairing migration, Edge Function, and initial dashboard/browser test
integration have been committed to GitHub, but the migration has **not** been
run and the function has **not** been deployed against the live Supabase project.
The Android app is not yet connected to this pairing API. Screen streaming and
touch control remain unimplemented and disabled until visible on-device
consent and a persistent stop control exist.
