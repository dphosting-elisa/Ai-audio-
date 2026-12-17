# Performance 2 — background interactive device benchmark
Build 71 e59a1e4187c4b0b2e51a8a69645c10ab66c96797, Let the Morning In, Astra Discovered Strong13, three lanes. User screenshot shows audition ready after job mostly hidden. Same four reference regions, selected 4–12kHz median10.75 dB range5.80–12.83, -0.00 LU, peak-4.56 dBTP, protected residual worst-5.5 dB, technical pass, musical review required; strict target evidence insufficient. No new PCM fingerprints or master/export supplied. Foreground full PCM/WAV parity already established separately.
## Timings
| Stage | Performance2 foreground | Performance2 background interactive |
|---|---:|---:|
| Initial profile/restoration/checks |64.01|186.68|
| Audition prep |11.35|55.98|
| Total |75.36|242.66|
| Spectral render inclusive |28.122|86.023|
| Candidate proof |16.758|78.858|
| All Gaussian inclusive |9.536|25.878|
| Relative profile inclusive |13.973|13.979|
| Power FFT/profile rows |4.942|13.106|
| Nonlinear mask |6.828|22.053|
| Gain conversion |1.731|5.472|
| Residual forward/inverse FFT |2.775|11.838|
| Serial overlap-add |2.866|7.879|
| Fingerprints |2.712|5.074|
Nested times not additive. Background initial owner CPU140.48s, helper CPU118.303s, 2571 parallel passes. Audition owner CPU54.37s. Heap83.4→191.1MiB initial,191.2→191.9MiB audition, max512. GC initial138 collections/5988ms process total not pause time; audition0. Observed visible interactive21.12s, hidden interactive224.10s, noninteractive0, power saver0, visibility changes1, interactive changes0, samples125, highest sampled thermal none. Job observation total245.22s, measured stage sum242.66s; 91.39% of sampled job hidden. No screen-off test evidence. Background completion demonstrated in this run, not general process survival. Performance2 background stage sum 3.22x foreground, 71.13% less than Performance1 mixed background/screen-off 840.57s (3.46x speedup); exposure differs so not controlled causal comparison.
## Decision
Keep exact tested Performance2 baseline unchanged. Candidate preservation proof and audition preparation together 134.838s (55.57% of background stage sum) versus28.108s foreground. Relative profile nearly unchanged; consistent with early foreground portion but cannot attribute individual stage timing to visibility without stage-specific samples. Owner CPU/wall and helper CPU differ; CPU placement/frequency not measured. No evidence for thermal or power saver as cause. Screen-off-only run still needed; same build, same track, Strong13 auto3, lock screen after starting, no need to master/export. No new APK. Consider future isolated exact-arithmetic parallel proof and audition scan optimisation, mastering remains main foreground workflow cost. Do not relax safety or claim screen-off acceptance. Digital/analogue deferred.
