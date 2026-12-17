# ACR I/K Phase 2A — full-song Float64 desktop validation

Status: completed 2026-12-18, desktop only. Research branch forked at 9ec4eeb2053734f877a485757206bab58eb9ae10 to avoid concurrent changes from the prior session. No existing app code, protected DSP, processing order, build configuration, APK or production caller changed. No private audio or library identifiers committed.

## Provenance

All 17 archive member SHA-256 checks passed. Both historical 48 kHz stereo PCM24 reference input WAVs recovered and independently hash-verified against the original archive:
- I'd Do It All, 10,314,240 frames: 56f68627e0077bb54a07c26404ea6a8233b039ff502287059a584515533d9a9b.
- One Step Closer, 13,198,080 frames: bfc0d74cc60eb823a6d85d08ffcde144872457dc6c14be3c527fc4fcc5f7e02e.

The exact GitHub Java source was compiled locally; git hash-object confirmed AcrReference 9a6019372f7e520b4dfebb8763f4ac87c34f6e80, AcrCoefficients 6b894043c3f538e52a1875730d58f1a9780408da, AcrDesktop 6953ee94bb26016492e3ba350566dc6405598a90. Linux x86_64 OpenJDK 21.0.12.1, -Xmx512m, NumPy 2.3.5, SciPy 1.17.0, soundfile 0.13.1, pyloudnorm 0.2.0, OPENBLAS_NUM_THREADS=1, OMP_NUM_THREADS=1. Compiled comparator with --release 17. Original Python source only modified in temporary copies to redirect working directory and capture exact interleaved little-endian Float64 immediately after each original y*=common and before sf.write. No algorithm or gain changes. All four resulting Python WAV hashes again equal the original archive. The Java port consumed the same PCM decoded to Float64 and output both candidates after original shared gain. Compared directly, no alignment correction, gain fitting or quantisation. All compared values finite and lengths correct.

## Full-song results

| Input/profile | Sample values | Max absolute Float64 error | RMS Float64 error | Max boundary error (+/-64 frames) | PCM24 mismatches | Max LSB difference |
|---|---:|---:|---:|---:|---:|---:|
| I'd Do It All / I | 20628480 | 1.9417800700693988e-13 | 1.706783811506721e-14 | 5.946632075648495e-14 | 3 | 1 |
| I'd Do It All / K | 20628480 | 3.0125901773203623e-13 | 2.8190758925258228e-14 | 9.159339953157541e-14 | 4 | 1 |
| One Step Closer / I | 26396160 | 8.863049183460703e-14 | 7.608523437661259e-15 | 5.6565863104651726e-14 | 0 | 0 |
| One Step Closer / K | 26396160 | 1.602641630515933e-13 | 1.1647062874016851e-14 | 7.97695243193175e-14 | 3 | 1 |

Total 94,049,280 sample values; all four complete prequantisation comparisons performed, 10 one-LSB differences after the identical libsndfile PCM24 conversion, One Step Closer I byte-identical. All Java WAV hashes reproduced the Phase 1 report. Maximum error -250.42 dBFS (20 log10(max absolute error)). Float64 outputs are not byte-identical. Neither desktop success nor the 4x peak estimate certifies Android device behavior. Intermediate stage captures on full historical songs were not made; synthetic prior tests and end-to-end full-song comparison are distinct evidence.

## Gain and headroom

Java I'd Do It All: reference -14.38916147978143 LUFS; I gain 0.6354365125950068 dB; K gain 1.2609306241660079 dB; common gain 0.0 dB; original/I/K estimated peaks -1.0876959910882702/-2.5992864350606233/-2.924222687128144 dB.
Java One Step Closer: reference -16.200000098505157 LUFS; I gain 0.22691165465077034 dB; K gain 0.5537255604979912 dB; common gain 0.0 dB; original/I/K estimated peaks -3.5889891875426567/-4.534823440994543/-4.802535044691871 dB. Nonzero common gain exercised by prior synthetic fixture, not historical recordings.

## Captured Float64 SHA-256 (interleaved stereo little-endian)

| Input/profile | Python oracle | Java candidate |
|---|---|---|
| Id/I | feb6abff55d788f341b8d65dff8415ac63e663d385de914bd4b23a9dfa514198 | 825f48dd70b73411a97ef8601066c66c396c23c9f56931ced3e1a247543b333c |
| Id/K | 982b3702e28e75540aed4c9d64fb71a2855a61dbd50874b6d81fdddb2f046aef | a1cad9b485747708d79f66d072ff3866e9641e56c306ebdac1141cbf4701cc03 |
| One/I | 0db9c96dbafcf6c38b9aa2bf8549dbce2303f917d03bcf15150aced10890fe86 | bdfba7bd3afb9d4bdf51b788f27ce0c11a23542ed842f534e83e9cf58186520b |
| One/K | 83b5fe76d9a6f349af8c417e531fcd2385a37806b579839ae4c2aa6cccbdf9ad | 92c9c6681cbe52cf60fd0bf94c38a4ff6085a388f07c47151b0964f21aabe96f |

Capture oracle in temporary original source copy: after the final loop's ' y*=common', insert ' y.astype("<f8",copy=False).tofile(p/f"{name}_py.f64")'. Preserve all other processing and verify the historical WAV hashes before accepting the oracle. Input raw file: soundfile.read(source,dtype="float64")[0].astype("<f8",copy=False).tofile(input). Never run recovered source in directory containing protected original outputs. Desktop renderer invocation: java -Xmx512m -cp <classes> com.sonicworks.studio.acr.AcrDesktop input.f64 valve.f64 tape.f64. Compile with javac --release 17 and the exact protected AcrReference and AcrCoefficients sources.

## New research-only comparator

tools/acr/AcrFloat64Check.java, independently rechecked all four full captures. Proposed provisional engineering gate max absolute error <=1e-10, RMS error <=1e-11, boundary maximum <=1e-10; chosen conservatively above measured desktop numerical variation and far below PCM24 resolution. Not a claim of bit equality, not a perceptual threshold, not a production approval. No private audio added to GitHub. Comparator checks frame/byte count, finite samples, distinct underlying files, oracle SHA-256, direct per-sample difference, block-boundary error and returns failure on excessive difference. Desktop positive and negative checks passed: exact match, 1e-12 perturbation, rejection of 1e-5 perturbation, NaN, wrong oracle hash, wrong length, and alias. Compile with protected core and run java -cp <classes> com.sonicworks.studio.acr.AcrFloat64Check oracle.f64 candidate.f64 frames oracle_sha256. Comparator does not process audio or change any DSP.

## Phase 2B — remaining Android-specific validation (not passed)

No Android SDK, adb or connected device available in this session. Next prepare isolated test-only ART harness, preserve exact source/coefficients, verify input SHA and finite stereo 48k data, use independent scratch files and bounded I/O; run prior synthetic nonzero-headroom fixture (full Float64 comparison, not just representative samples) and both historical reference WAVs. Compare raw Float64 on host with this comparator, verify PCM24 conversion/readback separately, gains/peak estimates and block boundaries, memory/disk/cancellation/repeated-run stability on the S23 Ultra. Add negative admission tests for non-finite input, unsupported rates/channels, silence, too short, insufficient scratch resources, aliasing, interrupted runs. No silent adaptation or DSP substitutions. Any failure blocks device approval. No private WAVs in repository/CI artifacts. Test-only device build may be needed later; no installation requested now.

## Phase 2C — isolated audition laboratory (not implemented)

A=original, I=Valve, K=Hybrid Tape, same decoded input, full-song offline paired render and source-relative loudness match. On nonzero common shift apply identical source attenuation in audition playback only, not rewrite original. Verify post-shift loudness; if absolute gating changes equivalence beyond tolerance, flag rather than independently adjust protected outputs. Synchronized sample position, level-matched playback, blind labels, report source and candidate identity/gain/peak, no mastering/restoration/dehiss/limiter, no auto insertion in production. Source unchanged, candidate pair immutable, no export/handoff until admission/validation. Separate downstream safety checks. Initial 48 kHz stereo verified scope only; other formats require separate validation. Processing-order research is a later independent phase. No performance optimization authorized.
