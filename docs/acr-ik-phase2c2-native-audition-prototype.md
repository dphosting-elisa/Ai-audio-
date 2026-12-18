# ACR Phase 2C.2 — shared transport and standalone Android audition prototype

Status: transport implemented and tested on desktop; native activity and independent Gradle target added as source only. Android SDK, Gradle and a connected device are absent from the local execution environment; Android compilation and physical playback remain unverified. No APK built, installed or distributed. No production code, build target or protected DSP edited.

## Transport
AcrTransport is a single-owner state machine with abstract source and sink. Uses the sink's consumed-frame counter, not queued-write count. Switch/seek/pause pauses then reads the head and flushes queued audio; resumes the selected profile at the same logical frame. Handles partial/zero nonblocking writes by reading the exact next accepted frame. Waits for tail consumption before declaring EOF. Rejects counters outside the submitted range. Blind mode pauses and randomizes once; reveal does not change the mapping or playback position. No crossfade, limiter or other signal processing. AudioTrack head counts are not calibrated acoustic timestamps; audible gaps, discontinuities and hardware latency must be measured on device. Do not claim gapless switches.

## Tests
OpenJDK with javac --release 17; deterministic fake stereo source and simulated sink. 21/21 checks: initial paused, partial write, exact remainder, consumed vs queued, switch at head, exact selected frame, pause/resume, seek near end, wait for drain, EOF, restart, blind start, blind mapping, reveal, reset, zero write and retry, invalid head, close/idempotence and closed playback rejection. These tests don't play audio and do not establish ART equivalence.
Transport blob 3ad12b49ed2c7be4e79a4a43e2bee75e30659641; test blob 6acbddd35458d839469c98634a187b0ff8468582.
Run from repo root:
    mkdir -p /tmp/acr-transport
    javac --release 17 -d /tmp/acr-transport tools/acr/AcrTransport.java tools/acr/AcrTransportTest.java
    java -cp /tmp/acr-transport com.sonicworks.studio.acr.AcrTransportTest

## Native prototype
Standalone project tools/acr/android-lab; application ID com.sonicworks.acrlab (not com.sonicworks.studio); AGP 8.5.2 / SDK 34 / min API 30, chosen for existing Objects.checkIndex availability. Builds from an explicit four-file allowlist (core, coefficients, session, transport) checked against Git blob digests and copied into a private generated-source directory. No dependency on the main app. UI has Original, Valve I, Hybrid Tape K, shared seek/play/pause, blind A/B/C and reveal, named-order reset and measured integrated loudness/common gain panel. AudioTrack 48 kHz stereo float stream; Float32 conversion at playback boundary only. Uses nonblocking stereo-frame writes, one worker, playback-head tracking, pause/flush, focus request and loss handling, route-change/noisy pauses, lifecycle pause and release, three-second stalled-head failure. These are source-level design choices, not verified native behaviors. Official platform reference: https://developer.android.com/reference/android/media/AudioTrack (flush reset and nonblocking writes); https://developer.android.com/reference/java/util/Objects.html (checkIndex(int,int) API 30).

## Restricted input
No import, live render, export, mastering or dehiss in this prototype. Requires one independently verified paired capture in the research app's private files/acr-capture directory:
    TRUSTED.properties
    source.f64
    run/COMPLETE.properties
    run/valve.f64
    run/tape.f64
A developer creates TRUSTED.properties only after independent capture validation, not by accepting the render receipt alone. Keys: format=48k-stereo-f64-research-v1, frames, sourceSha256, valveSha256, tapeSha256. Use immutable private files and no concurrent writers. No private audio in GitHub or CI. Actual on-device full-song capture parity, independent peak proof and PCM24 readback are required before listening approval. Do not provision this directory from unverified material.

## Build and device gates
On approved developer host with JDK 17, Gradle 8.7, SDK 34: gradle -p tools/acr/android-lab --no-daemon compileDebugJavaWithJavac. Compile/lint before packaging; no install requested. Device validation remains mandatory for ART, app-process memory, source/paired identities, output route and focus, hardware latency, switches/seeks, audible clicks, underrun, lifecycle, release, and repeated runs. Full-song audition tests and production processing-order studies remain separate. Known limitations: no file picker/render workflow, no independent peak meter in lab, no verified real-time switching, validation runs on worker but lifecycle cancellation during long admission is not fully implemented, no device resource proof. This is a research prototype not a release candidate.
