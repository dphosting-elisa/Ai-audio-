# Phase 2H — phone-only isolated audition laboratory
Private research target `tools/acr/android-audition`; new Android package, no permissions,
no internet, no mastering/restoration/dehiss, no export, no chain-order assumptions.
The existing validation and strict staged-capture Android lab remain unchanged.
Build verifies original DSP, coefficient, comparator, harness, transport, audition session
and short synthetic validation coordinator Git blobs before copying the unmodified sources.
The original Python algorithms and numerical tolerances are unchanged.

Device checks first: repeat exact direct 768137-frame Python comparison using
the Phase 2G assets, then independently generate the two full-duration synthetic
signals (214.88 s and 274.96 s) matching the Phase 2E reference source hashes.
Each full-duration render must equal prior independently Python-compared Java
capture hashes and pass all seven pinned reference metrics. No locally regenerated
long Python oracle or claim of direct long-device Python comparison. Both exact
anchor checks and short direct check must pass in the current app session.
Long fixtures are generated on the device; the APK only carries the small exact
synthetic reference, not private music or long raw arrays.

Historical listening: accept only the exact canonical WAV bytes of the two verified
DSR inputs. Decode PCM24 little-endian with exact binary scaling to Float64,
check complete WAV and decoded raw SHA-256, render both profiles twice on-device,
require the previously verified full-song Java anchors on both runs, and
recheck seven pinned Python reference metrics. The unchanged read-only
AcrAuditionSession verifies original/common headroom, measured loudness equality,
reference peak estimate and sample range before admitting an audition.
Prior independent 16x peak and PCM24 safety check applies to those identical
historical Java anchor arrays; no phone export or certified dBTP claim.
This is an explicitly distinct exploratory anchor-based listening route,
not the strict direct-historical-Python gate; it cannot create TRUSTED.properties,
admit arbitrary songs, or confer production trust.

Single audible cursor; 48 kHz stereo Float32 AudioTrack, pause/flush on switch,
blind randomised comparison with metrics/report hidden until reveal, seek, pause on
background/audio focus loss or route change, no autoplay. A switch may have a small
gap; no DSP crossfade. No listening/source data leaves app-private scratch unless
the operator explicitly copies the text report. Foreground render cancellation,
scratch cleanup, no persistent gate after process death. Keep at least approximately
700 MB available for one full historical pair; all temporary PCM is removed after
closing audition or on next app process start. A validation report is retained.
Private debug signature; no production version update. CI disposable emulator uses
only synthetic signals; device and human listening remain separate.

Initial CI: fresh local Python regeneration rejected on incompatible runner.
The next run extracted only the three exact archived synthetic arrays from the
checksum-pinned Phase 2G CI APK. Short direct and both full-duration hash checks
passed on Android 14 x86_64 in a 192 MiB application heap. Long pairs took
82.655 s / 105.410 s; sampled heaps 199503136 / 199467192 bytes (close to limit,
not exact peaks). Synthetic playback admitted, AudioTrack head advanced to 00:02,
pause and selection succeeded. Blind A/B/C labels were correctly shown, but
the 320x640 viewport clipped the metrics label from UI automation. Compact
playback layout and explicit blind UI checks are pending re-validation.
No failed-test APK delivered. No protected source changed.

## Revised build passed
CI run 50432087504, exact build commit 8fa3d681ac439c90841f757fef86b8fab150efd9.
APK SHA-256 ad7d22dac4e2fd2b2094bf4ee879575f6a64c4493b14e17ce124d3f2a08bc5da.
14,206,803 bytes, debug signature verified, distinct package, no declared permissions.
Archived exact Python assets in APK independently rechecked against prior original arrays.
The short direct comparison, both full-duration anchor matches, 192 MiB app heap,
synthetic AudioTrack UI head advancement, pause, profile selection, blind A/B/C
concealment, reveal, named reset, background pause and scratch cleanup passed.
Long fixture elapsed times 46.583 and 59.624 seconds; sampled heap 198337560 and
199439280 bytes under 201326592-byte limit. These are emulator measurements, not
physical device evidence. No private song audio was sent to CI. Both original WAVs
independently decoded/rendered and passed historical anchor admission locally under
256 MiB Java heap (28.550 s and 36.544 s render pairs). Direct historical Python
comparison on Android still outstanding. The new independent report checker
passed all eight negative/positive tests and verified both initial and revised CI reports.
Evidence and private APK archived in owner's Library; no phone installation performed.
