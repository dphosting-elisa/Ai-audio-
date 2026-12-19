# ACR Phase 2E — full-duration synthetic ART stress

19 December 2026 (Australia/Brisbane). Research-only, isolated from production. Original DSP, mastering/restoration/dehiss, source equations, coefficients, Float64, block/context lengths, polyphase filtering, loudness and gain remain unchanged. No app build, APK, install, real phone access, processing-chain decision or private recording upload.

## Purpose and limitations

Phase 2D verified two 768137-frame synthetic Android x86_64 Dalvik shell renders against exact recovered Python arrays. Phase 2E extends the diagnostic to the exact *durations*, not the musical content, of the two historical 48 kHz stereo recordings: 10,314,240 frames (214.88 s) and 13,198,080 (274.96 s). These are fresh synthetic references, never substitutes for the original full-song Python oracles. Tests are not physical ARM64, app-process, subjective, or production approval.

## Reference generation

Protected synthetic Python generator Git blob 0fcf9079baa12c6452572d4656a8417ad3aee3c5 and strict fixture verifier 481884f0c66978108200a76f574bf84237d38e93 remain unchanged. The fresh fixture generator creates a temporary source copy, changes only the test-input duration and adds dyadic test-signal level variations, quiet sections and impulses at each 15 s block boundary. Its entire protected DSP suffix beginning at the source raw capture is identical. Each length requires original pinned synthetic source/I/K SHA-256 and an independent exact synthetic regeneration on the actual same host, with recorded dependency versions. Fresh reference SHA-256 and seven original gain/loudness/peak metrics retained in a new labelled manifest; no historical identities changed. No raw files committed or uploaded.

## Android diagnostic

Separate workflow acr-long-stress.yml boots the same disposable accelerated Android 34 x86_64 shell emulator as Phase 2D, now with adequate scratch space. The *same* protected CLI DEX build is used; no APK or app process. Each fresh synthetic source is transferred with SHA-256 verification. Two complete independent renders per fixture: one with 512 MiB configured Java heap, one with 256 MiB. These are cross-heap reproducibility tests, not new production memory settings. Both outputs must be repeated exactly across heap settings and meet the original comparator's maximum <=1e-10, RMS <=1e-11 and block-boundary maximum <=1e-10 directly against the matching fresh Python Float64 arrays. No alignment/gain fit or quantization. All seven recorded metrics must meet the unchanged 1e-9 numerical comparison tolerance. Explicit received file identity, format, source, runtime claim, heap limit and resource receipt checks. Cancellation at both lengths with no residual run directory. The emitter is not permitted to create an audition trust marker. Only synthetic manifests/receipts/logs retained (no raw samples). 20 min job cap, bounded SDK, emulator boot, per-render, transfer, verifier and cancellation timeouts.

16 scope/control-flow tests passed locally; protected suffix identity tested for both durations, syntax checked. Actual complete stress results are pending. A failed gate must stop, must not be silently relaxed or trigger algorithm changes.

Outstanding: exact original full-song Float64 references offline on compatible private runtime, physical ARM64 synthetic and full-song validation, then separately approved actual app-process isolated audition tests and listening. Production locked.

Review correction: the original harness peak receipt fields are measured before common headroom (per-profile loudness matched but not common-shifted). The new diagnostic maps the fresh Python peak metrics directly to those fields; a separate historical synthetic nonzero-shift regression pins this convention. No protected metric or DSP operation is changed.

## Completed full-duration Android synthetic diagnostic

Run 50415120416 cancelled when the external diagnostic receipt peak-convention correction was pushed. Corrected commit e45fe71009b037de5027bf716b6df606d8225cf7, workflow run 50415233897, job 155551546153: **all steps passed**. 16 scope tests and exact original synthetic runtime precondition passed, both fresh duration-matched Python references generated, same unchanged CLI DEX compiled, both long captures repeated across heap limits and cancellation passed. Android 14 (API 34), Dalvik x86_64 shell, fingerprint Android/sdk_phone64_x86_64/emu64x:14/UE1A.230829.036.A1/11228894:userdebug/test-keys. Artifact 17279333471 (14,333 bytes), ZIP SHA-256 8c8d59ca451d2ef507dff86f342dd71642ced48564763fdd8185594e108ee753 independently verified and retained. Host JAR 64b1cfa8de0c57d1aea004b7f01414152bbbaad29d8e7290d97f00a92cdc0a4b; DEX 57eac80d0a43d0c116b9474582679723ac9254140847141327725656fe8742b2 (fresh packaging, protected source identities unchanged).

| Synthetic length | Profile | Max abs error | RMS error | Max block boundary error |
|---|---|---:|---:|---:|
| 214.88 s | I | 1.9173551635276453e-13 | 2.5814759374472695e-14 | 6.494804694057166e-14 |
| 214.88 s | K | 4.346523141407488e-13 | 6.293961845165823e-14 | 2.3936408410918375e-13 |
| 274.96 s | I | 1.93345339738471e-13 | 2.5576306700225986e-14 | 6.583622536027178e-14 |
| 274.96 s | K | 4.3559600371168017e-13 | 6.233795417731312e-14 | 2.4030777368011513e-13 |

All metrics identical at both configured heap limits; each corresponding Float64 candidate SHA-256 repeated exactly across the two captures. 188,098,560 total sample values directly compared across both fresh synthetic references, both profiles and both heap settings. Seven expected reference receipt metrics passed (nonzero common gain -2.1939032519065185 dB on both). The original comparator thresholds remain unchanged. Cancellation cleanup passed at both durations.

| Synthetic length | Configured heap | Paired render + receipt elapsed ms | Sampled used heap bytes |
|---|---:|---:|---:|
| 214.88 s | 512 MiB | 33227 | 148436712 |
| 214.88 s | 256 MiB | 32378 | 141907880 |
| 274.96 s | 512 MiB | 41434 | 137303896 |
| 274.96 s | 256 MiB | 41830 | 141907688 |

These are standalone x86_64 emulator timings and sampled Java heap, not S23 Ultra benchmarks, full device memory/RSS, app-process or thermal measurements.

### Fresh synthetic identities (not historical music oracles)

| Length | Source | Fresh Python I | Fresh Python K |
|---|---|---|---|
| 214s | d61e4cd04d1ecdfacedaf926ff0c735c1a3ff57dd8189700f38fd173ccf6732c | fe85fac3d8187706c876dcf33cfb99b1b7ef42bc3a77b5c405a444882f7159f4 | 9e90aa300853dc4c991d4f5793d7f598d962f1bcbc984c389db7e9263b7d5019 |
| 274s | 94e9141a34755474f12d53fbd7d5943f19e6bfad7e09f468c15881e79992813d | 17965cadb8ccfceae74789d78574e4b7bc970413d445284dace4fab578e35e85 | a76fef1711929efc64e6010a994c74ba4d82d40d13b4b23448ff6cadb1b4b2aa |

| Length | Repeated Java I | Repeated Java K |
|---|---|---|
| 214s | 7fee1e6e960c7dce620f1ce6120670d0e556249a258a8c47875ffb07177ac1b9 | 588ce5c8f9dde583429719f87f73471a01a5838249e8dfcf8a7675ed53153cf1 |
| 274s | 9ce291254a95d9918c434acc826d30fb35b9cba51207da3dad2b97d70764d328 | bae381350e978bc733c2c827dc38b39ca24259579457ef8fa61cc00cf63eb30e |

Full-duration synthetic shell diagnostic complete. Strict ARM64, exact private full-song Python recovery and physical full-song comparisons, app-process lab and listening gates remain open. No protected DSP change or production admission.
