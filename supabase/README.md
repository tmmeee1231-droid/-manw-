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
