# Monetka

Monetka is an Android-first messenger. The project is licensed under GNU Affero General Public License v3.0 (AGPL-3.0); see [LICENSE](LICENSE).

## Product decisions
- Platform: Android first
- Product direction: Telegram + WhatsApp feature mix
- Sign-in: Google OAuth through Supabase Auth
- Backend: Supabase (PostgreSQL, Auth, Realtime)
- Privacy target: end-to-end encryption using Signal Protocol via libsignal
- Never implement custom cryptographic protocols. Do not claim E2EE until key management, session establishment, encryption/decryption, identity verification, and multi-device behavior are implemented and tested.

## Licensing
The application source is licensed under AGPL-3.0. Third-party components retain their own copyright and license notices. The Signal libsignal dependency is also AGPL-3.0. See the upstream project: https://github.com/signalapp/libsignal.
When distributing builds or operating a modified network service, provide the corresponding source and notices required by AGPL-3.0.

## Architecture
- Android client: Kotlin, Jetpack Compose, Android Keystore
- Backend: Supabase (PostgreSQL, Auth, Realtime, Storage)
- E2EE: Signal Protocol via libsignal. The upstream project states that use outside Signal is unsupported and APIs may change; integration must be tested carefully.
- Supabase stores only opaque ciphertext for message bodies. Private identity/session keys remain on user devices.

## Build
GitHub Actions builds a debug APK. Do not treat a successful compilation as proof that end-to-end encryption or messaging security is complete.
