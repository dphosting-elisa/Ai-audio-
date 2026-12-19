# Phase 2N — verified experimental APK result

Date: 20 December 2026 (AEST).
Source commit: d050ef3c66fc2aca118fff8302d5e8bbac9b3064.
Workflow: 50540583277, job 155947307126, verified artifact 17331231316.
APK: SonicWorks_ACR_Workbench_0.1.apk, 112199 bytes, SHA-256 00e7124b4f1cc804b037aa981a5d303ebe249aeee94f1511553641fa983c6d0e.
ZIP SHA-256 4d1d687cec47197f0353c3a8a889440bab288e7f5a411db796b4b5c73e7ef46d. Local SHA check passed; CI verified Android debug v2 signature.
Application ID: com.sonicworks.research.acr.workbench; no requested permissions, WAV/F64 assets or network dependency.
Library file ID: libfile_fde3_f-c956f3a72c6c8191b46e24cdea5ee997_6ac55003654c819198d0ca363707777d.

Desktop: PCM16 and PCM24 decode, unsupported rate/truncation rejection, pinned pair hashes, both PCM24 sample-wise readback, candidate wrong-hash rejection and hash cancellation passed.
Android API34 / x86_64 emulator: pinned synthetic fixture import, exact three anchor hashes, AudioTrack playback head advance, pause/background, blind concealment, named order reset, actual SAF generic PCM24 import, actual SAF Valve PCM24 export and full destination hash readback, external source byte comparison, private scratch cleanup passed.
Synthetic 768137 frames: source 654d540fb1fc3437ada1c6774c9b08d07e9f232299081155d009edb278463781, Valve 74445c19eccaeaae5bb0ff053ce6e35f1b9e4eaf438b9de02887114614f0f4a3, Tape e4b2fd63d7370e3bb77a3310ec851a6e53a822d3552e88acf519e888eded21e5; elapsed 6770 ms on emulator.
Generic 48001-frame PCM24 fixture: Original -12.22385570062584 LUFS; I -12.223855700625839; K -12.223855700625851. Valve export SHA 65f56f0ada1a5b044162da9cb420cd8ff589c538111052762018cb6a5694968f, maximum quantisation error 5.9604559177195426e-8, readback LUFS -12.22385569509654, protected reference peak estimate -8.62063648208965 dB, local and destination readback PASS. Desktop both export profiles tested; Android SAF tested Valve only.
APK delivery is experimental, not production approval. S23 Ultra ARM64 app-specific test and actual full-song generic export pending. Independent Python parity on new arbitrary material not claimed; 2M results separate. No processing order decided or production branch changed.

Suggested phone test: run device checks, close synthetic audition, import an original 48 kHz stereo PCM16/24 WAV no longer than 274.96 s, compare matched Original/I/K, export preferred profile through new-document chooser, copy validation report. Scratch can require approximately 0.8 GB at cap. If export fails, incomplete new document can remain; original source never opened for writing. No update or removal of production application.
