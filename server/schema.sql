CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE TABLE IF NOT EXISTS users (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
 email TEXT UNIQUE NOT NULL,
 password_hash TEXT NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS devices (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
 owner_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 label TEXT NOT NULL,
 platform TEXT NOT NULL DEFAULT 'android',
 approved_at TIMESTAMPTZ,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 last_seen_at TIMESTAMPTZ
);
CREATE TABLE IF NOT EXISTS pairing_codes (
 code_hash TEXT PRIMARY KEY,
 owner_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 expires_at TIMESTAMPTZ NOT NULL,
 consumed_at TIMESTAMPTZ
);
CREATE TABLE IF NOT EXISTS sessions (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
 owner_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
 started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 ended_at TIMESTAMPTZ,
 consented_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS devices_owner_idx ON devices(owner_id);
CREATE INDEX IF NOT EXISTS sessions_owner_idx ON sessions(owner_id, started_at DESC);

-- One independent credential per enrolled device.
-- Only a salted password hash is stored; never store the plaintext password.
CREATE TABLE IF NOT EXISTS device_credentials (
 device_id UUID PRIMARY KEY REFERENCES devices(id) ON DELETE CASCADE,
 password_hash TEXT NOT NULL,
 failed_attempts INTEGER NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
 locked_until TIMESTAMPTZ,
 password_changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
