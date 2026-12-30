# Research 17 — Consolidated candidate readiness (30 December 2026)

Base: Research 16 commit `80c86b00d7f0ab3c468f938937a7a2c7d51f7cf0`, consolidated gate run 52719917549 PASS. Separate package `com.sonicworks.studio.research`, version 1.3.0-research17 (code 88). Production Studio and all protected ACR, DSR and reference EQ processing remain unchanged.

## One source identity clarification

The Workbench import reported by Dennis for One Step Closer has WAV SHA-256 `52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a`. The listening-approved exact One Step Closer EQ reference in `RefinementRecipes` is bound to `476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7`. Those are different files. The import screen now states whether the exact AAR recipe matches the actual imported WAV. With a mismatch, the available guided EQ is explicitly an experimental trial. Filename and duration do not establish identity. ACR protected processing has its own existing admission checks; this notice does not alter it.

## Consolidated phone-test scope

Retain the five-way named, loudness-matched order audition and verified selected full-track 24-bit WAV export from Research 16. For a later one-install Samsung test, use the existing phone recording, preserve its displayed full source SHA, compare Original, AAR guided, Hybrid Tape K and both orders briefly with earbuds, then export only a chosen route if it sounds better. Do not label the guided EQ as the previously approved source-bound recipe. The blind comparison can be used separately; explicitly select the desired named route before export.

Technical limits: Android emulator Research 16 tested a 12-second synthetic source, not a 274.96-second phone order render. The earlier Workbench phone full-song ACR result applies to the isolated ACR pair, not this combined app. The app's order path demands private free space of at least `72 × frames + 128 MiB` before rendering and separately verifies source/destination hashes, PCM24 quantization and scratch cleanup. At 13,198,080 frames the up-front order check is about 1.01 GiB; actual temporary and output use depend on route and provider. The EQ proposal currently reads the entire stereo Float32 source into one Java array (about 100.7 MiB for that recording) and uses the existing heap admission check; no physical-Samsung combined-order heap peak is claimed. If admission fails, the recording remains unchanged. No production integration or automatic recommendation is approved.

Signing and mobile delivery remain deferred per Dennis's preference. A runner-only debug compile establishes source readiness but is not a stable signed phone delivery. The next device action should be a single consolidated Research installation once stable signing/delivery is settled for that candidate. No upload of the large recording is required.

## Gate

Research 17 CI checks the exact four-file diff from Research 16, the protected-source Gradle pin, complete JVM regression suite, Android compilation, separate package/version and runner-only APK SHA/size. It does not rerun the expensive emulator export already verified on the unchanged processing implementation. Fill in run evidence after gate.
