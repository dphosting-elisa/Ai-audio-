"""Independent FFmpeg codec round trips on synthetic delivered fixture, not Android proof."""
import json, pathlib, subprocess, tempfile, re, math

def run(args):
    return subprocess.run(["ffmpeg","-hide_banner","-nostats","-y",*args],capture_output=True,check=True,text=True).stderr

def measure(p):
    log=run(["-i",str(p),"-af","loudnorm=I=-14:TP=-1:LRA=11:print_format=json","-f","null","-"])
    j=json.loads(re.findall(r'\{\s*"input_i"[\s\S]*?\}',log)[-1])
    result={"lufs":float(j["input_i"]),"true_peak_dbtp":float(j["input_tp"])}
    assert all(math.isfinite(x) for x in result.values()), result
    return result

src=list(pathlib.Path(".").glob("**/delivery-meter-fixtures/delivery-48000-2.wav"))
assert len(src)==1, src
base=measure(src[0])
rows=[]
with tempfile.TemporaryDirectory() as folder:
    for codec,ext,rates in [("aac","m4a",[128,256]),("libmp3lame","mp3",[128,320])]:
        for rate in rates:
            p=pathlib.Path(folder)/f"codec-{rate}.{ext}"
            wav=p.with_suffix(".wav")
            run(["-i",str(src[0]),"-c:a",codec,"-b:a",f"{rate}k",str(p)])
            run(["-i",str(p),"-c:a","pcm_f32le",str(wav)])
            result=measure(wav)
            rows.append({"encoder":codec,"requested_kbps":rate,"baseline":base,"decoded":result,
                         "peak_delta_db":round(result["true_peak_dbtp"]-base["true_peak_dbtp"],3),
                         "loudness_delta_lu":round(result["lufs"]-base["lufs"],3)})
assert len(rows)==4
pathlib.Path("codec-reference.json").write_text(json.dumps(rows,indent=2))
print(json.dumps(rows,indent=2))
