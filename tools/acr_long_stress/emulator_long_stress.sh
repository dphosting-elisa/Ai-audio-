#!/usr/bin/env bash
# CI-only, synthetic duration-matched Android shell stress. No APK, no real device.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux ]] || { echo 'CI Linux emulator only'; exit 2; }
[[ $# == 3 ]] || { echo 'usage: emulator_long_stress.sh reference_root dex_dir evidence_dir'; exit 2; }
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
refs="$(realpath "$1")"; dex="$(realpath "$2")"; evidence="$(realpath "$3")"
[[ "$refs" == "$RUNNER_TEMP/"* && "$evidence" == "$RUNNER_TEMP/"* && -d "$evidence" ]]
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"; adb="$sdk/platform-tools/adb"; emu="$sdk/emulator/emulator"
serial=emulator-5554; a=("$adb" -s "$serial")
(cd "$dex"; sha256sum -c SHA256SUMS.txt)
host_sha="$(sha256sum "$dex/host-classes.jar" | cut -d' ' -f1)"
dex_sha="$(sha256sum "$dex/acr-art-harness.jar" | cut -d' ' -f1)"
[[ -c /dev/kvm && -r /dev/kvm && -w /dev/kvm ]]
"$emu" -accel-check
if "$adb" devices | grep -q "^$serial[[:space:]]"; then echo 'Unexpected pre-existing emulator'; exit 2; fi
"$emu" -avd acr_synthetic_api34 -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect -accel on -cores 2 -memory 3072 -partition-size 4096 > "$evidence/emulator.log" 2>&1 &
pid=$!
trap 'timeout 10 "${a[@]}" emu kill >/dev/null 2>&1 || true; kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true' EXIT
ready=false
for i in $(seq 1 60); do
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
python - "$evidence/metadata.json" "$fingerprint" "$host_sha" "$dex_sha" <<'PY'
import json,sys
with open(sys.argv[1],'x') as f:json.dump(dict(serial='emulator-5554',qemu='1',abi='x86_64',sdk='34',fingerprint=sys.argv[2],host_jar_sha256=sys.argv[3],dex_sha256=sys.argv[4],physical_arm64_validated=False,production_approved=False),f,indent=2)
PY
for fixture in 214s 274s; do
  ref="$refs/$fixture"
  dest="$evidence/$fixture"
  mkdir "$dest"; cp "$ref/REFERENCE.json" "$dest/REFERENCE.json"
  vals="$(PYTHONPATH="$root/tools/acr_long_stress" python - "$ref" <<'PY'
import json,sys
from pathlib import Path
from verify_long_capture import check_manifest
from verify_art_capture import sha,need
p=Path(sys.argv[1]); m=json.loads((p/'REFERENCE.json').read_text());check_manifest(m)
for f,h in m['sha256'].items():need((p/f).stat().st_size==16*m['frames'] and sha(p/f)==h,'Reference identity mismatch')
print(m['frames'],m['sha256']['synth.f64'])
PY
)"
  read -r frames source_sha <<< "$vals"
  [[ "$frames" == 10314240 || "$frames" == 13198080 ]]
  [[ "$source_sha" =~ ^[0-9a-f]{64}$ ]]
  free_kib="$(timeout 10 "${a[@]}" shell df -k /data/local/tmp | tail -1 | awk '{print $4}')"
  [[ "$free_kib" =~ ^[0-9]+$ && $((free_kib*1024)) -ge $((80*frames+64*1024*1024)) ]]
  remote="/data/local/tmp/acr-duration-ci-$(python -c 'import secrets;print(secrets.token_hex(12))')"
  timeout 10 "${a[@]}" shell "umask 077; mkdir '$remote'"
  timeout 120 "${a[@]}" push "$ref/synth.f64" "$remote/source.f64"
  timeout 30 "${a[@]}" push "$dex/acr-art-harness.jar" "$remote/harness.jar"
  for pair in "source.f64:$source_sha" "harness.jar:$dex_sha"; do
    name="${pair%%:*}"; expected="${pair#*:}"
    actual="$(timeout 30 "${a[@]}" shell toybox sha256sum "$remote/$name" | awk '{print $1}')"
    [[ "$expected" == "$actual" ]]
  done
  for heap in 512 256; do
    echo "Starting $fixture synthetic ART render at $heap MiB heap"
    run="$dest/heap$heap"; mkdir "$run"
    timeout 240 "${a[@]}" shell "$dalvik" "-Xmx${heap}m" -cp "$remote/harness.jar" com.sonicworks.studio.acr.AcrArtHarness "$remote/source.f64" "$remote/heap$heap" 48000 2 "$frames" "$source_sha" | tee "$run/command.log"
    grep -Fq 'RENDER_COMPLETE (host comparison still required)' "$run/command.log"
    for f in COMPLETE.properties valve.f64 tape.f64; do
      timeout 120 "${a[@]}" pull "$remote/heap$heap/$f" "$run/$f"
    done
  done
  python "$root/tools/acr_long_stress/verify_long_capture.py" "$evidence/metadata.json" "$ref" "$dex/host-classes.jar" "$dest/heap512" "$dest/heap256" | tee "$dest/numerical.log"
  # Once both complete captures have been independently checked, cancellation at each length.
  timeout 180 "${a[@]}" shell "$dalvik" -Xmx256m -cp "$remote/harness.jar" com.sonicworks.studio.acr.AcrArtHarness "$remote/source.f64" "$remote/cancel" 48000 2 "$frames" "$source_sha" --cancel-after-first-write | tee "$dest/cancellation.log"
  grep -Fq CANCELLATION_PROBE_PASS "$dest/cancellation.log"
  timeout 10 "${a[@]}" shell "test ! -e '$remote/cancel'"
  # Delete only the isolated virtual-device directory, only after complete evidence.
  [[ "$remote" =~ ^/data/local/tmp/acr-duration-ci-[a-f0-9]{24}$ ]]
  timeout 30 "${a[@]}" shell "rm -rf -- '$remote'"
  timeout 10 "${a[@]}" shell "test ! -e '$remote'"
done
echo 'BOTH DURATION-MATCHED SYNTHETIC X86_64 ART DIAGNOSTICS PASS; NO HISTORICAL OR PHYSICAL APPROVAL'
