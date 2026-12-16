# Phase 4A follow-up — manual approval and preservation evidence
Local Python/SciPy audit of 13 saved listening-trial WAVs against their seven original WAVs. The audited candidate files are earlier Python renders, not new Java renders. Same distributed 341 ms windows and spectral criteria as the research proof; exclude silent and potential quiet-broadband windows before profile matching, hence the protected-region subset is a lower bound on worst-case changes. No private WAV uploaded. This audit is not whole-file Java equivalence or independent perceptual validation.

| Track | Depth | Maximum protected low-band absolute delta dB | Maximum salient upper-bin delta dB | Maximum protected residual/source energy dB |
|---|---:|---:|---:|---:|
| I'd Do It All | 8 | 1.3299 | 7.0872 | -6.5785 |
| Whiskey's My Friend | 8 | .1187 | 3.6265 | -27.0306 |
| Whiskey's My Friend | 13 | .1806 | 5.8505 | -23.5683 |
| One Step Closer | 8 | .3293 | 8.0000 | -18.8185 |
| One Step Closer | 13 | .4624 | 13.0000 | -15.6432 |
| Hold It Like It Never Ends | 8 | 1.4456 | 7.9183 | -11.4469 |
| Hold It Like It Never Ends | 13 | 2.2122 | 12.8677 | -8.1069 |
| Faded | 8 | 2.7141 | 7.8876 | -6.2469 |
| Faded | 13 | 3.7914 | 12.8166 | -3.9006 |
| Let the Morning In | 8 | 1.2048 | 3.4173 | -7.9440 |
| Let the Morning In | 13 | 1.8619 | 5.3163 | -5.5463 |
| The Little Things Mean Everything | 8 | 2.2713 | 1.3860 | -7.7150 |
| The Little Things Mean Everything | 13 | 3.3838 | 1.8039 | -5.1433 |

All 13 exceed at least one musical proxy threshold. These metrics are intentionally conservative; a worst-case window may contain a mixture of wanted and unwanted content. Do not infer actual loss of desired music solely from these measurements, or infer that all trial outputs are objectively safe.
Keep existing strict Adaptive gates unchanged. Separate technical gate (rail count, peak, loudness, stereo correlation) from provisional musical warnings. Explicit manual audition and acknowledgement may authorize a technically passing warned candidate; no automatic handoff, no override of technical gate. This implements the user's approved listening-first workflow and makes tradeoffs visible rather than tuning thresholds to the seven development tracks. Future UI must show the warnings, provide original/restored/residual audition, and collect acknowledgement only after selection; no default checkbox.
New rendering and reset invalidate approval before cancellation check. Existing DSP untouched. Still requires real-track native/reference verification, memory/runtime checks, actual UI and mastering handoff. No user install yet.
