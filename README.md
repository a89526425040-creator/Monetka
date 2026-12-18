# Monetka

Monetka is an Android-first messenger project. The initial milestone is a buildable Android application shell; authentication, messaging, and end-to-end encryption will be added in separately tested stages.

## Product decisions
- Platform: Android first
- Product direction: Telegram + WhatsApp feature mix
- Sign-in: phone number with SMS verification
- Privacy target: end-to-end encryption (E2EE)
- Project license: undecided; no license has been assigned

## Planned architecture
- Android client: Kotlin, Jetpack Compose, Android Keystore
- Backend candidate: Supabase (PostgreSQL, Auth, Realtime, Storage)
- Push: Firebase Cloud Messaging
- Calls: WebRTC
- E2EE: protocol/library selection is pending licensing, maintenance, and security review. Do not implement custom cryptography.

## Milestones
1. Android shell and CI build
2. Phone authentication and user profiles
3. One-to-one message transport and delivery state
4. E2EE protocol integration and key verification
5. Encrypted media, groups, push notifications
6. Voice/video calls, channels, hardening

## Build
The GitHub Actions workflow builds a debug APK on pushes and pull requests. The APK is a UI scaffold only; it is not yet a functional messenger.
