#!/usr/bin/env bash
# Build only a CLI DEX archive; does not build or install an APK.
set -euo pipefail
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
core="$root/app/src/main/java/com/sonicworks/studio/acr"
[[ $# -eq 1 ]] || { echo 'Usage: bash tools/acr/build_art_harness.sh NEW_OUTPUT_DIRECTORY' >&2; exit 2; }
out="$1"
[[ ! -e "$out" ]] || { echo 'Output directory must be new' >&2; exit 2; }
[[ "$(git hash-object "$core/AcrReference.java")" == 9a6019372f7e520b4dfebb8763f4ac87c34f6e80 ]]
[[ "$(git hash-object "$core/AcrCoefficients.java")" == 6b894043c3f538e52a1875730d58f1a9780408da ]]
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
[[ -n "$sdk" ]] || { echo 'Android SDK required; set ANDROID_SDK_ROOT' >&2; exit 2; }
d8="$sdk/build-tools/34.0.0/d8"
android="$sdk/platforms/android-34/android.jar"
[[ -x "$d8" && -f "$android" ]] || { echo 'Android SDK platform/build-tools 34 required' >&2; exit 2; }
mkdir -- "$out"
out="$(cd -- "$out" && pwd)"
mkdir "$out/classes" "$out/dex"
javac --release 17 -d "$out/classes" "$core/AcrReference.java" "$core/AcrCoefficients.java" "$root/tools/acr/AcrArtHarness.java" "$root/tools/acr/AcrFloat64Check.java"
jar cf "$out/host-classes.jar" -C "$out/classes" .
"$d8" --release --min-api 29 --lib "$android" --output "$out/dex" "$out/host-classes.jar"
test -s "$out/dex/classes.dex"
jar cf "$out/acr-art-harness.jar" -C "$out/dex" .
(cd "$out"; sha256sum acr-art-harness.jar host-classes.jar > SHA256SUMS.txt)
echo 'CLI DEX built; Android parity NOT yet established. No APK created.'
