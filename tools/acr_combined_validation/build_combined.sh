#!/usr/bin/env bash
# Compile only research CLI code + byte-verified original sources; no APK or production build.
set -euo pipefail
root=$(cd -- "$(dirname -- "$0")/../.." && pwd)
[[ $# == 1 && ! -e "$1" ]] || { echo 'usage: build_combined.sh NEW_OUT_DIR' >&2; exit 2; }
mkdir "$1"; build=$(cd "$1" && pwd); mkdir "$build/classes" "$build/studio" "$build/dex"
studio_commit=e44a3e84652bd172e71bbd8ba0b1f776cb7f1b45
git -C "$root" cat-file -e "$studio_commit^{commit}"
sources=()
while read -r sha path; do
    case "$path" in
       studio/*)
          entry="${path#studio/}"
          f="$build/studio/$entry";mkdir -p "$(dirname "$f")"
          git -C "$root" show "$studio_commit:$entry" > "$f";;
       lab/*) f="$root/${path#lab/}";;
       *) echo 'Invalid manifest' >&2; exit 2;;
    esac
    [[ "$(git hash-object "$f")" == "$sha" ]] || { echo "Source mismatch: $path" >&2; exit 2; }
    sources+=("$f")
done < "$root/tools/acr_order_research/source-blobs.txt"
art="$root/tools/acr/AcrArtHarness.java"
[[ "$(git hash-object "$art")" == 65ce05c70d48f4639de08f89619510fa895a3923 ]]
javac --release 17 -d "$build/classes" "${sources[@]}" "$art" "$root/tools/acr_combined_validation/StudioCombinedStage.java" "$root/tools/acr_combined_validation/AcrCombinedValidation.java"
jar cf "$build/host.jar" -C "$build/classes" .
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
d8="$sdk/build-tools/34.0.0/d8";lib="$sdk/platforms/android-34/android.jar"
[[ -x "$d8" && -f "$lib" ]]
"$d8" --release --min-api 34 --lib "$lib" --output "$build/dex" "$build/host.jar"
test -s "$build/dex/classes.dex"
jar cf "$build/combined-art.jar" -C "$build/dex" .
(cd "$build"; sha256sum host.jar combined-art.jar > SHA256SUMS.txt)
