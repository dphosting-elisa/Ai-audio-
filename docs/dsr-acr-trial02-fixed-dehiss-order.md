# DSR/ACR research trial 02 — fixed original-derived dehiss before/after ACR
22 December 2026 AEST. Isolated desktop research. Production approval=false; no source/DSP/Studio modifications, no APK. Previous blind trial and Phase 2O phone reference binding remain open.

## Exact source and method
Recovered I'd Do It All.wav and duplicate (1) variant; both SHA-256 d7198e79f741d36dcf0d0688d816180d20030ed7509520056b54f522a62b52ea; 10,314,240 frames, 214.88 s, 48 kHz stereo PCM16. Original decoded/widened F64 1dcc259717593dbbcce64983f75ce93fcb170ea97f6314493bf5a2e7f0446ae3. Existing sample-aligned SonicWorks master WAV 94df1a5ca9e45c4928768e4ed32e460ce65b5e72f825b5e20ff00f29bb782650; source/master sampled left-channel correlation 0.999982801, satisfying original script's admission. This is not a new mastering render or mastering-order trial.

Recovered unchanged saved SonicWorks_Hiss_Reference.py, SHA-256 d0fc788638d523a5f75056b8c9ec4e7d89006d891c22b9b9d5d392144f1673a0. It is the historically specific *I'd Do It All* recording-pair reference; do not reuse its absolute profile limits/timestamps for arbitrary songs or claim it is the current adaptive Studio dehiss. clean(x,y) estimates the full-song spectral mask from original x, same mask for both channels and both aligned inputs. Ran on x and historical master first, then on x and each aligned raw ACR candidate. The saved mask algorithm was not modified; source-derived dehiss(x) returned identical F64 SHA fb4db9805d004d6bbf2ddd248fd54490ed33edcd47950bfb1dcce919dd22317a across all three executions. Float32 is the reference script's input/processing format: ACR output is converted to F32 for dehiss; D output widened exactly to F64 for ACR. No intermediate PCM24 export or extra normalization. ACR pair uses unchanged protected Java source blobs from 2M, verified via git hash-object. Retain official pair headroom and matching; new inputs not independently compared to original Python ACR in this trial.

Environment: Python NumPy 2.3.5/SciPy 1.17.0, OpenJDK 21 amd64 (512 MiB Java limit), FFmpeg 7.1.6, system libsndfile 1.2.2 via previous trial narrow ctypes adapter only for audition I/O. No private audio is uploaded or stored in Git.

## Full-song comparative analysis
Routes: Original, D, I, K, D→I, D→K, I→D, K→D. D is the saved fixed original-derived dehiss reference. No DSR, mastering, limiter or additional dehiss. All full tracks measure -15.87 LUFS at FFmpeg's 0.01 LU reporting precision; no final gain adjustment needed. Original/D LRA 7.9 LU, I routes 7.7, K routes 7.2. Peaks: Original/D -3.31 dB, I routes -3.92, K routes -4.88 estimated dBTP. No claim of certified meter.

26 frozen quiet 250 ms windows within original script's short anchor intervals, 425 active windows (original mid-band energy >= median; exclude quiet/end regions), Hann FFT, channel-averaged band-energy changes relative to the original. These are band-energy proxies, not isolated noise or vocals.

| Route | Quiet 4–12 kHz change dB | Active 4–12 kHz change dB |
|---|---:|---:|
| D | -12.56788 | ~0 |
| I | +0.52486 | +0.05516 |
| K | +1.01436 | -0.07430 |
| D→I | -12.06140 | +0.02554 |
| I→D | -12.06350 | +0.02557 |
| D→K | -11.59189 | -0.10269 |
| K→D | -11.59192 | -0.10262 |

Aligned gain-matched order difference RMS relative to dehiss-first version: I 0.0189679%, K 0.0272362%. Quiet band order difference magnitude 0.00210 dB for I and 0.00002765 dB for K, active 4–12k order difference <0.00007 dB. Thus on this specific source with a common original-derived mask, order makes very little numerical difference; no universal audibility or quality conclusion. ACR by itself raised quiet-band energy about 0.52/1.01 dB (not proof it creates hiss). The earlier reported interaction may involve different mask estimation, stronger settings, DSR or mastering; do not assume current trial explains cause.

## Optional blind listening trial
Four order routes, same full-song source segment 79–89 s (contains two short reference anchors), randomized fixed order, 10 ms boundary fades, 1 s gaps, excerpt readback -18.21 to -18.20 LUFS. 43 s 48 kHz stereo 24-bit FLAC, 6,700,296 bytes, SHA-256 55f9eb80c2c7565dcded6d139442feae6bab253fa887bf572ca4b3b3d1524e07, lossless readback PASS against exact concatenated PCM24. Library file SonicWorks_Dehiss_ACR_Order_Trial_02.flac. Blind key saved separately under trial02, don't reveal before listening. Owner listening pending; no need for additional APK or upload.

## Next decision
Investigate source-derived mask reuse versus *relearning* the actual Studio adaptive profile after ACR, and matched Studio mastering placement using unchanged production DSP. Keep DSR involvement separate initially. Do not infer best sound from numerical differences. No additional fixed-mask order repeats needed for this song.

## Reproduction
Private order_reference/ contains exact original + aligned historical master above and original saved script (do not publish the original script or private recordings here). Copy trial02 wrapper scripts to sibling order_work/, copy prior trial01 soundfile.py for audition I/O, compile the unchanged ACR classes/harness locally. prepare.py produces original.f64 and tests source/master alignment. Render pair on original, run run_dehiss.py master, render pair on dehiss.f64, run run_dehiss.py valve and tape. Run order_metrics.py, then order_audition.py. Raw files and audio stay private; receipts archived here. 
