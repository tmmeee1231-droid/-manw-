# KILLUA Supabase setup

This folder contains migrations for the existing KILLUA Supabase project.

## Per-device password storage

Run `migrations/20261211_device_credentials.sql` in the Supabase SQL Editor
for the KILLUA project. It adds only `public.device_credentials`, linked to
the existing `public.devices(id)` table. It does not alter the existing
`profiles`, `devices`, `pairing_codes`, or `device_sessions` tables.

The table is protected by RLS and has no browser-client policies. Only trusted
backend code using the Supabase service role may access it. Never put the
service-role key in GitHub Pages, HTML, JavaScript shipped to browsers, or the
Android app.

## Important status

This migration prepares secure storage only. It does not yet enable password
enrollment or verification. Those require a trusted Supabase Edge Function
that authenticates the caller, verifies device ownership / explicit device
consent, hashes passwords server-side, rate-limits attempts, and never returns
password hashes or salts. The Android client must show the setup/approval
screen and a persistent session notification.

Do not run `server/schema.sql` against this Supabase project: that file belongs
to a separate standalone PostgreSQL backend and defines a different schema.


## Deploy the Edge Function

The function source is in `functions/device-credentials/index.ts`. It supports:

- `action: "set"`: requires a valid Supabase user access token and confirms that
  the signed-in user owns the device and that its status is `approved`.
- `action: "verify"`: checks a device password without returning the stored
  hash or salt. Five failed attempts trigger a 15-minute lock.

Passwords must be 12–128 characters. The function derives a PBKDF2-SHA256
hash with a per-device random salt. The function's service-role key is read
only from the Edge Function environment and must never be shipped to clients.

Deploy from a trusted computer with the Supabase CLI after linking this
project:

```sh
supabase login
supabase link --project-ref jxfddexgywjnivghndpj
supabase functions deploy device-credentials --no-verify-jwt
```

The `config.toml` setting disables gateway JWT enforcement so the function can
handle the public password-verification action itself. The `set` action still
validates the user's access token with Supabase Auth and checks device
ownership. Do not expose the service-role key in the dashboard website or app.

Example request body:

```json
{"action":"set","device_id":"DEVICE_UUID","password":"a-long-unique-device-password"}
```

or

```json
{"action":"verify","device_id":"DEVICE_UUID","password":"a-long-unique-device-password"}
```

For `set`, send the signed-in user's access token in the Authorization header.
For `verify`, send the project's public API key in the `apikey` header.
Verification only confirms the password; it does not start a remote-control
session. Session creation remains disabled until the Android app implements
visible consent and an on-device stop control.

This function source has been committed but has **not** been deployed to
Supabase or tested against the live project yet.
