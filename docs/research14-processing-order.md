# Research 14 — Opt-in paired processing order audition (30 December 2026)

Base: Research 13 `e1ea906245be06dedd587316a346aed8b8e68daf`, verified Android interactive five-way audition and 13-route country full-song order study. New research version `1.3.0-research14`, versionCode 86, existing separate package `com.sonicworks.studio.research`. Existing production Studio, original protected ACR I/K port, DSR01/G/H, restoration and mastering DSP, standalone full-track export and signing stay unchanged; no release or installed-device update authorized. The independent audition remains the default.

## User workflow

In the existing Research Audition screen, import one 48 kHz stereo PCM16/PCM24 WAV, 3–274.96 s. Enable **Processing order (compare both directions)**, select exactly one original-derived AAR EQ route (reference/guided or clarity) *or* one existing DSR01 E/D/C route, plus Valve I or Hybrid Tape K. Select Prepare matched audition. Compare five aligned gain-matched clips: Original; selected EQ/DSR alone; selected analogue alone; EQ/DSR → analogue; analogue → EQ/DSR. Existing named playback and blind reveal retained. No automatic stack, export or mastering decision. AAR is assessed on Original once, then exactly the same fixed plan (including prescribed gains if exact reference) is used in both directions. Applying it to a derivative is an explicit experiment, not another exact source-bound reference. No proposal bypass is silently turned into an identical alternative.

## Engineering scope

- Full source state is rendered before extracting the common active-energy passage (up to 20 s); no short-cut to protected algorithms. Full-file snapshot hashes before/after, verified stage length and finite PCM, source unchanged.
- Float32 original PCM widens exactly to Float64. Calls protected paired ACR I/K capture, original synthetic gate and full-track admission unchanged. The same protected full-pair processing is retained even when listening to one profile. Preserve both full-pair hashes and common gain; selected full protected output is converted only to the existing downstream Float32 interface. No intermediate PCM quantization, substitute DSP or additional gain/limiter. AAR streaming state from frame zero and DSR original render path retained; AAR excerpt preservation assessed on each of the two inputs. Original → ACR capture reused for analogue-alone and analogue-first; only two paired ACR renders, one pair retained at a time.
- Storage guard conservatively requires additional `72 * frames + 128 MiB` free private storage (roughly 1.0 GiB at max length); order scratch removed before matching, on failure, cancellation or clean close. No full-song timing, maximum physical-device heap or storage performance claim yet. Longer full-track processing is expected.
- Existing five-way gain-only playback admission: independent 4x estimated peak ceiling -1.05 dBTP; match the quietest excerpt, maximum 0.05 LU readback spread, PCM24 format, exact quantization and hash verification. Report actual matched PCM24 residual between order routes, not an improvement, audible threshold or automatic winner. No source or derivative is delivered outside scratch.
- Existing ACR historical recovery discrepancy remains distinct: initial four historical byte-identical reproductions; later independent replay two exact with four total single-LSB PCM24 differences in the other two; Float64 numerical parity passed. New adapter tests are not physical-phone/Python parity.

## Verification planned

Pinned synthetic fixture through new raw boundary reproduced original F64 source, Valve and Tape hashes exactly in local desktop JVM; selected excerpt exactly matched downstream F32 readback; pair scratch cleanup passed. GitHub source gate will compile Android, rerun prior refinement and full debug JVM regression suite, exercise precise fixed-EQ and DSR C order routes, invalid selection, cancellation, source identity, same-source independent re-preparation and protected fixture raw boundary. Fresh Android emulator gate will choose real provider WAV, reject both-stage selection, compare five AAR/Tape order alternatives, independently measure actual WAVs and gain-only Original, switch playback, verify blind reveal and report, check source and scratch cleanup. Runner-only debug APK; no APK upload or signing arrangement changes. Results recorded on completion.


## Recorded validation outcome — PASS

GitHub Actions [run 52689506797](https://github.com/dphosting-elisa/Ai-audio-/actions/runs/52689506797), source commit `3718abc19ce4618d703be01dddf88e8ced9c1fd4`: SUCCESS. Exact source change allowlist passed (11 files); all other code remains equal to verified Research 13. Earlier guidance 31/31 and calibration 27/27 passed. Android build successful. Complete JVM suite: 344 tests, 343 passed, 1 skipped, 0 failures/errors; all 3 new order test methods passed (two in ProcessingOrderAuditionTest and one in OrderAcrBridgeTest). Source fingerprint, exact protected fixture F64 hashes, selected Float32 boundary, fixed EQ state, DSR C order, invalid selection, cancellation and scratch cleanup passed.

Fresh Android 34 x86_64 emulator, actual DocumentsUI provider import of 12-second nonmusical synthetic stereo PCM16 WAV; invalid both-stage selection rejected; AAR guided + Tape K selected and both directions completed. All 5 distinct aligned PCM24 playback files independently remeasured using FFmpeg:

| Candidate | LUFS | dBTP estimate |
|---|---:|---:|
| Original | -16.25 | -9.53 |
| AAR | -16.25 | -9.44 |
| Hybrid Tape K | -16.25 | -10.99 |
| AAR → Tape K | -16.25 | -10.84 |
| Tape K → AAR | -16.25 | -10.95 |

Independent spread 0.000 LU at 0.01-LU reporting precision; Original gain-only fit -0.488879 dB, maximum 0.50257 PCM24 LSB residual. Playback advanced and switched to reverse order, paused at 3 seconds. Blind reveal and no-preference test, exact PCM24 readback, fixed EQ plan, order residual, provider SHA, ACR gate, source preservation and scratch cleanup passed. Explicit direct launch of private activity denied as expected. Runner-only debug PCM audition build; no APK released/uploaded, no production signing change or physical Samsung test. Native export codecs were not rebuilt for this PCM-only gate; no subjective quality claim or order/export approval. Next recommendation: consolidate the selected-route full-length verified research export and a single full-device candidate (no automatic processing order), rather than another intermediate phone installation.
