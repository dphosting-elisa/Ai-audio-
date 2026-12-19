# Phase 2H — owner-reported Samsung S23 Ultra device checks
19 December 2026 (Australia/Brisbane).

Dennis submitted the complete SonicWorks ACR Audition 0.2 device-check report
after running the private Android audition lab on his phone. Original report:
[phase2h-s23-ultra-device-checks-2026-12-19.txt](acr-validation-evidence/phase2h-s23-ultra-device-checks-2026-12-19.txt).
Build commit 8fa3d681ac439c90841f757fef86b8fab150efd9; validated APK SHA-256
ad7d22dac4e2fd2b2094bf4ee879575f6a64c4493b14e17ce124d3f2a08bc5da.

## Result
- Reported runtime: Samsung SM-S918B, Android 17 / SDK 37, Dalvik aarch64.
  Owner-reported device evidence, not independent hardware attestation or raw
  PCM capture.
- All 100 non-platform/non-resource fields across the three fixture sections
  match the archived initial emulator device-check report exactly. All original
  short oracle hashes, output hashes, numerical errors and seven metrics match.
- Short synthetic direct Python comparator PASS on both runs; original limits
  unchanged. 6,145,096 Float64 sample comparisons reported. Identical repeats,
  cancellation probe and scratch cleanup PASS.
- Both 214.88/274.96-second generated-synthetic source hashes and all four
  previously Python-compared Java output hashes match exactly, with matching
  metrics. 94,049,280 full-duration output sample values represented by those
  exact hashes; not a fresh long direct-Python-array comparison on the phone.
- Timings: short pairs 6.027 s and 5.648 s, long pairs 92.549 s and 121.448 s.
  Total pair-render time 225.672 s excluding orchestration; not app wall time.
  Sampled Java heap maxima 189.65, 189.61, 199.91, 199.93 MiB at 256 MiB
  limit. Worst sampled headroom 56.07 MiB (approx. 21.9%); not an exact peak,
  whole-system memory figure, thermal test or benchmark of real-time DSP.
- Owner-reported deviceChecks=PASS and longSyntheticAnchorHashes=PASS.
  productionApproved=false and physicalDeviceAttested=false preserved.
- No historical song audition admission or actual listening report included in
  this submission. Next: choose one exact verified DSR source WAV in the
  existing 0.2 lab, render twice, compare Original / Valve I / Hybrid Tape K,
  and return the admission report plus subjective observations. No new APK
  or production integration is necessary for this next test.

No protected DSP, production mastering/restoration/dehiss, or chain ordering
changes. Historical direct-Python Float64 Android validation remains pending.
