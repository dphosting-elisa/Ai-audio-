#!/usr/bin/env bash
set -Eeuo pipefail
trap 'rc=$?; echo "SAF gate failure, line $LINENO status $rc" >&2' ERR
apk="$1"; evidence="$2"; scope="${3:-both}"; mkdir -p "$evidence"
[[ "$scope" == both || "$scope" == aar ]]
sdk="${ANDROID_HOME:?}"; adb="$sdk/platform-tools/adb"; emulator="$sdk/emulator/emulator"; serial=emulator-5554
app=com.sonicworks.studio.research
"$adb" devices | tee "$evidence/initial-adb-devices.txt"
[[ -z "$("$adb" devices | awk 'NR>1 && NF>=2 {print $1}')" ]] || { echo 'Runner must have no existing Android devices before this dedicated emulator gate' >&2; exit 2; }
test -c /dev/kvm; if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then sudo setfacl -m "u:$(id -un):rw" /dev/kvm; fi
manager="$(find "$sdk/cmdline-tools" -path '*/bin/sdkmanager' -type f | sort -V | tail -1)"
timeout 240 "$manager" --sdk_root="$sdk" 'platform-tools' 'emulator' 'system-images;android-34;default;x86_64'
export ANDROID_USER_HOME="$RUNNER_TEMP/saf-validation-android-user" ANDROID_AVD_HOME="$RUNNER_TEMP/saf-validation-avds"
mkdir -p "$ANDROID_USER_HOME" "$ANDROID_AVD_HOME"
echo no | "$(dirname "$manager")/avdmanager" create avd -n saf_validated -k 'system-images;android-34;default;x86_64' -p "$ANDROID_AVD_HOME/saf_validated.avd"
# Configure screen size before boot, not via a live SurfaceFlinger resize.
python3 - "$ANDROID_AVD_HOME/saf_validated.avd/config.ini" <<'PYCFG'
from pathlib import Path
import sys
p=Path(sys.argv[1])
keys={"hw.lcd.width":"720","hw.lcd.height":"1280","hw.lcd.density":"160","skin.name":"720x1280","skin.dynamic":"yes"}
ls=p.read_text().splitlines()
ls=[l for l in ls if l.split("=",1)[0].strip() not in keys]
p.write_text("\n".join(ls+[f"{k}={v}" for k,v in keys.items()])+"\n")
PYCFG
"$emulator" -help-gpu > "$evidence/gpu-help.txt" 2>&1 || true
"$emulator" -avd saf_validated -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swangle -accel on -cores 2 -memory 3072 -feature -Vulkan > "$evidence/emulator.log" 2>&1 &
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
write('SonicWorks-Provider-Input.wav',fs*4+17,dsr)
hz=(250,315,400,500,560,630,710,800,1000,1250,1600,2000,2500,3150)
rng=random.Random(921875);phase=[rng.random()*2*math.pi for f in hz]
def aar(t):
    mid=side=0
    for f,p in zip(hz,phase):
        amplitude=.065 if 500<=f<=800 else .018
        v=2*math.pi*f*t+p
        mid+=amplitude*math.sin(v);side+=amplitude*.43*math.cos(v)
    return mid+side,mid-side
write('SonicWorks-Refinement-Input.wav',fs*5,aar)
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
# In CREATE_DOCUMENT, the previously selected Downloads breadcrumb is already
# the intended location. Opening its drawer unnecessarily leaves duplicate
# "Downloads" labels (toolbar vs root); do not tap through an overlay.
in_downloads(){
 python3 - "$evidence/$1.xml" <<'PYDEST'
import sys,xml.etree.ElementTree as ET
nodes=list(ET.parse(sys.argv[1]).iter('node'))
assert any(n.get('resource-id','').endswith('/breadcrumb_text') and n.get('text','').casefold()=='downloads' for n in nodes)
assert not any(n.get('text','').casefold()=='save to' for n in nodes)
PYDEST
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
save_download(){
 local id="$1" coords
 sleep 1;dump "$id-save-picker"
 grep -Ei 'documentsui' "$evidence/$id-save-picker.xml" >/dev/null
 if ! in_downloads "$id-save-picker" 2>/dev/null;then
  open_roots "$id-save-roots-open";dump "$id-save-roots"
  if coords="$(drawer_downloads "$id-save-roots")";then a shell input tap $coords
  else
    coords="$(internal_root "$id-save-roots")";a shell input tap $coords;sleep .5
    tap_wait "$id-save-folder" Download
  fi
 fi
 # Verify the actual folder AND that no navigation drawer obscures Save.
 dump "$id-save"
 in_downloads "$id-save"
 coords="$(ui_point "$id-save" Save)";a shell input tap $coords
 for i in $(seq 1 12);do
   sleep .5;dump "$id-return"
   if ! grep -q 'package="com.android.documentsui"' "$evidence/$id-return.xml";then return;fi
 done
 echo 'Document picker did not return to Studio after Save' >&2;return 2
}
wait_dsr(){
 local name="$1" key="$2" second="${3:-}"
 for i in $(seq 1 60);do
  if a shell run-as "$app" cat files/dsr-report.txt > "$evidence/$name.txt" 2>/dev/null;then
   if grep -q '^result=FAIL$' "$evidence/$name.txt";then cat "$evidence/$name.txt";return 2;fi
   if grep -Fxq "$key" "$evidence/$name.txt" && { [[ -z "$second" ]] || grep -Fxq "$second" "$evidence/$name.txt"; };then return;fi
  fi
  sleep 1
 done
 cat "$evidence/$name.txt";return 2
}
digest(){ sha256sum "$1" | awk '{print $1}'; }
pull_verify_source(){
 local name="$1"
 a pull "/sdcard/Download/$name" "$work/returned-$name" >/dev/null
 cmp "$work/$name" "$work/returned-$name"
}
# DSR: actual picker, no synthetic fixture button; verified local AND provider readback.
if [[ "$scope" == both ]];then
sleep 1
tap_walk dsr-home 'Open DSR Workbench'
sleep .5;tap_wait dsr-open 'Choose WAV recording'
pick_input SonicWorks-Provider-Input.wav dsr
source_hash="$(digest "$work/SonicWorks-Provider-Input.wav")"
wait_dsr dsr-import 'import.sourceSnapshot=PASS' "import.wavSha256=$source_hash"
tap_walk dsr-choose-c 'C — Expressive Clean'
wait_dsr dsr-c 'comparisonAdmission=PASS' 'profile=C'
tap_walk dsr-export 'Export processed 24-bit WAV'
save_download dsr
wait_dsr dsr-provider 'exportVerification=PASS' 'export.destinationReadback=PASS'
grep -Fx 'export.originalProviderReadback=PASS' "$evidence/dsr-provider.txt"
outputname='SonicWorks DSR C - matched 24bit.wav'
a pull "/sdcard/Download/$outputname" "$work/dsr-output.wav"
dst_hash="$(digest "$work/dsr-output.wav")"
grep -Fx "export.wavSha256=$dst_hash" "$evidence/dsr-provider.txt"
pull_verify_source SonicWorks-Provider-Input.wav
python3 - "$work/dsr-output.wav" <<'PYWAV'
import wave,sys
with wave.open(sys.argv[1],'rb') as w:
 assert (w.getnchannels(),w.getsampwidth(),w.getframerate(),w.getnframes())==(2,3,48000,192017)
PYWAV
printf 'DSR_DESTINATION_READBACK_SOURCE_PRESERVATION=PASS\nsourceSha=%s\noutputSha=%s\n' "$source_hash" "$dst_hash" | tee "$evidence/dsr-provider-result.txt"
tap_walk dsr-close 'Close recording' up
wait_dsr dsr-clean 'scratchCleanup=PASS'
a shell input keyevent 4;sleep .5
fi
# Studio Adaptive Refinement: select a separate deterministic dense test signal,
# use existing broad tonal trial, export both formats to actual provider.
tap_walk aar-home 'Open audio' up
pick_input SonicWorks-Refinement-Input.wav aar
# Studio automatically opens the Editor on import. Wait for completion,
# then explicitly select Studio and only then search its research panel.
wait_point aar-import-ready 'Ready to edit.' >/dev/null
tap_wait aar-studio Studio
tap_walk aar-enter 'Open Adaptive Refinement'
tap_wait aar-plan 'Choose or edit refinement plan'
tap_wait aar-broad 'Broad tonal clarity trial'
tap_wait aar-render 'Generate matched audition'
# Require the app's successful render and explicit verification result after each provider save.
wait_point aar-rendered 'Matched audition ready. Listen to Original and Refined.' >/dev/null
tap_walk aar-export-wav 'Export verified 24-bit WAV'
save_download aar-wav
walk_control aar-wav-complete 'Verified research export complete.' up >/dev/null
# Successful status is format-specific in the subsequent report; independent
# destination pulls below prevent stale UI from admitting a missing delivery.
tap_walk aar-export-flac 'Export verified 24-bit FLAC'
save_download aar-flac
walk_control aar-flac-complete 'Verified research export complete.' up >/dev/null
# Both exports were separately admitted by the app's verifier.
tap_walk aar-close 'Close audition'
wait_point aar-closed 'Refinement session closed; existing Studio source and result unchanged.' >/dev/null
a pull '/sdcard/Download/SonicWorks-Refinement-Input - Refined research 24bit.wav' "$work/aar.wav"
a pull '/sdcard/Download/SonicWorks-Refinement-Input - Refined research 24bit.flac' "$work/aar.flac"
pull_verify_source SonicWorks-Refinement-Input.wav
echo "AAR_PROVIDER_SOURCE_BYTE_PRESERVATION=PASS" | tee "$evidence/source-byte-result.txt"
python3 - "$work/aar.wav" "$work/aar-python.pcm" <<'PYWAV2'
import wave,sys,hashlib
with wave.open(sys.argv[1],'rb') as w:
 actual=(w.getnchannels(),w.getsampwidth(),w.getframerate(),w.getnframes())
 assert actual==(2,3,48000,240000),f"Unexpected WAV layout {actual}"
 pcm=w.readframes(w.getnframes())
 assert len(pcm)==240000*2*3
 with open(sys.argv[2],"wb") as f:f.write(pcm)
 print("Independent Python WAV PCM24 SHA256:",hashlib.sha256(pcm).hexdigest())
PYWAV2
# Record independently pulled bytes before any optional decoder invocation.
sha256sum "$work/aar.wav" "$work/aar.flac" | tee "$evidence/aar-pulled-sha.txt"
python3 - "$evidence/aar-flac-complete.xml" "$work/aar.wav" "$work/aar.flac" <<'PYRECEIPT'
import xml.etree.ElementTree as X,hashlib,sys
report='\n'.join(n.get('text','') for n in X.parse(sys.argv[1]).iter('node'))
for name in sys.argv[2:]:
 assert hashlib.sha256(open(name,'rb').read()).hexdigest() in report
assert report.count('Source PCM unchanged after export: PASS.')==2
PYRECEIPT
echo 'AAR_APP_RECEIPTS_AND_INDEPENDENT_PULL_SOURCE_PRESERVATION=PASS' | tee "$evidence/aar-stage-result.txt"
if ! command -v ffmpeg >/dev/null;then echo 'Missing independent host ffmpeg';exit 2;fi
ffmpeg -nostdin -v error -y -i "$work/aar.wav" -map 0:a:0 -f s24le -acodec pcm_s24le "$work/aar-wav.pcm"
ffmpeg -nostdin -v error -y -i "$work/aar.flac" -map 0:a:0 -f s24le -acodec pcm_s24le "$work/aar-flac.pcm"
sha256sum "$work/aar-python.pcm" "$work/aar-wav.pcm" "$work/aar-flac.pcm" | tee "$evidence/independent-decoded-hashes.txt"
cmp "$work/aar-python.pcm" "$work/aar-wav.pcm"
test "$(stat -c%s "$work/aar-wav.pcm")" = "$((240000*2*3))" || { echo "Unexpected decoded PCM byte count"; exit 2; }
cmp "$work/aar-wav.pcm" "$work/aar-flac.pcm"
test "$(digest "$work/aar-wav.pcm")" = c3b5358d89b9b44d9c97b5b1193a91a9a0140cc95da98a2641725c73c42c11f6 || { echo "Independent PCM SHA differs from desktop anchor"; exit 2; }
a shell run-as "$app" ls cache > "$evidence/final-cache-list.txt"
if grep -E '^refine-original-|^refine-candidate-|^dsr-workbench-private-' "$evidence/final-cache-list.txt";then echo 'Research scratch remains';exit 2;fi
printf 'AAR_PROVIDER_WAV_FLAC_PCM24_SOURCE_PRESERVATION=PASS\nsourceSha=%s\nwavSha=%s\nflacSha=%s\npcmSha=%s\n' "$(digest "$work/SonicWorks-Refinement-Input.wav")" "$(digest "$work/aar.wav")" "$(digest "$work/aar.flac")" "$(digest "$work/aar-wav.pcm")" | tee "$evidence/aar-provider-result.txt"
rm -rf "$work"
