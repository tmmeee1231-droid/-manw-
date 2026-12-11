-- KILLUA: per-device credentials for the existing Supabase schema.
-- Depends on public.devices(id) created by the original KILLUA VERSION 1 SQL.
-- Never store plaintext device passwords. Hash them in a trusted Edge Function.
-- This migration does not modify profiles, devices, pairing_codes, or device_sessions.

CREATE TABLE IF NOT EXISTS public.device_credentials (
  device_id uuid PRIMARY KEY
    REFERENCES public.devices(id) ON DELETE CASCADE,
  password_hash text NOT NULL,
  password_salt text NOT NULL,
  hash_algorithm text NOT NULL DEFAULT 'PBKDF2-SHA256',
  hash_iterations integer NOT NULL DEFAULT 310000
    CHECK (hash_iterations >= 310000),
  failed_attempts integer NOT NULL DEFAULT 0
    CHECK (failed_attempts >= 0),
  locked_until timestamptz,
  password_changed_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.device_credentials ENABLE ROW LEVEL SECURITY;

-- Only trusted backend code using the service role may access this table.
-- No client-side policies are created for anon or authenticated users.
REVOKE ALL ON TABLE public.device_credentials FROM PUBLIC, anon, authenticated;
GRANT ALL ON TABLE public.device_credentials TO service_role;

CREATE INDEX IF NOT EXISTS idx_device_credentials_locked_until
  ON public.device_credentials (locked_until)
  WHERE locked_until IS NOT NULL;
