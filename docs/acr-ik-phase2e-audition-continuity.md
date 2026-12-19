# ACR Phase 2E — historical Java-anchor desktop audition continuity

19 December 2026 (Australia/Brisbane). Read-only diagnostic; no trust marker, Android device claim, export, installation, production enablement or chain placement. Original reference algorithms, source data and app processing untouched.

Local copies of unchanged AcrAuditionSession.java (Git blob 1f367b3817b2a760bccf1327a0735523d068e8d8) and independent audit_audition_capture.py (9035006be143eccdec6609c46983add198957857) verified byte identity. Actual Java diagnostic compiled with the previously checksum-verified Phase 2C.6 host JAR (047b1b65a8f57b155b65aec7d2196a54ea39a2d7804c6b33afaf3e6cf39a8dda) and local JDK 21 compiler module, source/target 17, run at -Xmx256m. Separate conventional javac --release 17 developer script provided. No Android SDK/APK build in this diagnostic.

## Full-session reads

New desktop-only AcrAuditionContinuityCheck explicitly pins both historical full-song source and Java anchor hashes plus the exact synthetic fixture. It checks desktop capture origin, opens the existing read-only session using the original expected hashes, scans every delivered float sample in each of all three named variants against an independent little-endian Float64 read with playback-only common gain on Original and the exact Float32 cast. No processing or alignment corrections, output files, playback sink, device validation or historical Python comparison claims. At a 15-second block boundary, checks blind A/B/C label concealment, blocked per-track metrics and shared gain, reveal preserving actual mapping and reset. EOF, source/candidate SHA-256 before/after and existing session loudness and peak gates checked.

| Fixture | Original / I / K LUFS | Original / I / K 4x estimated peak dB | Shared source-only playback gain dB | Playback values checked | Result |
|---|---|---|---:|---:|---|
| synthetic | -6.725957054725534 / -6.72595705472552 / -6.725957054725565 | -1.0100000000000025 / -3.297826157964529 / -3.7904447066839646 | -2.039015065231289 | 4608822 | pass |
| I'd Do It All | -14.38916147978143 / -14.38916147978143 / -14.389161479781428 | -1.0876959910882702 / -2.5992864350606233 / -2.924222687128144 | 0 | 61885440 | pass |
| One Step Closer | -16.200000098505157 / -16.200000098505157 / -16.200000098505146 | -3.5889891875426567 / -4.534823440994543 / -4.802535044691871 | 0 | 79188480 | pass |

All 145,682,742 playback values matched the independent expected exact Float32 result; 141,073,920 are from the two complete historical songs. All blind boundary profile/reveal and EOF checks passed. Host timings 1327, 9852, 13022 ms respectively, not mobile playback performance. These are verified historical Java anchors, not new exact Python Float64 historical reconstructions. Application-process lifecycles, AudioTrack playback, real device, true listening and strict host staging not approved.

## Separate independent peak and PCM24 readback

Original synthetic fixture: unchanged host safety audit passed with the separate 16x Kaiser-window peak estimate ceiling -1.0 dBFS. Original/I/K independent before-readback peak estimates -1.00346373844318/-3.306219730517932/-3.8059152857325107 dBFS, PCM24 temporary readback -1.0034650045716207/-3.306220306287417/-3.805916701766037; maximum errors 0.9973394151311368/0.9980440124199959/0.9980449653230608 LSB. This is a separate numerical safety audit, not certified dBTP or Android export approval. Host temporary PCM24 files removed by unchanged audit. First full-song audit invocation lacked soundfile in current base interpreter and did not run; retried using previously isolated Python 3.13.5 with NumPy 2.3.5, SciPy 1.17.0, soundfile 0.13.1, no algorithm changes. Full-song audit pending at this checkpoint.

I'd Do It All: complete independent host 16x estimate and temporary PCM24 readback passed. Original/I/K peaks before readback -1.0877221639106245/-2.599357498546932/-2.924171588010892 dBFS, readback -1.0877221639106245/-2.5993574876658783/-2.9241725463720614 dBFS; maximum PCM24 error 0/0.9980468689464033/0.9980468688008841 LSB. All original/candidate SHA values rechecked. One Step Closer audit running (bounded).

Final bounded One Step Closer audit: host process exited 124 at the 240-second timeout with no complete JSON receipt. Neither pass nor peak failure can be inferred. It is still outstanding (desktop audition Float32 continuity and reference 4x measurement already passed). Do not change the protected DSP or safety threshold. Next attempt may split the unchanged independent audit by profile or use a larger explicitly bounded host timeout, while preserving all source hash, peak and PCM24 checks. No provisional trust marker issued.

## Phase 2F — completed One Step Closer safety audit

The 240-second aggregate timeout was resolved by running the unchanged pinned audit function independently for each profile, with a 240-second timeout per worker and three concurrent workers. Original SHA-256 checked before/after, pinned dependencies and original audit Git blob verified. Entire 13,198,080-frame stereo input checked per profile. All three complete receipts passed, without changing the safety threshold or any DSP operation.

| Profile | Independent 16x peak before PCM24 (dBFS estimate) | After PCM24 readback (dBFS estimate) | Max absolute PCM24 error (LSB) | Worker elapsed seconds |
|---|---:|---:|---:|---:|
| Original | -3.586332108435281 | -3.586332108435281 | 0 | 91.988 |
| Valve I | -4.5369471902752725 | -4.536946397968685 | 0.9980468321591616 | 91.755 |
| Hybrid Tape K | -4.805275501739701 | -4.805274573585159 | 0.9980468606554496 | 91.891 |

Independent host-only peak estimate and temporary PCM24 readback both pass for both complete historical Java-anchor songs and synthetic fixture. Raw capture SHA-256 unchanged. This does not mean new historical direct-Python oracle recovery, certified dBTP, actual phone export, staging or production approval. No private song audio committed or externally transferred. New audit_profiles.py orchestration and seven receipt/scope tests added separately; no original audit/algorithm changes.
