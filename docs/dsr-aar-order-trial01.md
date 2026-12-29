# DSR / Adaptive Audio Refinement Order Trial 01

29 December 2026 — independent desktop research, not a new production processing mode. Based on Research 8 commit 525583155abf1f9039fe39b407e1c100a0ee5466. No DSP alterations, phone downloads, or changes to signing. All output audio held only in temporary private scratch; only this record, a reproducible tool and its text receipt are retained.

## Reference and method

Authorized older original One Step Closer WAV: SHA-256 476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7, 48,000 Hz, 2 channels, PCM16, 13,198,080 frames / 274.96 s. Different from latest phone source SHA-256 52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a. Exact Float32 decoded source c626e517e02a889302f7e168a84a558e1958d0bc67234bfd7e0a722c32e3b406. Desktop Java, configured 128 MiB heap limit, not physical phone performance evidence.

- O = read-only original Float32 (exact PCM16 widening).
- R = unchanged source-fingerprint-bound AAR static recipe for this original (Float64 continuous biquad state with supplied original ordered filters and pre/post gain, one Float32 cast after the complete chain). Exact Git blob pins RefinementDsp a07f8cbe8954c93637cf7f6b5249bbf6d940c84b; RefinementRecipes 814fe933a2584482b47227ec397d72497d746143.
- C = unchanged recovered DSR E then historical DSR01 dehiss. Original→C raw hash b70ee3046282541866397d314e9aacf921c2bf63083eb1043f3049c199c76f48 exactly matches R5/R7 native pre-delivery C result.
- R→C and C→R: same two operations, full continuous recording, original DSP block boundaries, no intermediate audition normalization or PCM24 quantization. C→R uses the exact original recipe explicitly on its derivative as a research test, **not** an identity-matched reference output. This is not an automatic adaptive decision rule. R's own supplied pre/post gains remain intact.
- Five-way matched plan using unchanged DsrAuditionMatch and Studio DeliveryMeter; post-gain Float32 values independently remeasured at -16.167340742 LUFS, common gain 0.0 dB. Estimated 4x intersample peaks (not certified), no limiter/compression/reverb/delay. Continuous input and exact source hashes verified before/after. Scratch deleted.

## Outcome

| Route | Gain-only match dB | Estimated peak dBTP | Correlation | Mono loss dB | Crest dB |
|---|---:|---:|---:|---:|---:|
| O | 0.0000 | -3.804 | 0.76075 | -0.554 | 15.123 |
| R | +0.0052 | -3.633 | 0.68875 | -0.735 | 15.681 |
| C | +0.1777 | -3.597 | 0.76440 | -0.545 | 15.250 |
| R→C | +0.1877 | -3.473 | 0.69381 | -0.722 | 15.810 |
| C→R | +0.2056 | -3.464 | 0.69425 | -0.721 | 15.808 |

R→C vs C→R: -44.911763 dB relative residual, 0.568083% relative RMS, waveform similarity 0.999984434065, maximum instantaneous absolute difference 0.009255610 full scale. Mono compatibility and crest are nearly identical; peak headroom differs by ~0.009 dB. Original→R relative to O changed 14.451686% RMS; Original→C 4.512985%; R→C relative to R 4.643268%. These are aligned waveform differences, **not** perceptual scores, audibility thresholds, quality rankings, or measures of lost musical information.

For this recording/order pair, engineering evidence does not establish a winner. This complements earlier R/ACR order trial, which measured 1.066% and 1.291% difference for I and K. It does not generalize to other recordings, noise types, ACR, production dehiss, dynamic EQ or all DSR profiles. No protected ACR algorithm altered; no new Python ACR or phone execution claimed.

### Recommendation
Do not force a universal route or automatically layer reconstruction, correction, analogue saturation and mastering. Prefer bypass when there is no evidence of a problem; select AAR for tonal/spatial changes, and test restored DSR independently if appropriate. Compare the original against the user's selected single stage at verified matched loudness first; if combining is useful, listen to both orders on a representative recording/section, retaining source identity. Do not use this exact AAR recipe automatically on other WAVs (including the later identically named source). No subjective approvals claimed for the combined routes; maintain previous positive listening evidence separately. Dynamic EQ remains experimental and off.

Reproduce with the owner's exact authorized WAV and existing unchanged research source. Tool: tools/dsr/port/DsrRefinementOrderTrial.java; receipt: tools/dsr/port/local_refinement_order_trial.txt. This tool uses the app research sessions and meter on desktop; it neither changes nor adds an Android app route.

## Record correction
The Research 7 full-track summary markdown contains a typographical truncation in the PCM24 SHA-256. The authoritative original tool receipt tools/dsr/port/local_workbench_full_osc.txt gives the 64-character WAV SHA-256 `cb6306e0a7e12b5d1cc8136f8e80fdd75003af60e6211fd42215b83445c56f43`. No change to the original result or raw candidate hash is implied.
