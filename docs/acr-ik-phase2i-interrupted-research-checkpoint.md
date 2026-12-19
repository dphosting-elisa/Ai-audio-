# ACR Phase 2I — interrupted desktop dehiss-order investigation checkpoint

Scope: research only. Source of checkpoint: observed console output before temporary workspace maintenance removed the local working files. No claim of complete archived report, production approval or Android order validation.

Owner listened to the verified One Step Closer Phase 2H historical audition and said "Sounds about right." This is qualitative confirmation only, not blind preference or authorization to change the protected processing.

## Methods actually exercised
- Unchanged AcrReference and AcrCoefficients Git blobs 9a6019372f7e520b4dfebb8763f4ac87c34f6e80 and 6b894043c3f538e52a1875730d58f1a9780408da verified locally.
- Current Studio branch at e44a3e84652bd172e71bbd8ba0b1f776cb7f1b45 (versionName 1.0.0); compiled actual JVM-compatible Studio sources with no DSP stubs. NoiseRepair blob 314529609914be96d4f95b4e9668742fbe294a84, RestorationLab blob e92d3369c0d9c3a73abebc9b28d40fb40d30375f.
- The research driver used AudioEngine.render with explicit Verified Noise Repair, strength 0.8, neutral manual edits, target -14 and ceiling -1 (no loudness normalization in restoration). The 80% setting was selected for a fixed exploratory comparison, not claimed optimal or the user's prior setting.
- ACR renders both candidates in original Float64 processing and shared headroom, with conversion to Float32 specifically at the existing Studio PCM boundary. Candidate metrics and external common-target attenuation were outside all DSP stages. No mastering stage yet.
- The input was the original uploaded PCM16 song, not the protected DSR PCM24 historical anchor.

## Observed controlled synthetic results
576137 frames, 48 kHz stereo, deliberately constructed tone/music-like signal and noise-only gaps. Verified Noise Repair accepted one global repair in each of D, I→D, K→D with frozen quiet-window reduction 2.770, 2.779 and 2.737 dB respectively; reported active mean RMS change 0.000 dB (rounded). No safety attenuation.
External common target -11.780929692 LUFS; all eight candidates within 0.02 LU of target; peaks below -0.99 dB on the ACR estimate. RMS sample residual after common-level alignment: D→I vs I→D 6.58232694508e-05; D→K vs K→D 6.53609601580e-05. These are nonidentical order results, not proof of audible superiority.
Complete synthetic report showed sourceUnchanged=true, productionApproved=false, researchRun=COMPLETE. Report checker passed; five deliberately corrupted report cases rejected. Driver blob at test time bbb941f29166542afa9bc941e03b40e7f491582b; source and local report files were not committed before workspace clearing.

## Observed original recordings
One Step Closer 13,198,080 frames: Verified Noise Repair skipped all three evaluations (D, I→D, K→D) for insufficient quiet comparison material; all retained exact input PCM and no safety attenuation. Paired ACR reference -16.207605779374557 LUFS, I gain +0.22492734528773894 dB, K gain +0.5511906777854669 dB, common shift 0.0 dB. The actual D output was identical; therefore D→I and D→K reused exactly the same paired input render. Console showed matching Float32 hashes for I, D→I, I→D and K, D→K; K→D stage explicitly reported same PCM. Full final comparison report and independent verifier output not preserved. This is **not** a meaningful real-song processed-order preference: the selected noise repair did not run.
I'd Do It All original PCM16 10,314,240 frames: observed first D stage skipped insufficient quiet comparison material and retained source PCM exactly, peak -3.306 dBTP, no trim. Subsequent run status unknown after workspace clearing.

## Restart
Recreate the isolated harness and save source before executing; pin exact Studio and ACR Git blobs; rerun the complete reports privately and persist aggregate evidence only. Check which dehiss implementation/settings the owner actually uses; do not silently replace it with Verified Noise Repair or force the latter through the gate. If actual dehiss differs, compare against that exact implementation. Compare mastering placement only after obtaining a meaningful dehiss interaction fixture. Audition at matched loudness. Maintain Phase 2H phone lab and production branch unchanged. Direct historical Python prequantisation comparison on phone remains outstanding, despite prior desktop direct comparison and phone Java anchor identity. No new APK required, no production chain order chosen.
