# Adaptive Broadband Hiss Restoration — research phase 1
Base: neon UI preview edc12c002f55b58506c41a9a8b50f8a51b89f4bb; production v1.0.0 remains untouched.
No production caller. No user-facing controls or mastering handoff in phase 1.
Core: 48 kHz, mono/stereo, N=2048, H=256, periodic Hann, linked stereo FFT-power activity, original phase, multiscale Gaussian smoothing, tonal and attack protection, residual OLA. 128-frame chunks with 60-frame halos, one cloned output and bounded scratch; cancellation and finite/sample-rail checks. Explicit caller-provided profile only; no inference of noise from quiet music. Cap after smoothing (unlike the first song-specific Python reference; matches later acoustic trial approach). Strength scales the reference curve, not clipping it to a flat maximum.
Not claimed numerically equivalent yet: Java double FFT, float masks and OLA order differ from NumPy/SciPy. Full-track memory admission, independent true peak, profile evidence and proof are future gates; no automatic acceptance. Only 48 kHz until rate-scaled implementation and verification.
## Reference corpus (local, not uploaded to GitHub)
SHA-256 original WAV bytes:
- I'd Do It All: d7198e79f741d36dcf0d0688d816180d20030ed7509520056b54f522a62b52ea
- Whiskey's My Friend: 9a4bec30f90da49a411307fe93f20f045e6e803f3219076023ff09caf5db74c6
- One Step Closer: 476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7
- Hold It Like It Never Ends: 2ff5e62a0b026dea7b7b8102d3c2cd402e24c240810d6b24397d1b4efef403f4
- faded (Remastered): b6d740d15294583e1b53aa5787e6f5035ed426b3bb9e4d0d04056e1299a40489
- Let the Morning In: 99ca9f296ff8861eb685198fd25709377ae12093dee965fbd90cd124d6b913ea
- The Little Things Mean Everything: e5dbff8adc35d4f4fddfe0964acf1302c7029eae1ca85b67db0cbb00dd833b3e
Original Astra Python reference SHA-256 d0fc788638d523a5f75056b8c9ec4e7d89006d891c22b9b9d5d392144f1673a0. Its hand-selected anchors and FFT-power caps are not universal defaults.
Latest acoustic trial reference output WAV hashes:
- Morning moderate 9b88460e6834497e712988f71699a7b77119e4eac6596b5d7d169b8d363e1f2c
- Morning strong 67643a00fc2b9254cb7c5e82e14d2cce3f93ee8c1d4ffecd2c5cc045b485a0a2
- Little Things moderate faafd733ded5f3ffa37a6384bc157b855787ac87cc9944e014545a89dce95298
- Little Things strong a1d35be1bacf00bfa31fde935bcd5391547882bff59c7297624fe019ecb89716
Listening evidence: Dennis reports Strong excellent on One Step Closer, Moderate adequate on Whiskey, Moderate leaves audible noise on I'd Do It All; latest acoustic trials sound good, individual setting preferences not specified. No assertion of validated clean/noise separation or preference on all files.
## Gates
1. Run core unit tests and protected full regression suite; compare frozen Python profiles and native residuals sample-wise and by band on synthetic and real files. Keep experimental branch isolated.
2. Implement independent profile discovery with flatness, persistence, tonal/attack veto, clean negatives, deliberate tape character, silence and insufficient evidence bypass. Freeze profile before trial. Compare against approved reference outputs; archive differences. No upload of personal audio without consent.
3. Test adaptive candidate selection (least effective passing), bounded custom 0–13 dB, 4/8/13 presets, no cumulative processing; verify local noise evidence and musical protection, independent peak, stereo, loudness, cancellation and memory admission.
4. Only then add pre-master screen with Off, Light, Moderate, Strong, Adaptive, Custom; original/restored level-matched audition and residual audition (label audition gain and possible musical content). Explicit approval passes immutable selected floating PCM to unchanged mastering engine; preserve original source, separate fingerprints, reset if source/selection changes, final verification and residual noise check. No intermediate quantization, no hidden automatic denoise, no modification to existing NoiseRepair or integrated correction thresholds.
5. Device validation on S23 Ultra and broader hold-out before release. Master Room remains unchanged until separate validated integration.
