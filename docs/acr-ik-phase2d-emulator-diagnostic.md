# ACR Phase 2D — intermediate synthetic Android Runtime diagnostic

18 December 2026. No app APK, phone connection, app production changes, chain placement decision, or changes to the protected DSP. Phase 2C.6 direct reference admission remains protected.

## Offline numerical environment narrowing

Tested local CPython 3.13.5 in a new isolated environment using the recorded pinned NumPy 2.3.5/SciPy 1.17.0/soundfile 0.13.1/pyloudnorm 0.2.0. All four recorded NumPy/SciPy numerical extension binary identities match exactly the successful CPython 3.13.18 CI reference. Local CPU is AMD EPYC 7763 (AVX2/FMA, no AVX512); recorded CPU feature differences are exclusively the AVX512 families. Local synthetic source exactly matched, but Python I/K raw output hashes again matched the former local 3.12 replay (63aa631a8cea28c8b84da6eb3c18e40a63fb398be40ba5934bcf88301d3b1945 / 458f009ea77ac5f4b03356e3795427de2bcffaa12fd97c161e03c80789cb1429), not the historical oracle. Changing only Python minor interpreter family did not fix it. CPU dispatch is a strong clue, not proven causal attribution. Original private song files were not replayed on this nonmatching runtime. The CI smoke includes two bounded synthetic-only dispatch diagnostics on the compatible host (disable AVX512 NumPy features; with Haswell BLAS kernel) without modifying any DSP equation or publishing substitute references.

## Android emulator

Separate CI workflow acr-emulator-smoke.yml, isolated tooling under tools/acr_emulator. It generates the exact pinned synthetic source and both Python arrays on CI, verifies their original hashes, uses the existing unmodified CLI DEX build and boots an ephemeral Android 34 x86_64 emulator only when hardware acceleration is available. No APK installation or private song transfer. Explicit emulator serial, QEMU property, x86_64 ABI, Android SDK and Dalvik executable checked. Two complete Float64 renders using -Xmx512m and cancellation probe, source/DEX hashes checked on device and capture receipts checked. Existing numerical verifier and full comparator reused unchanged via its numerical-only desktop smoke mode; independent emulator runtime-claim checks are required, and it is not a physical ARM64 gate. The evidence capture never creates a TRUSTED.properties marker and cannot admit data to the audition lab. Seven scope tests passed locally. Shell and workflow syntax validated. Actual emulator run remains to be observed.

Resources bounded: single job, 15 minute cap, 240 second SDK image request, bounded boot polling, 180 seconds per render/cancel and explicit emulator shutdown. Receipts, logs and numerical/dispatch report only retained; no raw audio uploaded. Any lack of KVM, image, exact reference, shell runtime or render completion is a stop, not a success or permission to alter protected DSP.

Still required: physical S23 Ultra ARM64 evidence; exact original full-song prequant Python oracle recovery on a private compatible host; full-song physical comparison and actual separate app-process audition/transport/resource validation. No production release until all required gates and listening approval are met.

## First CI attempt and reference dispatch finding

Commit 6a1ac2deac74657b67ec162802a51496f256da34, run 50302501633, job 155159801590. Exact synthetic recovery, scope tests, dispatch diagnostics, KVM and Android SDK/AVD preparation, and unchanged DEX compile succeeded. Emulator boot stopped with Unknown AVD name (path resolution); no Android capture was made. Diagnostic artifact 17228407471 retained. The retry explicitly sets consistent CI-only ANDROID_USER_HOME and ANDROID_AVD_HOME, specifies an AVD directory, and verifies registration before launch. One bounded retry, no other algorithm or device changes.

Same AVX512-capable CI host: disabling NumPy AVX512 dispatch alone **still produced all three historical hashes**. Disabling it plus setting OPENBLAS_CORETYPE=Haswell exactly reproduced both local nonmatching I/K hashes. The distinction strongly implicates numerical BLAS runtime/kernel selection rather than the mere presence of AVX512 NumPy dispatch. No replacement oracle, altered DSP, or forced unsupported instruction set is allowed. Exact full-song recovery still requires a compatible private host.

## Host heap envelope (diagnostic only)

Using independently hash-verified Phase 2C.6 host comparator/harness JAR and untouched historical Java DSP, tested actual complete synthetic renders at 256, 384 and 512 MiB maximum OpenJDK Java heap. All six output raw hashes match the historical Java anchors exactly; no changes to Float64 precision, block sizes, resampling, equations, or gain.

| Scope | Max heap MiB | Elapsed ms | Sampled peak used heap bytes | Result |
|---|---:|---:|---:|---|
| synthetic | 256 | 3925 | 265262960 | both raw hashes exact |
| synthetic | 384 | 3319 | 398413328 | both raw hashes exact |
| synthetic | 512 | 3471 | 531739328 | both raw hashes exact |
| I'd Do It All | 256 | 30972 | 249017432 | both raw hashes exact |
| One Step Closer | 256 | 39851 | 234830512 | both raw hashes exact |

Full-song host run processed the already recovered exact source and compared hashes to the historical Java anchors; not direct new Python recovery. The four full-song Float64 streams contain 94,049,280 sample values and exactly match the historical Java stream identities even with reduced host heap. Host GC behavior and sampled allocations are not Android app live-set, RSS, thermal, or timing evidence; no Android heap flag or production memory policy changed. The current standalone Android diagnostic still uses the previously specified 512 MiB flag. Private song audio remains local.

The unchanged strict direct-Python comparator passed all three synthetic heap-envelope captures together, including repeatability, metrics and boundary checks. The original conditional Java-anchor bridge diagnostic also passed the 256 MiB full-song captures paired with earlier 512 MiB runs; no direct new Python full-song comparison or stage admission is claimed.

## Successful Android Runtime emulator execution

Retry commit 585ecd01f0f26bed94b48830d579152ff547bdb0, workflow run 50303103417, job 155161851076: **all steps completed successfully**. Verified CI artifact 17229306919, ZIP SHA-256 ca8f17f5fc24ecb6bbd39a19d2be0f6e848ee5ab3e77e4f7d141305b47240f3c (11,696 bytes), independently retained. No private audio, APK, or raw PCM in artifact. Runtime evidence: Android 14 / API 34, Android/sdk_phone64_x86_64/emu64x:14/UE1A.230829.036.A1/11228894:userdebug/test-keys, Dalvik 2.1.0 x86_64, QEMU claim 1. DEX JAR SHA-256 3cd84355649d6803dbbdc0acd370fc9395dd4dbe7b7da4fc5c6d62958a58aba6; host JAR a71078fbc2950736da33be691b48bfc06e87622fd5e7fd75e9760847c3c3523c. Archive packaging hashes vary between builds; unchanged protected source blobs and numerical identity remained pinned.

Two complete independent 768137-frame stereo Float64 captures, both candidate hashes exactly match corresponding historical Java anchors and each other. Direct numerical comparison to exact original Python arrays (no fitting, 6,145,096 total sample values compared) passed:

| Profile | Maximum abs error | RMS error | Boundary max error |
|---|---:|---:|---:|
| I | 1.811328864675943e-13 | 4.55850280799334e-14 | 9.486855745421963e-14 |
| K | 4.912736883966318e-13 | 1.2348508371303776e-13 | 1.9537149675841192e-13 |

| Capture | Elapsed ms | Sampled used heap bytes | Max heap bytes |
|---|---:|---:|---:|
| run 1 | 4123 | 122726104 | 536870912 |
| run 2 | 3113 | 128874200 | 536870912 |

Seven independent loudness/gain/estimated peak metrics passed original thresholds, including nonzero shared headroom -2.039015065231289 dB. Cancellation completed and the isolated cancel directory was absent. Strict original ARM64 admission verifier was not weakened: its numerical-only mode was wrapped with separate x86_64 emulator checks, never physical attestation or staging. No production/lab admission, app-process lifecycle or real phone claims. Android memory observations are shell emulator evidence only; not a resource promise for S23 Ultra.

Host desktop GC logs for all five heap envelope runs showed maximum recorded post-GC occupancy 100 MiB and no Full GC pauses, a useful diagnostic separate from sampled allocated-heap high-water marks. The recorded post-GC value is not native RSS, Android heap, an exhaustive live-set estimate or a validated device budget.

Phase 2D intermediate emulator checkpoint completed. Next: physical ARM64 synthetic direct comparison, exact private full-song Python oracle recovery, full-song ARM64 and application-process lab tests, then independent loudness-matched audition. No processing order assumed.
