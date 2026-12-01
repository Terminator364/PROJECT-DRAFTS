# PCRC Mobile autonomous candidate

This branch contains the isolated Android executor candidate. It is not a replacement
for the PCRC Core and is not promoted to the private Site automatically.

Implemented mechanisms:
- durable SQLite queue with restart recovery and idempotent effect keys;
- admission capacity 100 and two worker threads;
- resource-key exclusion, allowing independent resources to progress concurrently;
- Android Keystore-encrypted pairing secret and durable grant/revocation state;
- HTTPS-only signed envelopes carrying device, mission and request identities;
- foreground agent with network callbacks and reboot recovery;
- memory policy: stop below 100 MiB, wait below 200 MiB, resume at 250 MiB;
- allowlisted, verified Android workflows for device status and app-private file transfer;
- explicit failure when a workflow is outside Android permissions or the grant is expired/revoked.

A one-time pairing gate is required: an HTTPS PCRC endpoint, grant ID and pairing
secret are entered by the owner. No per-operation ChatGPT intervention is required
after pairing. The app does not expose root, arbitrary shell execution, or cleartext
transport.

Qualification status:
- build and unit tests are run by the branch workflow;
- USB install/launch on the connected Samsung device was previously verified for the
  earlier checkpoint;
- direct network, reboot, Doze and revocation tests remain required before promotion;
- no credentials, keys, production endpoint or Site publication are included here.
