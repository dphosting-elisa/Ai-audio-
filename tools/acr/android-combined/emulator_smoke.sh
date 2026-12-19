#!/usr/bin/env bash
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux && $# == 2 ]]
apk=$(realpath "$1"); e=$(realpath "$2"); [[ "$e" == "$RUNNER_TEMP/"* && -d "$e" ]]
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"; adb="$sdk/platform-tools/adb"; emu="$sdk/emulator/emulator"
pkg=com.sonicworks.research.acr.combined; a=("$adb" -s emulator-5554)
[[ -c /dev/kvm && -r /dev/kvm && -w /dev/kvm ]]
! "$adb" devices | grep -q '^emulator-5554[[:space:]]'
"$emu" -avd acr_chain_api34 -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect -accel on -cores 2 -memory 3072 > "$e/emulator.log" 2>&1 &
pid=$!
trap 'timeout 10 "${a[@]}" logcat -d > "$e/logcat.txt" 2>/dev/null || true; timeout 10 "${a[@]}" emu kill >/dev/null 2>&1 || true; kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true' EXIT
ready=false
for n in $(seq 1 60); do
    kill -0 "$pid" 2>/dev/null || exit 2
    if [[ "$(timeout 5 "${a[@]}" shell getprop sys.boot_completed 2>/dev/null|tr -d '\r' || true)" == 1 ]]; then ready=true; break; fi
    sleep 3
done
[[ "$ready" == true ]]
prop(){ timeout 10 "${a[@]}" shell getprop "$1"|tr -d '\r'; }
[[ "$(prop ro.kernel.qemu)" == 1 && "$(prop ro.product.cpu.abi)" == x86_64 && "$(prop ro.build.version.sdk)" == 34 ]]
printf 'sdk=%s\nabi=%s\nqemu=%s\n' "$(prop ro.build.version.sdk)" "$(prop ro.product.cpu.abi)" "$(prop ro.kernel.qemu)" > "$e/device.txt"
timeout 90 "${a[@]}" install "$apk"
timeout 10 "${a[@]}" shell wm size 1080x1920
timeout 10 "${a[@]}" shell wm density 240
timeout 10 "${a[@]}" shell input keyevent 82
timeout 15 "${a[@]}" shell am start -W -n "$pkg/com.sonicworks.studio.acr.CombinedActivity"
sleep 2
timeout 20 "${a[@]}" shell uiautomator dump /sdcard/acr-chain-ui.xml
timeout 15 "${a[@]}" pull /sdcard/acr-chain-ui.xml "$e/ui.xml"
coords(){ python3 - "$e/ui.xml" "$1" <<'PY'
import re,sys,xml.etree.ElementTree as ET
matches=[el for el in ET.parse(sys.argv[1]).iter('node') if el.get('text')==sys.argv[2]]
assert len(matches)==1,(sys.argv[2],len(matches))
x,y,x2,y2=map(int,re.findall(r'\d+',matches[0].get('bounds')))
print((x+x2)//2,(y+y2)//2)
PY
}
read -r sx sy <<<"$(coords 'Run synthetic validation')"
read -r cx cy <<<"$(coords 'Cancel')"
await_report(){
    local f="$1" attempt
    for attempt in $(seq 1 150); do
        if timeout 5 "${a[@]}" exec-out run-as "$pkg" cat files/last-report.txt > "$f" 2>/dev/null && grep -q '^outcome=' "$f"; then cat "$f";return;fi
        sleep 2
    done
    echo 'Timeout waiting for application receipt' >&2;return 1
}
for n in 1 2; do
    timeout 10 "${a[@]}" shell run-as "$pkg" rm -f files/last-report.txt
    timeout 10 "${a[@]}" shell input tap "$sx" "$sy"
    await_report "$e/run$n.txt"
    grep -Fx 'outcome=PASS' "$e/run$n.txt"
    grep -Fx 'scratchCleanup=true' "$e/run$n.txt"
    grep -Fx 'anchorHashes=PASS' "$e/run$n.txt"
    grep -Fx 'workerLifecycle=PASS' "$e/run$n.txt"
    grep -Fx 'workerCount=10' "$e/run$n.txt"
    timeout 10 "${a[@]}" shell run-as "$pkg" ls -A cache/acr-chain > "$e/scratch$n.txt"
    [[ ! -s "$e/scratch$n.txt" ]]
    sleep 1
done
python3 - "$e" <<'PY'
import pathlib,sys
p=pathlib.Path(sys.argv[1])
def load(name):return dict(line.split('=',1) for line in (p/name).read_text().splitlines() if '=' in line)
a,b=load('run1.txt'),load('run2.txt')
for key in ('M','A_I','A_K','I_M','K_M','M_I','M_K'):
 assert len(a[key+'.sha256'])==64 and a[key+'.sha256']==b[key+'.sha256']
for r in [a,b]:
 ids={v for k,v in r.items() if k.endswith('.pid')}
 assert len(ids)==10 and r['controllerPid'] not in ids
 assert all(v=='true' for k,v in r.items() if k.endswith('.workerProcess'))
 assert r['explicitDehiss']=='false' and r['productionApproved']=='false'
for key in ('M','I_M','K_M','M_I','M_K'):
 for metric in ('finalLufs','finalAcrPeak','finalFloatProjectionPeak'):
  assert a[key+'.'+metric]==b[key+'.'+metric]
(p/'repeat.txt').write_text('allSevenAnchorHashesRepeat=PASS\nseparateWorkerPids=PASS\n')
PY
# Cancel while a real private worker is running (not a simulated cancellation).
timeout 10 "${a[@]}" shell run-as "$pkg" rm -f files/last-report.txt
timeout 10 "${a[@]}" shell input tap "$sx" "$sy"
observed=false
for n in $(seq 1 80); do
    if timeout 3 "${a[@]}" shell pidof "$pkg:worker" | grep -E '[0-9]' && timeout 3 "${a[@]}" shell run-as "$pkg" find cache/acr-chain -type d -name master_base | grep -F master_base; then observed=true;break;fi
    sleep .15
done
[[ "$observed" == true ]]
timeout 10 "${a[@]}" shell input tap "$cx" "$cy"
await_report "$e/cancel.txt"
grep -Fx 'outcome=CANCELLED' "$e/cancel.txt"
grep -Fx 'scratchCleanup=true' "$e/cancel.txt"
timeout 10 "${a[@]}" shell run-as "$pkg" ls -A cache/acr-chain > "$e/scratch-cancel.txt"
[[ ! -s "$e/scratch-cancel.txt" ]]
