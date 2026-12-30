# Research 18 — unsigned signing handoff (30 December 2026)

Source is exactly Research 17 candidate commit `462cd713485d7ec03027fc66bdbaff9325071732`. This stage changes only this record and its CI workflow. The public research branch produces a non-debuggable, unsigned release APK for a separate Research package, then checks its package identity, ARM64 library entries, ZIP alignment, unsigned state, SHA-256 and size. An Actions artifact is an engineering input, not a signed APK or approval to install.

The private `dphosting-elisa/SonicWorks-Signing` repository is currently private and contains a Research 9 signing workflow, but no signing run or established permanent Research key. Its Research 9 hashes and version must never be reused for Research 17. A new pinned Research 17 private signing workflow should accept only this exact handoff hash, verify its APK ZIP entries and source provenance, create a dedicated key only after Dennis's owner-initiated first-run authorization and a new signing-password secret, reread its encrypted backup, sign, verify v2/v3 and package identity, test install/reinstall on an emulator, and keep the signed APK private. Do not expose the key, reuse Studio signing, or create a second Research key after failure.

No phone installation or audio upload is part of this stage. The single subsequent Samsung test remains a combined full-recording performance and short listening check using the existing source file. The `52eb…` source is not the `476a…` exact EQ reference.

Fill in the unsigned release gate result and pinned hash before adapting private signing.
