# PCRC Mobile field evidence — 2026-12-01

## Public build

- Repository: `Terminator364/PROJECT-DRAFTS`
- Branch: `pcrc-mobile-autonomous-20261201`
- Pull request: #49 (draft)
- Public Actions run: `46700263992`
- Result: compilation, unit tests, APK verification and artifact upload passed
- Artifact digest: `sha256:c3ce031e413b6d08507e286a4675713669558e29da737e1d8ccf8502a64ec75d`

## Device test through PCRC

- ADB state: authorized `device`
- Model: Samsung SM-G990E
- Package: `org.pcrc.mobile`
- APK install: `Success`
- App process: observed with `pidof org.pcrc.mobile`
- App-private database: `databases/pcrc_core.db` created
- Android manifest permissions: INTERNET, network state, foreground data-sync service and boot receiver granted
- Notification permission: still pending owner confirmation
- No root, cleartext transport or arbitrary shell capability was added

## Remaining promotion gates

- The owner must unlock the phone and allow the notification permission.
- A real HTTPS PCRC endpoint, grant ID and one-time pairing secret must be entered.
- The current PCRC Core listener is bound to `127.0.0.1:8787`; it was not exposed unsafely.
- Direct-network, revocation, Doze, reboot and result-delivery tests must pass before any production promotion.

This file records a candidate result only; it is not a production qualification.
