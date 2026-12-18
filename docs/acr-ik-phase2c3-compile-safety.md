# ACR Phase 2C.3 — Android compilation and independent playback safety

Status 2026-12-18: standalone Android Java compile and CLI DEX build passed in GitHub Actions run 50198729954 (job 154814342387, commit 89332ba1f781bfcc6af9f14ddccd2c7c1343b502). No APK built or installed; actual ART/device execution remains outstanding. Protected ACR DSP and existing SonicWorks application unchanged.

## Native compilation gate
New workflow .github/workflows/acr-research.yml runs only on the research/acr-ik-phase2-validation branch for research tool/workflow changes. No APK assembly or upload. SDK 34, JDK 17, Gradle 8.7. Verified actual job steps and logs: protected blob guard, 42 audition session checks, 21 transport checks, standalone CLI DEX build, compileDebugJavaWithJavac (BUILD SUCCESSFUL), no installation. This is a compile gate only; neither DEX execution nor Android app playback was validated. The DEX is ephemeral in the CI runner. Local transport recompilation independently passed 21/21. Archive checksum validation again passed all 17 recorded entries.

## Lifecycle improvement
Research AcrLabActivity now uses a normal-priority worker for expensive admission rather than audio priority; destruction interrupts in-progress admission, skips initialization after destruction and ensures worker-side cleanup. Source-level change compiled in the CI run above; cancellation responsiveness, focus/route behavior, memory and UI lifecycle still require real-device validation. Interruption is cooperative and cannot guarantee immediate termination of every calculation or blocking operation. No protected source, coefficients, session or transport edits.

## Independent host peak/readback audit
tools/acr/audit_audition_capture.py blob 9035006be143eccdec6609c46983add198957857 matches the locally executed file. It is a research-only audit, not an import approval, independent certification or DSP transform. Accepts separately established SHA-256 identities, frame count and common headroom gain. Validates distinct source/candidate files, exact size, finite PCM and stable hash, uses 16x interpolation with a separately designed 2049-tap Kaiser beta 12 FIR, 64-frame context and one-second chunks; no protected processing coefficients reused. The provisional external ceiling is -1.0 dBFS on estimated oversampled peak. For Original only, use common gain in the audit playback copy; I/K already include it. Temporary libsndfile PCM24 WAV conversion independently decoded with Python wave and explicit signed little-endian 24-bit unpacking. Reject sample overload and readback error exceeding one LSB. Re-measure readback oversampled peak. Never overwrite input or auto-attenuate protected captures. This independent estimator is not a formal BS.1770 certification; actual device output safety remains separate.

Local OpenJDK 21.0.12.1, NumPy 2.3.5, SciPy 1.17.0, soundfile 0.13.1. Regenerated prior 768137-frame synthetic fixture with exact hash-verified Java source and coefficient blobs. Source hash 07a17753fb77d88566fb34febb859dc30e29940f825b947a3b7abe487959e7c3; I 59617c2dc1580523f2d3e4ae8a14c5f47164bcf7a1b12edf82dfa21f7a0a97ec; K bcb88b96877c6c105e391776886dc262dc2f462701be80d635ec3091c15081e0. All matched Phase 2B records exactly. Common gain -2.039015065231289 dB.

| Profile | Independent 16x peak dBFS | PCM24 readback 16x peak dBFS | Max readback error LSB |
|---|---:|---:|---:|
| Original | -1.00346373844318 | -1.0034650045716207 | 0.9973394151311368 |
| Valve I | -3.306219730517932 | -3.306220306287417 | 0.9980440124199959 |
| Hybrid K | -3.8059152857325107 | -3.805916701766037 | 0.9980449653230608 |

All three passed. Original has only ~0.00346 dB margin to the provisional ceiling, reinforcing the need to verify every capture independently. Negative checks: 0.99-amplitude 1 kHz sine failed peak gate (-0.08607596361514978 dBFS); wrong SHA and NaN rejected. Host-only synthetic audit; no historical full-song independent peak/readback audit in this stage, and no Android PCM24 export proof. No private audio committed.

Reproduce with the independently verified raw captures:
    python tools/acr/audit_audition_capture.py source.f64 valve.f64 tape.f64 --frames 768137 --source-sha 07a17753fb77d88566fb34febb859dc30e29940f825b947a3b7abe487959e7c3 --valve-sha 59617c2dc1580523f2d3e4ae8a14c5f47164bcf7a1b12edf82dfa21f7a0a97ec --tape-sha bcb88b96877c6c105e391776886dc262dc2f462701be80d635ec3091c15081e0 --common-gain-db -2.039015065231289

## Next gate
Prepare reproducible private verified-capture staging and run ART CLI on physical ARM64 Android using both original songs and synthetic fixture. Require two repeated runs, pinned oracle checks, independent peak/readback per audition set, physical heap/RSS/lifecycle evidence, and preserve all logs. Only then package a separate laboratory APK for approved device listening; do not replace existing SonicWorks or enable production. Current lab still expects developer-provisioned immutable captures, not normal music import. No protected DSP changes, performance optimisation or processing-order decision.
