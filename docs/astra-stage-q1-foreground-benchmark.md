# Stage Q1 follow-up — controlled foreground benchmark and device audio equivalence
## Evidence
User supplied complete SonicWorks 1.3.0-astra-performance1 report and screenshot for Let the Morning In, Astra Intelligent Strong 13 dB, after requested visible-screen comparison. Prior Performance1 run explicitly involved app switching and screen-off intervals. No continuous CPU frequency, screen-state, power-saving, thermal, or scheduler telemetry; exact conditions not independently verified.
All five report fingerprints match Preview 2:
- Source PCM 840112b207adcc37a443bc9fce4b12d1b53748b3a8aeaa07f07ceb8c415deb7e
- Approved PCM ac68338834a8c0e28406528d4dd236a29f3550da59ae69634cc952b678d93f62
- Final PCM 5ad23cde3d36b473066a4f56b2a709213334daeac6fd958c5fcc23e92c6eda02
- WAV file 3c9ef139cf64a90ea0285d79ec9461ebf148692111adaaf85638cf8889b9c1e5
- Decoded PCM 2538a5d2c22714989e02d2929de08fc3fce55042ec83bb6a750223ff3818aee9
Verified WAV 24 bit, -14.395061002742922 LUFS, -2.9782875718082287 dBTP estimate, same 10 kHz nine target blocks/three intervals, no additional restoration, compressor or limiter. Selected reference reduction 10.75 -> 10.74 dB, same four reference intervals and range 5.80–12.83 dB. Strict evidence insufficient; musical review remains required. Equality based on app reports, not independently acquired audio. Establishes reported full-track bit-exact parity of Performance1 for this recording, not universal audio equivalence or speed acceptance.
## Time (seconds)
| Stage | Preview2 | Performance1 background | Performance1 foreground |
|---|---:|---:|---:|
| Profile, restoration, checks |324.69|783.78|378.59|
| Audition preparation |13.95|56.79|14.96|
| Total audition workflow |338.64|840.57|393.55|
| Master handoff |96.10|not provided|121.08|
| Final audition |1.00|not provided|1.33|
| WAV export/readback |13.68|not provided|16.78|
| Full total |449.42|not provided|532.74|
Foreground audition 53.18% lower than background; 16.22% above Preview2. Complete foreground run 18.54% slower than Preview2. 
| Selected substages | Background | Foreground |
|---|---:|---:|
| Fingerprints |5.052|3.147|
| Discovered relative profile inclusive |21.133|13.909|
| All Gaussian inclusive |21.649|11.863|
| Power FFT/profile rows |85.716|41.192|
| Nonlinear mask |309.625|146.769|
| Residual gain/FFT/OLA |280.961|132.912|
| Spectral render inclusive |700.998|336.730|
| Candidate proof |53.784|22.337|
| Reference band |0.390|0.088|
Nested rows not additive. Foreground mask+residual 279.681s =73.88% initial restoration. Owner CPU 375.40s/378.59s wall; helper CPU20.157s additional; 3 lanes,1530 passes. Heap initial 85.1->193.9 MiB, max512, export385.7 MiB. Thermal none at boundaries. Integrated engine 9.782+94.032=103.814s nested within handoff. No proof of exact power/scheduler cause. Foreground service completed earlier mixed-use session, but performance target not met. Q1 remains experimental; initiate automated validation now. Performance1 commit 1ca1fec71fdeb6ca485122fc4be7bbc7073af3b1 preserved as audio-equivalence reference. No new APK installation until consolidated candidate has passed. Future comparison should separate screen-on foreground, app-switch and screen-off, use recorded visibility/power state, and repeat same workload; avoid asking user to repeat full-length tests until material improvement. Digital/analogue deferred.
