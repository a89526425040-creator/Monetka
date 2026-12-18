# Supabase setup for Monetka

The first database migration is in `supabase/migrations/0001_initial_schema.sql`.

## Current status

This migration is prepared in GitHub but has **not** been applied to a Supabase project yet. Do not treat the backend as connected until the SQL has been run and the Android app has been configured with the project's public URL and publishable/anon key.

## Apply the migration

1. Create a separate Supabase project named `Monetka` in the Frankfurt region (if available).
2. Open **SQL Editor** in the Supabase dashboard.
3. Open this migration file in the GitHub repository and copy its complete contents.
4. Paste it into a new SQL query and run it once.
5. Check **Table Editor** for: `profiles`, `conversations`, `conversation_members`, `messages`, and `user_devices`.

## Security model

- Chat content is stored only in `messages.encrypted_payload`; the app must encrypt it before upload.
- Device table fields contain public identity material only. Private keys must never be sent to Supabase.
- Row Level Security is enabled on every application table.
- Anonymous access is not granted.
- Conversation participant management beyond adding the creator is intentionally reserved for validated server-side functions. Do not loosen RLS policies to make the client work.
- This schema is the initial foundation, not a finished audited end-to-end encryption implementation. The cryptographic protocol/library still requires a separate license and security review.

## Next implementation steps

1. Apply the migration to the new Supabase project.
2. Configure phone OTP authentication and its SMS provider/test settings.
3. Add the Supabase project URL and public client key to the Android build configuration. Never put a service-role key in the APK or GitHub.
4. Implement account/session handling and server-backed chat creation.
5. Select and integrate an audited E2EE implementation before claiming chats are end-to-end encrypted.
