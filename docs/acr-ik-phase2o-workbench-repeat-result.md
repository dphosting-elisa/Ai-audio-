# Phase 2O — Workbench repeatability on the newer input (22 December 2026 AEST)

Research-only, owner-pasted Samsung Workbench 0.1 report. Parent checkpoint 22d026a07934c4d7c6189e9736d98bc2c82c9c24. Compared using the existing check_workbench_anchor.py at that commit and the earlier receipt in acr-ik-phase2n-samsung-workbench-result.md.

- All 36 non-timing/non-heap audition fields are identical to the earlier owner-pasted full-song report, including WAV, decoded source, Valve I and Hybrid Tape K SHA-256 values, reference/matched loudness and peak estimates, gains and integrity gates.
- Elapsed: 88,511 ms versus 116,587 ms earlier; sampled used heap 203,188,224 bytes versus 203,119,472 bytes earlier (512 MiB limit). Timing and sampled heap are observations, not guaranteed performance.
- Report checker returns **UNBOUND_SOURCE**; decoded input differs from the independently compared older One Step Closer anchor. This is a successful repeated owner-reported capture, not a new independent Python comparison, exact historical replay or direct device attestation.
- No export was requested or reported on the repeat; preserve the earlier Hybrid K export verification as a separate observation.
- Do not ask the owner to repeat this same recording again. Keep the exact older-anchor Workbench check open, or obtain an exact copy of the newer input for a separate independent comparison when convenient. Continue non-dependent isolated DSR/processing-order research without treating this open item as production approval.
- No DSP, Android app, production branch or processing order modified.

Report SHA-256 (UTF-8 as checked): 1d188d9f2c7e94cf1f3cc3684666fc79faa41671eb6d9373d118785013d5e530.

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
elapsedMs=88511
frames=13198080
heapLimitBytes=536870912
rate=48000
referenceLufs=-16.207714130057028
referencePeakDb=-3.8081042264118583
sampledUsedHeapBytes=203188224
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
```
