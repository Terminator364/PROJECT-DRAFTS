# PCRC Mobile executor delta — contract for the existing Core

Date: 2026-12-01

## Finding

The installed Core 1.0.0-preview.3.2 exposes the historical mobile controller
contract only:

- POST /v1/submit
- POST /v1/status
- bearer authentication
- X-PCRC-Client: 1
- X-PCRC-Device-ID and X-PCRC-Device-Type

It intentionally does not expose /v1/mobile/poll, /v1/mobile/envelope, or
/v1/mobile/result. A request to the Tailscale origin therefore reaches the HP
but returns 405 for those executor routes. The Android candidate keeps both
contracts so existing controller clients remain compatible.

## Required minimal Core delta

Add these routes to the existing MobileBridge while leaving /v1/submit and
/v1/status unchanged:

### GET /v1/mobile/poll

Authentication and origin checks must run before queue access:

- HTTPS/private-origin host validation;
- the provisioned mobile bearer for the exact device id;
- X-PCRC-Device, X-PCRC-Mission, X-PCRC-Request, X-PCRC-Created,
  X-PCRC-Nonce, X-PCRC-Grant-Expires, X-PCRC-Signature;
- HMAC-SHA256 over the canonical tuple used by PcrcTransport.canonical;
- a bounded clock/nonce window and grant revocation/expiry check.

The response contains at most two durable tasks targeted to that device. Claiming
must be an atomic transition in the existing CriticalStore; do not create a
second SQLite authority. The same effect_key can be claimed only once. A
connection loss after a claim leaves the task recoverable as
RECONCILIATION_REQUIRED or re-claimable only after a lease policy proves that no
effect was committed.

### POST /v1/mobile/result

Require the same bearer, target device, mission, request, nonce, expiry and HMAC
checks. Accept only the task's exact effect_key and a state transition from
CLAIMED/RUNNING/VERIFYING to VERIFYING, DONE, or explicit FAILED. Store the
result hash and verification metadata in the same durable receipt. Duplicate
results with the same effect key are idempotent; a different result for the same
effect key is an integrity conflict.

### Task creation

The existing signed owner/native path creates a mobile task with:

- target_device_id;
- allowlisted Android operation and bounded payload;
- mission/request/effect identity;
- resource keys for conflict exclusion;
- expiry at most 10 000 seconds;
- state QUEUED.

It must not be executed by the HP native workers. The mobile device is the sole
executor once it has claimed the task. Revocation and expiry prevent new claims.

## Compatibility and gates

- Existing PC clients and the 46 published Site tools remain unchanged.
- No listener is widened; the existing Tailscale private origin is reused.
- No root, arbitrary shell, cleartext transport, or permission bypass is added.
- Promotion requires a signed Core release, rollback artifact and real phone
  tests: claim, crash recovery, duplicate-result rejection, revoke, expiry,
  independent status reads, UI authorization and locked-device behavior.

This document is a candidate integration contract, not a production qualification.
