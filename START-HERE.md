# Amethyst | Private family mode review

Hi Vitor,

Would you review this AI-assisted Android prototype and advise whether you would be willing to take it forward? The goal is a small, invitation-only family feed on a single self-hosted Nostr RS Relay on StartOS. The main design decision is whether to keep an isolated client or move the experience into Amethyst using an existing encrypted group protocol. No production use or merge is requested.

## Review the source

- [All changes compared with main](https://github.com/d529c5y8mw-bit/amethyst/compare/main...feat/private-family-mode)
- [Standalone Android module](family/) and [protocol tests](family/src/test/kotlin/family/)
- [Encrypted posts and invitations](family/src/main/kotlin/family/Circle.kt) and [relay transport](family/src/main/kotlin/family/Transport.kt)
- [Main app relay isolation plan](docs/plans/private-family-mode.md)

## Get a local copy

```sh
git clone --branch feat/private-family-mode https://github.com/d529c5y8mw-bit/amethyst.git amethyst-review
cd amethyst-review
```

## Two separate experiments

1. Start with family/src/main/kotlin/family/FamilyActivity.kt for the standalone Android test client. Device.kt handles the local key, encrypted storage, image processing and embedded Arti. Circle.kt implements organizer-signed rosters and per-recipient encrypted events. Transport.kt handles SOCKS, WebSockets, NIP-42 challenges, relay acknowledgements and the in-memory feed. The German UI and README are provisional.
2. Review docs/plans/private-family-mode.md and the commons relayClient changes separately. The opt-in WSS routing experiment in the main app constrains relay selection and handshakes. It does not encrypt ordinary posts or cover every HTTP, media or background path. Do not enable it expecting the isolated client's security properties.

## Evidence and reproduction

The three targeted commons JVM suites passed earlier with 17 tests (10 filtering, 5 routing, 2 socket). Seven additional standalone JVM tests passed using Kotlin, JUnit and Quartz with disposable identities. They cover invitation checks, roster changes, ciphertext and tampering, photo payloads, replies, relay selection, partial delivery failures, authentication and a loopback SOCKS handshake. The proxy test inspected a domain-name request. No live Tor circuit, actual StartOS relay or Android UI was tested. Formatting succeeded. No APK was produced. No iOS or desktop application validation was performed.

With JDK 21 and a licensed Android SDK 37.1 plus Build Tools 37.0.0, try the following in the checkout. The family Gradle test and APK tasks remain unverified. SDK license confirmation was left open.

```sh
./gradlew :commons:jvmTest --tests '*PrivateRelayRoutingTest*' --tests '*PrivateRelaySocketTest*' --tests '*BlockedRelayFilteringClientTest*'
./gradlew :family:testDebugUnitTest :family:assembleDebug
```

## What remains before real use

- Build and install on two disposable Android devices. Verify the Arti JNI bridge, key persistence after restart, photo picker, process recreation, failures and reconnects. Confirm that normal Amethyst is unaffected.
- Use a disposable v3 onion WS test relay. Compare organizer and member public keys out of band. The organizer signs a roster, shares the invitation privately, and each recipient independently pins the organizer. Test both directions, image display, replies and partial rejection. Configure test relay permissions separately for the new test identities.
- Test unauthorized reads and writes separately with a third identity. NIP-42 support does not prove server enforcement. Check DNS, Tor outage, redirects, restart and background traffic with network instrumentation. No real family keys, addresses or messages are needed.
- Review the custom kinds 8751 and 8752 and NIP-44 construction independently. Metadata remains visible. There is no forward secrecy. Invitations disclose the roster and endpoint. Revocation is manual. Old clients can still encrypt for removed members until everyone updates. Evaluate existing group protocols before committing to this design.
- Review resource limits, key recovery, Amber integration, localization and accessibility. Currently there are up to 12 accounts, 3,000 text bytes, a 30,000-byte JPEG and 80 feed entries. No real accounts should be imported.
- Follow CONTRIBUTING-WITH-AI.md. A human must understand the full diff and manually test it on a device or emulator before opening a PR. This package is for review and further development.

Thank you for considering it.
