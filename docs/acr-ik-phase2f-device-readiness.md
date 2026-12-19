# ACR Phase 2F — physical-device validation readiness

19 December 2026 (Australia/Brisbane). Protected original ACR I/K reference, Java port, mastering, restoration, dehiss, existing lab and all original comparator/staging thresholds unchanged. No APK built or installed; no physical device contacted, no production enablement, no processing order decision.

## Completed evidence

- Historical four original Python WAV replays byte-identical. Phase 2A full-song desktop prequant Float64 comparisons recorded; six Java anchors exactly recovered. Current exact original historical full-song raw Python arrays still need reacquisition privately for new direct device measurements.
- Exact original synthetic raw Python arrays recovered and archived; repeat desktop and x86_64 Android 14 standalone ART numerical/cancellation tests passed.
- Full-duration fresh synthetic Android x86_64 214.88/274.96-second direct Float64 tests at 256 and 512 MiB: all 188,098,560 values passed original numerical thresholds; repeated candidate hashes byte-identical across heap sizes, cancellation passed. These are synthetic, not historical music/ARM64.
- Read-only desktop audition session: complete real-song source/I/K playback sample continuity with matched loudness, blind/reveal and boundary checks; 141,073,920 full-song sample values matched expected Float32 results. No live Android AudioTrack or listening test claimed.
- Independent peak estimate and host temporary PCM24 readback completed for synthetic, I'd Do It All and One Step Closer on exact historical Java anchors. Phase 2F resolved One Step Closer aggregate timeout by parallelizing **independent profile invocations** of the unchanged audit function; no new audio or threshold changes. Seven new audit receipt tests passed. Verification records retained privately.

## New historical physical capture runner

tools/acr_device_validation/capture_s23_historical.py extends experimental orchestration only, outside app/production sources. Original synthetic runner, strict verifier, comparator and DSP remain unchanged. Eleven mock-device control-flow tests passed; actual device execution NOT performed.

Explicit authorized Galaxy S23 Ultra ARM64 ADB and same-device-as-synthetic confirmation required. Requires prior successful physical synthetic capture report (not x86 emulator or desktop; runtime/identity claims not attestation). Requires independently acquired exact original historical Python source/I/K hashes in unchanged verifier before even initializing ADB; fresh synthetic arrays, current mismatching Python replay, historical Java anchors, quantized WAVs or conditional bridge cannot stand in. Requires same previously verified DEX and host JAR hashes, matching device model/ABI/SDK/build fingerprint, no emulator property claim, scratch budget, unique new private output. Explicit operator confirmation of same physical device needed because prior report contains runtime claims, not hardware attestation. Source and harness only transferred locally over authorized ADB, Python oracles remain on host. Two complete full-song shell captures at existing 512 MiB research heap flag, exact transfer and candidate hashes, complete receipts, cancellation, unchanged strict direct-Python verifier (never --desktop-smoke). Bounded 300-second render/cancel, 180-second transfer and 240-second verifier per process; on failure retained evidence and no broad clean-up. Success-only optional removal of exact newly created device scratch directory. No trust marker, production approval or app processing order.

## Practical order for physical testing

1. User approves physical hardware access; computer with authorized USB debugging, ADB, Python and Java. Use saved exact synthetic oracle ZIP and standalone CLI DEX/host JAR kit. No new APK required for shell test if Dalvik executable is available; if unsupported, stop.
2. First run existing capture_s23_synthetic.py with explicit consent and separately verified artifact hashes per Phase 2C.6. This is a small synthetic fixture; phone not yet accessible here. Preserve CAPTURE_REPORT.json and raw captures outside Git.
3. Recover exact full-song Python arrays on a compatible private environment via recover_full_oracles_private.py (first exact synthetic runtime prerequisite; original ZIP and WAVs pinned). No private recordings on general CI. Current host fails this exact recovery due to runtime numerical difference; do not substitute or redesign.
4. For each full song, run historical capture using exact recovered files and the previous physical synthetic report. Example (replace paths with actual verified local files):

    python tools/acr_device_validation/capture_s23_historical.py id \
      --serial DEVICE_SERIAL --confirm-authorized-physical-device --confirm-same-device-as-synthetic \
      --source /private/id/source.f64 --oracle-i /private/id/Valve_I_py.f64 \
      --oracle-k /private/id/Tape_Hybrid_K_py.f64 --dex /private/acr-art-harness.jar \
      --dex-sha CI_RECORDED_DEX_SHA256 --host-jar /private/host-classes.jar \
      --host-jar-sha CI_RECORDED_HOST_SHA256 --synthetic-report /private/s23-synthetic/CAPTURE_REPORT.json \
      --output /private/new-id-s23 --cleanup

Repeat with fixture one, corresponding files and distinct new private output. No APK or app settings changed. A numerical pass does not authorize staging, application-process playback/date/resource testing or production.

5. Strict separate host safety/admission (including actual physical-capture provenance), then separate lab application-process lifecycle/AudioTrack/memory/thermal/listening tests. If shell route unavailable or computer not available, an isolated experimental validation APK is an alternative **only after user approval**. Do not integrate with mastering/restoration/dehiss or set order until separate research and explicit production decision.

Current remaining blockers are genuine hardware access and exact private historical raw Python recovery, not more desktop synthetic runs. The original sound and existing SonicWorks functionality are protected.
