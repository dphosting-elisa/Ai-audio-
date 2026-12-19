# Phase 2L — owner phone synthetic and full-song receipts (2026-12-19)

Follow-up to the archived emulator result, which remains unchanged. Owner pasted the reports from the installed Chain Lab 0.1. Device self-reported Samsung SM-S918B, Android 17 SDK 37, Dalvik aarch64; physicalDeviceAttested=false. No raw device PCM was independently retrieved or attested.

Synthetic matrix: 768137 frames stereo at 48000 Hz, 52622 ms. Every expected/observed SHA-256 matches; distinct ten worker PIDs, source unchanged and scratch cleanup passed. Initial original-file admission refusal ("Not the pinned original WAV") cleaned scratch; no DSP admission. Subsequent full-song matrix on the pinned original PCM16 One Step Closer, 13198080 frames (274.96 seconds), 781597 ms: seven of seven Float64 anchor hashes matched the previously established desktop native captures exactly. All ten disposable workers completed, source remained unchanged, scratch cleanup PASS. Three master runs each reported zero clips and one of four corrective stages accepted, high-frequency 10000 Hz; integrated restoration retained selected source PCM. No explicit dehiss.

Highest sampled worker memory 487572832 of 536870912 bytes (~464.985 MiB of 512 MiB, ~90.8%; ~47 MiB sampled margin). This is not a measured worst-case or guaranteed admission for other songs. No changes to protected DSP, no production approval, no processing order chosen. Final loudness spread 0.000179933673104 LU. Peak differences are diagnostic, not proof of preferred sound.

Direct historical Python comparison on the physical ARM64 runtime remains outstanding (receipt explicitly says false). Existing desktop original Python evidence, earlier synthetic numerical comparison, and long native hash validation are distinct evidence. Further research: compare full-song protected ACR numerically against original Python on Android; establish memory headroom and order preference; evaluate explicit verified dehiss separately. Do not modify production Studio or infer preferred order from peak values alone.

Structured owner report transcription: docs/acr-validation-evidence/phase2l-owner-phone-receipts.json. No audio uploaded.
