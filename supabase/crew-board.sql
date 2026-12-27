-- When Do I Work: the live AI connection. Holds the last board each paired phone sent, so an AI
-- assistant (Muse, Claude…) can read it. Installed on the 128bit play project; safe to run again.
-- Only the crew-board Edge Function (service role) touches these. Keys are stored as SHA-256 hashes.
create table if not exists public.crew_boards (
  write_hash text primary key,          -- the phone's key
  read_hash text unique,                -- the AI link's key; null = connection off
  brief text check (length(brief) <= 20000),
  updated_at timestamptz not null default now(),
  created_at timestamptz not null default now()
);
create table if not exists public.crew_board_codes (
  code_hash text primary key,           -- pairing code: only phones that have one can connect
  uses_left int not null default 1 check (uses_left >= 0),
  created_at timestamptz not null default now()
);
alter table public.crew_boards add column if not exists last_read_at timestamptz; -- when an AI last opened the link
alter table public.crew_boards enable row level security;
alter table public.crew_board_codes enable row level security;
revoke all on public.crew_boards, public.crew_board_codes from anon, authenticated;

-- Uses up one pairing code and registers the phone, in one step. A phone already paired is fine.
create or replace function public.crew_board_pair(p_code_hash text, p_write_hash text) returns boolean
language plpgsql security definer set search_path = public as $$
begin
  if exists (select 1 from crew_boards where write_hash = p_write_hash) then return true; end if;
  update crew_board_codes set uses_left = uses_left - 1 where code_hash = p_code_hash and uses_left > 0;
  if not found then return false; end if;
  insert into crew_boards (write_hash) values (p_write_hash) on conflict do nothing;
  return true;
end $$;
revoke all on function public.crew_board_pair(text, text) from public, anon, authenticated;
grant execute on function public.crew_board_pair(text, text) to service_role;

-- A new pairing code (run in the SQL Editor; replace the text with your own long random code):
--   insert into crew_board_codes (code_hash, uses_left)
--   values (encode(sha256(convert_to('YOUR-LONG-RANDOM-CODE', 'UTF8')), 'hex'), 3);
