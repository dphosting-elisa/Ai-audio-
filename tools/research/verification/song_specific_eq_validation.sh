#!/usr/bin/env bash
set -Eeuo pipefail
trap 'rc=$?; echo "Selected export gate failure, line $LINENO status $rc" >&2' ERR
apk="$1"; evidence="$2"; mkdir -p "$evidence"
sdk="${ANDROID_HOME:?}"; adb="$sdk/platform-tools/adb"; emulator="$sdk/emulator/emulator"; serial=emulator-5554
app=com.sonicworks.studio.research
"$adb" devices | tee "$evidence/initial-adb-devices.txt"
[[ -z "$("$adb" devices | awk 'NR>1 && NF>=2 {print $1}')" ]] || { echo 'Runner must have no existing Android devices before this dedicated emulator gate' >&2; exit 2; }
test -c /dev/kvm; if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then sudo setfacl -m "u:$(id -un):rw" /dev/kvm; fi
manager="$(find "$sdk/cmdline-tools" -path '*/bin/sdkmanager' -type f | sort -V | tail -1)"
timeout 240 "$manager" --sdk_root="$sdk" 'platform-tools' 'emulator' 'system-images;android-34;default;x86_64'
export ANDROID_USER_HOME="$RUNNER_TEMP/order-validation-android-user" ANDROID_AVD_HOME="$RUNNER_TEMP/order-validation-avds"
mkdir -p "$ANDROID_USER_HOME" "$ANDROID_AVD_HOME"
echo no | "$(dirname "$manager")/avdmanager" create avd -n order_validated -k 'system-images;android-34;default;x86_64' -p "$ANDROID_AVD_HOME/order_validated.avd"
# Configure screen size before boot, not via a live SurfaceFlinger resize.
python3 - "$ANDROID_AVD_HOME/order_validated.avd/config.ini" <<'PYCFG'
from pathlib import Path
import sys
p=Path(sys.argv[1])
keys={"hw.lcd.width":"720","hw.lcd.height":"1280","hw.lcd.density":"160","skin.name":"720x1280","skin.dynamic":"yes"}
ls=p.read_text().splitlines()
ls=[l for l in ls if l.split("=",1)[0].strip() not in keys]
p.write_text("\n".join(ls+[f"{k}={v}" for k,v in keys.items()])+"\n")
PYCFG
"$emulator" -help-gpu > "$evidence/gpu-help.txt" 2>&1 || true
"$emulator" -avd order_validated -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swangle -accel on -cores 2 -memory 3072 -feature -Vulkan > "$evidence/emulator.log" 2>&1 &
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
a install "$apk"
# Workbench must not be externally launchable; shell is neither owner UID nor instrumentation.
(a shell am start -W -n "$app/com.sonicworks.studio.UnifiedAuditionActivity" > "$evidence/direct-launch.txt" 2>&1 || true)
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

# Host-created nonmusical deterministic engineering controls, not recordings.
work="$(mktemp -d "$RUNNER_TEMP/saf-fixtures.XXXXXX")"
python3 - "$work" <<'PYFIX'
import math, random, struct, sys, wave
from pathlib import Path
p=Path(sys.argv[1]);fs=48000
def write(name,frames,generate):
    with wave.open(str(p/name),"wb") as w:
        w.setparams((2,2,fs,frames,'NONE','not compressed'))
        payload=bytearray()
        for i in range(frames):
            l,r=generate(i/fs)
            for x in (l,r):
                q=round(x*32768)
                assert -32768<=q<=32767
                payload.extend(struct.pack('<h',q))
        w.writeframes(payload)
rng=random.Random(7393)
def dsr(t):
    env=.1+.9*(.5+.5*math.sin(2*math.pi*.47*t))**2
    return tuple(env*(.16*math.sin(2*math.pi*(207+c*38)*t)+.052*math.sin(2*math.pi*(6217+c*1001)*t))+.015*(rng.random()-.5) for c in (0,1))
hz=(250,315,400,500,560,630,710,800,1000,1250,1600,2000,2500,3150)
rng=random.Random(921875);phase=[rng.random()*2*math.pi for f in hz]
def aar(t):
    mid=side=0
    for f,p in zip(hz,phase):
        amplitude=.065 if 500<=f<=800 else .018
        v=2*math.pi*f*t+p
        mid+=amplitude*math.sin(v);side+=amplitude*.43*math.cos(v)
    return mid+side,mid-side
write('SonicWorks-Refinement-Input.wav',fs*12,aar)
PYFIX
sha256sum "$work/"*.wav | sed "s|$work/||" | tee "$evidence/fixture-hashes.txt"
a shell mkdir -p /sdcard/Download
for path in "$work/"*.wav;do
  name="$(basename "$path")"
  a push "$path" "/sdcard/Download/$name"
  a shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Download/$name" >/dev/null || true
done

# Exact visible-label or accessibility-description matching, no hard-coded screen points.
ui_point(){
 python3 - "$evidence/$1.xml" "$2" <<'PYPOINT'
import re,sys,xml.etree.ElementTree as ET
needle=sys.argv[2].casefold()
for n in ET.parse(sys.argv[1]).iter('node'):
 if n.get('enabled')=='true' and needle in (n.get('text','').casefold(),n.get('content-desc','').casefold()):
  x,y,X,Y=map(int,re.findall(r'\d+',n.get('bounds','')))
  if X>x and Y>y:
   print((x+X)//2,(y+Y)//2);break
else:raise SystemExit(1)
PYPOINT
}
wait_point(){
 local name="$1" label="$2" coords
 for i in $(seq 1 18);do
   dump "$name"
   if coords="$(ui_point "$name" "$label")";then echo "$coords";return;fi
   sleep 1
 done
 echo "Missing visible control: $label" >&2;return 2
}
walk_control(){
 local name="$1" label="$2" direction="${3:-down}" coords
 for i in $(seq 1 16);do
  dump "$name"
  if coords="$(ui_point "$name" "$label")";then echo "$coords";return;fi
  if [[ "$direction" == up ]];then
    a shell input swipe "$((screen_w/2))" "$((screen_h/3))" "$((screen_w/2))" "$((screen_h*4/5))" 400
  else
    a shell input swipe "$((screen_w/2))" "$((screen_h*4/5))" "$((screen_w/2))" "$((screen_h/3))" 400
  fi
  sleep .5
 done
 echo "Missing scrollable control: $label" >&2;return 2
}
tap_wait(){ local coords;coords="$(wait_point "$1" "$2")";a shell input tap $coords; }
tap_walk(){ local coords;coords="$(walk_control "$1" "$2" "${3:-down}")";a shell input tap $coords; }
# DocumentsUI root list: choose actual Downloads (or internal storage/Download).
open_roots(){
 local id="$1" coords
 dump "$id"
 if coords="$(ui_point "$id" 'Show roots')" || coords="$(ui_point "$id" 'Open navigation drawer')";then
  a shell input tap $coords;sleep .5;return
 fi
 echo "No DocumentsUI root drawer" >&2;return 2
}
internal_root(){
 python3 - "$evidence/$1.xml" <<'PYROOT'
import re,sys,xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).iter('node'):
 t=n.get('text','').casefold()
 if n.get('enabled')=='true' and (t.startswith('android sdk built for') or t.startswith('sdk_gphone') or t in ('internal storage','pixel 6','pixel 7','pixel 8')):
  x,y,X,Y=map(int,re.findall(r'\d+',n.get('bounds')))
  if X>x and Y>y:print((x+X)//2,(y+Y)//2);break
else:raise SystemExit(1)
PYROOT
}
pick_input(){
 local label="$1" id="$2" coords
 sleep 1;dump "$id-recent"
 grep -Ei 'documentsui' "$evidence/$id-recent.xml" >/dev/null
 if coords="$(ui_point "$id-recent" "$label")";then a shell input tap $coords;return;fi
 open_roots "$id-root-open";dump "$id-roots"
 if coords="$(drawer_downloads "$id-roots")";then
  a shell input tap $coords;sleep 1;dump "$id-downloads"
  if coords="$(ui_point "$id-downloads" "$label")";then a shell input tap $coords;return;fi
 fi
 open_roots "$id-internal-open";dump "$id-internal-roots"
 coords="$(internal_root "$id-internal-roots")";a shell input tap $coords;sleep .5
 tap_wait "$id-folder" Download
 tap_wait "$id-input" "$label"
}
drawer_downloads(){
 python3 - "$evidence/$1.xml" <<'PYDRAWER'
import re,sys,xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).iter('node'):
 if n.get('enabled')=='true' and n.get('text','').casefold()=='downloads' and n.get('resource-id','').endswith('/title'):
  x,y,X,Y=map(int,re.findall(r'\d+',n.get('bounds')))
  if X>x and Y>y:print((x+X)//2,(y+Y)//2);break
else:raise SystemExit(1)
PYDRAWER
}
# Select the two actual Spinner controls, not their identical preceding labels.
spinner(){
 local id="$1" label="$2" coords
 dump "$id"
 coords="$(python3 - "$evidence/$id.xml" "$label" <<'PYSPIN'
import re,sys,xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).iter('node'):
 if n.get('class','').endswith('.Spinner') and n.get('content-desc')==sys.argv[2] and n.get('enabled')=='true':
  x,y,X,Y=map(int,re.findall(r'\d+',n.get('bounds')))
  if X>x and Y>y:print((x+X)//2,(y+Y)//2);break
else:raise SystemExit(1)
PYSPIN
)"
 a shell input tap $coords
}
# Synthetic tonal fixture exercises the actual Android EQ dialog and provider.
name=SonicWorks-Refinement-Input.wav
source_hash="$(sha256sum "$work/$name" | awk '{print $1}')"
tap_walk open-source 'Open audio'
pick_input "$name" eq-source
wait_point source-ready 'Ready to edit.' >/dev/null
tap_walk eq-home 'Start song-specific EQ'
wait_point eq-proposal 'Prepare EQ version' >/dev/null
for i in $(seq 1 45);do
  dump eq-analysis
  if ui_point eq-analysis 'Listen to a 20-second comparison' >/dev/null 2>&1;then break;fi
  if grep -q 'Not completed:' "$evidence/eq-analysis.xml";then cat "$evidence/eq-analysis.xml";exit 2;fi
  sleep 2
done
tap_walk eq-preview 'Listen to a 20-second comparison'
for i in $(seq 1 90);do
  dump eq-preview-progress
  if grep -q 'Quick matched audition ready.' "$evidence/eq-preview-progress.xml";then break;fi
  if grep -q 'Not completed:' "$evidence/eq-preview-progress.xml";then cat "$evidence/eq-preview-progress.xml";exit 2;fi
  sleep 2
done
grep -q 'Quick matched audition ready.' "$evidence/eq-preview-progress.xml"
tap_walk eq-full 'Prepare EQ version' up
for i in $(seq 1 110);do
  dump eq-full-progress
  if grep -q 'Matched audition ready. Listen to Original and Refined.' "$evidence/eq-full-progress.xml";then break;fi
  if grep -q 'Not completed:' "$evidence/eq-full-progress.xml";then cat "$evidence/eq-full-progress.xml";exit 2;fi
  sleep 2
done
grep -q 'Matched audition ready. Listen to Original and Refined.' "$evidence/eq-full-progress.xml"
tap_walk eq-select 'EQ version'
tap_walk eq-play 'Play'
# The 12-second fixture can finish while UIAutomator dumps the next screen.
# Export pauses playback itself; keep the provider round trip as the gate.
tap_walk eq-export 'Export EQ version as WAV'
for i in $(seq 1 40);do
  dump eq-picker
  if ui_point eq-picker Save >/dev/null 2>&1;then break;fi
  sleep 1
done
tap_wait eq-save Save
for i in $(seq 1 110);do
  dump eq-export-progress
  if grep -q 'Verified audio export complete.' "$evidence/eq-export-progress.xml";then break;fi
  if grep -q 'Not completed:' "$evidence/eq-export-progress.xml";then cat "$evidence/eq-export-progress.xml";exit 2;fi
  sleep 2
done
grep -q 'Verified audio export complete.' "$evidence/eq-export-progress.xml"
export_name='SonicWorks-Refinement-Input - Song-specific EQ 24bit.wav'
a shell find /storage/emulated/0/ -type f 2>/dev/null | tr -d '\r' > "$evidence/device-files.txt"
mapfile -t matches < <(grep -F "/$export_name" "$evidence/device-files.txt" || true)
[[ ${#matches[@]} == 1 ]] || { echo "Expected one EQ WAV, found ${#matches[@]}" >&2;exit 2; }
a pull "${matches[0]}" "$work/eq-export.wav" >/dev/null
a pull "/sdcard/Download/$name" "$work/source-after.wav" >/dev/null
[[ "$(sha256sum "$work/source-after.wav" | awk '{print $1}')" == "$source_hash" ]]
python3 - "$work/$name" "$work/eq-export.wav" <<'PYVERIFY'
import hashlib,sys,wave
with wave.open(sys.argv[1],'rb') as source,wave.open(sys.argv[2],'rb') as delivery:
    assert (source.getnchannels(),source.getsampwidth(),source.getframerate(),source.getnframes())==(2,2,48000,576000)
    assert (delivery.getnchannels(),delivery.getsampwidth(),delivery.getframerate(),delivery.getnframes())==(2,3,48000,576000)
    assert source.readframes(source.getnframes())!=delivery.readframes(delivery.getnframes())
print('EQ WAV provider readback',hashlib.sha256(open(sys.argv[2],'rb').read()).hexdigest())
PYVERIFY
tap_walk finish-prepare 'Prepare streaming finish' up
for i in $(seq 1 110);do
  dump finish-progress
  if grep -q 'Streaming finish ready. Compare at matched loudness.' "$evidence/finish-progress.xml";then break;fi
  if grep -q 'Not completed:' "$evidence/finish-progress.xml";then cat "$evidence/finish-progress.xml";exit 2;fi
  sleep 2
done
grep -q 'Streaming finish ready. Compare at matched loudness.' "$evidence/finish-progress.xml"
tap_walk finish-export 'Export streaming WAV'
for i in $(seq 1 40);do
  dump finish-picker
  if ui_point finish-picker Save >/dev/null 2>&1;then break;fi
  sleep 1
done
tap_wait finish-save Save
for i in $(seq 1 110);do
  dump finish-export-progress
  if grep -q 'Verified audio export complete.' "$evidence/finish-export-progress.xml";then break;fi
  if grep -q 'Not completed:' "$evidence/finish-export-progress.xml";then cat "$evidence/finish-export-progress.xml";exit 2;fi
  sleep 2
done
grep -q 'Verified audio export complete.' "$evidence/finish-export-progress.xml"
finish_name='SonicWorks-Refinement-Input - EQ Streaming Finish 24bit.wav'
a shell find /storage/emulated/0/ -type f 2>/dev/null | tr -d '\r' > "$evidence/device-files-after-finish.txt"
mapfile -t finish_matches < <(grep -F "/$finish_name" "$evidence/device-files-after-finish.txt" || true)
[[ ${#finish_matches[@]} == 1 ]] || { echo "Expected one streaming WAV, found ${#finish_matches[@]}" >&2;exit 2; }
a pull "${finish_matches[0]}" "$work/streaming-export.wav" >/dev/null
a pull "/sdcard/Download/$name" "$work/source-after-finish.wav" >/dev/null
[[ "$(sha256sum "$work/source-after-finish.wav" | awk '{print $1}')" == "$source_hash" ]]
python3 - "$work/eq-export.wav" "$work/streaming-export.wav" <<'PYFINISH'
import math,struct,sys,wave
with wave.open(sys.argv[1],'rb') as eq,wave.open(sys.argv[2],'rb') as finished:
    assert (finished.getnchannels(),finished.getsampwidth(),finished.getframerate(),finished.getnframes())==(2,3,48000,576000)
    data=finished.readframes(finished.getnframes())
    peak=max(abs(int.from_bytes(data[i:i+3],'little',signed=True)) for i in range(0,len(data),3))/8388608
    assert 20*math.log10(peak)<=-1,peak
    assert eq.readframes(eq.getnframes())!=data
print('Streaming finish WAV provider readback and peak PASS')
PYFINISH
printf 'EQ_AND_STREAMING_FINISH_ANDROID_EXPORT=PASS\nSynthetic fixture only; no physical-device or listening claim.\n' | tee "$evidence/result.txt"
