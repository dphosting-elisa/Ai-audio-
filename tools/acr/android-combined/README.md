# ACR Phase 2L — isolated Android chain validation

This debug-only app uses the exact protected ACR Java code and a byte-pinned snapshot
of the existing Studio renderer. It does not install over Studio or the standalone
ACR audition laboratory. No network, storage permission, audio export, playback,
explicit dehiss or production connection is provided.

Run the synthetic validation before selecting the exact original PCM16 48 kHz stereo
One Step Closer.wav (not a DSR/ACR render or remaster). Five possible chain outcomes
and two intermediate ACR captures must match the established native desktop hashes.
Each DSP/diagnostic job is performed in a disposable private Android worker process.
The app waits for Binder death and requires the atomic receipt before admitting output.
It checks original input identity, final projected Studio peak, protected ACR meter,
available heap and scratch, with cancellation/cleanup separate from DSP.
The full song requires a measured worker heap of at least 512 MiB and approximately
1.8 GB free storage; this is conservative admission, not a promise of successful render.
If any stage fails, no output is admitted. Raw scratch files are deleted on normal
completion and cancellation/failure after worker exit. Abrupt OS termination of the
entire app may leave private cache files; Android app storage settings can clear cache
when the lab is not running. No song is shipped with the app.

CI runs two synthetic matrices and one live cancellation on an actual emulator app
process and retains an APK only if all checks pass. ARM64 full-song validation and
listening, historical Python comparisons, actual dehiss selection/order research,
and production approval remain separate. No placement is recommended.
