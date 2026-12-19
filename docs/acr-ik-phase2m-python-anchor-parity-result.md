# Phase 2M — full-song original Python / native anchor parity, 2026-12-19

Research only. The protected Java source blob IDs still match:
AcrReference.java 9a6019372f7e520b4dfebb8763f4ac87c34f6e80;
AcrCoefficients.java 6b894043c3f538e52a1875730d58f1a9780408da;
AcrArtHarness.java 65ce05c70d48f4639de08f89619510fa895a3923.
Production Studio remains e44a3e84652bd172e71bbd8ba0b1f776cb7f1b45;
no change to production, explicit dehiss, rendering order or protected algorithms.

Recovered ZIP SHA-256 f37a5fc8805463e522120b4ff3796b53c5d260f2413fa309eb8266ca547e381e.
All 17 listed archive checksums passed. Reviewed original scripts, specification,
coefficient manifest, gain records, historical metrics and audio manifest. Restored
both exact historical DSR WAV inputs from their original saved files and verified
their WAV SHA-256 values. NumPy 2.3.5, SciPy 1.17.0, soundfile 0.13.1, pyloudnorm
0.2.0, libsndfile 1.2.2: all pinned versions and every recorded coefficient matched
exactly. OPENBLAS_NUM_THREADS=1. Python 3.12.16 initial, Python 3.13.5 recorded
language-version follow-up for Id Do It All, but earlier historical runtime build
date and CPU details were not guaranteed identical. Original recovered scripts
remained byte-identical. Wrapper git blob 840748a93e84816740ac977528c4b4bd2c421a0c
(after original tests, unchanged).

## Numerical prequantisation parity

Original code executed with only input/path handling and a capture observer after
common gain and before sf.write. No post hoc alignment, gain matching or rounding
to make native error disappear. All metrics use the previously set max absolute,
RMS, boundary max limits 1e-10, 1e-11, 1e-10; +/-64 frames around native block
boundaries. All eight comparisons pass.

| Exact input / placement | Profile | Max abs | RMS | Boundary max | Native evidence |
|---|---|---:|---:|---:|---|
| One Step Closer raw original PCM16 | I | 7.964462422904717e-14 | 7.552621346980882e-15 | 5.011616122096996e-14 | phone Chain Lab anchor |
| One Step Closer raw original PCM16 | K | 1.3058998327153404e-13 | 1.132278820306666e-14 | 5.0334736378943035e-14 | phone Chain Lab anchor |
| Exact widened Master only input | I | 1.0580425424677742e-13 | 1.1219108549755446e-14 | 4.565792188770956e-14 | phone Chain Lab anchor |
| Exact widened Master only input | K | 2.1149748619109232e-13 | 1.8148594303884172e-14 | 8.445674715140683e-14 | phone Chain Lab anchor |
| Historical One Step Closer DSR PCM24 | I | 7.774336729937659e-14 | 7.623338906799504e-15 | 4.2493786267527867e-14 | phone Audition 0.2 repeated anchor |
| Historical One Step Closer DSR PCM24 | K | 1.4079709620418157e-13 | 1.157936042777218e-14 | 1.2012613126444194e-13 | phone Audition 0.2 repeated anchor |
| Historical Id Do It All DSR PCM24 | I | 1.5876189252139739e-13 | 1.7184211968834423e-14 | 7.988054662178001e-14 | desktop only |
| Historical Id Do It All DSR PCM24 | K | 2.998712389512548e-13 | 2.7691634923945604e-14 | 1.1050882431362652e-13 | desktop only |

The source and native candidate hashes for six render outputs are identical to
the previous owner-pasted ARM64 receipts. Their desktop numerical results bind
to the reported device bytes under ordinary SHA-256 collision resistance.
Historical One Step Closer desktop native captures were regenerated with the
unchanged harness and matched both earlier phone runs exactly. The other two
comparisons are desktop only. Raw device output was not retrieved, the comparator
did not execute on Android, and the phone was not independently attested.
Do not relabel this as on-device direct Python comparison. On the tested inputs,
numerical parity of owner-reported native outputs to the reference is established
by identity. The user need not transfer large reference arrays for this evidence.

## Separate historical WAV replay gate

One Step Closer historical PCM24 I and K outputs matched both archived original
WAV SHA-256 values exactly again. For Id Do It All, both prequantisation
comparisons passed but the earlier verified byte-identical archived final WAV
replay did NOT reproduce exact WAV hashes in this runtime.

Downloaded the exact archived outputs and verified both WAV and raw signed
24-bit PCM hashes against the manifest. Actual decoded PCM difference: Valve I
1 of 20,628,480 channel samples by -1 PCM24 LSB (frame 9123663 channel 0);
Tape K 3 of 20,628,480 channel samples by +/-1 PCM24 LSB (frames 3236524 ch1,
6495042 ch1, 6886832 ch0). No metadata-only excuse. Both replayed WAV hashes
AND Python prequantisation hashes were identical in Python 3.12.16 and 3.13.5
rerun with the pinned packages. Changing Python language version did not resolve
the four bit-boundary differences. Cause not isolated; tiny numerical behavior
near PCM24 quantisation boundaries is consistent with findings, not established
as the exact cause. No mutation to match archived files. Previous verified
recovery records remain protected; this new run is not a 4/4 byte-replay pass.
The numerical threshold is separate from and does not override the exact replay
gate. The quantitative deviation is negligible for listening; it is not proof
of exact container or PCM24 reproduction. Preserve both negative receipts.

## Integration readiness decision

Phone-anchored full-song numerical gate PASS for six outputs; desktop numerical
gate PASS for both historical Id profiles. Original DSP is protected. Historical
full replay exactness has a documented outstanding discrepancy (four single-LSB
samples). Device Id historical direct evidence is not yet available. No direct
on-device Python comparator; separate optional on-device validation may be done
if required. Full Chain Lab worker count/source/cleanup validated for the exact
recording; highest sampled phone worker heap was 487572832/536870912 bytes
(~90.8%, ~47 MiB margin). Not a guarantee of maximum live memory or other songs.

Proceed only to isolated standalone general-input ACR audition/export engineering
(Phase 2N), not production insertion. First supported inputs limited to stereo
48 kHz PCM16 or PCM24 WAV, finite, duration within the tested envelope (propose up
to 274.96 s initially) and explicit heap/disk admission, no hidden resampling,
truncation, dithering, processing-order selection or dehiss. Unsupported inputs
must receive a clear refusal. Duration and disk/heap limits are proposed
application guards, not changes to ACR. For every source render the original I/K
pair even if only one output is subsequently selected: common headroom uses both.
Keep source and all raw Float64 captures isolated in hashed private stores with a
complete atomic receipt, audible-position-aware matched-loudness audition from
the existing transport, separate export/read-back/peak diagnostics and source
protection. First implement a clearly labelled experimental 24-bit export and
verify its exact conversion semantics; do not call Android export byte-identical
to historical libsndfile unless separately demonstrated. Do not install over
SonicWorks Studio, apply dBTP limiting silently, or choose a default chain order.
One route can be used for actual listening rather than the ten-worker matrix.
No new owner APK or large download is required to finish this Phase 2M report.

Comparator controls: exact match, changed block boundary, wrong hash, nonfinite
sample, wrong length rejected as appropriate (1 test containing five controls).
No private WAV or raw PCM included in the Git evidence.
