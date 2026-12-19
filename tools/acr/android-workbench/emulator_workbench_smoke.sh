#!/usr/bin/env bash
set -euo pipefail
apk="$1"; evidence="$2"
sdk="${ANDROID_SDK_ROOT:?}"; adb="$sdk/platform-tools/adb"; emu="$sdk/emulator/emulator"; serial=emulator-5554
app=com.sonicworks.research.acr.workbench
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
a shell wm size 1080x1920
a shell wm density 240
a install "$apk"
a shell am start -W -n "$app/com.sonicworks.studio.acr.WorkbenchActivity"
dump(){
    local name="$1"
    for i in $(seq 1 8); do
        if a shell uiautomator dump /sdcard/acr-view.xml >/dev/null 2>&1 && a pull /sdcard/acr-view.xml "$evidence/$name.xml" >/dev/null 2>&1; then return; fi
        sleep 1
    done
    return 2
}
point(){
    python - "$evidence/$1.xml" "$2" <<'PY'
import re,sys,xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).iter('node'):
    if n.get('text')==sys.argv[2] and n.get('enabled')=='true':
        x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
        assert x2>x1 and y2>y1
        print((x1+x2)//2,(y1+y2)//2)
        break
else: raise SystemExit('Missing enabled control: '+sys.argv[2])
PY
}
tap(){
    local coords
    coords="$(point "$1" "$2")"
    a shell input tap $coords
}
wait_report(){
    local key="$1";local name="$2"
    for i in $(seq 1 150); do
        if a shell run-as "$app" cat files/lab-report.txt > "$evidence/$name.txt" 2>/dev/null && grep -q "^$key" "$evidence/$name.txt"; then return; fi
        if grep -Eq '^result=(FAIL|CANCELLED)$' "$evidence/$name.txt"; then cat "$evidence/$name.txt";return 2;fi
        sleep 3
    done
    cat "$evidence/$name.txt";return 2
}
dump initial
tap initial 'Run device checks'
wait_report 'deviceChecks=PASS' device-checks
grep -Fx 'syntheticAnchorHashes=PASS' "$evidence/device-checks.txt"
grep -Fx 'sourceSha256=654d540fb1fc3437ada1c6774c9b08d07e9f232299081155d009edb278463781' "$evidence/device-checks.txt"
grep -Fx 'valveSha256=74445c19eccaeaae5bb0ff053ce6e35f1b9e4eaf438b9de02887114614f0f4a3' "$evidence/device-checks.txt"
grep -Fx 'tapeSha256=e4b2fd63d7370e3bb77a3310ec851a6e53a822d3552e88acf519e888eded21e5' "$evidence/device-checks.txt"
wait_report 'auditionAdmission=PASS' audition-report
sleep 1
dump admitted
# Read actual UI position, select same button again to pause after playing.
tap admitted 'Play'
sleep 2
tap admitted 'Play'
sleep 1
dump paused
python - "$evidence/paused.xml" <<'PY'
import re,sys,xml.etree.ElementTree as ET
texts=[n.get('text','') for n in ET.parse(sys.argv[1]).iter('node')]
assert any('Paused' in t and '48 kHz stereo' in t for t in texts),texts
clocks=[t for t in texts if re.fullmatch(r'\d\d:\d\d / \d\d:\d\d',t)]
assert clocks and clocks[0]!='00:00 / 00:16',clocks
print('AudioTrack head advanced before pause:',clocks)
PY
tap paused 'Valve I — Analogue Valve'
sleep 1
dump selected
grep -F '▶ Valve I — Analogue Valve' "$evidence/selected.xml"
tap selected 'Start blind comparison'
sleep 1
dump blind
python - "$evidence/blind.xml" <<'PYBLIND'
import sys,xml.etree.ElementTree as ET
nodes=list(ET.parse(sys.argv[1]).iter('node'))
texts={n.get('text','') for n in nodes}
assert {'▶ A','B','C','Reveal profiles','Blind comparison: identities and measurements hidden'} <= texts, texts
assert not any('Valve I' in t or 'Hybrid Tape K' in t or 'Matched loudness' in t or 'Copy validation report' in t for t in texts),texts
assert any(n.get('text')=='Restore named order' and n.get('enabled')=='false' for n in nodes)
print('Blind UI concealment PASS')
PYBLIND
tap blind 'Reveal profiles'
sleep 1
dump revealed
tap revealed 'Restore named order'
sleep 1
dump restored
grep -F '▶ Original' "$evidence/restored.xml"
tap restored 'Play'
sleep 2
a shell input keyevent HOME
sleep 1
a shell am start -W -n "$app/com.sonicworks.studio.acr.WorkbenchActivity"
sleep 1
dump resumed
grep -F 'Paused' "$evidence/resumed.xml"
tap resumed 'Close audition'
sleep 1
dump closed
grep -F 'Ready to choose another WAV' "$evidence/closed.xml"
# Import a different, 24-bit WAV through actual system DocumentsUI.
a shell mkdir -p /sdcard/Download
a push "$3" /sdcard/Download/ACR_workbench_fixture.wav
a shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/ACR_workbench_fixture.wav >/dev/null || true
tap closed 'Choose your WAV recording'
sleep 2
dump open-picker
picker_point(){
    python - "$evidence/$1.xml" "$2" <<'PY'
import re,sys,xml.etree.ElementTree as ET
q=sys.argv[2].casefold()
for n in ET.parse(sys.argv[1]).iter('node'):
    values=[n.get('text',''),n.get('content-desc',''),n.get('resource-id','').split('/')[-1]]
    if any(q==v.casefold() for v in values) and n.get('enabled')=='true':
        x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
        if x2>x1 and y2>y1: print((x1+x2)//2,(y1+y2)//2);break
else: raise SystemExit(1)
PY
}
picker_tap(){ local coords;coords="$(picker_point "$1" "$2")" || return 1;a shell input tap $coords; }
if ! picker_tap open-picker ACR_workbench_fixture.wav; then
    picker_tap open-picker 'Show roots' || picker_tap open-picker 'Open navigation drawer' || a shell input tap 48 80
    sleep 1;dump roots
    picker_tap roots Downloads || picker_tap roots Download
    sleep 1;dump downloads
    picker_tap downloads ACR_workbench_fixture.wav
fi
wait_report 'import.bits=24' imported
grep -Fx 'captureIntegrity=PASS' "$evidence/imported.txt"
grep -Fx 'scope=unrestricted WAV capture integrity; not independent Python parity' "$evidence/imported.txt"
sleep 1;dump generic-admitted
tap generic-admitted 'Export Valve I • 24-bit WAV'
sleep 2;dump save-picker
picker_tap save-picker Save || picker_tap save-picker action_menu_save
sleep 2;wait_report 'exportVerification=PASS' exported
grep -Fx 'export.destinationReadback=PASS' "$evidence/exported.txt"
grep -Fx 'export.localReadback=PASS' "$evidence/exported.txt"
grep -Fx 'export.profile=VALVE_I' "$evidence/exported.txt"
a pull /sdcard/Download/ACR_workbench_fixture.wav "$evidence/source-after.wav"
cmp "$3" "$evidence/source-after.wav"
rm "$evidence/source-after.wav"
sleep 1;dump generic-ready
tap generic-ready 'Close audition'
sleep 1
a shell run-as "$app" ls cache > "$evidence/cache-list.txt"
! grep -F 'acr-workbench-private-' "$evidence/cache-list.txt"
a logcat -d -t 300 > "$evidence/app-logcat.txt"
a uninstall "$app"
echo 'Synthetic anchors, AudioTrack, blind UI, actual 24-bit SAF import/export, source unchanged, cleanup: PASS' > "$evidence/playback-test.txt"
