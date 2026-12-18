# ACR Phase 2C.4 — fail-closed private staging and host replay provenance

Date: 2026-12-18. Research only. Do not enable ACR in SonicWorks, change chain order, or replace existing mastering, restoration, dehiss or export. Do not install any APK on the basis of this report.

## Implemented

`tools/acr/stage_audition_capture.py` stages a private laboratory capture only after both existing gates succeed. It pins the protected core, coefficients, Float64 comparator, ART-receipt validator and independent peak/PCM24 audit. It compiles the pinned comparator from fresh private source copies (JDK 17+ required). No caller-supplied classpath is used. It takes exactly two independent completed runs, the original Float64 source and the two pinned Python oracle files. All seven raw files and both receipts are privately snapshotted, without accepting symlinks, aliases, changed sizes, concurrent modification detected during copy, or existing destinations. The working snapshots are rehashed before publishing. The original files are never rewritten.

- Existing numerical validator checks exact trusted source/oracle hashes, runtime claim, all sample values without alignment or quantization, boundary errors, RMS/maximum error, full-song gain metrics and byte-identical repeated outputs.
- Independent 16x peak estimate and temporary PCM24 conversion/readback apply common recorded headroom only to the original audition variant; candidate audio is not altered.
- Explicit operator confirmation of physical capture origin is required to publish `TRUSTED.properties`. A receipt's VM/architecture claim and operator confirmation are not hardware attestation. `--desktop-smoke` cannot publish any manifest or bundle, even on success.
- Stage outside the Git checkout. New destination basename must be `acr-capture`. Private scratch needs approximately seven times one raw stereo Float64 file size plus one temporary PCM24 file and 64 MiB reserve. Only source, first completed paired run, validation JSON and final trust manifest survive successful publication. Trust marker appears last. A process forcibly killed before the marker may leave an incomplete directory: do not use it; delete it manually before a fresh attempt.
- Lab admission still performs its own peak, gain, format, finite-sample and 0.05 LU loudness comparison checks. Physical playback, timing, memory, thermal and route/lifecycle testing remain separate.

Example on an authorized development host with previously obtained actual S23 Ultra captures:

```bash
python tools/acr/stage_audition_capture.py id \
  /private/source.f64 /private/oracle_I.f64 /private/oracle_K.f64 \
  /private/art-run-1 /private/art-run-2 /private/ready/acr-capture \
  --confirm-private-art-capture
```

Use fixture `synthetic`, `id`, or `one` as appropriate. Run outside audio playback. No upload, ADB connection, install, or transfer to Android is performed by this command. Do not add private recordings or capture bundles to Git. Never manually create a trust manifest to bypass a rejection.

## Verification

Local `python -m unittest -v test_stage_audition_capture.py`: 13/13 passed. Control-flow tests use temporary artificial fixtures and mock the numerical gate; the success/desktop and excessive-peak cases exercise the real independent PCM24/peak audit. These tests do not establish ART parity. Actual CLI independently rejected the current host's regenerated synthetic oracle before any comparator or trust publication (exit 2, no output directory). Current workspace has JRE 21 but not javac or connected Android/ADB. Existing desktop numerical evidence and Android build-only CI remain separate.

Research CI run 50219381747: protected blob checks, existing Java session/transport regression checks, all staging tests and CLI DEX compilation passed. Final standalone lab compile was blocked before Java compilation by Maven Central HTTP 429 while resolving unchanged dependencies. The earlier Phase 2C.3 successful lab compile remains applicable to the unchanged Activity; latest workflow as a whole is not green. First workflow attempt also had an unavailable Python 3.13.5 runner image; changed only the non-oracle control-flow CI setup to available Python 3.13 patch version. No reference pin or protected algorithm change. Do not repeatedly retry Maven while rate limited.

## Replay reproducibility finding (do not change the pins)

The recovery ZIP SHA-256 was f37a5fc8805463e522120b4ff3796b53c5d260f2413fa309eb8266ca547e381e. All 17 archive checksums passed; all six archived input/output WAV checksums verified. Protected Java blobs still matched. Both original Python scripts ran in private copies with only working directory and raw pre-quantization capture logging added. Archived WAVs were compared using signed interleaved PCM24 readback with no alignment adjustment.

| Trial | Full WAV byte identity | Individual sample differences | Maximum difference (24-bit LSB) |
|---|---|---:|---:|
| I'd Do It All — I | No | 1 | 1 |
| I'd Do It All — K | No | 3 | 1 |
| One Step Closer — I | Yes | 0 | 0 |
| One Step Closer — K | Yes | 0 | 0 |

94,049,280 sample values; only four differ, all by one LSB. This is a diagnostic replay of the unchanged original algorithm on the new host, **not** another verified byte-identical replay for all four recordings and not a full prequantized comparison against the earlier oracle. The archived successful all-four byte-identical replay remains historical evidence; the recovered originals and their checksums are unchanged.

NumPy 2.3.5, SciPy 1.17.0, soundfile 0.13.1, pyloudnorm 0.2.0, Python 3.12.16 then separate Python 3.13.5 (GCC 14.2.0, OPENBLAS_NUM_THREADS=1). Current x86_64 host supports AVX2/FMA3 but not AVX512. Both 48 kHz SOS arrays and both 8x/4x FIR arrays freshly generated by SciPy match every archived coefficient exactly. Synthetic source and both full-song Float64 source hashes match the pinned fixtures. Synthetic outputs in both Python environments are identical to each other but not to prior pinned I/K hashes. Disabling AVX2/FMA3/AVX dispatch in diagnostic synthetic runs yielded another pair of hashes, still not the original pinned hashes. Cause of the historical vs current floating-point variation not conclusively established; do not modify DSP to force a hash.

Current diagnostic raw output hashes (not new oracles; never substitute these for the existing pinned hashes):
- synthetic I `63aa631a8cea28c8b84da6eb3c18e40a63fb398be40ba5934bcf88301d3b1945`; K `458f009ea77ac5f4b03356e3795427de2bcffaa12fd97c161e03c80789cb1429`.
- id I `179446afcb9a8ead4d00cfa69cc0e9623258f313b0489e265f9627286cf6c46f`; K `2e3e1b62bd7aa19edfe56123b01aab1fa46e1d0d0d79f82e46b7d3d7bbf95671`.
- one I `7d37a519755ec61b2123712444f4c350a5cea7dedda8780e395c89f67a0531c8`; K `21d8a51a116c03b3e5e71db19dc5d9d870a26ec481dc846befff20e6ad8cc689`.

The pinned raw oracle files from the earlier run were not found in the current workspace or by targeted Library title search. An SHA-256 hash cannot reconstruct missing Float64 bytes; a 24-bit historical WAV cannot reconstruct prequantized Float64. The next priority is to recover the exact pinned raw oracle files privately from the earlier execution environment (or reproduce *their exact recorded hashes* in a matching runtime), then preserve a private verified checkpoint. Do not loosen the gate, redefine the original reference or publish a trust manifest merely because the WAV differences are small. If recovery cannot succeed, any alternative cross-environment validation strategy must be explicitly reviewed as separate research with the historical reference held fixed.

## Independent host-only peak/readback

I'd Do It All new-host diagnostic replay, not pinned ART capture; all variants passed -1.0 dB estimated peak and one-LSB temporary PCM24 readback gate:

| Variant | 16x peak estimate (dBFS) | Readback 16x peak estimate (dBFS) | Conversion max error (LSB) |
|---|---:|---:|---:|
| Original | -1.087722164 | -1.087722164 | 0 |
| Valve I | -2.599357499 | -2.599357488 | 0.998046785 |
| Hybrid K | -2.924171588 | -2.924172546 | 0.998046820 |

One Step Closer independent host diagnostic audit also passed in all three variants:

| Variant | 16x peak estimate (dBFS) | Readback 16x peak estimate (dBFS) | Conversion max error (LSB) |
|---|---:|---:|---:|
| Original | -3.586332108 | -3.586332108 | 0 |
| Valve I | -4.536947190 | -4.536946398 | 0.998046817 |
| Hybrid K | -4.805275502 | -4.805274574 | 0.998046869 |

Both full-song host audits exited 0, all six variant checks passed; the closest approach to the -1.0 dB safety threshold was I'd Do It All original at -1.087722164 dBFS. No Android capture, real playback or export test has been completed. These are independent numerical estimates, not certified BS.1770 true peak or Android export validation.

## Remaining release gates

Recover and verify pinned Float64 oracle bytes; independently validate S23 Ultra ART synthetic and each full-song pair with two runs, no alignment corrections; memory, thermal, resource, routing and native transport tests; independent peak and PCM24 readback for all physical captures; controlled matched-loudness listening, then separate processing-order experiments. No production enablement or app change currently authorized.
