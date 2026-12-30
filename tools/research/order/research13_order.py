"""Owner-authorized, exact-anchor desktop order study. No delivery audio; use a private scratch folder."""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import argparse,hashlib,json,math,re,subprocess,wave
import numpy as np

FRAMES=11756160
WAV_SHA="731ac9578db87e8f9fda648ef36188a6d10a96e4c459e78b7db877674dec23e5"
PIN={"O":"a87015e1c8ebf764b9b3dc19cc1a7fba637dc78744bfe90d087ad86cabee8eb6",
     "R":"396b984a57cfd14b342294f232cb4efda54f03d6adcaf8bea27e7d71341efea9",
     "C":"98239c029505ec2ce2486eae89c4aa6e6a4c36d1501d93e36b12dca2e258867c"}
def sha(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def checked(path,width):
    assert path.stat().st_size==FRAMES*2*width, path
    x=np.memmap(path,mode="r",dtype="<f"+str(width))
    for at in range(0,len(x),1<<19):assert np.isfinite(x[at:at+(1<<19)]).all(),path
    return path
def convert(src,old,new,dst):
    x=np.memmap(checked(src,old),mode="r",dtype="<f"+str(old))
    with dst.open("xb") as out:
        for at in range(0,len(x),1<<19):
            b=x[at:at+(1<<19)].astype("<f"+str(new))
            assert np.isfinite(b).all()
            b.tofile(out)
    return checked(dst,new)

def main():
    p=argparse.ArgumentParser()
    p.add_argument("source",type=Path);p.add_argument("private_scratch",type=Path);p.add_argument("classpath")
    args=p.parse_args()
    wav=args.source.resolve();work=args.private_scratch.resolve();cp=args.classpath
    assert sha(wav)==WAV_SHA,"Wrong exact source"
    assert work.is_dir() and not list(work.iterdir()),"Use an empty private scratch directory"
    original=work/"O.f32"
    with wave.open(str(wav),"rb") as w:
        assert (w.getframerate(),w.getnchannels(),w.getsampwidth(),w.getnframes())==(48000,2,2,FRAMES)
        with original.open("xb") as out:
            for at in range(0,FRAMES,65536):
                samples=np.frombuffer(w.readframes(min(65536,FRAMES-at)),dtype="<i2").astype("<f4")
                (samples/np.float32(32768)).tofile(out)
    assert sha(checked(original,4))==PIN["O"]
    print("Exact WAV and independent PCM16 widening identity PASS",flush=True)
    def java(cls,*params):
        call=["java","-Xmx512m","-cp",cp,cls,*map(str,params)]
        done=subprocess.run(call,check=True,capture_output=True,text=True)
        print(done.stdout.strip(),flush=True)
    def stage(mode,source,name):
        raw=work/(name+".f32");before=sha(source)
        java("com.sonicworks.studio.Research13Stage",mode,wav,source,raw,work)
        assert sha(source)==before
        checked(raw,4)
        if name in PIN:assert sha(raw)==PIN[name],name
        return raw
    def acr(source,prefix):
        raw64=convert(source,4,8,work/(prefix+"-acr-input.f64"))
        h=sha(raw64);run=work/(prefix+"-acr")
        java("com.sonicworks.studio.acr.Research13AcrCapture",raw64,run,h)
        assert sha(raw64)==h
        # Actual render receipt records protected reference gain and shared headroom.
        props=dict(line.split("=",1) for line in (run/"COMPLETE.properties").read_text().splitlines() if "=" in line and not line.startswith("#"))
        outputs={k:checked(run/v,8) for k,v in (("I","valve.f64"),("K","tape.f64"))}
        assert sha(outputs["I"])==props["valveSha256"] and sha(outputs["K"])==props["tapeSha256"]
        print(f"{prefix} protected gain: Valve {props['valveGainDb']} dB, Tape {props['tapeGainDb']} dB, common {props['commonGainDb']} dB",flush=True)
        return outputs
    def route(prefix):
        source=original if prefix=="O" else stage(prefix,original,prefix)
        return source,acr(source,prefix)
    with ThreadPoolExecutor(max_workers=3) as ex:
        all_stages=dict(zip(["O","R","C"],ex.map(route,["O","R","C"])))
    files={k:(v[0],4) for k,v in all_stages.items()}
    for prefix,(_,pair) in all_stages.items():
        for suffix,path in pair.items():files[("" if prefix=="O" else prefix)+suffix]=(path,8)
    def reverse(k):
        # Protected ACR output remains Float64. Convert only the copy supplied to the
        # unchanged Float32 R/C interfaces. No intermediate PCM quantization or user gain.
        path=convert(files[k][0],8,4,work/(k+"-downstream.f32"))
        return {k+mode:(stage(mode,path,k+mode),4) for mode in ("R","C")}
    with ThreadPoolExecutor(max_workers=2) as ex:
        for results in ex.map(reverse,["I","K"]):files.update(results)
    assert sha(wav)==WAV_SHA and sha(original)==PIN["O"]
    assert not any(p.name.startswith("dsr01-private-") for p in work.iterdir())
    print("All candidate rendering, source preservation and DSR scratch cleanup PASS",flush=True)
    names=["O","R","C","I","K","RI","IR","RK","KR","CI","IC","CK","KC"]
    hashes={k:sha(files[k][0]) for k in names}
    def meter(name,gain=None):
        path,width=files[name]
        filt=("volume="+str(gain)+"dB:precision=double," if gain is not None else "")+"loudnorm=I=-16:TP=-1:LRA=11:print_format=json"
        result=subprocess.run(["ffmpeg","-hide_banner","-nostats","-nostdin","-f",f"f{width*8}le","-ar","48000","-ac","2","-i",str(path),"-af",filt,"-f","null","-"],capture_output=True,text=True,check=True)
        m=json.loads(re.findall(r'\{[^{}]*"input_i"[^{}]*\}',result.stderr,re.S)[-1])
        v={k:float(m[k]) for k in ("input_i","input_tp","input_lra")}
        assert all(math.isfinite(x) for x in v.values()),name
        return v
    with ThreadPoolExecutor(max_workers=4) as ex:measures=dict(zip(names,ex.map(meter,names)))
    target=min(m["input_i"] for m in measures.values())
    gains={k:target-m["input_i"] for k,m in measures.items()}
    common=min(0,-1.05-max(measures[k]["input_tp"]+gains[k] for k in names))
    gains={k:v+common for k,v in gains.items()}
    target+=common
    with ThreadPoolExecutor(max_workers=4) as ex:matched=dict(zip(names,ex.map(lambda k:meter(k,gains[k]),names)))
    assert max(v["input_i"] for v in matched.values())-min(v["input_i"] for v in matched.values())<=.051
    assert all(v["input_tp"]<=-1.0 and abs(v["input_i"]-target)<=.05 for v in matched.values())
    print(f"Gain-only full-track independent remeasurement PASS; common target {target:.2f} LUFS, shared extra headroom {common:.2f} dB",flush=True)
    pcm={k:np.memmap(v[0],mode="r",dtype="<f"+str(v[1])).reshape(-1,2) for k,v in files.items()}
    def stats(x):
        l=r=lr=peak=0.
        for i in range(0,len(x),65536):
            a=x[i:i+65536].astype(np.float64)
            l+=(a[:,0]*a[:,0]).sum();r+=(a[:,1]*a[:,1]).sum();lr+=(a[:,0]*a[:,1]).sum();peak=max(peak,abs(a).max())
        return lr/np.sqrt(l*r),10*np.log10((l+r+2*lr)/(2*(l+r))),20*np.log10(peak/np.sqrt((l+r)/(2*len(x))))
    for k in names:
        corr,mono,crest=stats(pcm[k]);m=measures[k];a=matched[k]
        print(f"{k}: rawLUFS {m['input_i']:.2f}, gain {gains[k]:+.2f}, matchedLUFS {a['input_i']:.2f}, matchedTP {a['input_tp']:.2f}, LRA {a['input_lra']:.2f}, corr {corr:.7f}, mono {mono:.5f}, crest {crest:.5f}, SHA {hashes[k]}",flush=True)
    def diff(a,b):
        pa=pb=dot=dr=peak=0.
        for i in range(0,FRAMES,65536):
            x=pcm[a][i:i+65536].astype(np.float64)*10**(gains[a]/20)
            y=pcm[b][i:i+65536].astype(np.float64)*10**(gains[b]/20)
            z=x-y;pa+=(x*x).sum();pb+=(y*y).sum();dot+=(x*y).sum();dr+=(z*z).sum();peak=max(peak,abs(z).max())
        print(f"{a} vs {b}: relativeResidualDb {10*np.log10(dr/pa):.6f}, RMS% {100*np.sqrt(dr/pa):.6f}, similarity {dot/np.sqrt(pa*pb):.12f}, maxAbsFS {peak:.9f}",flush=True)
    for a,b in [("RI","IR"),("RK","KR"),("CI","IC"),("CK","KC"),("O","I"),("O","K"),("R","RK"),("C","CK")]:diff(a,b)
    assert all(sha(files[k][0])==hashes[k] for k in names)
    assert sha(wav)==WAV_SHA and sha(original)==PIN["O"]
    print("Final readback hashes, immutable source and length PASS; no subjective result.",flush=True)

if __name__=="__main__":main()
