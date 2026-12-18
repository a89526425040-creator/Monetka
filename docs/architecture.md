# Monetka architecture decisions

## Current stage
This repository contains the first Android UI shell and CI workflow. No account, chat transport, media upload, or cryptographic session is implemented yet.

## License decision
Project license is intentionally undecided. Do not add a root LICENSE file or copy code from dependencies until the project owner chooses a distribution model and dependency licenses are reviewed.

## Security invariants
1. Never design or implement a home-grown cryptographic protocol.
2. Plaintext message bodies and attachment keys must be encrypted on the sender device and decrypted only on authorized recipient devices.
3. The backend stores ciphertext and routing metadata only for E2EE conversations.
4. Device identity keys and private prekeys must be generated and protected on-device; Android Keystore protects local key-encryption material.
5. Provide key-change notifications and a way to verify contact identity.
6. Push payloads must not contain message plaintext or sensitive previews.
7. Backups must be encrypted with keys unavailable to the service provider.
8. Authentication by phone number is not itself proof of a user's long-term identity; account recovery and SIM-swap risks need explicit design.

## Planned service boundaries
- Android app: UI, local encrypted database, key management, media encryption, notification handling.
- Auth service: phone OTP verification and session issuance.
- Messaging API: authorization, routing, delivery acknowledgements, rate limits.
- PostgreSQL: accounts, device registrations, conversation membership, ciphertext envelopes, delivery state.
- Object storage: encrypted attachment blobs only.
- Push gateway: opaque wake-up notifications.
- WebRTC signaling: call setup metadata; media encryption and TURN infrastructure require separate review.

## Encryption decision gate
The Signal libsignal repository currently declares AGPL-3.0 and says use outside Signal's official applications is unsupported. Because Monetka's licensing strategy is undecided, do not integrate libsignal yet. Evaluate protocol implementations and licensing with legal review before selecting a dependency. Do not substitute custom cryptography.

## Next implementation milestones
1. Buildable Android shell (current).
2. UI navigation and registration screens with test-mode OTP.
3. Backend schema and access-control policies.
4. Device identity/key lifecycle design.
5. Audited E2EE library integration.
6. One-to-one encrypted messaging and interoperability tests.
