-- Monetka private media storage.
-- Objects are private and readable only by members of the conversation.
-- Before production media sending, the Android client must encrypt image bytes
-- with a per-attachment key and send that key only inside a verified Signal session.
-- This migration intentionally does not expose a public bucket or public URLs.

insert into storage.buckets (id, name, public, file_size_limit)
values ('chat-media', 'chat-media', false, 52428800)
on conflict (id) do update
set public = false,
    file_size_limit = excluded.file_size_limit;

drop policy if exists "Conversation members can upload own media" on storage.objects;
create policy "Conversation members can upload own media"
on storage.objects
for insert
to authenticated
with check (
  bucket_id = 'chat-media'
  and array_length(storage.foldername(name), 1) >= 2
  and (storage.foldername(name))[1] ~* '^[0-9a-f-]{36}$'
  and (storage.foldername(name))[2] = (select auth.uid())::text
  and public.is_conversation_member(((storage.foldername(name))[1])::uuid)
);

drop policy if exists "Conversation members can read media" on storage.objects;
create policy "Conversation members can read media"
on storage.objects
for select
to authenticated
using (
  bucket_id = 'chat-media'
  and array_length(storage.foldername(name), 1) >= 3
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
  and array_length(storage.foldername(name), 1) >= 3
  and (storage.foldername(name))[1] ~* '^[0-9a-f-]{36}$'
  and (storage.foldername(name))[2] = (select auth.uid())::text
  and public.is_conversation_member(((storage.foldername(name))[1])::uuid)
);
