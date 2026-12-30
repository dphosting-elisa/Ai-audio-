# Research 12 — Unified matched audition (30 December 2026)

Baseline: verified Research 11 `b02ea4a3e7ff9205e261e2a0e1239d27fea49e1a`. This is an isolated research branch, not approval to integrate into production Studio. The existing application ID, protected DSP, original workbenches, mastering, dehiss, restoration and export verification remain unchanged. No permanent signing change, published APK or user download is planned for this checkpoint.

## Workflow

- Open Research Audition in Studio with no live recording or rendered result. Both established ACR and DSR launch admission guards are retained. The activity is non-exported, with its own private Android process.
- Choose one local stereo PCM16/PCM24 WAV at 48 kHz (3.00–274.96 s common research admission range). Close/reopen to change the source. Read-only source snapshot, decoded PCM identity, and provider SHA-256 checks on import and before/after processing. No recording name is treated as identity.
- Pick one Adaptive Audio Refinement plan (exact fingerprint-bound recipe or guided; optional reference-informed clarity trial), one DSR01 route (E reconstruction, D historical dehiss, C expressive clean), and/or the paired protected ACR I/K. Each candidate originates independently from the same original, not the output of another candidate. The existing G/H and standalone full-track exporters remain accessible separately.
- Select an identical active-energy passage up to 20 seconds. AAR computes the actual continuous filter state from frame zero, and applies research excerpt preservation gates. DSR renders the whole recording with the existing algorithm; ACR runs the existing full protected Float64 paired processing, synthetic gate, raw hash checks, shared-headroom/loudness and admission before reading the matching playback samples. No changes to either DSP or its state/blocks.
- A separate audition-only gain plan attenuates to the quietest excerpt with a common peak guard; no boost, compression, limiting, or stereo processing in the match layer. Local 24-bit WAVs are verified for sample count/format, exact quantization, SHA-256, LUFS (absolute target and cross-slot spread within 0.05 LU), and independent 4x peak estimate (target ceiling -1.05 dBTP, 0.02 dB readback allowance). These are local short playback assets, not verified full masters. A failed candidate prevents comparison admission.
- Compare by name or random A–E labels; reveal by choice or explicitly record no preference. MediaPlayer seeks to the same millisecond position between variants; switching is not claimed sample-accurate/gapless. Provider reads are local; the app itself requires no network or AI model. Reports retain source identity and all processing provenance. No production/export handoff or automatic processing-order decision.
- Closing or re-preparing cleans previous private temporary assets; cancellation, destruction and stale-cache handling retain the provider source. On-device responsiveness, full-song peak heap, lifecycle cleanup and audibility still need the eventual consolidated phone check.

## Validation

Local standalone JVM compilation of protected ACR sources + the new bridge passed. The non-musical pinned Workbench fixture went through the unchanged gate and full-pair render; exact original Float64, Valve and Tape reference hashes passed, source WAV hash unchanged, aligned excerpt count and scratch cleanup passed. This is desktop JVM evidence only, not a new phone/python parity result. The historical Phase 2O/2M evidence remains as documented.

New Android JVM tests exercise one immutable source, DSR C plus Valve I/K, AAR-only route, all five candidates with a separate dense synthetic fixture, re-preparation and cleanup, level/peak/quantization readback, and fail-closed invalid comparison; the source gate also re-runs existing refinement checks and all debug unit tests. GitHub Actions outcome recorded separately when available. No new subjective listening approval is claimed.

Next: only after the source gate passes, verify Android interactive audition and prepare one consolidated research candidate for Dennis. Decide any eventual processing chain or production integration through matched listening and evidence, not from a technical pass alone.

### Recorded source-gate outcome

- App source commit: `dc27a49bbafa67112c62eb6c2b8b8387571d64ee`.
- [GitHub Actions run 52682447568](https://github.com/dphosting-elisa/Ai-audio-/actions/runs/52682447568): **SUCCESS**, source allowlist exact (10 changed/new files), Research 10 guidance 31/31 and Research 11 calibration/preview 27/27, Android Java compilation and complete debug JVM regression suite including the four new unified audition test methods (one exercises all five slots). Gradle build successful in 1 min 33 s, 21 actionable tasks executed. No deliverable APK generated or uploaded.
- This verifies application compilation and JVM-level engineering behavior, including synthetic combined routes, not Android interactive playback, full-song resource usage on Samsung, independent new music parity, or subjective improvement. Those remain explicitly pending.
