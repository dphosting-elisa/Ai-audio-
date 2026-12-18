#!/usr/bin/env bash
# Synthetic-only CI emulator smoke. Does not deploy or install any app.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux ]] || { echo 'CI Linux emulator only'; exit 2; }
[[ $# == 3 ]] || { echo 'usage: emulator_smoke.sh exact_synthetic dex_dir evidence_dir'; exit 2; }
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
oracle="$(realpath "$1")"; dex="$(realpath "$2")"; evidence="$(realpath "$3")"
[[ "$evidence" == "$RUNNER_TEMP/"* && -d "$evidence" ]]
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
adb="$sdk/platform-tools/adb"; emu="$sdk/emulator/emulator"
serial=emulator-5554
a=("$adb" -s "$serial")
source_sha=07a17753fb77d88566fb34febb859dc30e29940f825b947a3b7abe487959e7c3
(cd "$oracle"; printf '%s  %s\n' "$source_sha" synth.f64 7f3e1f5612bf76cf4755a2783c7359201b66b38cf0491600e77501bda457560b synth_py_I.f64 ff6ec97a61dd49c2472ab94ae78ad99acba9d7438f8d4a608c0044f77a54a174 synth_py_K.f64 | sha256sum -c -)
(cd "$dex"; sha256sum -c SHA256SUMS.txt)
host_sha="$(sha256sum "$dex/host-classes.jar" | cut -d' ' -f1)"
dex_sha="$(sha256sum "$dex/acr-art-harness.jar" | cut -d' ' -f1)"
[[ -c /dev/kvm && -r /dev/kvm && -w /dev/kvm ]]
"$emu" -accel-check
# This fresh runner must not have any pre-existing attached emulator.
if "$adb" devices | grep -q "^$serial[[:space:]]"; then echo 'Unexpected existing emulator'; exit 2; fi
"$emu" -avd acr_synthetic_api34 -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect -accel on -cores 2 -memory 3072 > "$evidence/emulator.log" 2>&1 &
pid=$!
trap 'timeout 10 "${a[@]}" emu kill >/dev/null 2>&1 || true; kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true' EXIT
ready=false
for n in $(seq 1 60); do
  kill -0 "$pid" 2>/dev/null || { echo 'Emulator exited'; exit 2; }
  if [[ "$(timeout 5 "${a[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]; then ready=true; break; fi
  sleep 3
done
[[ "$ready" == true ]] || { echo 'Emulator boot timed out'; exit 2; }
prop(){ timeout 10 "${a[@]}" shell getprop "$1" | tr -d '\r'; }
[[ "$(prop ro.kernel.qemu)" == 1 && "$(prop ro.product.cpu.abi)" == x86_64 && "$(prop ro.build.version.sdk)" == 34 ]]
fingerprint="$(prop ro.build.fingerprint)"; [[ -n "$fingerprint" ]]
dalvik="$(timeout 10 "${a[@]}" shell 'command -v dalvikvm64 || command -v dalvikvm' | tr -d '\r')"
[[ "$dalvik" =~ ^/([A-Za-z0-9_.-]+/)+dalvikvm(64)?$ ]]
remote="/data/local/tmp/acr-synthetic-ci-$(python -c 'import secrets;print(secrets.token_hex(12))')"
timeout 10 "${a[@]}" shell "umask 077; mkdir '$remote'"
timeout 90 "${a[@]}" push "$oracle/synth.f64" "$remote/source.f64"
timeout 90 "${a[@]}" push "$dex/acr-art-harness.jar" "$remote/harness.jar"
for pair in "source.f64:$source_sha" "harness.jar:$dex_sha"; do
  name="${pair%%:*}"; expected="${pair#*:}"
  actual="$(timeout 10 "${a[@]}" shell toybox sha256sum "$remote/$name" | awk '{print $1}')"
  [[ "$expected" == "$actual" ]]
done
for n in 1 2; do
  echo "Starting synthetic x86_64 ART capture $n"
  mkdir "$evidence/run$n"
  timeout 180 "${a[@]}" shell "$dalvik" -Xmx512m -cp "$remote/harness.jar" com.sonicworks.studio.acr.AcrArtHarness "$remote/source.f64" "$remote/run$n" 48000 2 768137 "$source_sha" | tee "$evidence/run$n/command.log"
  grep -Fq 'RENDER_COMPLETE (host comparison still required)' "$evidence/run$n/command.log"
  for f in COMPLETE.properties valve.f64 tape.f64; do
    timeout 90 "${a[@]}" pull "$remote/run$n/$f" "$evidence/run$n/$f"
  done
done
timeout 180 "${a[@]}" shell "$dalvik" -Xmx512m -cp "$remote/harness.jar" com.sonicworks.studio.acr.AcrArtHarness "$remote/source.f64" "$remote/cancel" 48000 2 768137 "$source_sha" --cancel-after-first-write | tee "$evidence/cancellation.log"
grep -Fq CANCELLATION_PROBE_PASS "$evidence/cancellation.log"
timeout 10 "${a[@]}" shell "test ! -e '$remote/cancel'"
python - "$evidence/metadata.json" "$fingerprint" "$host_sha" "$dex_sha" <<'PY'
import json,sys
with open(sys.argv[1],'x') as f:json.dump(dict(serial='emulator-5554',qemu='1',abi='x86_64',sdk='34',fingerprint=sys.argv[2],host_jar_sha256=sys.argv[3],dex_sha256=sys.argv[4],cancellation_probe=True,physical_arm64_validated=False,production_approved=False),f,indent=2)
PY
python "$root/tools/acr_emulator/verify_emulator_capture.py" "$evidence/metadata.json" "$oracle/synth.f64" "$oracle/synth_py_I.f64" "$oracle/synth_py_K.f64" "$dex/host-classes.jar" "$evidence/run1" "$evidence/run2" | tee "$evidence/numerical.log"
