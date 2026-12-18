# ACR Phase 2C.6 — exact synthetic oracle recovery and device preflight

18 December 2026. Protected DSP, production processing and ACR chain placement unchanged. No APK built or installed.

## Exact synthetic reference recovered

Research CI run 50297180721, job 155141763621, artifact 17226383834, recovered the three original pinned Float64 streams byte-for-byte. Runtime: x86_64, AVX512F available, Python 3.13.18, NumPy 2.3.5, SciPy 1.17.0, pyloudnorm 0.2.0. AVX512 is a useful reproducibility clue, not a proved causal explanation. Artifact ZIP SHA-256 independently verified: 6a6136936553adeb115fba9a31a4c6c042e13bf0463e4a2a9cfe03c36b4a7bcd. Separately retained outside the repository; only synthetic audio went to CI.

Each stream is 768137 stereo frames at 48000 Hz, little-endian Float64, 12290192 bytes.

| Stream | Exact historical SHA-256 |
|---|---|
| source | 07a17753fb77d88566fb34febb859dc30e29940f825b947a3b7abe487959e7c3 |
| Python I | 7f3e1f5612bf76cf4755a2783c7359201b66b38cf0491600e77501bda457560b |
| Python K | ff6ec97a61dd49c2472ab94ae78ad99acba9d7438f8d4a608c0044f77a54a174 |

Independent check of each extracted hash, then running the unchanged strict verifier against both complete desktop captures from Phase 2C.5, reproduced the original Phase 2B results. No alignment correction, reference substitution or threshold change.

| Mode | Maximum absolute error | RMS error | Boundary maximum |
|---|---:|---:|---:|
| I | 1.811328864675943e-13 | 4.55850280799334e-14 | 9.486855745421963e-14 |
| K | 4.912736883966318e-13 | 1.2348508371303776e-13 | 1.9537149675841192e-13 |

Both runs passed, with exact repeatability. Desktop results are not physical Android evidence. Original strict verifier and stage admission rules remain unchanged. Earlier CI protected blobs, Java regressions, Python staging/bridge tests, and DEX compilation passed; independent laboratory Java compilation was blocked by a Maven HTTP 429 dependency fetch in that run, despite having passed earlier. No dependency redesign indicated.

## Full-song exact reference recovery (offline)

New research-only `tools/acr/recover_full_oracles_private.py` checks original recovery ZIP and its 17 archived member hashes, exact dependency versions, and pinned synthetic generator/verifier. It refuses to replay private source WAVs unless the synthetic pair matches the original exact raw hashes on that same host. On success it creates a temporary copy of the original Python script with three narrowly scoped I/O-only edits (directory path, decoded Float64 source capture, final loudness-matched Float64 capture before quantisation). It checks the historical source WAV, exact source/I/K Float64 hashes, both original quantised WAV hashes and unchanged input; only exact outputs are retained. No upload, no reference substitution, no trust markers. Four regression tests passed. The actual local attempt stopped at the synthetic prerequisite (nonmatching local CPU/runtime); **neither full-song Python Float64 pair has been recovered yet**. Use a private compatible host, never upload the user's recordings to general CI.

Example (one original recording at a time, inputs and outputs outside Git):
```bash
python tools/acr/recover_full_oracles_private.py id /private/original.zip /private/inputs /private/recovered-id
python tools/acr/recover_full_oracles_private.py one /private/original.zip /private/inputs /private/recovered-one
```

## Standalone physical-device preflight

New `tools/acr/capture_s23_synthetic.py` requires a physically authorized S23 Ultra via host ADB, explicit serial and explicit consent flag. It checks pinned synthetic hashes, independently recorded DEX and host JAR SHA-256 values, device model/ABI/SDK claims, online state, available scratch space and Dalvik shell executable. Runtime claims do not constitute attestation. No APK, root, application data, settings change or private recordings are involved. It creates only a unique test directory in /data/local/tmp, transfers and hash-checks two files, captures two complete synthetic runs with the existing unchanged harness, checks receipts and results, tests cancellation, and runs the original strict direct-Python numerical gate on the host. Captures are outside Git. Optional success-only cleanup is restricted to that newly created directory; failure retains evidence and stops. Host timeout may leave the isolated process running; no broad process termination is attempted. Eleven mock-device/regression tests passed; **no actual ADB device has been contacted**.

Use independently verified hashes from the CLI artifact job logs, not from an unverified file alone. Example command after explicit device authorization and local extraction of the exact synthetic oracle and CLI kit:

```bash
python tools/acr/capture_s23_synthetic.py \
 --serial DEVICE_SERIAL --confirm-authorized-physical-device \
 --source /private/synth.f64 --oracle-i /private/synth_py_I.f64 \
 --oracle-k /private/synth_py_K.f64 --dex /private/acr-art-harness.jar \
 --dex-sha CI_RECORDED_DEX_SHA256 --host-jar /private/host-classes.jar \
 --host-jar-sha CI_RECORDED_HOST_SHA256 --output /private/new-s23-capture --cleanup
```

CI now retains the existing standalone CLI DEX and host comparator JAR plus checksum manifest, after validating unchanged harness, comparator and build script blobs. It does not package an APK. The DEX is not an app process validation substitute.

## Remaining gates

1. Perform the synthetic physical ARM64 ART capture twice and strict direct-Python comparison on the authorized phone.
2. Recover both original full-song Float64 references offline; compare both full songs directly and confirm memory, completion, cancellation, readback and repeatability on device. The conditional historical Java bridge remains diagnostics only.
3. Validate the isolated audition laboratory in actual application-process conditions before use; only then conduct matched-loudness listening and resource checks. No production approval or processing-order change.

## Completed Phase 2C.6 build evidence

Research head e6c6eb43d6e27c0e641cab87aac515cac1f14b6f, workflow run 50300975815, job 155154625703: all steps succeeded. Protected-core Java desktop regressions passed, 40 Python control-flow regressions passed, exact synthetic recovery repeated, CLI DEX compiled, and isolated laboratory Java compile succeeded (previous Maven 429 resolved on retry without dependency changes). CLI artifact 17228058270 (36,807 bytes) was retrieved, independently hash-checked against CI artifact digest and job log, and retained outside the repository.

| Object | SHA-256 |
|---|---|
| CLI ZIP | 748ef048fc495d9c6eba8493f9de5667812247b9b6697011ded498797c52fb9f |
| acr-art-harness.jar | 37f501132b8eb788fde5c2015c369c90f2afd38cf08721459bc8732f63fbe8c9 |
| host-classes.jar | 047b1b65a8f57b155b65aec7d2196a54ea39a2d7804c6b33afaf3e6cf39a8dda |

ZIP contains only CLI DEX archive, host comparator JAR and checksum manifest. The extracted DEX archive contains classes.dex; no APK. The delivered host comparator JAR was independently used with the unchanged strict verifier and both original synthetic desktop captures, repeating all four exact-reference comparisons successfully. Device and full-song recovery remain outstanding; no Android parity or app playback approval implied.
