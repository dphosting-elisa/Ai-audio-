#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../../.." && pwd)
out="$1"
# Only an exact, known Gradle generated directory may be replaced.
[[ "$out" == "$root/tools/acr/android-combined/build/pinnedSources" ]]
rm -rf "$out"; mkdir -p "$out"
studio_commit=e44a3e84652bd172e71bbd8ba0b1f776cb7f1b45
git -C "$root" cat-file -e "$studio_commit^{commit}"
while read -r sha path; do
    case "$path" in
       studio/*)
          entry="${path#studio/}"
          f="$out/${entry#app/src/main/java/}"
          mkdir -p "$(dirname "$f")"
          git -C "$root" show "$studio_commit:$entry" > "$f";;
       lab/*)
          entry="${path#lab/}"
          f="$out/${entry#app/src/main/java/}"
          mkdir -p "$(dirname "$f")"; cp "$root/$entry" "$f";;
       *) exit 2;;
    esac
    [[ "$(git hash-object "$f")" == "$sha" ]] || { echo "Source mismatch: $path" >&2; exit 2; }
done < "$root/tools/acr_order_research/source-blobs.txt"
dest="$out/com/sonicworks/studio/acr"
[[ "$(git hash-object "$root/tools/acr/AcrArtHarness.java")" == 65ce05c70d48f4639de08f89619510fa895a3923 ]]
cp "$root/tools/acr/AcrArtHarness.java" "$dest/"
cp "$root/tools/acr_combined_validation/AcrCombinedValidation.java" "$dest/"
cp "$root/tools/acr_combined_validation/StudioCombinedStage.java" "$out/com/sonicworks/studio/"
