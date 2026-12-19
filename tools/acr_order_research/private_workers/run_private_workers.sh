#!/usr/bin/env bash
# Private desktop research only; do not upload inputs or stage PCM. Each invocation
# runs on a fresh heap, without changing import or render guards or altering DSP.
set -euo pipefail
if [[ $# != 5 ]]; then echo 'usage: run_private_workers.sh CLASSES INPUT_F64 NEW_DIR FRAMES EXPECTED_SHA' >&2;exit 2;fi
classes=$(realpath "$1");src=$(realpath "$2");dest="$3";frames="$4";expected="$5"
[[ ! -e "$dest" && "$frames" =~ ^[0-9]+$ && "$expected" =~ ^[0-9a-f]{64}$ ]]
[[ "$(sha256sum "$src"|cut -d' ' -f1)" == "$expected" ]]
mkdir "$dest";dest=$(realpath "$dest")
worker=(java -Xmx512m -cp "$classes" com.sonicworks.studio.acr.AcrCombinedStageWorker)
stage(){
    local mode="$1" input="$2" dir="$3" hash
    hash=$(sha256sum "$input"|cut -d' ' -f1)
    echo "START $(basename "$dir")"
    "${worker[@]}" "$mode" "$input" "$dir" "$frames" "$hash"
    test -s "$dir/COMPLETE.properties"
}
stage master "$src" "$dest/M"
stage pair "$src" "$dest/A"
stage master "$dest/A/I.f64" "$dest/I_M"
stage master "$dest/A/K.f64" "$dest/K_M"
stage pair "$dest/M/output.f64" "$dest/M_A"
stage audit "$dest/M/output.f64" "$dest/audit_M"
stage audit "$dest/I_M/output.f64" "$dest/audit_I_M"
stage audit "$dest/K_M/output.f64" "$dest/audit_K_M"
stage audit "$dest/M_A/I.f64" "$dest/audit_M_I"
stage audit "$dest/M_A/K.f64" "$dest/audit_M_K"
[[ "$(sha256sum "$src"|cut -d' ' -f1)" == "$expected" ]]
printf 'sourceUnchanged=true\nproductionApproved=false\nprivateDesktopWorkerRun=COMPLETE\n' > "$dest/COMPLETE.txt"
echo PRIVATE_DESKTOP_WORKERS_COMPLETE
