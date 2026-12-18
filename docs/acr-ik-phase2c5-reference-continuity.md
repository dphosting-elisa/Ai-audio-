# ACR Phase 2C.5 — reference continuity and conditional bridge research

Date: 2026-12-18. No production enablement, no processing-order decision, no APK packaging or installation. Existing SonicWorks mastering/restoration/dehiss and all protected ACR DSP operations unchanged.

## Recovery search

Targeted Library search and prior-chat context located the original recovery ZIP and archived PCM24 recordings, not the exact historical pre-quantization Python Float64 files. Earlier scratch files are unavailable following workspace maintenance. The original ZIP SHA-256 and all 17 member checksums passed again. Both original source WAV SHA-256 and exact decoded stereo little-endian raw source SHA-256 values match Phase 2A pins. No source, archive or pin was rewritten. The historical four byte-identical Python WAV replays remain valid evidence; the later host replay discrepancy in Phase 2C.4 remains recorded as such.

## Synthetic runtime probe

New tool `tools/acr/probe_reference_runtime.py` checks immutable synthetic generator and fixture verifier Git blobs; it runs the generator without DSP edits and compares each raw SHA-256 against the original pins. It records Python/package versions, machine/CPU features, numerical extension binary digests and explicit runtime environment overrides. It only copies generated raw files to a new private recovery directory if all three pinned identities match. No private audio is required. No trust manifest, staging permission or Android/production claim is produced.

On x86_64 OpenJDK/Linux environment, Python 3.12.16, NumPy 2.3.5, SciPy 1.17.0, pyloudnorm 0.2.0; hardware AVX2/FMA3 available, AVX512 unavailable. OpenBLAS and OMP thread counts set to one. Eight runtime cases executed successfully, all with exact synthetic input SHA-256; no original Python I/K pair was recovered:

- Default / Haswell / Sandybridge / Nehalem / Core2: I 63aa631a8cea28c8b84da6eb3c18e40a63fb398be40ba5934bcf88301d3b1945, K 458f009ea77ac5f4b03356e3795427de2bcffaa12fd97c161e03c80789cb1429.
- AVX-family dispatch disabled / with Sandybridge / with Core2: I 655a7d1ef363616c6ef9bfadd6ad279ea1a18b59757d56e508a45031080afcc3, K 6678b90362e106de254279607daa4e1491ee30d67fb2985f4e8854e9102b6e4e.

None are substitute oracles. Runtime dispatch affects these bit patterns; the exact former host configuration is not established. An unmatched hash exits 2, with a report and no recovered audio directory. Probe is bounded and skips unsupported forced x86 kernels. Full original Python recovery remains unresolved.

## Exact historical Java anchors recovered

The original Java images were rerendered from exact pinned raw sources with protected blobs AcrReference 9a6019372f7e520b4dfebb8763f4ac87c34f6e80, AcrCoefficients 6b894043c3f538e52a1875730d58f1a9780408da, desktop harness 6953ee94bb26016492e3ba350566dc6405598a90 and ART research harness 65ce05c70d48f4639de08f89619510fa895a3923. Java comparator 478bd9ba4cf2c38816731e7db87c7cf4627e10c3 unchanged. The local OpenJDK 21.0.13.1 runtime includes jdk.compiler but lacks javac executable and ct.sym for --release 17; host-only compilation used `java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17`. This is NOT Android SDK or DEX build equivalence. Full-song input decoding was lossless signed PCM24 / 2^23, directly hash-verified. New outputs exactly match all six historical Java hashes from Phase 2A/2B:

| Fixture | I anchor SHA-256 | K anchor SHA-256 |
|---|---|---|
| synthetic | 59617c2dc1580523f2d3e4ae8a14c5f47164bcf7a1b12edf82dfa21f7a0a97ec | bcb88b96877c6c105e391776886dc262dc2f462701be80d635ec3091c15081e0 |
| id | 825f48dd70b73411a97ef8601066c66c396c23c9f56931ced3e1a247543b333c | a1cad9b485747708d79f66d072ff3866e9641e56c306ebdac1141cbf4701cc03 |
| one | bdfba7bd3afb9d4bdf51b788f27ce0c11a23542ed842f534e83e9cf58186520b | 92c9c6681cbe52cf60fd0bf94c38a4ff6085a388f07c47151b0964f21aabe96f |

Two further independent complete desktop harness runs per fixture: all 12 candidate arrays reproduced their exact respective anchors. 194,243,656 sample values compared over two repeated runs of the three fixtures; max/RMS/boundary error vs anchor all zero. Complete receipts, all seven gain/peak/loudness metrics, source and output hashes, repeatability, resource fields checked. (Desktop claim explicitly required; not physical ART.)

| Fixture | Frames | Run elapsed ms | Peak sampled used Java heap bytes (out of 536,870,912) |
|---|---:|---|---|
| synthetic | 768137 | 4086, 4220 | 529640144, 533832880 |
| id | 10314240 | 38664, 37998 | 513747656, 528454336 |
| one | 13198080 | 47302, 47863 | 527375592, 528432016 |

Parallel runs on this host are NOT device timing benchmarks; heap includes reclaimable allocated objects, not live-set/RSS. Heap headroom on Android still a serious unresolved gate. Independent direct comparison to today's regenerated synthetic Python arrays (not original pinned oracle) also passed the unchanged comparator: I maximum 2.015054789694659e-13, RMS 4.604055352979709e-14, boundary 9.975353876257032e-14; K maximum 5.253575352526241e-13, RMS 1.225469236355014e-13, boundary 1.5382140006181544e-13. These are auxiliary cross-environment diagnostics only.

## Separate conditional bridge research (not admitted to lab)

New tool `tools/acr/assess_reference_bridge.py`. It pins the old fixture verifier and both historical evidence reports; it neither modifies their pins nor makes TRUSTED.properties. The original strict direct-Python verifier and staging tool remain unchanged.

Let P be the historical independent Python array, J the historical Java array whose exact SHA-256 is reproduced, and A a candidate's new Float64 array. From Phase 2A/2B, the recorded maximum abs(J-P) for each complete array is below 5e-13 (largest 4.912736883966318e-13). Assuming the recorded comparisons and SHA identities are correct, conservatively reserve 1e-12 for this historical maximum (rounding up by more than a factor of two). The tool checks direct per-sample max abs(A-J) with no alignment or gain fitting, and requires an upward-rounded maximum no larger than 8e-12. The triangle inequality gives max abs(A-P) <= max abs(A-J)+1e-12 <= 9e-12 (upward-rounded); RMS and boundary max cannot exceed the maximum. This is tighter than the existing 1e-10 maximum/boundary and 1e-11 RMS limits, not a relaxation. This is conditional evidence relying on prior measurements and hash identity, not recovery of P or a new direct comparison. A future candidate can only receive a diagnostic bound. It cannot unlock the strict staging tool, even if under the bound. A formally reviewed decision is required before any alternate evidence policy is adopted, and physical Android, resource, peak, readback and listening gates must still hold.

Both complete repeated desktop captures passed the bridge diagnostic for all three fixtures, upper bound 1.0000000000000002e-12 each (conservative reserve; actual anchor difference was exactly zero). 12/12 new artificial-fixture tests passed, covering exact, small-error and tighter-than-original-budget cases, incorrect anchor/source/receipt, repeat mismatch, alias, duplicate run, nonfinite sample, boundary, and desktop rejection as Android. The bridge requires exactly two distinct runs and exact anchor hashes, verifies direct capture hashes with streamed reads, and produces no trust marker or audio output. No user recordings or raw audio committed.

## Reproducible next steps

With actual SDK and JDK, build the existing CLI DEX harness using the documented Phase 2B procedure. Before physical validation, rebuild the desktop Java anchors privately using the pinned sources and original raw source SHA identities; historical desktop renderer command is `java -Xmx512m -cp <classes> com.sonicworks.studio.acr.AcrDesktop source.f64 valve.f64 tape.f64`. The synthetic original Java pair is reproducible via the harness. Record each exact anchor hash; refuse any non-matching anchor. Never fabricate old Python arrays from PCM24.

To perform continuity diagnostics only:
```bash
python tools/acr/assess_reference_bridge.py id \
  /private/source.f64 /private/historical_java_I.f64 /private/historical_java_K.f64 \
  /private/run1 /private/run2
```
Default requires recorded ARM64 Dalvik VM claim; physical origin is independently verified, not attested by the receipt. Use --desktop-smoke only with desktop tests. Output does not permit staging. Exact original Python oracle recovery remains the primary strict route. Firmware/device access and consent are outstanding; no device transfer requested or done. Audition laboratory and production remain gated, and no existing app processing order has been assumed.
