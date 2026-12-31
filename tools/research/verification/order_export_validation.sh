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
# Only synthetic host fixture; no app-private music or external recording.
name=SonicWorks-Refinement-Input.wav
source_hash="$(sha256sum "$work/$name" | awk '{print $1}')"
sleep 1
tap_walk unified-home 'Open Research Audition'
tap_wait unified-open 'Choose or change WAV recording'
pick_input "$name" unified
wait_point unified-import "$name • 12.00 s" >/dev/null
tap_walk advanced-options 'More options: analogue, digital and processing order'
spinner aar-menu "Sound option • Natural clarity uses the recording's own analysis"
tap_wait aar-exact 'Natural clarity (AAR guided / exact reference)'
spinner dsr-menu 'Digital Sound Reconstruction'
tap_wait dsr-e 'E — Reconstruction'
tap_walk order-enable 'Processing order (compare both directions)'
spinner order-profile 'Order analogue profile'
tap_wait order-tape 'Hybrid Tape K'
tap_walk order-invalid 'Prepare same-passage comparison'
walk_control invalid-selection 'Order comparison: select exactly one EQ or DSR route. Set the other to None.' up >/dev/null
[[ -z "$(a shell run-as "$app" find cache -name 'slot-*.wav' | tr -d '\r')" ]]
spinner dsr-clear 'Digital Sound Reconstruction'
tap_wait dsr-none 'None'
tap_walk unified-render 'Prepare same-passage comparison'
# Full-track DSR and the original pinned ACR self-check run before excerpt
# matching. Poll the private synthetic slot files without loading the UI loop.
for i in $(seq 1 130);do
  slots="$(a shell run-as "$app" find cache -name 'slot-4.wav' | tr -d '\r')"
  if [[ -n "$slots" ]];then break;fi
  if (( i % 15 == 0 ));then
    dump unified-progress
    if grep -q 'Not completed:' "$evidence/unified-progress.xml";then cat "$evidence/unified-progress.xml";exit 2;fi
  fi
  sleep 2
done
wait_point unified-ready 'Matched audition ready. Compare the same passage.' >/dev/null
# Verify application admission and source hash via actual provider readback.
a shell run-as "$app" find cache -name 'slot-*.wav' | tr -d '\r' | sort > "$evidence/slots.txt"
[[ "$(wc -l < "$evidence/slots.txt")" == 5 ]]
for i in $(seq 0 4);do
  path="$(grep -E "/slot-$i\.wav$" "$evidence/slots.txt")"
  [[ "$(printf '%s\n' "$path" | wc -l)" == 1 ]]
  a exec-out run-as "$app" cat "$path" > "$work/slot-$i.wav"
done
python3 - "$work" <<'PYVERIFY' | tee "$evidence/independent-audio.txt"
import hashlib,json,math,re,struct,subprocess,sys,wave
from pathlib import Path
p=Path(sys.argv[1]); names=['Original','AAR','Hybrid Tape K','AAR → Tape K','Tape K → AAR']
def read(path):
 with wave.open(str(path),'rb') as w:
  assert (w.getnchannels(),w.getframerate(),w.getnframes())==(2,48000,576000),path
  width=w.getsampwidth()
  return width,w.readframes(w.getnframes())
sw,src=read(p/'SonicWorks-Refinement-Input.wav');assert sw==2
levels=[];hashes=set()
for i,name in enumerate(names):
 path=p/f'slot-{i}.wav'
 width,data=read(path);assert width==3
 sha=hashlib.sha256(path.read_bytes()).hexdigest();assert sha not in hashes;hashes.add(sha)
 result=subprocess.run(['ffmpeg','-hide_banner','-nostats','-i',str(path),'-af','loudnorm=I=-16:TP=-1:LRA=11:print_format=json','-f','null','-'],capture_output=True,text=True,check=True)
 raw=re.findall(r'\{[^{}]*"input_i"[^{}]*\}',result.stderr,re.S)[-1];m=json.loads(raw)
 lu,tp=float(m['input_i']),float(m['input_tp']);assert math.isfinite(lu) and math.isfinite(tp) and tp<=-1.0,(name,lu,tp)
 levels.append(lu);print(f'{name}: {lu:.2f} LUFS, {tp:.2f} dBTP (FFmpeg independent estimate), SHA-256 {sha}',flush=True)
 if i==0:
  # Check that the Original is solely an attenuation + one PCM24 quantization
  # (all frames, both channels); no frequency-dependent processing.
  source=[x[0]*256 for x in struct.iter_unpack('<h',src)]
  decoded=[int.from_bytes(data[j:j+3],'little',signed=True) for j in range(0,len(data),3)]
  gain=sum(a*b for a,b in zip(source,decoded))/sum(a*a for a in source)
  err=max(abs(b-gain*a) for a,b in zip(source,decoded))
  assert 0<gain<=1.0000001 and err<=0.55,(gain,err)
  print(f'Original gain only: {20*math.log10(gain):.6f} dB; max residual {err:.5f} PCM24 LSB')
spread=max(levels)-min(levels)
assert spread<=.15,spread
print(f'Independent loudness spread {spread:.3f} LU; 5 distinct aligned PCM24 WAVs; source-gain and independent peak check PASS')
PYVERIFY
# Confirm the five admitted labels are available, and inspect the visible
# receipt. The name prefixes denote current selection, not actual DSP changes.
for label in '▶ Original' 'Natural clarity • AAR guided trial' 'ACR Hybrid Tape K' 'AAR → ACR Hybrid Tape K' 'ACR Hybrid Tape K → AAR';do
 walk_control unified-named "$label" >/dev/null
done
walk_control unified-play 'Play' >/dev/null
dump unified-play-ready
# Move original to a nonzero time and switch to Tape while playing using
# current accessibility coordinates. Pause at the same Play/Pause control
# position before dumping, avoiding continuously-changing seekbar events.
play_xy="$(ui_point unified-play-ready Play)"
tape_xy="$(ui_point unified-play-ready 'ACR Hybrid Tape K → AAR')"
a shell input tap $play_xy
sleep 2
a shell dumpsys audio > "$evidence/audio-during-original.txt"
a shell input tap $tape_xy
sleep 2
a shell dumpsys audio > "$evidence/audio-during-switch.txt"
a shell input tap $play_xy
sleep .5
dump unified-paused-switch
ui_point unified-paused-switch '▶ ACR Hybrid Tape K → AAR' >/dev/null
ui_point unified-paused-switch Play >/dev/null
python3 - "$evidence/unified-paused-switch.xml" <<'PYCLOCK'
import re,sys,xml.etree.ElementTree as ET
nodes=list(ET.parse(sys.argv[1]).iter('node'))
assert not any('Playback unavailable' in n.get('text','') for n in nodes)
times=[re.fullmatch(r'00:(\d\d) / 00:12',n.get('text','')) for n in nodes]
times=[int(m.group(1)) for m in times if m]
assert times and 2<=times[0]<=11,times
print(f'Playback advanced and switched to the reverse order at an active aligned position; paused {times[0]} seconds')
PYCLOCK
# Real blind labels and reveal/no preference. No human quality judgement.
tap_walk unified-blind 'Start blind comparison'
walk_control unified-blind-reveal 'Reveal / record preference' >/dev/null
dump unified-blind-state
python3 - "$evidence/unified-blind-state.xml" <<'PYBLIND'
import sys,xml.etree.ElementTree as ET
nodes=list(ET.parse(sys.argv[1]).iter('node'))
buttons=[n for n in nodes if n.get('class','').endswith('.Button')]
assert any(n.get('text')=='E' for n in buttons)
assert not any(n.get('text','').strip('▶ ').startswith(('ACR Valve I','ACR Hybrid Tape K','AAR →','AAR guided trial','Original')) for n in buttons)
assert any(n.get('text')=='Copy research report' and n.get('enabled')=='false' for n in buttons)
PYBLIND
tap_wait unified-reveal 'Reveal / record preference'
tap_wait unified-no-preference 'No preference'
# The source hash, verified provider readback and no-preference mapping appear in
# the long report. The TextView's accessibility value contains the whole receipt.
walk_control unified-receipt-view 'Close research audition' >/dev/null
a shell input swipe "$((screen_w/2))" "$((screen_h*4/5))" "$((screen_w/2))" "$((screen_h/3))" 450
dump unified-receipt
python3 - "$evidence/unified-receipt.xml" "$source_hash" <<'PYRECEIPT'
import sys,xml.etree.ElementTree as ET
text='\n'.join(n.get('text','') for n in ET.parse(sys.argv[1]).iter('node'))
for key in [sys.argv[2],'Provider readback SHA-256 unchanged: PASS','Source/candidate alignment and quantization: PASS','Preference: No preference.','Protected full-track paired ACR admission PASS','Fixed EQ settings for both directions','Matched playback order residual:','Order scratch cleanup: PASS']:
 assert key in text,key
print('Application receipt: source/provider checks, exact PCM24 verification, fixed EQ plan, order residual, ACR gate and blind reveal PASS')
PYRECEIPT
# Blind reveal can change the current selection. Explicitly choose the reverse
# order again before invoking ACTION_CREATE_DOCUMENT.
tap_walk export-select 'ACR Hybrid Tape K → AAR' up
dump export-selected
ui_point export-selected '▶ ACR Hybrid Tape K → AAR' >/dev/null
# Export the selected reverse order through Android DocumentsUI. This is a new
# provider document and must independently match app-local WAV SHA readback.
tap_walk export-order 'Save selected full song • 24-bit WAV' up
# Rendering and local readback must finish before Android creates a destination.
for i in $(seq 1 110);do
  dump order-save-picker
  if ui_point order-save-picker Save >/dev/null 2>&1;then break;fi
  if grep -q 'Not completed:' "$evidence/order-save-picker.xml";then cat "$evidence/order-save-picker.xml";exit 2;fi
  sleep 2
done
tap_wait order-save 'Save'
for i in $(seq 1 100);do
  dump export-progress
  if grep -q 'Verified full song saved. Original unchanged.' "$evidence/export-progress.xml";then break;fi
  if grep -q 'Not completed:' "$evidence/export-progress.xml";then cat "$evidence/export-progress.xml";exit 2;fi
  sleep 2
done
walk_control export-success 'Verified full song saved. Original unchanged.' up >/dev/null
# Pull actual provider destination; never rely on success UI alone.
# ACTION_CREATE_DOCUMENT controls the provider directory; do not assume it
# writes beside the imported recording. Find the one newly named document.
export_name='SonicWorks-Refinement-Input - ACR Hybrid Tape K _ AAR - research 24bit.wav'
a shell find /storage/emulated/0/ -type f 2>/dev/null | tr -d '\r' | tee "$evidence/device-files.txt" >/dev/null
mapfile -t matches < <(grep -F "/$export_name" "$evidence/device-files.txt" || true)
[[ ${#matches[@]} == 1 ]] || { echo "Expected exactly one saved export, found ${#matches[@]}" >&2; grep -F 'research 24bit' "$evidence/device-files.txt" >&2 || true; exit 2; }
a pull "${matches[0]}" "$work/export-order.wav" >/dev/null
python3 - "$work/export-order.wav" <<'PYEXPORT'
import wave,sys,hashlib
p=sys.argv[1]
with wave.open(p,'rb') as w:assert (w.getnchannels(),w.getsampwidth(),w.getframerate(),w.getnframes())==(2,3,48000,576000)
print('Destination full WAV SHA-256',hashlib.sha256(open(p,'rb').read()).hexdigest())
PYEXPORT
dump export-receipt
python3 - "$evidence/export-receipt.xml" "$work/export-order.wav" <<'PYEXPORTRECEIPT'
import sys,xml.etree.ElementTree as ET,hashlib
text='\n'.join(n.get('text','') for n in ET.parse(sys.argv[1]).iter('node'))
sha=hashlib.sha256(open(sys.argv[2],'rb').read()).hexdigest()
for item in ['export.wavSha256='+sha,'export.destinationReadback=PASS','export.originalProviderReadback=PASS','exportVerification=PASS','route=ACR Hybrid Tape K → AAR']:
 assert item in text,item
print('Independent provider SHA, original readback and selected-route export PASS')
PYEXPORTRECEIPT
# Switch recordings inside the same research activity. The chooser resets to
# independent guided AAR; no analogue or order route is needed for this save.
tap_walk change-source 'Choose or change WAV recording' up
pick_input "$name" second-import
wait_point second-loaded "$name • 12.00 s" >/dev/null
tap_walk independent-prepare 'Prepare same-passage comparison'
for i in $(seq 1 90);do
  dump independent-progress
  if grep -q 'Matched audition ready. Compare the same passage.' "$evidence/independent-progress.xml";then break;fi
  if grep -q 'Not completed:' "$evidence/independent-progress.xml";then cat "$evidence/independent-progress.xml";exit 2;fi
  sleep 2
done
tap_walk independent-select 'Natural clarity • AAR guided trial'
tap_walk independent-save 'Save selected full song • 24-bit WAV'
aar_export_name='SonicWorks-Refinement-Input - AAR guided trial - research 24bit.wav'
for i in $(seq 1 90);do
  dump independent-picker
  if ui_point independent-picker Save >/dev/null 2>&1;then break;fi
  if grep -q 'Not completed:' "$evidence/independent-picker.xml";then cat "$evidence/independent-picker.xml";exit 2;fi
  sleep 2
done
# The destination is not created until the verified private WAV is ready and
# the user confirms Save in DocumentsUI.
if a shell find /storage/emulated/0/ -type f 2>/dev/null | tr -d '\r' | grep -F "/$aar_export_name";then
  echo 'Destination exists before the user confirmed Save' >&2;exit 2
fi
tap_wait independent-confirm Save
for i in $(seq 1 100);do
  dump independent-delivery
  if grep -q 'Verified full song saved. Original unchanged.' "$evidence/independent-delivery.xml";then break;fi
  if grep -q 'Not completed:' "$evidence/independent-delivery.xml";then cat "$evidence/independent-delivery.xml";exit 2;fi
  sleep 2
done
walk_control independent-success 'Verified full song saved. Original unchanged.' up >/dev/null
a shell find /storage/emulated/0/ -type f 2>/dev/null | tr -d '\r' > "$evidence/device-files-after-aar.txt"
mapfile -t matches < <(grep -F "/$aar_export_name" "$evidence/device-files-after-aar.txt" || true)
[[ ${#matches[@]} == 1 ]] || { echo "Expected one saved AAR WAV, found ${#matches[@]}" >&2;exit 2; }
a pull "${matches[0]}" "$work/export-aar.wav" >/dev/null
python3 - "$work/export-aar.wav" "$evidence/independent-delivery.xml" <<'PYAAR'
import wave,sys,hashlib,xml.etree.ElementTree as ET
p=sys.argv[1]
with wave.open(p,'rb') as w:assert (w.getnchannels(),w.getsampwidth(),w.getframerate(),w.getnframes())==(2,3,48000,576000)
sha=hashlib.sha256(open(p,'rb').read()).hexdigest()
text='\n'.join(n.get('text','') for n in ET.parse(sys.argv[2]).iter('node'))
for item in ['export.wavSha256='+sha,'export.destinationReadback=PASS','export.originalProviderReadback=PASS','exportVerification=PASS','route=AAR guided trial']:
 assert item in text,item
print('Independent AAR-only full-track provider readback PASS',sha)
PYAAR
tap_walk unified-close 'Close research audition' up
for i in $(seq 1 30);do
  active="$(a shell run-as "$app" find cache -maxdepth 1 -name 'unified-audition-private-*' | tr -d '\r')"
  [[ -z "$active" ]] && break;sleep 1
done
[[ -z "$active" ]]
a pull "/sdcard/Download/$name" "$work/returned-$name" >/dev/null
cmp "$work/$name" "$work/returned-$name"
sleep .5
a shell pidof "$app" > "$evidence/main-after-close.txt"
printf 'ORDER_AND_INDEPENDENT_EXPORT_EMULATOR_GATE=PASS\nProvider source preserved and scratch cleaned. Internal emulator only; no subjective/physical-device claim.\n' | tee "$evidence/result.txt"
