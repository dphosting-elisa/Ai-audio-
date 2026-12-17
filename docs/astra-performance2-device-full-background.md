# Performance 2 — full mixed-background device verification
User supplied full report for Let the Morning In, Build71, e59a1e4187c4b0b2e51a8a69645c10ab66c96797, Astra Discovered Strong13, three workers. Restoration timings identical to previously documented interactive background audition. Mastering completed with app switching. All five report hashes identical to Preview2, Performance1 and Performance2 foreground:
- Source PCM 840112b207adcc37a443bc9fce4b12d1b53748b3a8aeaa07f07ceb8c415deb7e
- Approved PCM ac68338834a8c0e28406528d4dd236a29f3550da59ae69634cc952b678d93f62
- Final PCM 5ad23cde3d36b473066a4f56b2a709213334daeac6fd958c5fcc23e92c6eda02
- WAV file 3c9ef139cf64a90ea0285d79ec9461ebf148692111adaaf85638cf8889b9c1e5
- Decoded PCM 2538a5d2c22714989e02d2929de08fc3fce55042ec83bb6a750223ff3818aee9
App readback verified 24-bit WAV. Final -14.395061002742922 LUFS / -2.9782875718082287 dBTP, same gain1.58dB, same correction10kHz nine blocks/three intervals, no additional repair/compression/limiter, same 10.75→10.74dB selected reference band reduction. Strict hiss evidence insufficient; not proof of noise classification. Report-based equivalence only; actual files not independently inspected.
## Stage wall seconds
| Stage | Foreground | Mixed background |
|---|---:|---:|
| Initial restoration/checks |64.01|186.68|
| Audition preparation |11.35|55.98|
| Approved handoff/final checks |90.23|208.70|
| Final audition |1.01|1.00|
| WAV export/readback |13.70|13.73|
| Total |180.30|466.09|
Mixed run 2.59x foreground. Stage sums exclude listening/interaction/unmeasured overhead. Mastering job observed visible interactive50.92s, hidden interactive158.79s, noninteractive0, power saver0, 4 visibility changes, 0 interactive changes,109 samples, highest sampled thermal none. Restoration observed visible21.12s, hidden224.10s, noninteractive0, power saver0. Approximate combined hidden382.89/454.93s (84.16% of observed service-job duration, excludes export). No screen-off evidence; screen-off gate remains outstanding. Background handoff owner CPU196.50s vs foreground89.82s; process GC6 collections300ms vs148ms; not pause time. Final heap386.1/512MiB (not peak).
## Mastering bottlenecks
| Selected nested timing | Foreground | Mixed background |
|---|---:|---:|
| Integrated restoration |8.079|8.052|
| Correction engine |71.453|189.766|
| Foundation assessment |1.71|10.62|
| Initial arbitration planning |1.56|10.66|
| High-band qualification total |16.58|31.55|
| Independent comparison total |30.58|107.62|
| Multiband trial |9.77|49.31|
| Reduced multiband retry |9.74|47.29|
| Final peak/metrics |10.94|10.97|
Nested timings not additive. Multiband pair 96.60s vs19.51s; level/peak and evidence/guard parts dominate these trials. Both vetoes identical; do not remove retry or weaken safety. Timing variability and nearly unchanged final stages are consistent with different visibility/CPU execution conditions, not stage-specific causal proof. No CPU frequencies/core residency measured.
## Decision
Reference build unchanged, previously preserved foreground baseline now additionally supported by mixed-background full PCM/export parity. Background interactive completion accepted for this single recording; screen-off and process-death recovery unproven. No new APK or full repeated mastering required. User may perform one screen-off-only restoration if convenient; prioritize exact arithmetic performance research on candidate proof, audition preparation and mastering validation, keep all previous guards. No need to change baseline or interrupt user for more app-switch tests. Digital/analogue deferred.
