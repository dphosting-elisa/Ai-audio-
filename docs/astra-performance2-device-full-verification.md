# Performance 2 — complete foreground audio and WAV acceptance, 2026-12-17
Build 71, e59a1e4187c4b0b2e51a8a69645c10ab66c96797, CI 50027553913 successful. User supplied final report after the previously recorded foreground restoration audition for Let the Morning In, Astra Discovered/Intelligent Strong13, three workers. Full 9734400-frame 48k stereo source, identical settings. All five SHA-256 values match Preview2 and Performance1 reference reports:
- Source PCM 840112b207adcc37a443bc9fce4b12d1b53748b3a8aeaa07f07ceb8c415deb7e
- Approved PCM ac68338834a8c0e28406528d4dd236a29f3550da59ae69634cc952b678d93f62
- Final PCM 5ad23cde3d36b473066a4f56b2a709213334daeac6fd958c5fcc23e92c6eda02
- WAV file 3c9ef139cf64a90ea0285d79ec9461ebf148692111adaaf85638cf8889b9c1e5
- Decoded PCM 2538a5d2c22714989e02d2929de08fc3fce55042ec83bb6a750223ff3818aee9
App verified 24-bit WAV exact decoded PCM. Report-based full bit equivalence for this source and configuration; no independently acquired files, no universal musical safety or release certification. Same frozen references, band reduction 10.75→10.74dB with gain compensation1.58dB, final -14.395061002742922 LUFS / -2.9782875718082287 dBTP estimate. Same 10kHz correction selected, 9 blocks/3 intervals, no compressor/limiter, integrated restoration no accepted repairs. Strict frozen-target hiss evidence insufficient; explicit listening approval retained.
## Complete measured stage wall time (seconds)
| Stage | Preview2 | Performance1 foreground | Performance2 foreground |
|---|---:|---:|---:|
| Profile/restoration/checks |324.69|378.59|64.01|
| Audition prep |13.95|14.96|11.35|
| Handoff and final checks |96.10|121.08|90.23|
| Final audition |1.00|1.33|1.01|
| WAV export/readback |13.68|16.78|13.70|
| Total |449.42|532.74|180.30|
Performance2 66.16% less time / 2.95x vs Performance1; 59.88% less / 2.49x vs Preview2. Stage sums exclude listening, approval, file-picker interaction and unmeasured overhead. Before export 166.60s. Integrated restoration8.079/mastering71.453 nested inside handoff90.23; no double counting. Master handoff now 50.04% of total. Mastering qualification16.58s, comparisons30.58s, winner4.59s, final peak/metrics10.94s (not all exclusive). GC process delta restoration141 collections3154ms, handoff6 collections148ms, other stages0; not pause time. Final heap386.6/512MiB, not peak PSS. Owner CPU stage values57.88/11.30/89.82/1.00/13.62; helper39.782s in initial restoration, excludes other runtime threads. Observed job restoration visible interactive76.30s, mastering91.24s, no hidden/noninteractive/power-save time or transitions, peak sampled OS thermal none. No sustained device thermal/frequency guarantee.
## Decision
Preserve exact tested build as baseline/astra-performance2-foreground-equivalent, separate from validation documentation. Foreground speed and audio-equivalence gate passed for this reference track including WAV. Target under 120s not achieved; no unmeasured speed claims. Remaining gate is background/screen-off restoration with same build and track, auto up to3 workers, power saver off; no mastering/export repeat necessary at first. Need report or screenshot with observed conditions and timings; compare to Performance2 foreground75.36s and prior mixed background840.57s with caution (duration/exposure differ). Do not require another APK. Further mastering optimization only after preserving current reference; digital/analogue deferred. No private audio uploaded.
