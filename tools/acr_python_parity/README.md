# Phase 2M — protected original Python replay, anchor-bound native comparison

Research tools only. No audio bundled or uploaded. Use a verified private copy of
the owner-provided recovery ZIP; verify SHA256SUMS.txt before use. Install the
recorded requirements in a separate environment and set OPENBLAS_NUM_THREADS=1.
The reference wrapper verifies original recovered script SHA-256, every recorded
filter coefficient, the dependency versions and libsndfile 1.2.2. It runs the
original code with three explicit I/O/observation seams: private output directory,
verified WAV/raw Float64 source read, and an observer immediately after original
common gain and before 24-bit export. No DSP/gain/filter alterations or alignment.

`compare_recovered.py --help` documents private source and two native capture paths,
hashes and frame count, original script selection, and a NEW output directory.
For historical input use --input-type wav and --historical-key One_Step_Closer or
Id_Do_It_All, with the corresponding original script. For the Chain Lab raw
source/master inputs use --input-type raw; source and native capture hashes must
be the exact owner-reported anchors. Supply expected hashes from an independent
receipt, not a hash generated from an arbitrary candidate. The original script
still writes its local historical-format WAVs to the new private directory.
The result records maximum absolute, RMS and 64-frame block-boundary errors
using the existing established limits 1e-10 / 1e-11 / 1e-10. The RMS accumulation
uses NumPy double-precision sums rather than Java's sequential accumulator;
metric rounding is not required to be byte-identical. No gain-fit or time shift.

If historical WAVs differ, the report fails the separate exact replay gate even
when the prequantisation numerical gate passes. `check_pcm24_replay.py` verifies
archived WAV and PCM hashes and compares integer PCM24 samples. No bit correction,
dithering or artificial matching. Keep both positive and negative receipts.
`test_compare_recovered.py` exercises exact, changed boundary, wrong anchor,
nonfinite sample and wrong length controls.

Direct raw phone PCM was not retrieved. Numerical comparison of retained native
captures with exact device-reported SHA-256 is anchor-bound parity evidence, not
independent device attestation or a comparator executed on Android. A desktop-only
native capture may be compared for research but must not be labelled a phone result.
