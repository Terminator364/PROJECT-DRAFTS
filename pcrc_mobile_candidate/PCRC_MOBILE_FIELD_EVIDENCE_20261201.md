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


## Transport reconciliation performed

- Installed HP release inspected read-only at pcrc/mobile.py.
- The active contract is bearer-authenticated POST /v1/submit and
  POST /v1/status; it is not the executor /v1/mobile/* contract.
- HP Tailscale origin: DNS private Tailscale address (redacted), TCP/443 True.
- GET /v1/mobile/poll returned HTTP 405 method_not_allowed; no credential or
  task effect was sent. This confirms reachability but also proves that the
  executor-side Core delta is not installed.
- The public candidate now carries both transport contracts, and pairing can
  bind the exact provisioned device id. The minimal Core delta is recorded in
  PCRC_MOBILE_CORE_DELTA_CONTRACT.md.
- No production Core file, bearer, grant, listener, or Android permission was
  changed by this reconciliation.


## Additional read-only route checks

- GET / on the private Tailscale origin returned HTTP 200 and the PCRC private
  page title.
- POST /v1/submit without credentials returned HTTP 401, confirming the
  historical bearer gate is active.
- No valid bearer, grant, mission, task, write, or result was sent during these
  checks.


## Production promotion check

- PCRC read-only update check reports active Core component hashes and only the
  pinned staged release pcrc-r6-m00-20261107-01.
- The authorized update engine accepts that pinned signed release only; it does
  not accept this public candidate or an arbitrary URL/archive.
- Therefore no production Core promotion was attempted. The candidate remains
  reversible and isolated until a signed Core release containing the executor
  delta is prepared through the existing release process.


## Current phone gate recheck

- ADB state remains authorized: authorized Android device (serial redacted) is present as device.
- Current lock/input read: mInputRestricted=false and mDreamingLockscreen=false.
- Android Accessibility remains disabled (accessibility_enabled=0).
- POST_NOTIFICATION remains ignore.
- No settings write or permission bypass was attempted.
