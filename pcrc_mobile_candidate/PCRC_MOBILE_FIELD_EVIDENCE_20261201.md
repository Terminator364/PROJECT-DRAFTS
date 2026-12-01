# PCRC Mobile field evidence — 2026-12-01

## Public build

- Repository: `Terminator364/PROJECT-DRAFTS`
- Branch: `pcrc-mobile-autonomous-20261201`
- Pull request: #49 (draft)
- Public Actions run: `46703992974` (run #9)
- Commit: `c5bfa5f68ea859363e0a0c9fc194f3c3f3f7c45d`
- Result: compilation, unit tests, APK verification and artifact upload passed
- Artifact: `pcrc-mobile-candidate-debug`
- Artifact digest: `sha256:4ced64437b1f226b0ec8c8a18f177bf09b665ee6b416ba183b0aabd97b92521b`
- Delta in run #9: explicit memory gates (stop <100 MiB, wait <200 MiB, resume at 250 MiB) and bounded reconnect backoff (5 s to 120 s).

## Device test through PCRC

- ADB state: authorized `device`
- Model: Samsung SM-G990E
- Package: `org.pcrc.mobile`
- APK install: `Success` for the preceding candidate build; run #9 artifact is ready for controlled replacement.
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
