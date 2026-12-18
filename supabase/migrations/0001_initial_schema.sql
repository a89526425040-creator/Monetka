-- Monetka initial database schema
-- All message bodies are opaque encrypted payloads. Never store plaintext chat text here.

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  username text unique,
  display_name text not null default '',
  avatar_path text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint profiles_username_format check (
    username is null or username ~ '^[a-zA-Z0-9_]{3,24}$'
  )
);

create table if not exists public.conversations (
  id uuid primary key default gen_random_uuid(),
  kind text not null check (kind in ('direct', 'group', 'channel')),
  title text,
  created_by uuid not null references auth.users(id) on delete restrict,
  created_at timestamptz not null default now()
);

create table if not exists public.conversation_members (
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  role text not null default 'member' check (role in ('owner', 'admin', 'member')),
  joined_at timestamptz not null default now(),
  last_read_at timestamptz,
  primary key (conversation_id, user_id)
);

create table if not exists public.messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  sender_id uuid not null references auth.users(id) on delete restrict,
  client_message_id uuid not null,
  message_type text not null default 'text' check (message_type in ('text', 'media', 'file', 'voice', 'system')),
  encrypted_payload text not null,
  attachment_path text,
  created_at timestamptz not null default now(),
  edited_at timestamptz,
  unique (sender_id, client_message_id)
);

create index if not exists messages_conversation_created_idx
  on public.messages (conversation_id, created_at desc);

create index if not exists conversation_members_user_idx
  on public.conversation_members (user_id, conversation_id);

-- Only public device identity material belongs here. Private keys stay on the device.
create table if not exists public.user_devices (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  device_label text not null default 'Android device',
  identity_public_key text not null,
  signed_prekey_public text not null,
  created_at timestamptz not null default now(),
  last_seen_at timestamptz not null default now(),
  revoked_at timestamptz
);

create index if not exists user_devices_user_idx
  on public.user_devices (user_id) where revoked_at is null;

-- Security-definer helper avoids recursive RLS checks on conversation_members.
create or replace function public.is_conversation_member(target_conversation_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
    from public.conversation_members cm
    where cm.conversation_id = target_conversation_id
      and cm.user_id = (select auth.uid())
  );
$$;

revoke all on function public.is_conversation_member(uuid) from public;
grant execute on function public.is_conversation_member(uuid) to authenticated;

-- Create a profile automatically when Supabase Auth creates a user.
create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  insert into public.profiles (id, display_name)
  values (
    new.id,
    coalesce(new.raw_user_meta_data ->> 'display_name', '')
  )
  on conflict (id) do nothing;
  return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute procedure public.handle_new_user();

alter table public.profiles enable row level security;
alter table public.conversations enable row level security;
alter table public.conversation_members enable row level security;
alter table public.messages enable row level security;
alter table public.user_devices enable row level security;

-- Profiles are discoverable by signed-in users; each user edits only their own profile.
drop policy if exists "Authenticated users can view profiles" on public.profiles;
create policy "Authenticated users can view profiles"
  on public.profiles for select to authenticated
  using (true);

drop policy if exists "Users can insert their own profile" on public.profiles;
create policy "Users can insert their own profile"
  on public.profiles for insert to authenticated
  with check (id = (select auth.uid()));

drop policy if exists "Users can update their own profile" on public.profiles;
create policy "Users can update their own profile"
  on public.profiles for update to authenticated
  using (id = (select auth.uid()))
  with check (id = (select auth.uid()));

-- A conversation is visible only to its members.
drop policy if exists "Members can view conversations" on public.conversations;
create policy "Members can view conversations"
  on public.conversations for select to authenticated
  using (public.is_conversation_member(id));

drop policy if exists "Users can create conversations" on public.conversations;
create policy "Users can create conversations"
  on public.conversations for insert to authenticated
  with check (created_by = (select auth.uid()));

drop policy if exists "Members can view conversation members" on public.conversation_members;
create policy "Members can view conversation members"
  on public.conversation_members for select to authenticated
  using (public.is_conversation_member(conversation_id));

-- A user can add themselves as the first member of a conversation they created.
-- Adding other participants will be handled by a validated server-side function.
drop policy if exists "Creators can add themselves" on public.conversation_members;
create policy "Creators can add themselves"
  on public.conversation_members for insert to authenticated
  with check (
    user_id = (select auth.uid())
    and exists (
      select 1 from public.conversations c
      where c.id = conversation_id
        and c.created_by = (select auth.uid())
    )
  );

drop policy if exists "Members can read encrypted messages" on public.messages;
create policy "Members can read encrypted messages"
  on public.messages for select to authenticated
  using (public.is_conversation_member(conversation_id));

drop policy if exists "Members can send encrypted messages as themselves" on public.messages;
create policy "Members can send encrypted messages as themselves"
  on public.messages for insert to authenticated
  with check (
    sender_id = (select auth.uid())
    and public.is_conversation_member(conversation_id)
  );

-- Public keys are readable by authenticated users; each user manages only their own devices.
drop policy if exists "Authenticated users can view device public keys" on public.user_devices;
create policy "Authenticated users can view device public keys"
  on public.user_devices for select to authenticated
  using (revoked_at is null);

drop policy if exists "Users can register their own devices" on public.user_devices;
create policy "Users can register their own devices"
  on public.user_devices for insert to authenticated
  with check (user_id = (select auth.uid()));

drop policy if exists "Users can update their own devices" on public.user_devices;
create policy "Users can update their own devices"
  on public.user_devices for update to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));

-- No anonymous access is granted. No client policy can read or write private keys.

-- Explicit least-privilege Data API grants. RLS policies above remain the
-- row-level authorization boundary for every authenticated operation.
grant usage on schema public to authenticated;
grant select, insert, update on public.profiles to authenticated;
grant select, insert on public.conversations to authenticated;
grant select, insert on public.conversation_members to authenticated;
grant select, insert on public.messages to authenticated;
grant select, insert, update on public.user_devices to authenticated;

-- No grants are made to anon. Never place service_role credentials in the app.
