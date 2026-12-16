# Astra reference research — Stage B: full-recording reproduction and proposed gap discovery
Stage A complete CI run 49735393639 succeeded at 157ca4c9b01eca0bbaaa7d61f563e3b2dd581690.
## Full recording comparison (local)
Executed the actual supplied Python script's clean(x,y) on the exact two 214.88 s, 48 kHz, stereo original trial inputs. Python script SHA-256 d0fc788638d523a5f75056b8c9ec4e7d89006d891c22b9b9d5d392144f1673a0. Original/master PCM fingerprints matched AstraOriginalTrial. No WAV uploaded. Compared pre-export float PCM (no dither). Desktop Java harness used byte-identical repository AstraProfile.java (blob b45e50ccbbdd3713322d9061c0cf948e2528724c), AstraOriginalTrial.java (a669036218e31907e08c70e35d1dbe2ae6eb4), HissSpectralCore.java (7dcf4bc9ddab8c6f5b1aa0e4acd3253b1af6eec2), extracted repository Frozen interpolation and cached FFT implementations, minimal desktop AudioEngine and fingerprint adapters. Called profile once and renderAstra separately on original and aligned master with same original-derived profile. This is isolated DSP parity, not actual Android session integration.
| Input | Samples | RMS error dBFS | Max absolute error | Reference removed-signal RMS dBFS | Error relative to removed signal dB | Render seconds |
|---|---:|---:|---:|---:|---:|---:|
| Original | 20628480 | -170.02945 | 5.9604645e-8 | -76.81531 | -93.21415 | 28.24564 |
| Aligned prior master | 20628480 | -168.51880 | 5.9604645e-8 | -75.34649 | -93.17232 | 31.10763 |
Profile estimation 4.26215 seconds desktop. Both outputs finite, maximum mask 13 dB. Python two-output render 11.77081 seconds desktop. Numerical differences are below one 24-bit LSB; not byte-identical. No device speed claim, no mastering-order equivalence claim.
## Exposed upper-band gap discovery
Astra's 7 short hand-chosen reference gaps have low/high energy ratios 36.04–43.86 dB (4–12 kHz high band, below 4 kHz low band), explaining why the existing <=10 dB quiet broadband rule excludes them. The lower band can contain instruments while the upper band is exposed. Their averaged high-band flatness was .659–.960 and 90th–10th percentile subframe high-band variation .991–4.661 dB.
New independent experimental candidate selector scans 0.5 s windows every .25 s using 2048 FFT, 1024 hop, linked mean power. Provisional gates: non-silent; low relative HF energy (<=20th percentile across valid windows; <=-30 dBFS and >-100 dBFS); flatness >=.6; subframe high-band p90-p10 <=5 dB; single-bin concentration <=.10; >=6 dB contrast with local +/-10 s median. No low/high ratio requirement. One candidate per seventh of track, nearest median of qualifying high-band levels, within +/-6 dB to avoid selecting extremely low terminal tails. Require at least 4 disjoint windows in at least two thirds to report distributed support. Still a hypothesis, not a classification of noise.
Local Python prototype audit on development recordings (approximate, not Java parity):
| Track | Eligible windows | Selected |
|---|---:|---:|
| I'd Do It All | 55 | 7 |
| One Step Closer | 4 | 1 |
| Whiskey's My Friend | 9 | 1 |
| Hold It Like It Never Ends | 42 | 2 |
| Faded | 16 | 4 |
| Let the Morning In | 53 | 4 |
| The Little Things Mean Everything | 72 | 5 |
Counts may differ slightly with precision and silent-window handling; final script records disjoint selected windows. These are tuning-corpus observations, not hold-out results or true noise labels. The approach may identify wanted ambience, cymbal tails and other music. It is not yet suitable for automatic application to all songs. Existing strict Adaptive gate untouched. No learned general spectral ceiling, no actual rendering from discovered regions, no production caller. Tests exercise rank, extreme-tail rejection, uniform noise, clean tone/silence and synthetic exposed hiss with lower-frequency tone. Next gate: derive recording-relative spectral constraints, compare selected profiles with exact reference on original, clean/intentional ambience controls, then integrate explicit separate method and audition. No installation.
