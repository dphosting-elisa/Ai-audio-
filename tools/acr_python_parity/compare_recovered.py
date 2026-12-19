#!/usr/bin/env python3
"""Independent original-Python Float64 parity against SHA-pinned native captures.
Research only. Original recovered source is never modified. No sample alignment,
gain fitting, coefficient substitution, or changes to saturation/filter operations.
Use only private local audio; share aggregate evidence, not captures.
"""
import argparse
import hashlib
import importlib.metadata as md
import json
import math
import os
from pathlib import Path
import platform
import sys
import time

import numpy as np
import scipy
from scipy import signal
import soundfile as sf
import pyloudnorm as pyln

RATE = 48000
BLOCK = 15 * RATE
CONTEXT = 64
CHUNK = RATE
MAX_ERROR = 1e-10
RMS_ERROR = 1e-11
RECOVERED_SHA = {
    "ACR_full_research.py": "85e3cec1e71c43d5abdf892616342e66ccf1c783d03e4924361c907f411436ff",
    "ACR_one_step_research.py": "5fccd255484c2ff7209a6c6be8179e3f7ffa8b801b4ec50e7ccf5edace508946",
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def sha(path):
    with open(path, "rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def env_check(root):
    expected = json.loads((root / "verification/replay_environment.json").read_text())
    versions = {name: md.version(name) for name in expected["packages"]}
    require(versions == expected["packages"], f"Dependency versions differ: {versions}")
    require(sf.__libsndfile_version__ == expected["libsndfile"], "libsndfile mismatch")
    require(os.environ.get("OPENBLAS_NUM_THREADS") == "1", "Set OPENBLAS_NUM_THREADS=1")
    coeff_path = root / "verification/filter_coefficients_48000.json"
    require(sha(coeff_path) == "7126038f4fb637bcfea025964e8644d1656ec1f438d50aa66380d2e7e5e28166", "Coefficient manifest changed")
    coeff = json.loads(coeff_path.read_text())
    m = pyln.Meter(RATE)
    arrays = {
        "bass_lowpass_sos": signal.butter(2,110,fs=RATE,output="sos"),
        "residual_highpass_sos": signal.butter(2,15,btype="highpass",fs=RATE,output="sos"),
        "fir_base_taps_8x": signal.firwin(161,1/8,window=("kaiser",9.0)),
        "fir_base_taps_4x": signal.firwin(81,1/4,window=("kaiser",9.0)),
    }
    for key, a in arrays.items():
        require(np.array_equal(a, coeff[key]), f"Coefficient mismatch {key}")
    for key, f in m._filters.items():
        require(np.array_equal(f.a, coeff["loudness_iir"][key]["a"]) and
                np.array_equal(f.b, coeff["loudness_iir"][key]["b"]), "Loudness filter mismatch "+key)
    return {"python":sys.version,"platform":platform.platform(),"packages":versions,
            "libsndfile":sf.__libsndfile_version__,"allRecordedFilterCoefficientsExact":True,
            "blasThreads":1}


def compare(y, candidate, expected_sha, frames):
    require(y.shape == (frames,2) and y.dtype == np.dtype("float64"), "Invalid Python output")
    require(candidate.stat().st_size == frames*16, "Wrong native candidate length")
    c = np.memmap(candidate, dtype="<f8", mode="r", shape=(frames,2))
    ph, ch = hashlib.sha256(), hashlib.sha256()
    max_abs, total, boundary, max_frame, max_ch, nz = 0., 0., 0., -1, -1, 0
    for start in range(0,frames,CHUNK):
        end=min(start+CHUNK,frames)
        oracle = np.ascontiguousarray(y[start:end], dtype="<f8")
        native = np.ascontiguousarray(c[start:end], dtype="<f8")
        require(np.isfinite(oracle).all() and np.isfinite(native).all(), "Nonfinite PCM")
        ph.update(oracle.tobytes()); ch.update(native.tobytes())
        error=np.abs(native-oracle)
        require(np.isfinite(error).all(), "Nonfinite residual")
        i=int(error.argmax()); d=float(error.ravel()[i])
        if d>max_abs:
            max_abs=d; max_frame=start+i//2; max_ch=i%2
        total+=float(np.sum(error*error,dtype=np.float64))
        nz+=int(np.count_nonzero(error))
        f=np.arange(start,end); mod=f%BLOCK
        mask=((f>=BLOCK)&(mod<CONTEXT))|((mod>=BLOCK-CONTEXT)&(f-mod+BLOCK<frames))
        if mask.any(): boundary=max(boundary,float(np.max(error[mask])))
    rms=math.sqrt(total/(2*frames))
    require(ch.hexdigest()==expected_sha, "Native capture differs from phone-reported anchor")
    require(math.isfinite(rms), "Nonfinite RMS")
    return {"frames":frames,"pythonF64Sha256":ph.hexdigest(),"nativeF64Sha256":ch.hexdigest(),
            "expectedNativeSha256":expected_sha,"nativeAnchorExact":True,
            "maxAbs":max_abs,"rms":rms,"boundaryMax":boundary,
            "maxFrame":max_frame,"maxChannel":max_ch,"nonzero":nz,
            "passes":max_abs<=MAX_ERROR and rms<=RMS_ERROR and boundary<=MAX_ERROR}


def replace_once(text, old, new):
    require(text.count(old)==1, "Pinned source seam no longer unique: "+old)
    return text.replace(old,new,1)


def run(args):
    root=args.recovery.resolve(); source=args.input.resolve(); work=args.output.resolve()
    require(not work.exists(), "Output directory must be new")
    expected_source=sha(source)
    require(expected_source==args.input_sha256, "Source identity mismatch")
    source_file=root/"original_source"/args.script
    script_sha=sha(source_file)
    require(script_sha==RECOVERED_SHA[args.script], "Recovered script SHA mismatch")
    environment=env_check(root)
    candidates={"Valve_I":(args.valve.resolve(),args.valve_sha256),
                "Tape_Hybrid_K":(args.tape.resolve(),args.tape_sha256)}
    for path, h in candidates.values():
        require(path != source and path.stat().st_size == 16*args.frames and sha(path)==h, "Invalid native capture or anchor")
    require(candidates["Valve_I"][0]!=candidates["Tape_Hybrid_K"][0],"Distinct output captures required")
    work.mkdir(parents=True)
    if args.input_type=="wav":
        info=sf.info(source)
        require(info.channels==2 and info.samplerate==RATE and info.frames==args.frames and info.subtype=="PCM_24","Wrong historical DSR WAV format")
    else:
        require(source.stat().st_size==args.frames*16,"Invalid raw input length")
    result={"schema":"acr-python-anchor-comparison-v1","scope":args.scope,
            "originalScript":args.script,"originalScriptSha256":script_sha,
            "environment":environment,"sourceSha256":expected_source,
            "inputType":args.input_type,"frames":args.frames,"rate":RATE,"channels":2,
            "thresholds":{"maxAbs":MAX_ERROR,"rms":RMS_ERROR,"boundaryMax":MAX_ERROR,"boundaryFramesEachSide":CONTEXT},
            "outputs":{},"productionApproved":False,"rawDeviceCaptureRetrieved":False,
            "directComparatorOnAndroid":False}
    def read_source():
        if args.input_type=="wav":
            x,sr=sf.read(source,dtype="float64")
        else:
            x=np.fromfile(source,dtype="<f8").reshape(args.frames,2); sr=RATE
        require(x.shape==(args.frames,2) and x.dtype==np.dtype("float64") and np.isfinite(x).all(),"Invalid input")
        result["sourceF64Sha256"]=hashlib.sha256(np.ascontiguousarray(x,dtype="<f8").tobytes()).hexdigest()
        return x,sr
    def capture(name,y):
        path,h=candidates[name]
        result["outputs"][name]=compare(y,path,h,args.frames)
        print(name, json.dumps(result["outputs"][name]), flush=True)
    # Only harness I/O seams: isolated output directory, verified source decoder,
    # and an observation callback immediately AFTER common gain, BEFORE sf.write.
    # All original filter/resample/waveshape/meter/gain operations run verbatim.
    original=source_file.read_text()
    code=replace_once(original,"p=Path('/mnt/data'); src=p/","p=_work; src=p/")
    code=replace_once(code,"x,sr=sf.read(src,dtype='float64'); meter=pyln.Meter(sr)",
                           "x,sr=_read_source(); meter=pyln.Meter(sr)")
    code=replace_once(code," y*=common\n out=p/"," y*=common\n _capture(name,y)\n out=p/")
    result["seams"]=["isolated output directory","pinned source read","capture prequantisation after common gain"]
    start=time.monotonic()
    context={"_work":work,"_read_source":read_source,"_capture":capture,"__name__":"__main__"}
    exec(compile(code,str(source_file),"exec"),context)
    result["originalReferenceStats"]=context["report"]["reference"]
    result["commonGainDb"]=float(context["report"]["common_gain_db"])
    result["replayedWavSha256"]={p.name:sha(p) for p in work.glob("*.wav")}
    if args.historical_key:
        manifest=json.loads((root/"verification/audio_manifest.json").read_text())[args.historical_key]
        require(source.stat().st_size==manifest["input"]["bytes"] and expected_source==manifest["input"]["sha256_wav"],"Historical input mismatch")
        result["historicalWavMatches"]={name:result["replayedWavSha256"].get(entry["filename"])==entry["sha256_wav"] for name,entry in manifest["outputs"].items()}
    result["sourceUnchanged"]=sha(source)==expected_source
    result["nativeCapturesUnchanged"]=all(sha(p)==h for p,h in candidates.values())
    result["originalScriptUnchanged"]=sha(source_file)==script_sha
    result["elapsedMs"]=round((time.monotonic()-start)*1000)
    result["pass"]=all(v["passes"] for v in result["outputs"].values()) and len(result["outputs"])==2 and result["sourceUnchanged"] and result["nativeCapturesUnchanged"] and result["originalScriptUnchanged"] and all(result.get("historicalWavMatches",{}).values())
    pending=work/"receipt.pending"; pending.write_text(json.dumps(result,indent=2,allow_nan=False)+"\n"); pending.replace(work/"comparison.json")
    print(json.dumps(result,indent=2),flush=True)
    require(result["pass"], "Numerical or historical replay gate failed")


def parser():
    p=argparse.ArgumentParser(description=__doc__)
    for k in ("recovery","input","valve","tape","output"):p.add_argument("--"+k,type=Path,required=True)
    for k in ("input-sha256","valve-sha256","tape-sha256","scope"):p.add_argument("--"+k,required=True)
    p.add_argument("--frames",type=int,required=True)
    p.add_argument("--input-type",choices=["raw","wav"],required=True)
    p.add_argument("--script",choices=list(RECOVERED_SHA),default="ACR_one_step_research.py")
    p.add_argument("--historical-key",choices=["One_Step_Closer","Id_Do_It_All"])
    return p


if __name__=="__main__":
    run(parser().parse_args())
