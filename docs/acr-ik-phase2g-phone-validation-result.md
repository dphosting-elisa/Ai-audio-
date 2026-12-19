# Phase 2G result — owner-reported Samsung S23 Ultra synthetic app validation
Date: 2026-12-19 (Australia/Brisbane).
Source: Dennis pasted the complete app report after running the isolated validation APK on his phone. Unmodified report: [s23-ultra-synthetic-2026-12-19.txt](acr-validation-evidence/s23-ultra-synthetic-2026-12-19.txt), SHA-256 20339bff076340957dbb9f9ff228c24a014f430954cbcdb54e8896ee1188c96f.
App build: research commit 75e6e257658c50b8a76d0f9b9e090f4940674b1f, CI run 50427397448.
APK SHA-256 30a9a083e0e806eec4cf7d5077704608e1f406e1844d39839a564e3a7403147a.
The APK was signed for private debug validation and isolated from SonicWorks Studio.

## Review
- Report claims Samsung SM-S918B, Android 17 / API 37, Dalvik aarch64; owner reports physical phone use. No independent hardware attestation or raw phone output arrays were supplied.
- All three reference SHA-256 values and metadata match the exact archived synthetic Float64 arrays (768137 stereo frames at 48000 Hz).
- Both runs report the same I/K output SHA-256 values as validated x86_64 ART and desktop Java captures. All 60 non-platform/non-resource fields match the CI app report exactly, including all errors, extrema locations, nonzero counts, seven metrics, and the pass/cancellation/cleanup flags.
- Across the two runs and profiles the app reports 6145096 direct sample comparisons, before quantisation.
- Each run's maximum absolute/RMS/boundary errors: Valve I: 1.811328864675943e-13 / 4.55850280799334e-14 / 9.486855745421963e-14. Tape K: 4.912736883966318e-13 / 1.2348508371303776e-13 / 1.9537149675841192e-13. Limits unchanged: 1e-10 / 1e-11 / 1e-10.
- Both runs' seven DSP metrics satisfy the independent pinned Python reference tolerance of 1e-9.
- Render pair timings: 6922 ms, 6747 ms. Sampled Java heap: 189.52 MiB and 177.76 MiB under the reported 256 MiB heap limit (74.03% and 69.44%). Sampling is not an exact resource peak or whole-song stress test.
- Reported repeatability, cancellation probe and scratch cleanup passed.
- Status: **owner-reported synthetic ARM64 app parity PASS; report independently checked for consistency**, not an independent recapture, physical attestation, historical full-song numerical validation, audition approval, or production authorisation.

## Remaining gates
Physical full-duration synthetic application tests, historical exact pre-quantisation Python arrays and full-song Android comparison, AudioTrack/lifecycle and matched-loudness original/I/K listening trials. Keep the phone-only workflow. The original protected implementation remains intact. Do not allow production integration until the separate validation gates are satisfied. No mastering/restoration/dehiss or processing-order change. Prefer a single next private experimental lab build combining compatible phone validation and gated audition tasks rather than unnecessary APK churn.
