#!/usr/bin/env bash
set -euo pipefail
# Separate Studio source checkout at e44a3e84652bd172e71bbd8ba0b1f776cb7f1b45.
# The research checkout supplies the unchanged ACR files and this driver.
if [[ $# != 3 && $# != 5 ]]; then
    echo "usage: bash run_master_order.sh STUDIO_CHECKOUT SYNTH|input.wav NEW_OUTPUT_DIR [excerptStartSeconds excerptSeconds]" >&2
    exit 2
fi
here=$(cd -- "$(dirname -- "$0")" && pwd)
repo=$(cd -- "$here/../.." && pwd)
studio=$(cd -- "$1" && pwd); shift
sources=()
while read -r sha path; do
    case "$path" in
        studio/*) f="$studio/${path#studio/}";;
        lab/*) f="$repo/${path#lab/}";;
        *) echo "Malformed source manifest" >&2; exit 1;;
    esac
    if [[ "$(git hash-object "$f")" != "$sha" ]]; then
        echo "Unapproved source blob: $path" >&2; exit 1
    fi
    sources+=("$f")
done < "$here/source-blobs.txt"
build=$(mktemp -d)
trap 'rm -rf -- "$build"' EXIT
if command -v javac >/dev/null 2>&1; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 17 -target 17 -d "$build" "${sources[@]}" "$here/AcrMasterOrder.java"
java -Xmx3g -cp "$build" com.sonicworks.studio.acr.AcrMasterOrder "$@"
