-- Enable authenticated Supabase Realtime INSERT notifications for chat messages.
-- Row visibility is still controlled by the existing messages SELECT RLS policy.
do $$
begin
  if not exists (
    select 1
    from pg_publication_tables
    where pubname = 'supabase_realtime'
      and schemaname = 'public'
      and tablename = 'messages'
  ) then
    if exists (select 1 from pg_publication where pubname = 'supabase_realtime') then
      alter publication supabase_realtime add table public.messages;
    else
      raise exception 'Supabase Realtime publication supabase_realtime does not exist';
    end if;
  end if;
end
$$;
