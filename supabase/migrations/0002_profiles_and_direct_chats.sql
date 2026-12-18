-- Monetka: profile discovery and safe direct conversation creation
-- Run once in Supabase SQL Editor after the initial schema.

create unique index if not exists profiles_username_lower_unique
  on public.profiles (lower(username))
  where username is not null;

create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  profile_name text;
begin
  profile_name := coalesce(
    nullif(new.raw_user_meta_data ->> 'full_name', ''),
    nullif(new.raw_user_meta_data ->> 'name', ''),
    nullif(new.raw_user_meta_data ->> 'display_name', ''),
    ''
  );
  insert into public.profiles (id, display_name)
  values (new.id, profile_name)
  on conflict (id) do update
    set display_name = case
      when public.profiles.display_name = '' then excluded.display_name
      else public.profiles.display_name
    end;
  return new;
end;
$$;

create or replace function public.create_direct_conversation(target_user_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := (select auth.uid());
  existing_id uuid;
  new_id uuid;
begin
  if me is null then
    raise exception 'Authentication required';
  end if;
  if target_user_id is null or target_user_id = me then
    raise exception 'Invalid recipient';
  end if;
  if not exists (select 1 from public.profiles p where p.id = target_user_id) then
    raise exception 'User not found';
  end if;

  perform pg_advisory_xact_lock(hashtextextended(
    least(me::text, target_user_id::text) || ':' || greatest(me::text, target_user_id::text), 0
  ));

  select c.id into existing_id
  from public.conversations c
  where c.kind = 'direct'
    and exists (select 1 from public.conversation_members a where a.conversation_id = c.id and a.user_id = me)
    and exists (select 1 from public.conversation_members b where b.conversation_id = c.id and b.user_id = target_user_id)
    and (select count(*) from public.conversation_members x where x.conversation_id = c.id) = 2
  limit 1;

  if existing_id is not null then
    return jsonb_build_object('conversation_id', existing_id);
  end if;

  insert into public.conversations(kind, created_by)
  values ('direct', me)
  returning id into new_id;

  insert into public.conversation_members(conversation_id, user_id, role)
  values (new_id, me, 'owner'), (new_id, target_user_id, 'member');

  return jsonb_build_object('conversation_id', new_id);
end;
$$;

revoke all on function public.create_direct_conversation(uuid) from public;
grant execute on function public.create_direct_conversation(uuid) to authenticated;
