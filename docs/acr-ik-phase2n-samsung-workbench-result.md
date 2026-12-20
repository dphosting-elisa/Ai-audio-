# Phase 2N — Samsung full-song workbench evidence

20 December 2026 AEST. User-provided app reports; no independent physical-device attestation, source WAV or exported WAV bytes received for this recording. Workbench 0.1, source commit d050ef3c66fc2aca118fff8302d5e8bbac9b3064. APK identity previously documented in acr-ik-phase2n-workbench-result.md.

## Reported phone synthetic gate

Samsung SM-S918B, Android 17 SDK 37, Dalvik 2.1.0, aarch64. physicalDeviceAttested=false.
deviceChecks=PASS; syntheticAnchorHashes=PASS; auditionAdmission=PASS.
768137 frames, stereo 48000 Hz PCM16. elapsedMs=7183; heapLimitBytes=536870912; sampledUsedHeapBytes=165063536.
import.wavSha256=8dbd5274ee1ec3826859b8044c0a3227bf0f2d304b8c1816f3226089828aa44d
sourceSha256=654d540fb1fc3437ada1c6774c9b08d07e9f232299081155d009edb278463781
valveSha256=74445c19eccaeaae5bb0ff053ce6e35f1b9e4eaf438b9de02887114614f0f4a3
tapeSha256=e4b2fd63d7370e3bb77a3310ec851a6e53a822d3552e88acf519e888eded21e5
All exact previously pinned Java synthetic identities match. No new Python parity claim.

## Reported full-song audition and export
Scope: unrestricted WAV capture integrity; not independent Python parity. Track title not supplied. Never equate with a historical fixture by duration alone.

```
SonicWorks ACR Workbench 0.1
manufacturer=samsung
model=SM-S918B
android=17
sdk=37
vm=Dalvik
arch=aarch64
physicalDeviceAttested=false
deviceChecks=PASS
syntheticAnchorHashes=PASS

--- Audition ---
SonicWorks ACR Workbench 0.1
manufacturer=samsung
model=SM-S918B
android=17
sdk=37
vm=Dalvik
arch=aarch64
physicalDeviceAttested=false
scope=unrestricted WAV capture integrity; not independent Python parity
import.bits=16
import.wavSha256=52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a
arch=aarch64
channels=2
commonGainDb=0.0
elapsedMs=116587
frames=13198080
heapLimitBytes=536870912
rate=48000
referenceLufs=-16.207714130057028
referencePeakDb=-3.8081042264118583
sampledUsedHeapBytes=203119472
sourceSha256=348e726090fe2a54d52da313599c6bf2bb8c003a095690cff3a88f6a067355a8
tapeGainDb=0.5511686364684785
tapeMatchedPeakDb=-4.950208183859299
tapeSha256=8b66b2aece885b08744fba7dd10f28189617dd5856b67e36c52ff202ca99d425
valveGainDb=0.2249177102745783
valveMatchedPeakDb=-4.68548597492432
valveSha256=687e05de8dfd742c513e589e8b93d1e42b76299c15f50cfcad8907600c9692df
vm=Dalvik
vmVersion=2.1.0
captureIntegrity=PASS
sourceSnapshotUnchanged=true
syntheticAnchorHashes=not-applicable
auditionAdmission=PASS
originalLufs=-16.207714130057028
valveLufs=-16.207714130057028
tapeLufs=-16.207714130057024
originalPeakEstimateDb=-3.8081042264118583
valvePeakEstimateDb=-4.68548597492432
tapePeakEstimateDb=-4.950208183859299
productionApproved=false

--- Export ---
export.profile=HYBRID_K
export.f64Sha256=8b66b2aece885b08744fba7dd10f28189617dd5856b67e36c52ff202ca99d425
export.wavSha256=f3a9d3ad7bc5a38b066dafb6b188c86b49ca8b261caa217bcb749cbc6ccb3c63
export.frames=13198080
export.bits=24
export.quantisation=nearest-even; no dither; no clamp
export.maxAbsError=5.9604641611255005E-8
export.lufs=-16.207714129589196
export.referencePeakEstimateDb=-4.950208284642582
export.localReadback=PASS
export.destinationReadback=PASS
exportVerification=PASS
productionApproved=false
```

## Interpretation and limits
- 274.96 s, exactly the current admitted upper duration limit. Paired render 116.587 s (2.36x track duration per elapsed render second), sampled used heap 193.71 MiB (37.83% limit; not total process RSS or continuous memory peak).
- Export candidate Float64 SHA matches the audition Tape candidate. Both destination and local readback PASS, frame count retained.
- Max absolute PCM24 error 5.9604641611255005e-8 <= half LSB 5.960464477539063e-8. Export minus audition Tape loudness approx +4.68e-10 LU; reference peak-estimate change approx -1.01e-7 dB. Independent certified true-peak measurement not claimed.
- Reported full-length generic PCM16 import/pair/audition/Hybrid K 24-bit export pipeline passes on user's reported Samsung runtime. Generic PCM24 phone import and full-song Valve phone export not yet reported; both export profiles had desktop readback and generic PCM24/Valve SAF passed on emulator. No inference of listening preference from export selection.
- Independent new-recording Python Float64 parity not established: exact imported WAV (matching container/PCM hashes) and separate reference comparison needed. Current APK exports PCM24, not Android Float64 candidate arrays. A direct prequantisation comparison needs a separate controlled capture or comparator; do not substitute 24-bit WAV comparison or dynamic receipt hashes for it.
- No changes to protected DSP, Studio, restoration or dehiss; no production approval or processing-order selection.
