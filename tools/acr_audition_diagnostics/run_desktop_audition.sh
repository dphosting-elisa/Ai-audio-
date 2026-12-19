#!/usr/bin/env bash
# No export, staging or Android; read-only host continuity diagnostic.
set -euo pipefail
[[ $# == 3 ]] || { echo 'usage: run_desktop_audition.sh synthetic|id|one source.f64 completed-desktop-run'; exit 2; }
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
core="$root/app/src/main/java/com/sonicworks/studio/acr"
session="$root/tools/acr/AcrAuditionSession.java"
[[ "$(git hash-object "$core/AcrReference.java")" == 9a6019372f7e520b4dfebb8763f4ac87c34f6e80 ]]
[[ "$(git hash-object "$core/AcrCoefficients.java")" == 6b894043c3f538e52a1875730d58f1a9780408da ]]
[[ "$(git hash-object "$session")" == 1f367b3817b2a760bccf1327a0735523d068e8d8 ]]
source="$(realpath "$2")"; run="$(realpath "$3")"
[[ "$source" != "$root/"* && "$run" != "$root/"* ]] || { echo 'Keep private captures outside repo'; exit 2; }
out="$(mktemp -d -t acr-desktop-audition.XXXXXXXX)"
trap 'rm -rf -- "$out"' EXIT
javac --release 17 -d "$out" "$core/AcrReference.java" "$core/AcrCoefficients.java" "$session" "$root/tools/acr_audition_diagnostics/AcrAuditionContinuityCheck.java"
java -Xmx256m -cp "$out" com.sonicworks.studio.acr.AcrAuditionContinuityCheck "$1" "$source" "$run"
