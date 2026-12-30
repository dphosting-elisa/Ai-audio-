# Research 13 — Full-track ACR / EQ / DSR order investigation (30 December 2026)

## Scope and source
On Dennis's saved, exact listening-approved Adaptive Audio Refinement (AAR) reference, **Whiskey's My Friend**, 48 kHz stereo PCM16 WAV, 244.92 seconds / 11,756,160 frames. WAV SHA-256 `731ac9578db87e8f9fda648ef36188a6d10a96e4c459e78b7db877674dec23e5`; independently widened Float32 SHA-256 `a87015e1c8ebf764b9b3dc19cc1a7fba637dc78744bfe90d087ad86cabee8eb6`. WAV obtained only from Dennis's previously saved Library, not an external service or new phone upload. Exact R and C candidate hashes from the earlier Research 11 country trial reproduced: R `396b984a57cfd14b342294f232cb4efda54f03d6adcaf8bea27e7d71341efea9`; C `98239c029505ec2ce2486eae89c4aa6e6a4c36d1501d93e36b12dca2e258867c`. No music or raw audio published.

Protected source anchor `4b29e93fafefab91ce2688080663acff7f8a3325` (Research 12); Git blob pins for AcrReference `9a6019372f7e520b4dfebb8763f4ac87c34f6e80`, AcrCoefficients `6b894043c3f538e52a1875730d58f1a9780408da`, AcrArtHarness `65ce05c70d48f4639de08f89619510fa895a3923`, AcrAuditionSession `1f367b3817b2a760bccf1327a0735523d068e8d8`, Dsr01 Reconstruction `21308fa5ca9d64a4d1e77b36b675dd2b52579978`, Dehiss `b786a0044f017048a89d0e02132c921b3e0827c8`, ResearchSession `75fff87f687cd1d08b564a82973e000f63cf6b06`, RefinementDsp `a07f8cbe8954c93637cf7f6b5249bbf6d940c84b`, RefinementRecipes `814fe933a2584482b47227ec397d72497d746143`. Exact source hash checking resolved the extra trailing blank line in a previous local scratch copy of RefinementDsp; this study compiled the Git blob itself. No protected algorithms modified. Historical ACR recovery four byte-identical initial renders; subsequent independent replay two exact and four aggregate single-LSB differences in the other two; numerical Float64 parity passed. This is **new desktop capture/order evidence**, not new independent Python/ARM64 parity or a historical country ACR anchor.

## Method
O Original, R exact static reference EQ and frequency-specific M/S recipe (including historical +0.5 dB post gain), C protected DSR01 Expressive Clean (E then historical dehiss), I ACR Valve I, K ACR Hybrid Tape K. Letter order is execution order, e.g. RK=R then K. The same fixed R settings are used in both orders; applying them to an ACR derivative is explicitly experimental and no longer an exact source-bound AAR route. ACR runs the original full Float64 paired renderer, exact 8x oversampling/filters/block layout and protected internal loudness matching; both profiles rendered together on O, R and C. All three paired captures independently passed the unchanged full-track AcrAuditionSession admission, capture SHA readback, loudness and peak checks. Each protected common headroom gain was 0.000 dB. F32→F64 exact widening on input; F64→F32 only at the established downstream R/C Float32 interface. No PCM quantization between stages, no ad-hoc level changes, limiter/compression/reverb, spatial delays or automatic chain decisions.

All 13 finished routes were measured using FFmpeg 7.1.6 loudnorm input measurements. Attenuation-only matching to the quietest full-track result, then actual independent remeasurement of the scalar-adjusted PCM through the meter, not merely a calculated peak. The common target was -15.34 LUFS, shared extra headroom 0.00 dB. Every route reported -15.34 LUFS to 0.01-LU precision, independently remeasured peaks below -3.5 dBTP. No final export is represented. FFmpeg is an independent peak/loudness estimate, not a certified meter. Full-frame length, nonfinite values, raw hashes and immutable source checked. DSR scratch cleanup passed and all temporary local audio and derivatives were deleted after the investigation; the Library recording is unchanged.

| Route | Raw LUFS | Match gain dB | Matched LUFS | Matched dBTP | LRA LU | Correlation | Mono loss dB | Crest dB |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| O | -15.29 | -0.05 | -15.34 | -3.91 | 4.40 | .822620 | -.42947 | 13.61742 |
| R | -15.27 | -0.07 | -15.34 | -3.56 | 4.50 | .820986 | -.43215 | 14.00919 |
| C | -15.34 | 0.00 | -15.34 | -3.65 | 4.40 | .823400 | -.42683 | 13.87449 |
| I | -15.29 | -0.05 | -15.34 | -4.29 | 4.40 | .822586 | -.42847 | 13.18006 |
| K | -15.29 | -0.05 | -15.34 | -4.93 | 4.50 | .826131 | -.41865 | 12.47317 |
| RI | -15.27 | -0.07 | -15.34 | -4.00 | 4.60 | .821672 | -.42968 | 13.51346 |
| IR | -15.26 | -0.08 | -15.34 | -3.93 | 4.60 | .821534 | -.42985 | 13.58007 |
| RK | -15.27 | -0.07 | -15.34 | -4.58 | 4.60 | .825650 | -.41914 | 12.84966 |
| KR | -15.25 | -0.09 | -15.34 | -4.47 | 4.60 | .825670 | -.41879 | 12.96042 |
| CI | -15.34 | 0.00 | -15.34 | -4.24 | 4.40 | .823319 | -.42609 | 13.22944 |
| IC | -15.34 | 0.00 | -15.34 | -4.23 | 4.40 | .823447 | -.42570 | 13.23840 |
| CK | -15.34 | 0.00 | -15.34 | -4.90 | 4.50 | .826798 | -.41659 | 12.50143 |
| KC | -15.34 | 0.00 | -15.34 | -4.89 | 4.50 | .827062 | -.41581 | 12.50157 |

| Matched order pair | Relative RMS residual | Residual dB re first route | Maximum absolute difference FS |
|---|---:|---:|---:|
| R→I vs I→R | 1.129421% | -38.942882 | .028536306 |
| R→K vs K→R | 1.420734% | -36.949747 | .033075493 |
| C→I vs I→C | .315195% | -50.028401 | .010365305 |
| C→K vs K→C | .440890% | -47.113398 | .015800068 |

By comparison O vs I 6.070079% and O vs K 8.362559% relative RMS residual after scalar matching. Earlier Research 11 R/C order experiment on this same exact WAV reported .041818% using a different matching policy (target original LUFS, same rounded FFmpeg meter); do not compare at excessive precision.

## Interpretation / next consolidated development
On this one country anchor, placing EQ relative to analogue saturation changes the resulting waveform more than placing DSR C relative to analogue saturation. Tape order has the greater residual for either pair. This is not a percentage improvement or perceptual threshold and does not establish audible superiority. In the independent measurement, LRA remained 4.40–4.60 LU and all peak levels safe. Tape alone lowered the full-track crest from 13.62 to 12.47 dB; Valve alone to 13.18 dB. This is evidence of the different strength of the profiles, not proof of lost musical detail or an instruction to normalize their character. No compression was added. Stereo correlation and mono-fold energy changed modestly. Preference, vocal clarity, fullness and natural dynamics must be judged in matched listening.

Recommended next implementation: an opt-in **Processing Order** mode alongside the verified independent audition. Select one prior AAR or DSR route and one analogue profile; compare Original, the selected single-stage route, the analogue-only route, and the two orders from one immutable source. Prioritize EQ↔I/K for the first listening trial, then DSR↔I/K only if restoration is useful to the recording. Fix the original-derived EQ proposal for both orders; do not silently re-analyse/reselect EQ on derivatives or claim derivative identity-matched reference. Render entire source through each protected stateful engine; allow audition excerpt only after full processing. Reuse source and verified intermediates in one private session without modifying protected code or rendering duplicate stages; preserve Float64 ACR, Float32 boundaries and only final audition attenuation. Use existing safety gates; no automatic processing order, no new export/delivery gate, no production Studio modification. Full-song timing, storage and heap on the Samsung remain pending. One subsequent consolidated test build, not a new installation per order.

## Reproduction
Only with the owner's exact local WAV and dedicated empty private scratch. Java JDK 21.0.13.1 compiled with Java 17 source/target in this host; FFmpeg 7.1.6, Python 3.12.16 / NumPy 2.3.5. From the repo root, compile existing `app/src/main/java/com/sonicworks/studio/acr/{AcrReference,AcrCoefficients,AcrArtHarness,AcrAuditionSession}.java`, existing `app/src/main/java/com/sonicworks/studio/dsr/{Dsr01Reconstruction,Dsr01Dehiss,Dsr01ResearchSession}.java`, existing `RefinementDsp.java`, `RefinementRecipes.java` plus `tools/research/order/Research13Stage.java`, `Research13AcrCapture.java` to an isolated Java classpath. Run `python3 tools/research/order/research13_order.py OWNER_EXACT_WAV EMPTY_PRIVATE_SCRATCH JAVA_CLASSPATH`; captures no audio to GitHub and checks earlier O/R/C hashes before further processing. Remove private scratch after successful or failed research. Full text-only numerical receipt: `tools/research/order/research13-order-receipt.txt`. 
