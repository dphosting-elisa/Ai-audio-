# Research 13 — Android interactive unified audition validation (30 December 2026)

Verified Research 12 application anchor: `4b29e93fafefab91ce2688080663acff7f8a3325`, app version 1.3.0-research12, application ID `com.sonicworks.studio.research`. Research 13 is an isolated test/research branch; it does not change the application code, production Studio, original ACR/DSR algorithms, signing or release delivery.

The [GitHub Actions run 52683299874](https://github.com/dphosting-elisa/Ai-audio-/actions/runs/52683299874) on commit `b9a0ea1ad192bb3368b2393a807a965f17dab5ac` completed **SUCCESS**. Exact Research 12 source comparison passed, including all app and protected DSP files. A runner-only debug APK was compiled and installed on a fresh Android 34 (x86_64) emulator; the native export codecs were not rebuilt because this exercised the PCM audition route. No APK was uploaded or delivered. The workflow's small synthetic-test evidence artifact contains UI/diagnostic text only.

An actual Android DocumentsUI file picker imported a deterministic 12-second, stereo 48 kHz PCM16 nonmusical fixture. AAR guided trial, DSR E, and the protected paired ACR I/K were selected together. Five distinct, aligned stereo 48 kHz PCM24 local audition WAVs were admitted and independently inspected through runner readback. The app receipt confirmed provider readback SHA-256, exact PCM24 quantization and ACR reference gate. Independent FFmpeg input measurements were:

| Candidate | LUFS | dBTP estimate |
|---|---:|---:|
| Original | -16.55 | -9.85 |
| AAR | -16.55 | -9.76 |
| DSR E | -16.55 | -9.86 |
| ACR Valve I | -16.55 | -9.80 |
| ACR Hybrid Tape K | -16.55 | -11.31 |

Independent level spread 0.00 LU at 0.01-LU reporting precision; original gain-only fit -0.810958 dB, maximum residual 0.50368 PCM24 LSB. All five actual output hashes were distinct, format/frame count correct, peak safe. External direct launch of private research activity was denied as expected. Playback advanced and switched from Original to Tape at an active aligned position, pausing at 3 s, with no playback-unavailable status. Verified blind A–E names, hidden candidate names and copy disabled while blind; then revealed and recorded “No preference” (automated test, not a listener vote). Local provider source byte-comparison unchanged after close; no unified private scratch directory remained, Studio main process remained alive.

This is real Android emulator interface/provider/playback-clock evidence, not physical Samsung playback quality, full-song resource usage or sample-exact/gapless transitions. The emulator was headless and did not establish audible speaker quality. No new musical preference or release approval. Test script: `tools/research/verification/unified_validation.sh`; baseline-pinned workflow `.github/workflows/research13-interactive.yml`.

Next: add a deliberately opt-in order comparison based on measured full-track interactions; retain the separate current audition, existing full exports and restoration tools. No automatic stacking or production integration decision yet.
