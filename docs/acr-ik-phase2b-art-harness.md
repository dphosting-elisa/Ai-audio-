# ACR Phase 2B — isolated Android ART validation harness

**Status: harness implemented and desktop-smoke-tested; actual Android ART execution not yet performed.** No APK built or installed. No production caller, UI, mastering, restoration, dehiss, processing order or protected DSP changes. The new files live outside the Android app source tree.

## Protected reference identity

AcrReference.java Git blob 9a6019372f7e520b4dfebb8763f4ac87c34f6e80; AcrCoefficients.java 6b894043c3f538e52a1875730d58f1a9780408da. Both rechecked against GitHub and the locally compiled copies. The original 17 archive checksums were reverified. Java 17 bytecode compiled on OpenJDK 21.0.12.1. NumPy 2.3.5, SciPy 1.17.0, soundfile 0.13.1 and pyloudnorm 0.2.0 generated the independent synthetic oracle, using the unchanged synthetic_reference.py blob 0fcf9079baa12c6452572d4656a8417ad3aee3c5.

## Research-only additions

- AcrArtHarness.java: raw interleaved little-endian stereo Float64 input; source hash checked before and after rendering; bounded disk-backed stores; separate output directory; explicit format admission; minimum 0.4 second and test-only maximum 30 minutes; scratch storage guard; finite input/output checks; atomic completion receipt after both outputs synced and hashed. A receipt signifies rendering completed, not parity. A controlled thread-interrupt probe after the first candidate write verifies cleanup. Abrupt process termination may leave a run directory without a complete receipt: do not reuse it. Input metadata is supplied externally because raw PCM has no header.
- build_art_harness.sh: separately compiles the two exact protected sources, harness and existing comparator using javac --release 17 and Android SDK 34 D8 (min API 29). Creates host class archive and standalone DEX JAR, not an APK. Shell syntax and missing-SDK fail-closed path checked; actual D8 build remains untested in this environment.
- verify_art_capture.py: verifies pinned source and independently generated oracle hashes, seven gain/peak/loudness metrics within 1e-9 dB, file sizes, captured output hashes, distinct captures and repeated byte equality. Uses the existing Phase 2A Java comparator (max and boundary <=1e-10, RMS <=1e-11). By default requires an ARM64 Dalvik VM claim in each receipt, which is not independent attestation. Desktop smoke flag must never be used to claim an Android pass.

## New desktop evidence

Synthetic fixture 768137 frames, includes near-full-scale boundary impulses and nonzero common headroom reduction. Two fresh runs at -Xmx512m reproduced identical raw output hashes. 3,072,548 values compared per paired run; both runs independently passed the host verifier.

| Profile | Max abs error | RMS error | Boundary max error |
|---|---:|---:|---:|
| Valve I | 1.811328864675943e-13 | 4.55850280799334e-14 | 9.486855745421963e-14 |
| Hybrid K | 4.912736883966318e-13 | 1.2348508371303776e-13 | 1.9537149675841192e-13 |

Common gain -2.039015065231289 dB. Candidate raw hashes I 59617c2dc1580523f2d3e4ae8a14c5f47164bcf7a1b12edf82dfa21f7a0a97ec; K bcb88b96877c6c105e391776886dc262dc2f462701be80d635ec3091c15081e0. Render/validation elapsed 3773 and 3422 ms on this desktop only; sampled used heap 532568560 and 532569792 bytes respectively under 536870912 byte limit. These are sampled allocated Java heap including reclaimable objects, not live-set size, native memory, RSS or Android performance. The proximity to the heap limit warrants specific application memory validation. No optimization authorized.

Passed rejection tests: rate 44100; mono; <19200 frames; wrong SHA; wrong byte length; silence; NaN; existing output directory; source/output alias; simulated insufficient free space via requireSpace; controlled cancellation after first candidate write with no remaining scratch directory. Host verifier also rejected these desktop captures when invoked without --desktop-smoke. Historical full-song captures were not rerendered through this new harness during this stage; Phase 2A already covers the original desktop driver. Both original WAVs' raw Float64 identities were computed for future device validation.

## Proposed device procedure (not executed)

On a developer machine with Android SDK 34 build-tools/platform and JDK 17+, run from the repository root:

    bash tools/acr/build_art_harness.sh /absolute/new/acr-build

Generate the public synthetic fixture on the host using the exact pinned Python environment:

    python tools/acr/synthetic_reference.py /absolute/new/fixture

Keep all private music and oracle data off GitHub/CI. For historical fixtures, use the original archived input WAVs and Phase 2A procedure to regenerate the raw source and Python oracle captures, checking the original WAV hashes and the pinned raw hashes in verify_art_capture.py before transferring. Transfer only needed inputs and retrieve results locally.

With the user's consent and an authorized ADB-connected S23 Ultra, verify device identity/Android build/ABI, create a private unique shell test directory, and push acr-art-harness.jar plus one source.f64 into it. Locate dalvikvm64 (or a supported 64-bit dalvikvm executable). If absent or the invocation is unsupported, stop and use a separately approved instrumentation build later. Proposed command pattern, with actual new paths substituted:

    adb shell dalvikvm64 -Xmx512m -cp /data/local/tmp/acr-test/acr-art-harness.jar com.sonicworks.studio.acr.AcrArtHarness /data/local/tmp/acr-test/source.f64 /data/local/tmp/acr-test/run1 48000 2 768137 07a17753fb77d88566fb34febb859dc30e29940f825b947a3b7abe487959e7c3

Repeat in run2 and pull both entire run directories; record ADB device identity/build, DEX digest, logs, exit statuses and resource measurements. Host check (using paths to regenerated trusted oracles and actual captures):

    python tools/acr/verify_art_capture.py synthetic fixture/synth.f64 fixture/synth_py_I.f64 fixture/synth_py_K.f64 run1 run2 --classes /absolute/new/acr-build/host-classes.jar

For 'id' and 'one' use the corresponding frame counts and pinned source hashes in verify_art_capture.py, repeat twice, and run host comparisons for both full songs. Run negative format/length/hash/NaN/silence/storage/alias/cancellation tests on the device; verify the cancellation probe leaves no result directory. Collect physical device RSS/thermal conditions and run-to-run stability independently. Explicitly clean only the created test directory after preserving local results. If the standalone shell test is not practical, a separate experimental Android test APK may be prepared after approval; no requirement to install one now.

## Remaining approval gates

Actual Android ART numeric captures, on-device repeatability, device storage/heap/native memory/thermal behavior, cancellation and lifecycle under the application process, historical PCM24 quantisation and readback, and an independent peak safety check remain outstanding. A standalone ART pass cannot establish app-process memory safety. Phase 2C audition UI must remain isolated with matched source-relative playback gain, exact source/paired output identity, no mastering/dehiss and no processing order assignment. Do not change reference precision, filtering, block boundaries, equations or other sound-affecting operations. No production enablement until numerical, device, resource and listening gates are satisfied.
