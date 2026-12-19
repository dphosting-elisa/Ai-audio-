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
