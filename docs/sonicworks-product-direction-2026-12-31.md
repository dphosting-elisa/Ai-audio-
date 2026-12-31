# SonicWorks product direction — Dennis, 31 December 2026

This is a user direction record for future research and design, not production integration approval.

## Accessible end-user flow

Keep the finished SonicWorks application simple for a person with no audio-engineering background while retaining the useful processing choices demonstrated in Research 17. For each recording: import → analyse → present a few understandable alternatives including Original → same-passage, matched-loudness comparison → user choice → a simple selectable mastering finish → verified export. Avoid implying a universal best EQ, fixed processing order, or compulsory processing. Clear names and short descriptions should describe the audible intent; technical route names, custom controls and order research can live in an optional advanced view. The current research screen is an engineering tool, not the end-user interface. The first subjective Research 17 preference for One Step Closer source WAV SHA-256 `52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a` was the AAR guided trial; see research17-samsung-aar-guided-listening-result.md. Do not promote one short-passage preference to a general decision rule.

## Master Room and module boundaries

Dennis expects Claude to work on Master Room separately at a later stage. Trial **AAR first** there, with the same source identity, filter order/coefficients, gain conventions, loudness and export verification documented. Do not make ACR or DSR prerequisites for AAR, and do not make a shared integration more complex than the audible result warrants. An alternative to app-level integration is a lossless mastered WAV exported from Master Room and imported into SonicWorks for optional ACR or DSR research. Dennis has not chosen between these architectures yet. If pursuing a WAV handoff, validate the actual current import format/duration constraints, headroom and source/result provenance; avoid lossy intermediate encoding and repeated loudness processing. Keep ACR and DSR as preserved optional research and defer production chain decisions.

## Hiss between musical phrases

Dennis hears residual noise in some songs, particularly gaps between phrases, despite existing hiss reduction. Its character and cause are undetermined. Do not apply aggressive blanket dehiss, a noise gate, or changes to production DSP based solely on this description: room tone, musical decays, reverb tails, hiss, hum, codec artifacts and processing residuals require different treatment. When Dennis can supply a small representative excerpt, compare the same passage from original and current processed result if available, including the gap and neighboring musical tails. Identify whether the residual is in the source or introduced/emphasized by processing, its spectrum/time behavior and whether musical information is present. Use that evidence for a targeted, reversible restoration trial with matched audition and source preservation. No large recording transfer or APK request is implied now.

Production Studio mastering/restoration/dehiss, ACR and DSR protected algorithms and signing remain unchanged by this record. Preserve user choice, verified exports and offline operation.
