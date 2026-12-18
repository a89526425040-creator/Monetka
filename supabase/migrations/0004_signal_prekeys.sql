-- Monetka Signal Protocol public key directory.
-- Private identity/prekey material must remain encrypted on the Android device.
-- This migration stores only public key material and supports atomic one-time-prekey claims.

alter table public.user_devices
  add column if not exists registration_id integer,
  add column if not exists signed_prekey_id integer,
  add column if not exists signed_prekey_signature text,
  add column if not exists kyber_prekey_id integer,
  add column if not exists kyber_prekey_public text,
  add column if not exists kyber_prekey_signature text;

create table if not exists public.device_one_time_prekeys (
  id uuid primary key default gen_random_uuid(),
  device_id uuid not null references public.user_devices(id) on delete cascade,
  key_id integer not null,
  public_key text not null,
  created_at timestamptz not null default now(),
  claimed_at timestamptz,
  claimed_by uuid references auth.users(id) on delete set null,
  unique (device_id, key_id)
);

create index if not exists device_one_time_prekeys_available_idx
  on public.device_one_time_prekeys(device_id, created_at)
  where claimed_at is null;

alter table public.device_one_time_prekeys enable row level security;

drop policy if exists "Device owners manage their one-time prekeys" on public.device_one_time_prekeys;
create policy "Device owners manage their one-time prekeys"
  on public.device_one_time_prekeys
  for all to authenticated
  using (
    exists (
      select 1 from public.user_devices d
      where d.id = device_id and d.user_id = (select auth.uid())
    )
  )
  with check (
    exists (
      select 1 from public.user_devices d
      where d.id = device_id and d.user_id = (select auth.uid())
    )
  );

grant select, insert, update, delete on public.device_one_time_prekeys to authenticated;

-- Atomically claims at most one one-time prekey for a peer device.
-- The caller can only request a non-revoked device. Private keys are never returned.
create or replace function public.claim_signal_prekey(target_device_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  device_row public.user_devices%rowtype;
  prekey_row public.device_one_time_prekeys%rowtype;
begin
  if (select auth.uid()) is null then
    raise exception 'Authentication required';
  end if;

  select d.* into device_row
  from public.user_devices d
  where d.id = target_device_id
    and d.revoked_at is null;

  if not found then
    raise exception 'Device not found';
  end if;

  update public.device_one_time_prekeys p
  set claimed_at = now(),
      claimed_by = (select auth.uid())
  where p.id = (
    select candidate.id
    from public.device_one_time_prekeys candidate
    where candidate.device_id = target_device_id
      and candidate.claimed_at is null
    order by candidate.created_at
    limit 1
    for update skip locked
  )
  returning * into prekey_row;

  return jsonb_build_object(
    'device_id', device_row.id,
    'user_id', device_row.user_id,
    'registration_id', device_row.registration_id,
    'identity_public_key', device_row.identity_public_key,
    'signed_prekey_id', device_row.signed_prekey_id,
    'signed_prekey_public', device_row.signed_prekey_public,
    'signed_prekey_signature', device_row.signed_prekey_signature,
    'kyber_prekey_id', device_row.kyber_prekey_id,
    'kyber_prekey_public', device_row.kyber_prekey_public,
    'kyber_prekey_signature', device_row.kyber_prekey_signature,
    'one_time_prekey_id', prekey_row.key_id,
    'one_time_prekey_public', prekey_row.public_key
  );
end;
$$;

revoke all on function public.claim_signal_prekey(uuid) from public;
grant execute on function public.claim_signal_prekey(uuid) to authenticated;


-- Reassert the correct two-folder layout for objects:
-- <conversation_id>/<uploader_user_id>/<filename>.
drop policy if exists "Conversation members can read media" on storage.objects;
create policy "Conversation members can read media"
on storage.objects
for select
to authenticated
using (
  bucket_id = 'chat-media'
  and array_length(storage.foldername(name), 1) >= 2
  and (storage.foldername(name))[1] ~* '^[0-9a-f-]{36}$'
  and public.is_conversation_member(((storage.foldername(name))[1])::uuid)
);

drop policy if exists "Uploaders can delete own conversation media" on storage.objects;
create policy "Uploaders can delete own conversation media"
on storage.objects
for delete
to authenticated
using (
  bucket_id = 'chat-media'
  and array_length(storage.foldername(name), 1) >= 2
  and (storage.foldername(name))[1] ~* '^[0-9a-f-]{36}$'
  and (storage.foldername(name))[2] = (select auth.uid())::text
  and public.is_conversation_member(((storage.foldername(name))[1])::uuid)
);
