# PCRC Mobile field evidence — 2026-12-01

## Public build

- Repository: `Terminator364/PROJECT-DRAFTS`
- Branch: `pcrc-mobile-autonomous-20261201`
- Pull request: #49 (draft)
- Public Actions run: `46705903906` (run #12)
- Commit: `c2a1eac4e2e496f6a3dc055355e6d8cafeb65ec9`
- Result: compilation, unit tests, APK verification and artifact upload passed
- Artifact: `pcrc-mobile-candidate-debug`
- Artifact digest: `sha256:3647e4cc750edb458c8fd35fd3fdc3850bad1e5bf1aa49486bd4389b69e1f8af`
- Included delta: owner-gated Android Accessibility bridge for observation, target-package checked click and verified text entry; memory gates remain stop <100 MiB, wait <200 MiB, resume at 250 MiB, with bounded reconnect backoff.

## Device test through PCRC

- ADB state: authorized `device`
- Model: Samsung SM-G990E
- Package: `org.pcrc.mobile`
- Run #12 APK replacement: `Success`
- App process: observed with `pidof org.pcrc.mobile`
- Manifest: `.PcrcAccessibilityService` registered with `BIND_ACCESSIBILITY_SERVICE`
- App-private database: `databases/pcrc_core.db` created
- Notification AppOp: `POST_NOTIFICATION: ignore` (owner confirmation still required)
- Accessibility state: `accessibility_enabled=0`, enabled service list `null`
- Lock/input state: `mInputRestricted=true`; no unlock or permission bypass was attempted
- No root, cleartext transport or arbitrary shell capability was added

## Remaining promotion gates

- The owner must unlock the phone and allow notification permission.
- The owner must enable the PCRC Accessibility service in Android Settings if UI control is wanted.
- A real HTTPS PCRC endpoint, grant ID and one-time pairing secret must be entered.
- The current PCRC Core listener is bound to `127.0.0.1:8787`; it was not exposed unsafely.
- Direct-network, revocation, Doze, reboot and result-delivery tests must pass before any production promotion.

This file records a candidate result only; it is not a production qualification.
