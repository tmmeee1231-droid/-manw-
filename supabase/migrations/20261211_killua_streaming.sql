create table if not exists public.killua_sessions (
  id uuid primary key default gen_random_uuid(),
  device_id uuid not null references public.killua_devices(id) on delete cascade,
  owner_id uuid not null references auth.users(id) on delete cascade,
  status text not null default 'requested' check (status in ('requested','active','ended','rejected')),
  created_at timestamptz not null default now(),
  started_at timestamptz,
  ended_at timestamptz
);
create index if not exists killua_sessions_owner_created_idx on public.killua_sessions(owner_id, created_at desc);
create index if not exists killua_sessions_device_created_idx on public.killua_sessions(device_id, created_at desc);
create table if not exists public.killua_signals (
  id bigint generated always as identity primary key,
  session_id uuid not null references public.killua_sessions(id) on delete cascade,
  sender_role text not null check (sender_role in ('owner','device')),
  recipient_role text not null check (recipient_role in ('owner','device')),
  payload jsonb not null,
  created_at timestamptz not null default now(),
  consumed_at timestamptz
);
create index if not exists killua_signals_poll_idx on public.killua_signals(session_id, recipient_role, consumed_at, id);
alter table public.killua_sessions enable row level security;
alter table public.killua_signals enable row level security;
revoke all on public.killua_sessions, public.killua_signals from anon, authenticated;
grant all on public.killua_sessions, public.killua_signals to service_role;
