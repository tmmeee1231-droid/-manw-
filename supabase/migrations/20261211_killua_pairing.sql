-- KILLUA pairing v1. Creates isolated tables; does not modify legacy tables.
create table if not exists public.killua_pairing_codes (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references auth.users(id) on delete cascade,
  code_hash text not null unique,
  expires_at timestamptz not null,
  used_at timestamptz,
  created_at timestamptz not null default now()
);

create index if not exists killua_pairing_codes_owner_created_idx
  on public.killua_pairing_codes(owner_id, created_at desc);
create index if not exists killua_pairing_codes_expiry_idx
  on public.killua_pairing_codes(expires_at) where used_at is null;

create table if not exists public.killua_devices (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references auth.users(id) on delete cascade,
  device_name text not null,
  install_id text not null,
  device_token_hash text not null,
  status text not null default 'pending'
    check (status in ('pending','approved','revoked')),
  created_at timestamptz not null default now(),
  approved_at timestamptz,
  last_seen_at timestamptz,
  unique(owner_id, install_id)
);

create index if not exists killua_devices_owner_created_idx
  on public.killua_devices(owner_id, created_at desc);

alter table public.killua_pairing_codes enable row level security;
alter table public.killua_devices enable row level security;
revoke all on public.killua_pairing_codes from anon, authenticated, public;
revoke all on public.killua_devices from anon, authenticated, public;
grant all on public.killua_pairing_codes to service_role;
grant all on public.killua_devices to service_role;

-- Atomic one-time claim. The caller must pass only SHA-256 hashes.
create or replace function public.killua_claim_pairing_code(
  p_code_hash text,
  p_device_name text,
  p_install_id text,
  p_device_token_hash text
) returns uuid
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_code public.killua_pairing_codes%rowtype;
  v_device_id uuid;
begin
  select * into v_code
  from public.killua_pairing_codes
  where code_hash = p_code_hash
    and used_at is null
    and expires_at > now()
  for update;

  if not found then
    return null;
  end if;

  update public.killua_pairing_codes
    set used_at = now()
    where id = v_code.id;

  insert into public.killua_devices (
    owner_id, device_name, install_id, device_token_hash, status
  ) values (
    v_code.owner_id, left(p_device_name, 80), p_install_id,
    p_device_token_hash, 'pending'
  )
  returning id into v_device_id;

  return v_device_id;
end;
$$;

revoke all on function public.killua_claim_pairing_code(text,text,text,text) from public, anon, authenticated;
grant execute on function public.killua_claim_pairing_code(text,text,text,text) to service_role;
