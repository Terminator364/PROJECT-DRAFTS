# PCRC Mobile candidate

Isolated Android candidate for the PCRC mobile-agent work. This branch is intentionally
not the active PCRC Core and does not contain credentials, keys, device identifiers, or
production endpoints.

Contract carried into this build:
- two independent worker slots;
- admission capacity of 100 queued requests;
- resource-key exclusion instead of a global execution lock;
- memory policy: stop below 100 MiB, wait below 200 MiB, resume at 250 MiB;
- candidate-only UI and unit tests.

This is a compile/test checkpoint only. It is not an APK installation, Android field
qualification, Site publication, or Core promotion. The Android device remains gated by
the existing authorization, pairing, signed-transport, revocation, and result-verification
contracts.
