-- MustWake cloud analytics schema.
-- Apply this file in Supabase SQL Editor. All user-owned rows are protected by RLS.
create extension if not exists pgcrypto;

create table if not exists public.wake_sessions (
    occurrence_id text not null,
    user_id uuid not null references auth.users(id) on delete cascade,
    alarm_id integer not null,
    scheduled_at timestamptz not null,
    started_at timestamptz not null,
    completed_at timestamptz,
    updated_at timestamptz not null,
    status text not null,
    wake_method text not null default 'UNKNOWN',
    local_day date not null,
    local_wake_hour numeric(4,2),
    synced_at timestamptz not null default now(),
    primary key (user_id, occurrence_id)
);
create index if not exists wake_sessions_user_scheduled_idx
    on public.wake_sessions(user_id, scheduled_at desc);
create index if not exists wake_sessions_user_local_day_idx
    on public.wake_sessions(user_id, local_day desc);

create table if not exists public.practice_sessions (
    session_id text not null,
    user_id uuid not null references auth.users(id) on delete cascade,
    alarm_id integer not null,
    occurrence_id text,
    practice_id text not null,
    state text not null,
    accepted_repetitions integer not null default 0 check (accepted_repetitions >= 0),
    elapsed_practice_ms bigint not null default 0 check (elapsed_practice_ms >= 0),
    session_started_at timestamptz not null,
    last_valid_detection_at timestamptz,
    updated_at timestamptz not null,
    synced_at timestamptz not null default now(),
    primary key (user_id, session_id)
);
create index if not exists practice_sessions_user_started_idx
    on public.practice_sessions(user_id, session_started_at desc);

-- Deliberately excludes diagnostic detail text, audio, transcripts and content URIs.
create table if not exists public.diagnostic_events (
    event_id text not null,
    user_id uuid not null references auth.users(id) on delete cascade,
    occurred_at timestamptz not null,
    level text not null,
    category text not null,
    event text not null,
    alarm_id integer,
    occurrence_id text,
    synced_at timestamptz not null default now(),
    primary key (user_id, event_id)
);
create index if not exists diagnostic_events_user_occurred_idx
    on public.diagnostic_events(user_id, occurred_at desc);

alter table public.wake_sessions enable row level security;
alter table public.practice_sessions enable row level security;
alter table public.diagnostic_events enable row level security;

drop policy if exists "Users manage their wake sessions" on public.wake_sessions;
create policy "Users manage their wake sessions"
on public.wake_sessions for all to authenticated
using (auth.uid() = user_id)
with check (auth.uid() = user_id);

drop policy if exists "Users manage their practice sessions" on public.practice_sessions;
create policy "Users manage their practice sessions"
on public.practice_sessions for all to authenticated
using (auth.uid() = user_id)
with check (auth.uid() = user_id);

drop policy if exists "Users manage their diagnostic events" on public.diagnostic_events;
create policy "Users manage their diagnostic events"
on public.diagnostic_events for all to authenticated
using (auth.uid() = user_id)
with check (auth.uid() = user_id);

-- The view runs with the caller's privileges so underlying RLS remains effective.
create or replace view public.wake_daily_summary
with (security_invoker = true) as
select
    user_id,
    local_day,
    count(*)::integer as wake_count,
    count(*) filter (where status in ('completed', 'verified_awake', 'awaiting_verification'))::integer as successful_count,
    count(*) filter (where status in ('missed', 'failed'))::integer as missed_count,
    count(*) filter (where status in ('starting', 'ringing', 'unknown'))::integer as unclassified_count,
    round(avg(local_wake_hour)::numeric, 2) as average_wake_hour
from public.wake_sessions
group by user_id, local_day;

grant select, insert, update, delete on public.wake_sessions to authenticated;
grant select, insert, update, delete on public.practice_sessions to authenticated;
grant select, insert, update, delete on public.diagnostic_events to authenticated;
grant select on public.wake_daily_summary to authenticated;
