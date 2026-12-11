# SonicWorks Studio — 0.1.1 development test

Offline Android stereo audio editor and signal-analysis-driven mastering prototype. No stems, no account, no network permission. Source files are never overwritten.

## Test scope
- Local WAV import: mono/stereo RIFF PCM 16/24/32-bit or IEEE float 32-bit; 8–192 kHz, maximum 26.5 million interleaved samples. Non-RIFF audio (including FLAC and platform-supported compressed audio) is imported through Android MediaExtractor/MediaCodec, with native sample rate/channel checks and decoded precision shown. Known native FLAC bit-depth loss is rejected; RF64 support is device-dependent. WAV export only.
- Stereo waveform, seek/play/pause, trim range, fades, broad EQ, gain, strength, target loudness and peak ceiling. Render from immutable source; undo/redo edit settings during the session.
- Auto Studio: conservative conditional broad EQ, DC correction and gain management. Auto Repair: DC correction and peak safety. Auto Master: global loudness/peak optimisation. These are adaptive DSP, not a trained AI model. No denoising, declipping, compression or spectral repair yet.
- K-weighted gated loudness estimator (short clips use ungated approximation); 4x 16-tap sinc intersample peak estimator, not certified true peak. No limiter: the ceiling takes priority over reaching target loudness. Peak estimates have a conservative 0.2 dB margin.
- Loudness-matched A/B preview when measurable, using temporary 16-bit WAVs for playback compatibility. 24-bit PCM WAV export at native sample rate, TPDF dither. No FLAC export yet.
- Working buffers are in RAM; test on device for memory and speed. No persistent project recovery yet.

## Build
GitHub Actions uses JDK 17, Gradle 8.7 and Android SDK 34. Run tests and assembleDebug; download APK from workflow artifacts. Use Android 10+.

## Device test
Import a 16-bit 44.1 kHz song; listen to original, seek; run all three auto modes; compare A/B; change EQ and trim/fades; apply; undo/redo; export to a NEW filename; re-import export and inspect measurements. Try silence, loud source, 24-bit/48 kHz WAV, 16/24-bit native FLAC, mono and unsupported file. Decoder compatibility requires physical-device tests. Verify target shortfall is reported and no clipping introduced. Measure runtime/heat on longer tracks. This is a prototype, not a validated commercial mastering product.
