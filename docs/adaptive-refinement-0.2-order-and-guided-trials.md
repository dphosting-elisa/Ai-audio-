# Adaptive Audio Refinement 0.2 — guided trials and processing order

29 December 2026. Research only, based on AAR 0.1 (df5590b6dec4a82ad70aeba1b2056661ac0f336b). SonicWorks Studio Astra Flexible, package unchanged, version 1.3.0-astra-refinement-research2 / code 75. No production integration, signing configuration change, release, mandatory AI model, or ACR/DSR/restoration/mastering handoff.

## Second full-length independent static-recipe reference

Recovered authorized exact original WAVs via Library, not filenames alone:
- One Step Closer: 476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7 (older original; NOT phone report 52eb3161…).
- Whiskey's My Friend: 731ac9578db87e8f9fda648ef36188a6d10a96e4c459e78b7db877674dec23e5, 48 kHz stereo PCM16, 11,756,160 frames, 244.92 s.

Prior One Step Closer full-length Java/Python exact F64 and F32 reproduction remains recorded. Whiskey full-length Java/Python exact raw F64 SHA-256 7ca3c12ed4d335ea2cfbeaa2dc486d3db26cf66d556df76dd43fb193d4fb9e96, raw F32 396b984a57cfd14b342294f232cb4efda54f03d6adcaf8bea27e7d71341efea9. These reproduce the supplied static reference implementation, not necessarily the historical quantized FFmpeg outputs. Source unchanged. Full desktop application boundary: source/refined -15.239/-15.218 LUFS, estimated peak -3.860/-3.491 dBTP; correlation .8226/.8210, mono loss -.429/-.432 dB; LRA 4.32/4.44 LU. Verified local WAV and FLAC 24-bit decoded PCM identical, SHA-256 5d1853a5ab9836cfd5c481ef8c35281e84bffa0a1d1cd333445da9628481dbad. Scratch delivery files deleted. Receipt in tools/refinement/whiskey_reference_receipt.txt.

This is 2/4 exact original tracks tested across languages for the new implementation. Still Here and Raised on a Hard Road exact original WAVs were not recovered; archived results and recipes retained, no MP3/filename substitution, no fresh downloads requested. Desktop app-boundary testing used actual Studio DSP/meters/writers with throwing stubs for unrelated, unreachable mastering dependencies. Not Android ART, Samsung or destination-provider readback. Previous historical 28/28 full-track checks and 10/10 synthetic checks are distinct from these new results.

## Guided analysis, not automatic mastering

Old narrow advisor bypassed both recovered unbound reference recordings. New independent broad shape trial uses up to 256 distributed 8192-point Hann stereo M/S FFT windows. Active-window gate relative to maximum and absolute energy; 1/3 octave bin groups, central three bands versus each three adjacent bands. Both shoulders must exceed 1.2% and center 2% of window energy to discourage isolated tones. Require at least 12 and 40% of sampled windows eligible, median contrast >=1.75 dB, at least 55% eligible votes >=1.75 dB; possible centers 245–1261 Hz. At most two cuts separated >=.95 octave, Q .90, cut .32 times median capped at 1.25 dB. No flat target, instrument/vocal detector or genre classifier. Sampled stereo energy shares/S:M ratios in six frequency bands. Presence open (+.6 dB) or focus (-.6 dB) at 2 kHz Q .9 and bass focus (-.5 dB 150 Hz shelf Q .707) offered only given measured activity / side relationship. Explicitly selectable creative intent, never automatic widening, no delay, compression, limiter, additional reverb. Opposite intents can be available from the same source. Silence, short source and sparse shoulders can bypass.

Full-length unbound tests:
| Track | Broad selected | Active windows | 630 Hz votes/eligible | Median contrast | Broad-only peak est. | Broad+presence open peak est. |
|---|---|---:|---:|---:|---:|---:|
| One Step Closer | 629.96 Hz -0.65 dB Q .9 | 253/256 | 118/214 | 2.02 dB | -3.828 | -3.871 |
| Whiskey's My Friend | 629.96 Hz -0.68 dB Q .9 | 255/256 | 100/181 | 2.14 dB | -3.772 | -3.772 |

All four full-length render trials pass existing source, loudness, mono/correlation, balance, dynamics and peak/clip gates, integrated-loudness delta reported 0.000000 LU to six decimals. See broad_real_results.txt for evidence and hashes. These partial midrange cuts point in the general direction of the familiar relief but neither reproduces its multi-band approved plan or demonstrates quality. Similar advice across different genres is not proof of generalization. Do not train or tune on these tracks then describe them as holdout evidence.

Default exact source-bound recipe retained; for unbound recordings try narrow, then broad, otherwise bypass. Explicit user render required. Select exact reference, narrow/broad tonal, supported side-only or combined creative trials, bypass, or custom ordered four stereo + three side filters (peak/low shelf, +/-3 dB per filter). Manual/reference-seeded editing always loses reference identity and fixed gains; remeasure compensation. Plan change releases prior playback/candidate/cache, no stale output export. Original intact, existing matched A/B, independently verified WAV/FLAC retained; dynamic EQ disabled. Existing static kernel, reference recipes and baseline DSP unchanged.

Local verification: prior standalone 74 checks passed; 13 new deterministic broad checks passed (silence, isolated tone, broadband support, symmetry, bounded attenuation, no automatic side, short/invalid source). Prior two application-boundary regression methods passed using local test setup above; full Android compile and all Gradle tests require CI. No phone installation requested.

## Isolated ACR processing-order research

Authoritative SonicWorks_ACR_I_K_Original_Recovery.zip SHA-256 f37a5fc8805463e522120b4ff3796b53c5d260f2413fa309eb8266ca547e381e; 17/17 manifest checksums matched. Original recovery reproduced four historical renders byte-for-byte; later independent replay reproduced two exactly, four single-LSB PCM24 differences across other two, subsequent Float64 parity passed. Do not collapse these claims. Retrieved unmodified protected Java coefficient/reference/harness blobs from research/acr-ik-phase2-validation (6b894043c3f538e52a1875730d58f1a9780408da, 9a6019372f7e520b4dfebb8763f4ac87c34f6e80, 65ce05c70d48f4639de08f89619510fa895a3923); verified git hashes locally. No archive, audio or protected Java copied into this branch.

One Step Closer older exact reference, 13,198,080 frames, all routes continuous F64 with no intermediate PCM quantization. R = approved static refinement (unchanged ordered recipe and original pre/post gains), I/K protected paired ACR processing (8x, zero-phase, 15s original block boundaries, shared pair headroom). Process O, R, I, K, R→I, R→K, I→R, K→R. Original→I/K output raw hashes exactly match the earlier validated old reference anchors. New combined routes are Java research results, no direct independent Python ACR execution on combined inputs. Use unchanged protected meters via read-only adapter, and independent FFmpeg ebur128 for LRA estimates. Every route final matched to ACR original -16.207605779375 LUFS by constant gain; common additional attenuation 0 dB. No limiter.

| Route | Matched ACR peak estimate dB | FFmpeg LRA estimate LU | Correlation | Mono loss dB |
|---|---:|---:|---:|---:|
| Original | -3.804 | 5.5 | .7608 | -.554 |
| R | -3.631 | 5.4 | .6887 | -.735 |
| I | -4.686 | 5.4 | .7642 | -.545 |
| K | -4.950 | 5.2 | .7714 | -.528 |
| R→I | -4.908 | 5.3 | .6926 | -.725 |
| I→R | -4.864 | 5.3 | .6924 | -.726 |
| R→K | -5.578 | 5.1 | .7008 | -.704 |
| K→R | -5.536 | 5.1 | .7006 | -.705 |

Order effect relative matched reference RMS: Valve 1.065605% (-39.448 dB), Tape 1.291072% (-37.781 dB). Higher-frequency relative residual larger; this is not an audibility test. Refinement-first obtains marginal additional headroom (about .04 dB), no preferred sound established. Do not use this evidence to fix universal order. Result JSON, metrics, unchanged-harness receipts and read-only analysis script in tools/refinement/order_trial01. compare_order.py expects local order_research directory with metrics.tsv and named raw F64 files; reproduce with authorized original and above unchanged reference sources only. Audio excluded.

Desktop paired ACR harness ran with 512 MiB max heap; measured used snapshots 513,738,072 and 528,448,448 bytes (close to limit, not measured simultaneous app heap or true peak); 41.12/41.486 s on desktop. Do not simply attach paired renderer to in-memory Studio. Next ACR research should preserve DSP with disk-backed stores, separate resource admission and short audition controls; no new physical device parity claimed. Phase 2O phone report is a different fingerprint, remains capture-integrity evidence rather than new independent parity.

## Next consolidated acceptance

No production merge. Existing dehiss, independent peak and export verification, ACR/DSR research and all baseline features preserved. Add exact original sources if already available; do not require bulk transfer. Prefer one brief matched listening session for guided plan versus exact reference, and ACR orders only when meaningful; prioritize reference quality over aggressive EQ. Research broader tonal/genre and era context with truly unseen recordings and paired listening. Keep DSR and restoration ordering independent until recovered successful algorithms and source identity are confirmed. Signing configuration unchanged; CI records debug signer certificate, not proof of match to installed APK. Verify match before asking for an update. No new APK install needed now.
