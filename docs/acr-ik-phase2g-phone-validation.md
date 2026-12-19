# Phase 2G — phone-only synthetic validation application
The owner uses a Samsung S23 Ultra throughout development; no PC/ADB is assumed.
This standalone app uses a distinct package, no declared permissions, no user audio,
no playback, no network, no existing app dependency, no production enablement.
The CI build copies and checks the four protected Java source blobs unchanged.
CI recovers the exact pinned synthetic Python fixture (all three raw hashes),
and checks APK assets before any delivery. No historical tracks enter CI.
On the phone, run the validation once, keep the screen open, then share/copy its report.
The app tests two complete synthetic renders, full Float64 comparisons using the
original tolerances, seven metric checks, exact repeatability, cancellation and
scratch cleanup. Runtime model/architecture are claims, not independent
device attestation. A completed synthetic pass is not full-song historical
validation, listening approval, application release approval, or DSP chain ordering.
The private APK is debug signed, not a SonicWorks Studio update. This does not
install anything on the owner's phone. The isolated x86_64 emulator installation
and execution is a disposable CI test, not S23 evidence.
