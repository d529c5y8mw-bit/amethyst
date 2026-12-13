# Private family mode (proposal)

Opt-in Android mode for closed communities. Normal Amethyst behavior must remain unchanged. This is a design proposal, not an implemented privacy guarantee.

## First milestone: relay isolation

- Configure exactly one approved relay before account startup; missing or invalid configuration must fail closed.
- Route reads and writes to the approved relay, including profiles, posts, replies and reactions. Do not simply drop all non-approved targets, since that can silently prevent publishing.
- Enforce the allowlist at the socket boundary as well as routing. Audit direct getOrCreateRelay calls, background workers, notifications, remote signers, existing connections and queued events.
- Preserve Amber signing and Tor onion routing; never fall back to clearnet for onion endpoints.
- Prefer an installation-wide policy initially to avoid cross-account leaks. Disconnect existing sockets before enabling it; consider a clean account/cache boundary.

## Full family mode (subsequent milestones)

- Restrict media uploads and downloads to explicitly approved private endpoints; block redirects and external previews, discovery, push services and other unapproved network traffic.
- Simplified feed, profile, photo posting, comments and reactions; parent-controlled settings.
- Require server-side read/write authorization and test it separately. An onion address alone is not access control. Never publish real family data during testing.

## Acceptance tests

- Normal mode unchanged.
- Approved relay receives subscriptions and signed posts; public relay hints, raw publishing, counts and direct socket paths cannot connect elsewhere.
- Missing configuration, restart, account switching and reconnects fail closed.
- Onion relay works through Tor; Amber signing works without public relay access.
- Instrument network traffic on Android, including cold start and background jobs. Full family mode must show no unapproved destinations (apart from necessary Tor transport infrastructure).

## Existing code to investigate

- Android AppModules.kt wires the Nostr client, WebSocket builder, HTTP clients and background workers.
- BlockedRelayFilteringClient centrally filters subscribe/count/publish/publishRaw but explicitly delegates direct getOrCreateRelay. It is not sufficient as a strict allowlist.

Do not advertise this feature as safe for children until implementation, network tests and server authorization checks pass.

## Current routing prototype

`PrivateRelayRouting` checks an already normalized endpoint. The initial subset
is a lowercase `wss://` DNS name with at least two labels, an optional port
(1–65535 without leading zeros) and an empty or root path. Missing or
unsupported endpoints produce no targets. Onion endpoints stay disabled
pending Tor enforcement. Validate raw settings before normalization as well,
so malformed input cannot be silently repaired into a different destination.

### Android test build

Use a disposable test account. Build with
`./gradlew :amethyst:assembleFdroidDebug -PfamilyMode -PfamilyRelay=wss://family.local/`.
The address is a placeholder. Either property enables the separate family
package. Omitting both retains the normal build. With only `-PfamilyMode`
the family client has no allowed relay. The endpoint is visible in the APK.
Never include credentials. Clear the test package data before changing servers.

The primary and account clients route REQ, COUNT, publish and raw publish
through the family policy before applying account blocks. The Android
WebSocket builder checks the destination before dialing and after HTTP
rewrites and disables redirects. Direct sockets to other relays are denied.
Other HTTP clients, media, discovery, push and background traffic still
need independent checks. This build does not provide full network isolation.

For StartOS, confirm the installed service offers a Nostr relay WebSocket,
not just an administration page. Use its exact supported WSS endpoint with
a certificate trusted by the device. Do not disable TLS validation or expose
the server publicly to work around a connection failure. Test that an
unauthorized account cannot read or write, even from the local network.
If the service only offers an onion URL, wait for Tor-only transport support.

## Separate Tor experiment

See [family/README.md](../../family/README.md) for the isolated Android test client, signed invitations and per-recipient encrypted posts. The WSS routing prototype above does not encrypt ordinary Amethyst posts.
