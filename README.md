# SonicWorks Studio — 0.8.0 development test

Offline Android stereo audio editor and signal-analysis-driven mastering prototype. No stems, no account, no network permission. Source files are never overwritten.

## Test scope
- Local WAV import: mono/stereo RIFF PCM 16/24/32-bit or IEEE float 32-bit; 8–192 kHz, maximum 26.5 million interleaved samples. Non-RIFF audio (including FLAC and platform-supported compressed audio) is imported through Android MediaExtractor/MediaCodec, with native sample rate/channel checks and decoded precision shown. Known native FLAC bit-depth loss is rejected; RF64 support is device-dependent. WAV and native 24-bit FLAC export (verbatim frames, lossless but not compressed).
- Stereo waveform, seek/play/pause, trim range, fades, broad EQ, gain, strength, target loudness and peak ceiling. Render from immutable source; undo/redo edit settings during the session.
- Auto Studio and Auto Master: conditional five-band bell EQ, bounded stereo balance, linked RMS compression and 4x interpolated lookahead peak detection with bounded gain reduction. Preservation and adaptive candidates are compared using a transparent heuristic score; objective technical checks are not proof of musical superiority. Tonal evaluation is independent of loudness; adaptive preview permits a technically safe alternate candidate. Local dynamic EQ attenuates excessive low-mid and high-band energy with linked smooth envelopes. Candidate reports show both scores, attempted EQ and exact safety-rejection reason. Auto Repair remains DC correction and peak safety. No denoising, declipping or spectral repair yet.
- K-weighted gated loudness estimator (short clips use ungated approximation); 4x 16-tap sinc intersample peak estimator, not certified true peak. The lookahead gain envelope is limited to 2 dB times strength, with independently remeasured global safety trim; no certified true-peak limiter. The ceiling takes priority over reaching target loudness. Peak estimates have a conservative 0.2 dB margin.
- Loudness-matched A/B preview when measurable, using temporary 16-bit WAVs for playback compatibility. 24-bit PCM WAV export at native sample rate, TPDF dither. Native FLAC writer uses 24-bit dithered PCM, STREAMINFO MD5 and frame CRCs; CI checks reference FLAC decoding against WAV PCM.
- Working buffers are in RAM; test on device for memory and speed. No persistent project recovery yet. Processing stage percentage is milestone-based, not elapsed-time prediction.

## Interface
Four workspaces (Studio, Editor, Analysis, Export), explicit mode selection, persistent stage status and copyable analysis report. No neural model or stem processing.

## Build
GitHub Actions uses JDK 17, Gradle 8.7 and Android SDK 34. Run tests and assembleDebug; download APK from workflow artifacts. Use Android 10+.

## Device test
Import a 16-bit 44.1 kHz song; listen to original, seek; run all three auto modes; compare A/B; change EQ and trim/fades; apply; undo/redo; export to a NEW filename; re-import export and inspect measurements. Try silence, loud source, 24-bit/48 kHz WAV, 16/24-bit native FLAC, mono and unsupported file. Decoder compatibility requires physical-device tests. Verify target shortfall is reported and no clipping introduced. Measure runtime/heat on longer tracks. This is a prototype, not a validated commercial mastering product.

## v0.4
Distributed windowed FFT band-energy plot (not a live analyser), full-track stereo and 3-second RMS diagnostics, reference shelf suggestions capped at ±2 dB, explicit 50/60 Hz hum notch modes. Hum spectral contrast is not proof of noise. Reference matching is broad tonal guidance only. Batch processing up to 50 selected files, sequential full-track automatic mastering/repair, lossless export to user-selected folder, CSV report. Batch does not include manual edits. Existing memory limits remain. Test Android folder permissions and high-memory inputs on device. No persistent queue recovery, no stems.

## v0.4.1 diagnostic fix
Three-second RMS spread uses a relative gate 30 dB below the loudest section rather than a fixed −65 dBFS threshold. This prevents gain-only processing from spuriously introducing quiet sections into the comparison. It is not BS.1770 loudness range. Full-source versus selected-range diagnostics are explicitly labeled; use an untrimmed render for direct comparisons. Added synthetic gain-invariance regressions. No mastering DSP changes.

## v0.5 quality intelligence
Sampled third-octave spectral analysis, conservative persistent spectral excess detection (up to two bounded peaking cuts), fixed-source residual scoring across candidates, short-time attack crest guard, mono fold-down and two bandwidth-limited energy proxies. These are technical proxies, not neural or subjective perceptual models. Explicit Clarity Preview processes the stereo center, not isolated vocals. Rumble Repair is a 25 Hz high-pass blend. Natural Master selects preservation; Enhanced Master lowers selection margin while retaining safety guards. Batch stop is between tracks; current track completes and CSV is saved. Cached A/B waveforms, render timing, full copied diagnostics. No spectral denoising or semantic section detection yet.

## v0.6
Reuse full-source metrics in studio render, gain-only intermediate/signature reuse, fused three-phase interpolation, conditional second candidate buffer with heap reserve and low-memory fallback, stage timings. Both safe candidates can be auditioned from temporary previews when retained; selected master alone is exported. Mono/small-speaker/phone monitor filters are preview-only; switching A/B resets monitoring. Explicit Noise Repair uses quiet-window spectral estimate, linked STFT attenuation up to 4 dB and overlap-add; it skips insufficient quiet-window evidence and can affect quiet musical content. No semantic separation, no speaker-specific calibration. Actual performance and noise quality require physical-device tests.

## v0.7
Creative Clarity, Warmth and Depth are explicit intentional tonal modes; they prefer their safe adaptive candidate without requiring a better technical score. Section Master uses one-second low-mid energy blocks with smooth gain transitions, not semantic musical sections. One manual parametric bell (40 Hz–12 kHz UI range, ±6 dB, Q 0.3–8), included in undo/redo. Dynamic EQ control-rate updates every eight samples; no change to final 4x peak estimator. Buffered WAV writes, original preview reused with playback attenuation, alternate preview generated on demand. Verified alternate PCM retained in memory when available until new render/import; separate direct alternate WAV/FLAC export. Detailed diagnostics collapsible; copy report retains all information. Preview-only monitor filters still excluded from export. No persistent project storage or compressed FLAC yet. Measure performance and listen on device.

## v0.8
Auto Producer suggests at most one creative profile based on broadband spectral ratios, correlation and local events, with bounded 65% relative intensity and candidate directional/technical checks. It compares against preservation, not every creative mode. Presence Focus uses linked side-band attenuation around 2.2 kHz where centered and side energy coexist, maximum 1.5 dB at full strength; no vocal isolation. Three manual parametric bells with combined response plot and undo/redo; same sample-rate and output guards. No learned genre classification, new peak meter, persistent projects or compressed FLAC in this release.
