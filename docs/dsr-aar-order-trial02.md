# DSR / Adaptive Audio Refinement Order Trial 02 — Nashville country
30 December 2026. Desktop investigation on the exact listening-approved AAR original Whiskey's My Friend, distinct from older Whiskey file and earlier OSC order trial. Recovered from Dennis's saved Library. No external music retrieval, no phone download, no new ACR/DSR/production integration.

Source SHA-256 731ac9578db87e8f9fda648ef36188a6d10a96e4c459e78b7db877674dec23e5, 48 kHz stereo PCM16, 11,756,160 frames (244.92 s). Float32 little-endian raw SHA-256 a87015e1c8ebf764b9b3dc19cc1a7fba637dc78744bfe90d087ad86cabee8eb6. Exact PCM16 widening independently verified against original via Python wave/numpy; source hashes verified before/after. Source pin is the established AAR anchor, not an existing DSR C output reference on this song.

Research 11 app source code anchor ff7ab67e2455279e13391d686bc2c6dfca747d74 uses protected Research 10/9 files. Desktop DSR source Git blob pins individually verified:
- Dsr01Reconstruction 21308fa5ca9d64a4d1e77b36b675dd2b52579978
- Dsr01Dehiss b786a0044f017048a89d0e02132c921b3e0827c8
- Dsr01ResearchSession 75fff87f687cd1d08b564a82973e000f63cf6b06
- RefinementRecipes 814fe933a2584482b47227ec397d72497d746143
- RefinementDsp a07f8cbe8954c93637cf7f6b5249bbf6d940c84b; desktop scratch copy differed by an extra final blank line only (no program change). App Git source identical to prior accepted.

## Five routes
O original; R exact source-bound historical AAR fixed recipe including prescribed gain; C unchanged historical DSR E then DSR01 dehiss; RC R then C; CR C then R, applying the original fixed recipe to a derivative **explicitly for research**, not an identity-matched AAR reference. Exact protected block/state sequencing; no intermediate loudness normalization or PCM24 quantization, only existing Float32 boundaries. Matched monitoring uses scalar gains calculated from independent FFmpeg loudnorm input measurements to 0.01 LU. Peak estimates derived from measured peaks plus matching gain, no clipping/limiting or delivery render. Shared headroom 0 dB. This independent measurement is not the same meter or exact target as desk trial 01; do not over-interpret tiny numeric differences.

| Route | Measured LUFS pre-match | Match gain dB | Matched peak calculated dBTP | LRA LU | Correlation | Mono loss dB | Crest dB |
|---|---:|---:|---:|---:|---:|---:|---:|
| O | -15.29 | 0.00 | -3.86 | 4.40 | .8226197 | -.42947 | 13.61742 |
| R | -15.27 | -.02 | -3.51 | 4.60 | .8209859 | -.43215 | 14.00919 |
| C | -15.34 | +.05 | -3.60 | 4.40 | .8234004 | -.42683 | 13.87449 |
| RC | -15.32 | +.03 | -3.21 | 4.70 | .8220084 | -.42891 | 14.29929 |
| CR | -15.32 | +.03 | -3.21 | 4.70 | .8219695 | -.42901 | 14.29993 |

RC versus CR aligned residual -67.57273356 dB relative, 0.04181801% relative RMS, max absolute 0.000703286 FS, waveform similarity .999999913267. Both routes have same measured loudness to FFmpeg's 0.01 LU reporting precision and exactly the same monitoring gain. Source-preservation and candidate SHA readback passed, finite and length checked, session scratch removed; private raw audition files deleted after numerical study. All outputs in text receipt only.

Earlier OSC R/C order trial reported 0.568083% relative RMS with independently measured Studio gain-only matching. The country trial's processing-order difference is substantially smaller, but metrics are not listening tests, cannot establish audible equivalence, and matching methods differ. No universal order, no new DSR or AAR preference, no approval of combining automatically. This shows that the interaction depends on the recording; user may choose a single stage or compare both orders when the combined route is useful. Dynamic EQ remains disabled. No new physical-device validation claimed.

## Reproduction
Owner-authorized exact WAV locally, do not obtain from public sources. Decode f32le and independently verify PCM16 widening. Compile tools/dsr/port/Research11DsrOrder.java plus unmodified Dsr01Reconstruction, Dsr01Dehiss, Dsr01ResearchSession, RefinementDsp, RefinementRecipes (Java 17+). Use dedicated private scratch directory; supply WAV, verified raw O.raw, existing scratch folder. The post-run reproducibility harness now checks both exact file and raw identity. Run tools/dsr/port/research11-order-metrics.py on that folder containing O/R/C/RC/CR.raw, then delete raw scratch. Harness stores raw files only to supplied private scratch, no publishing. This first DSR C output is a new reference-bound desktop capture, not an independent historical or ARM64 anchor replay. Receipt: tools/dsr/port/research11-order-receipt.txt.
