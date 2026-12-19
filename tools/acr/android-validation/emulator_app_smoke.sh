#!/usr/bin/env bash
# Disposable CI emulator only. Not physical device validation.
set -euo pipefail
apk="$1"; evidence="$2"
sdk="${ANDROID_SDK_ROOT:?}"; adb="$sdk/platform-tools/adb"; emu="$sdk/emulator/emulator"; serial=emulator-5554
app=com.sonicworks.research.acr.validation
[[ -z "$("$adb" devices | awk 'NR>1 && NF>=2 {print $1}')" ]] || { echo 'Unexpected connected device'; exit 2; }
"$emu" -avd acr_synthetic_api34 -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect -accel on -cores 2 -memory 3072 > "$evidence/emulator.log" 2>&1 &
pid=$!
trap '"$adb" -s "$serial" emu kill >/dev/null 2>&1 || true; kill "$pid" 2>/dev/null || true' EXIT
a(){ "$adb" -s "$serial" "$@"; }
timeout 180 "$adb" -s "$serial" wait-for-device
for i in $(seq 1 120); do
    if [[ "$(a shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]; then break; fi
    sleep 2
done
[[ "$(a shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
[[ "$(a shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
a shell input keyevent 82
a install "$apk"
a shell am start -W -n "$app/com.sonicworks.studio.acr.ValidationActivity"
# Trigger the exact same button as the phone operator, without test-only IPC.
for i in $(seq 1 8); do
    if a shell uiautomator dump /sdcard/acr-view.xml >/dev/null 2>&1 && a pull /sdcard/acr-view.xml "$evidence/ui.xml" >/dev/null 2>&1; then
        if point="$(python - "$evidence/ui.xml" <<'PY'
import re, sys, xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).iter('node'):
    if n.get('text')=='Run validation' and n.get('enabled')=='true':
        x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
        print((x1+x2)//2,(y1+y2)//2)
        break
else:
    raise SystemExit(2)
PY
)"; then break; fi
    fi
    sleep 2
done
[[ -n "${point:-}" ]]
read -r x y <<< "$point"
a shell input tap "$x" "$y"
for i in $(seq 1 120); do
    if a shell run-as "$app" cat files/validation-report.txt > "$evidence/app-report.txt" 2>/dev/null && grep -q '^productionApproved=false' "$evidence/app-report.txt"; then break; fi
    sleep 3
done
cat "$evidence/app-report.txt"
python - "$evidence/app-report.txt" <<'PY'
import pathlib,sys,math
lines=pathlib.Path(sys.argv[1]).read_text().splitlines()
report=dict(line.split('=',1) for line in lines if '=' in line)
assert report['syntheticNumericalParity']=='PASS'
assert report['physicalDeviceAttested']=='false'
assert report['s23Arm64RuntimeClaim']=='false'
assert report['productionApproved']=='false'
assert report['repeatByteIdentical']==report['cancellationProbe']==report['scratchCleanup']=='true'
assert report['frames']=='768137'
assert report['vm'].lower()=='dalvik' and 'x86_64' in report['arch']
for profile in ('valve','tape'):
    assert report[f'run1.{profile}.sha256']==report[f'run2.{profile}.sha256']
    for r in ('run1','run2'):
        for metric,limit in [('maxAbs',1e-10),('rms',1e-11),('boundaryMax',1e-10)]:
            v=float(report[f'{r}.{profile}.{metric}'])
            assert math.isfinite(v) and 0<=v<=limit
print('Application-process synthetic emulator parity PASS; not physical ARM64 validation')
PY
a shell run-as "$app" ls cache > "$evidence/cache-list.txt"
! grep -Fx synthetic-validation "$evidence/cache-list.txt"
a shell am force-stop "$app"
a logcat -d -t 400 > "$evidence/app-logcat.txt"
a uninstall "$app"
