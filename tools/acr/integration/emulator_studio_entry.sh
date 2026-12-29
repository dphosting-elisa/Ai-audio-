#!/usr/bin/env bash
set -euo pipefail
apk="$1"; evidence="$2"; mkdir -p "$evidence"
sdk="${ANDROID_HOME:?}"; adb="$sdk/platform-tools/adb"; emulator="$sdk/emulator/emulator"; serial=emulator-5554
app=com.sonicworks.studio.research
baseline="${3:?existing baseline APK required}"
old=com.sonicworks.studio.astraflexible
[[ -z "$("$adb" devices | awk 'NR>1 && NF>=2 {print $1}')" ]] || exit 2
test -c /dev/kvm; if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then sudo setfacl -m "u:$(id -un):rw" /dev/kvm; fi
manager="$(find "$sdk/cmdline-tools" -path '*/bin/sdkmanager' -type f | sort -V | tail -1)"
timeout 240 "$manager" --sdk_root="$sdk" 'platform-tools' 'emulator' 'system-images;android-34;default;x86_64'
export ANDROID_USER_HOME="$RUNNER_TEMP/acr-integration-android-user" ANDROID_AVD_HOME="$RUNNER_TEMP/acr-integration-avds"
mkdir -p "$ANDROID_USER_HOME" "$ANDROID_AVD_HOME"
echo no | "$(dirname "$manager")/avdmanager" create avd -n acr_integrated -k 'system-images;android-34;default;x86_64' -p "$ANDROID_AVD_HOME/acr_integrated.avd"
# Configure screen size before boot, not via a live SurfaceFlinger resize.
python3 - "$ANDROID_AVD_HOME/acr_integrated.avd/config.ini" <<'PYCFG'
from pathlib import Path
import sys
p=Path(sys.argv[1])
keys={"hw.lcd.width":"720","hw.lcd.height":"1280","hw.lcd.density":"160","skin.name":"720x1280","skin.dynamic":"yes"}
ls=p.read_text().splitlines()
ls=[l for l in ls if l.split("=",1)[0].strip() not in keys]
p.write_text("\n".join(ls+[f"{k}={v}" for k,v in keys.items()])+"\n")
PYCFG
"$emulator" -help-gpu > "$evidence/gpu-help.txt" 2>&1 || true
"$emulator" -avd acr_integrated -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swangle -accel on -cores 2 -memory 3072 -feature -Vulkan > "$evidence/emulator.log" 2>&1 &
pid=$!
cleanup(){
  code=$?
  set +e
  timeout 15 "$adb" -s "$serial" logcat -d -t 1500 > "$evidence/guest-logcat.txt" 2>&1
  timeout 10 "$adb" -s "$serial" emu kill >/dev/null 2>&1
  kill "$pid" 2>/dev/null
  exit "$code"
}
trap cleanup EXIT
a(){ "$adb" -s "$serial" "$@"; }
timeout 180 "$adb" -s "$serial" wait-for-device
for i in $(seq 1 120); do [[ "$(a shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] && break; sleep 2; done
[[ "$(a shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
[[ "$(a shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
a shell input keyevent 82
a shell wm size | tee "$evidence/display.txt"
a shell wm density | tee -a "$evidence/display.txt"
read -r screen_w screen_h < <(python3 - "$evidence/display.txt" <<'PYDISPLAY'
import re,sys
s=open(sys.argv[1]).read()
m=re.findall(r"(?:Physical|Override) size:\s*(\d+)x(\d+)",s)
assert m
print(*m[-1])
PYDISPLAY
)
[[ "$screen_w" -gt 0 && "$screen_h" -gt 0 ]]
a shell dumpsys meminfo | head -30 > "$evidence/memory-before-launch.txt" || true
# Co-install known R8 original-identity baseline, establish private sentinel,
# and assert both packages remain distinct and independently launchable.
a install "$baseline"
a shell run-as "$old" mkdir -p files
a shell "run-as $old sh -c 'echo original-studio-preserved > files/coinstall-sentinel.txt'"
a shell am start -W -n "$old/com.sonicworks.studio.MainActivity" | tee "$evidence/baseline-launch.txt"
grep -F 'Status: ok' "$evidence/baseline-launch.txt"
a shell am force-stop "$old"
a install "$apk"
a shell pm list packages -U | grep -E "^package:($app|$old) uid:" | tee "$evidence/coinstall-packages.txt"
# Exact package names and distinct UIDs, not matching prefixes.
python3 - "$evidence/coinstall-packages.txt" "$app" "$old" <<'PYUID'
import re,sys
data=dict(re.findall(r'package:(\S+) uid:(\d+)',open(sys.argv[1]).read()))
assert all(x in data for x in sys.argv[2:])
assert data[sys.argv[2]]!=data[sys.argv[3]]
PYUID
a shell run-as "$old" cat files/coinstall-sentinel.txt | grep -Fx original-studio-preserved
if a shell run-as "$app" test -e files/coinstall-sentinel.txt;then echo 'Research saw baseline data';exit 2;fi
echo 'SEPARATE_PACKAGE_UID_PRIVATE_DATA=PASS' | tee "$evidence/coinstall-result.txt"
# Workbench must not be externally launchable; shell is neither owner UID nor instrumentation.
(a shell am start -W -n "$app/com.sonicworks.studio.acr.WorkbenchActivity" > "$evidence/direct-launch.txt" 2>&1 || true)
grep -Ei 'permission denial|not exported' "$evidence/direct-launch.txt"
a shell am start -W -n "$app/com.sonicworks.studio.MainActivity" | tee "$evidence/main-launch.txt"
grep -F "Status: ok" "$evidence/main-launch.txt"
a shell pidof "$app" > "$evidence/main-pid.txt"
a shell logcat -d -t 300 > "$evidence/guest-before-ui.txt" 2>&1 || true
dump(){
  for i in $(seq 1 8); do
    if ! kill -0 "$pid" 2>/dev/null; then echo "Host emulator exited before UI evidence ($1)" | tee -a "$evidence/result.txt"; return 2; fi
    if timeout 20 "$adb" -s "$serial" shell uiautomator dump /sdcard/studio-entry.xml >> "$evidence/ui-dump.log" 2>&1 && a pull /sdcard/studio-entry.xml "$evidence/$1.xml" >> "$evidence/ui-dump.log" 2>&1; then return; fi
    sleep 1
  done
  echo "No UI dump: $1" | tee -a "$evidence/result.txt"; return 2
}
point(){
 python - "$evidence/$1.xml" "$2" <<'PY'
import re,sys,xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).iter('node'):
 if n.get('text')==sys.argv[2] and n.get('enabled')=='true':
  x,y,X,Y=map(int,re.findall(r'\d+',n.get('bounds')))
  if X>x and Y>y:
   print((x+X)//2,(y+Y)//2);break
else:raise SystemExit(1)
PY
}
tap(){ local c;c="$(point "$1" "$2")";a shell input tap $c; }
sleep 2
found=0
for i in $(seq 1 10);do
 dump studio
 if c="$(point studio 'Open ACR Workbench')";then a shell input tap $c;found=1;break;fi
 a shell input swipe "$((screen_w/2))" "$((screen_h*4/5))" "$((screen_w/2))" "$((screen_h/3))" 450;sleep 1
done
[[ "$found" == 1 ]]
sleep 2;dump workbench
grep -F 'Run device checks' "$evidence/workbench.xml"
main="$(a shell pidof "$app" | tr -d '\r')"
acr="$(a shell pidof "$app:acr_workbench" | tr -d '\r')"
[[ -n "$main" && -n "$acr" && "$main" != "$acr" ]]
echo "Private process distinct from Studio: PASS" | tee "$evidence/process.txt"
tap workbench 'Run device checks'
for i in $(seq 1 150);do
 if a shell run-as "$app" cat files/lab-report.txt > "$evidence/validation.txt" 2>/dev/null && grep -q '^auditionAdmission=PASS' "$evidence/validation.txt";then break;fi
 if grep -Eq '^result=(FAIL|CANCELLED)$' "$evidence/validation.txt";then cat "$evidence/validation.txt";exit 2;fi
 sleep 2
done
grep -Fx 'syntheticAnchorHashes=PASS' "$evidence/validation.txt"
grep -Fx 'valveSha256=74445c19eccaeaae5bb0ff053ce6e35f1b9e4eaf438b9de02887114614f0f4a3' "$evidence/validation.txt"
grep -Fx 'tapeSha256=e4b2fd63d7370e3bb77a3310ec851a6e53a822d3552e88acf519e888eded21e5' "$evidence/validation.txt"
grep -Fx 'auditionAdmission=PASS' "$evidence/validation.txt"
sleep 1;dump admitted;tap admitted 'Close audition';sleep 2
a shell input keyevent 4;sleep 2;dump returned
grep -F 'SonicWorks Studio' "$evidence/returned.xml"
if a shell run-as "$app" ls cache | grep '^acr-workbench-private-';then echo 'ACR private scratch remains';exit 2;fi
echo 'STUDIO_ENTRY_PRIVATE_PROCESS_ANCHORS_RETURN_CLEANUP=PASS' | tee "$evidence/result.txt"

# DSR Workbench is an independently gated private activity; keep the preceding
# original ACR entry/anchor/cleanup test intact.
(a shell am start -W -n "$app/com.sonicworks.studio.DsrWorkbenchActivity" > "$evidence/dsr-direct-launch.txt" 2>&1 || true)
grep -Ei 'permission denial|not exported' "$evidence/dsr-direct-launch.txt"
find_control(){
  local name="$1" label="$2" direction="${3:-down}" coords
  for i in $(seq 1 12);do
    dump "$name"
    if coords="$(point "$name" "$label")";then echo "$coords";return;fi
    if [[ "$direction" == up ]];then
      a shell input swipe "$((screen_w/2))" "$((screen_h/3))" "$((screen_w/2))" "$((screen_h*4/5))" 400
    else
      a shell input swipe "$((screen_w/2))" "$((screen_h*4/5))" "$((screen_w/2))" "$((screen_h/3))" 400
    fi
    sleep 1
  done
  return 2
}
coords="$(find_control dsr-studio 'Open DSR Workbench')";a shell input tap $coords;sleep 2;dump dsr-open
grep -F 'DSR Workbench' "$evidence/dsr-open.xml"
dsr="$(a shell pidof "$app:dsr_workbench" | tr -d '\r')"
main="$(a shell pidof "$app" | tr -d '\r')"
[[ -n "$dsr" && -n "$main" && "$dsr" != "$main" ]]
echo 'DSR private process distinct: PASS' | tee "$evidence/dsr-process.txt"
wait_dsr(){
  local name="$1" key="$2" second="${3:-}"
  for i in $(seq 1 180);do
    if a shell run-as "$app" cat files/dsr-report.txt > "$evidence/$name.txt" 2>/dev/null;then
      if grep -q '^result=FAIL$' "$evidence/$name.txt";then cat "$evidence/$name.txt";return 2;fi
      if grep -Fxq "$key" "$evidence/$name.txt" && { [[ -z "$second" ]] || grep -Fxq "$second" "$evidence/$name.txt"; };then return;fi
    fi
    sleep 2
  done
  cat "$evidence/$name.txt";return 2
}
tap dsr-open 'Synthetic device check'
wait_dsr dsr-import 'import.sourceSnapshot=PASS'
coords="$(find_control dsr-choose-h 'H — Musical Protection')";a shell input tap $coords
wait_dsr dsr-h 'comparisonAdmission=PASS' 'profile=H'
grep -Fx 'H.alignment=same E-derived raw G; no delivery gain' "$evidence/dsr-h.txt"
grep -Fx 'sourceSnapshot=PASS' "$evidence/dsr-h.txt"
# Obtain both A/B and transport controls in one viewport before starting the
# four-second fixture, then switch at the current position without extra UI dumps.
pcoords="$(find_control dsr-play 'Play')"
bcoords="$(point dsr-play 'Processed')"
a shell input tap $pcoords;sleep 1.3
a shell input tap $bcoords;sleep .6
a shell input tap $pcoords;sleep 1
dump dsr-paused
grep -F '▶ Processed' "$evidence/dsr-paused.xml"
grep -F 'text="Play"' "$evidence/dsr-paused.xml"
python - "$evidence/dsr-paused.xml" <<'PYDSR'
import sys,re,xml.etree.ElementTree as ET
texts=[n.get("text","") for n in ET.parse(sys.argv[1]).iter("node")]
clocks=[s for s in texts if re.fullmatch(r"\d\d:\d\d / \d\d:\d\d",s)]
assert clocks and not clocks[0].startswith("00:00 /"),clocks
print("Float32 media playback advanced across A/B:",clocks)
PYDSR
# Blind trial must hide named metrics/slots and export controls until reveal.
coords="$(find_control dsr-start-blind 'Start blind comparison')";a shell input tap $coords
sleep 1
coords="$(find_control dsr-blind 'Finish blind comparison')"
python - "$evidence/dsr-blind.xml" <<'PYBLIND'
import sys,xml.etree.ElementTree as ET
nodes=list(ET.parse(sys.argv[1]).iter("node"))
texts=[n.get("text","") for n in nodes]
assert "▶ A" in texts and "B" in texts,texts
assert not any(t.startswith("Matched original") or "Matched original " in t for t in texts)
assert "Original" not in texts and "Processed" not in texts and "▶ Original" not in texts and "▶ Processed" not in texts
assert not any(n.get("text") in ("Verify 24-bit WAV locally","Export processed 24-bit WAV","Copy validation report") and n.get("enabled")=="true" for n in nodes)
PYBLIND
a shell input tap $coords;sleep 1;dump dsr-blind-dialog
tap dsr-blind-dialog 'No preference'
wait_dsr dsr-blind-reveal 'blind.choice=NO_PREFERENCE' 'profile=H'
python - "$evidence/dsr-blind-reveal.txt" <<'PYREVEAL'
import sys
kv=dict(l.rstrip().split("=",1) for l in open(sys.argv[1]) if "=" in l)
assert {kv["blind.A"],kv["blind.B"]}=={"Original","Processed"}
assert kv["blind.preferred"]=="No preference"
assert kv["productionApproved"]=="false"
PYREVEAL
echo 'DSR_BLIND_MAPPING_REVEAL=PASS' | tee "$evidence/dsr-blind-result.txt"
coords="$(find_control dsr-verify 'Verify 24-bit WAV locally')";a shell input tap $coords
wait_dsr dsr-h-wav 'exportVerification=PASS' 'profile=H'
grep -Fx 'export.localReadback=PASS' "$evidence/dsr-h-wav.txt"
# Test C (E then historical dehiss) in actual app as a second path.
coords="$(find_control dsr-choose-c 'C — Expressive Clean' up)";a shell input tap $coords
wait_dsr dsr-c 'comparisonAdmission=PASS' 'profile=C'
coords="$(find_control dsr-c-verify 'Verify 24-bit WAV locally')";a shell input tap $coords
wait_dsr dsr-c-wav 'exportVerification=PASS' 'profile=C'
grep -Fx 'export.localReadback=PASS' "$evidence/dsr-c-wav.txt"
# Other profiles also pass the actual Android import/render/match/export path.
for entry in 'E|E — Reconstruction only' 'D|D — Dehiss only' 'G|G — Noise Fingerprint';do
  code="${entry%%|*}";label="${entry#*|}"
  coords="$(find_control "dsr-choose-$code" "$label" up)";a shell input tap $coords
  wait_dsr "dsr-$code" 'comparisonAdmission=PASS' "profile=$code"
  coords="$(find_control "dsr-verify-$code" 'Verify 24-bit WAV locally')";a shell input tap $coords
  wait_dsr "dsr-$code-wav" 'exportVerification=PASS' "profile=$code"
  grep -Fx 'export.localReadback=PASS' "$evidence/dsr-$code-wav.txt"
done
coords="$(find_control dsr-close 'Close recording' up)";a shell input tap $coords
wait_dsr dsr-clean 'scratchCleanup=PASS'
a shell input keyevent 4;sleep 2;dump dsr-return
grep -F 'SonicWorks Studio' "$evidence/dsr-return.xml"
if a shell run-as "$app" ls cache | grep -E '^dsr-workbench-private-|^dsr-fixture-';then echo 'DSR scratch remains';exit 2;fi
echo 'DSR_PRIVATE_ENTRY_ALL_FIVE_MATCHED_PLAYBACK_BLIND_WAV_READBACK_CLEANUP=PASS' | tee "$evidence/dsr-result.txt"

# Verify the installed original after the research tests.
a shell run-as "$old" cat files/coinstall-sentinel.txt | grep -Fx original-studio-preserved
a shell am force-stop "$app"
a shell am start -W -n "$old/com.sonicworks.studio.MainActivity" | tee "$evidence/baseline-final-launch.txt"
grep -F 'Status: ok' "$evidence/baseline-final-launch.txt"
echo 'ORIGINAL_STUDIO_PRESERVED_AND_LAUNCHABLE=PASS' | tee -a "$evidence/coinstall-result.txt"
