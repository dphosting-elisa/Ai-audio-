# Phase 2L — isolated Android combined-chain lab result

Research branch only. Build commit 6ec6a0287432f467b5be16e55600bda519d43200.
GitHub Actions run 50463019472, job 155706691840, artifact 17299214887.
Initial run 50462700407 completed one exact matrix, but the test shell function
modified the outer loop counter. Corrected and reran all gates.

Actual app processes: Android API 34 x86_64 emulator, not physical ARM64.
Two synthetic 768137-frame matrices: 42857 ms and 42733 ms.
Each matched all seven native PCM anchors, used ten distinct disposable worker
PIDs, preserved source, and cleaned scratch. Live worker cancellation and cleanup
passed. Requested large heap measured 603979776 bytes on emulator.
APK signature verified, zero declared permissions, no audio assets.
APK SHA-256 be6363373dbdb5d41451b591ef576938b11efea21cdc66b5f73fd962866f84c0.
Library copy ID libfile_fde3_f-78df3ab11c208191af60dda40c09ae37_6ac55003654c819198d0ca363707777d.

The exact original PCM16 One Step Closer input is admitted only after the synthetic
test. Full-song phone worker admission requires >=512 MiB heap and about 1.8 GB
scratch; this is not a promise of full-song completion. No device full-song run,
direct historical Python comparison on Android or actual dehiss order validation
has been completed. No processing order is selected, no playback or output export
in this validator, no production approval. Protected DSP, production mastering
and restoration, and dehiss remain unchanged.
