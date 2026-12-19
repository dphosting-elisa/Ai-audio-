#!/usr/bin/env bash
# Disposable CI emulator ONLY; never attach to a user's device. Synthetic input only.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux && $# == 2 ]]
build=$(realpath "$1"); evidence=$(realpath "$2")
[[ "$evidence" == "$RUNNER_TEMP/"* && -d "$evidence" ]]
root=$(cd -- "$(dirname -- "$0")/../.." && pwd)
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"; adb="$sdk/platform-tools/adb"; emu="$sdk/emulator/emulator"
serial=emulator-5554; a=("$adb" -s "$serial")
source_sha=654d540fb1fc3437ada1c6774c9b08d07e9f232299081155d009edb278463781
main=com.sonicworks.studio.acr.AcrCombinedValidation
(cd "$build"; sha256sum -c SHA256SUMS.txt)
host=(java -Xmx256m -cp "$build/host.jar" "$main")
"${host[@]}" generate "$evidence/source.f64"
[[ "$(sha256sum "$evidence/source.f64"|cut -d' ' -f1)" == "$source_sha" ]]
"${host[@]}" admission | tee "$evidence/host-admission.txt"
"${host[@]}" run "$evidence/source.f64" "$evidence/host" "$source_sha"
find "$evidence/host" -name '*.properties' -exec cp {} "$evidence/host-receipt.properties" \;
[[ -c /dev/kvm && -r /dev/kvm && -w /dev/kvm ]]
if "$adb" devices | grep -q "^$serial[[:space:]]"; then echo 'Unexpected existing emulator'; exit 2; fi
"$emu" -avd acr_combined_api34 -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect -accel on -cores 2 -memory 3072 > "$evidence/emulator.log" 2>&1 &
pid=$!
trap 'timeout 10 "${a[@]}" emu kill >/dev/null 2>&1 || true; kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true' EXIT
ready=false
for n in $(seq 1 60); do
    kill -0 "$pid" 2>/dev/null || { echo 'Emulator exited'; exit 2; }
    if [[ "$(timeout 5 "${a[@]}" shell getprop sys.boot_completed 2>/dev/null|tr -d '\r' || true)" == 1 ]]; then ready=true;break;fi
    sleep 3
done
[[ "$ready" == true ]]
prop(){ timeout 10 "${a[@]}" shell getprop "$1"|tr -d '\r'; }
[[ "$(prop ro.kernel.qemu)" == 1 && "$(prop ro.product.cpu.abi)" == x86_64 && "$(prop ro.build.version.sdk)" == 34 ]]
dalvik="$(timeout 10 "${a[@]}" shell 'command -v dalvikvm64 || command -v dalvikvm'|tr -d '\r')"
[[ "$dalvik" =~ ^/([A-Za-z0-9_.-]+/)+dalvikvm(64)?$ ]]
remote="/data/local/tmp/acr-combined-ci-$(python3 -c 'import secrets;print(secrets.token_hex(12))')"
timeout 10 "${a[@]}" shell "umask 077; mkdir '$remote'"
timeout 90 "${a[@]}" push "$evidence/source.f64" "$remote/source.f64"
timeout 90 "${a[@]}" push "$build/combined-art.jar" "$remote/harness.jar"
[[ "$(timeout 10 "${a[@]}" shell toybox sha256sum "$remote/source.f64"|awk '{print $1}')" == "$source_sha" ]]
[[ "$(timeout 10 "${a[@]}" shell toybox sha256sum "$remote/harness.jar"|awk '{print $1}')" == "$(sha256sum "$build/combined-art.jar"|cut -d' ' -f1)" ]]
art=("${a[@]}" shell "$dalvik" -Xmx256m -cp "$remote/harness.jar" "$main")
timeout 60 "${art[@]}" admission | tee "$evidence/art-admission.txt"
for n in 1 2; do
    timeout 240 "${art[@]}" run "$remote/source.f64" "$remote/run$n" "$source_sha" | tee "$evidence/art$n.log"
    grep -Fq 'COMBINED_CAPTURE_COMPLETE' "$evidence/art$n.log"
    mkdir "$evidence/run$n"
    for f in A_I.f64 A_K.f64 M.f64 I_M.f64 K_M.f64 M_I.f64 M_K.f64 COMPLETE.properties M.report.txt I_M.report.txt K_M.report.txt; do
        timeout 90 "${a[@]}" pull "$remote/run$n/$f" "$evidence/run$n/$f"
    done
    cp "$evidence/run$n/COMPLETE.properties" "$evidence/art$n-receipt.properties"
done
timeout 120 "${art[@]}" run "$remote/source.f64" "$remote/cancel" "$source_sha" cancel | tee "$evidence/cancel.log"
grep -Fxq CANCELLATION_PASS "$evidence/cancel.log";timeout 10 "${a[@]}" shell "test ! -e '$remote/cancel'"
if timeout 30 "${art[@]}" run "$remote/source.f64" "$remote/wrong" "$(printf '%064d' 0)" > "$evidence/wrong-hash.log" 2>&1; then echo 'Wrong hash accepted';exit 2;fi
timeout 10 "${a[@]}" shell "test ! -e '$remote/wrong'"
# Replay protected ACR using EXACT Android master samples before comparing its last-stage outputs.
msha=$(sha256sum "$evidence/run1/M.f64"|cut -d' ' -f1)
"${host[@]}" replay-master-acr "$evidence/run1/M.f64" "$evidence/replay" "$msha"
python3 "$root/tools/acr_combined_validation/verify_combined.py" "$evidence/source.f64" "$evidence/host" "$evidence/run1" "$evidence/run2" "$evidence/replay" art | tee "$evidence/comparison.json"
printf 'sdk=%s\nabi=%s\nqemu=%s\nfingerprint=%s\n' "$(prop ro.build.version.sdk)" "$(prop ro.product.cpu.abi)" "$(prop ro.kernel.qemu)" "$(prop ro.build.fingerprint)" > "$evidence/device.txt"
