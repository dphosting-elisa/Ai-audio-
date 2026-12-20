# Phase 2O — Workbench reference binding preflight (21 December 2026 AEST)

No change to any DSP or Android application. This is a research-only report checker. No production approval.

The user's full-length Workbench report passes import, paired processing, audition and Hybrid K export verification, but it identifies a previously unbound input (container 52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a, Float64 PCM 348e726090fe2a54d52da313599c6bf2bb8c003a095690cff3a88f6a067355a8). Do not infer identity from song duration.

Searched saved WAV metadata and materialized two plausible original recordings privately:
- One Step Closer.wav: exact observed 52,806,138 bytes, 13,198,080 stereo frames, 48 kHz PCM16. Container SHA 476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7; decoded interleaved Float64 little-endian SHA 18c1ce46044d63b0f473d51b032761d75e34326de08b365be30a34b6d1e622b7. Both differ from the new phone report. This matches the earlier original PCM16 Chain Lab source.
- County Line Gravel.wav: 13,438,080 frames, stereo 48 kHz PCM16, 279.96 seconds, wrong length. Container SHA bd90f91d1376b8131d11540d45f1991733a030bc05018175c0006dd1e3fa86cb.
No exact matching source established from these candidates. No private audio uploaded to GitHub.

Low-data path: rerun exact saved original One Step Closer.wav (not the DSR, processed or another downloaded version) through existing Workbench 0.1. No new APK or export needed; only paste audition report. Expected source and candidate identities are pinned in tools/acr/phase2o/check_workbench_anchor.py. Both candidates were directly compared to original Python on desktop in Phase 2M and their Java identities matched the previous ARM64 Chain Lab report. Workbench-specific matching of the existing known reference will bind that app's reported native bytes to existing direct desktop Python evidence under standard SHA-256 assumptions. It is not an on-device Python execution or a new arbitrary-song comparison. An exact source copy is needed to independently compare the newest unbound recording.

Run: python tools/acr/phase2o/check_workbench_anchor.py report.txt. Eight unit tests pass. Actual latest report correctly returns UNBOUND_SOURCE, without denying the successful functional workflow. Synthetic constructed controls are not real captures. Export readback is only app-reported unless file bytes separately provided. Production branch, protected DSP and order remain unchanged. No new app packaging.
