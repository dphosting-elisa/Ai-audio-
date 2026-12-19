"""Synthetic stage-by-stage comparison. No historical Python or production claim."""
import array
import hashlib
import json
import math
import pathlib
import subprocess
import sys

FRAMES=768137
SOURCE="654d540fb1fc3437ada1c6774c9b08d07e9f232299081155d009edb278463781"
ALL=("A_I","A_K","M","I_M","K_M","M_I","M_K")
MASTERS=("M","I_M","K_M")
FINALS=("M","I_M","K_M","M_I","M_K")
BLOCK=720000
STRICT=(1e-10,1e-11,1e-10)  # established ACR provisional parity gate
BRIDGE=(2e-6,2e-7,2e-6)  # exploratory cross-runtime Studio float32 gate, not production

def require(test,msg):
    if not test: raise ValueError(msg)

def sha(raw): return hashlib.sha256(raw).hexdigest()

def values(path):
    raw=path.read_bytes()
    require(len(raw)==FRAMES*16,f"{path.name}: wrong length")
    a=array.array("d");a.frombytes(raw)
    if sys.byteorder!="little":a.byteswap()
    require(all(map(math.isfinite,a)),f"{path.name}: nonfinite")
    return a,sha(raw)

def float_sha(a,widened=False):
    f=array.array("f",a)
    if widened:require(all(x==y for x,y in zip(a,f)),"Master output is not exact Float32 widening")
    if sys.byteorder!="little":f.byteswap()
    return sha(f.tobytes())

def properties(path):
    values={}
    for line in path.read_text().splitlines():
        if line and not line.startswith(("#","!")):
            key,value=line.split("=",1)
            require(key not in values,"duplicate receipt key")
            values[key]=value
    return values

def load(run,source):
    p=properties(run/"COMPLETE.properties")
    for k,v in {"schema":"acr-combined-art-v1","frames":str(FRAMES),"rate":"48000","channels":"2","sourceSha256":SOURCE,"explicitDehiss":"false","productionApproved":"false","sourceUnchanged":"true","complete":"true"}.items():
        require(p.get(k)==v,f"{run.name}: {k} mismatch")
    require(0<int(p["sampledUsedHeapBytes"])<=int(p["heapLimitBytes"])<=268435456,"heap limit/sampling")
    data={}
    for name in ALL:
        a,h=values(run/(name+".f64"))
        require(h==p[name+".sha256"],f"{name}: stage hash mismatch")
        data[name]=(a,h)
    require(p["A.input"]==SOURCE and p["A.I"]==data["A_I"][1] and p["A.K"]==data["A_K"][1],"first paired stage routing")
    require(p["M_A.input"]==data["M"][1] and p["M_A.I"]==data["M_I"][1] and p["M_A.K"]==data["M_K"][1],"second paired stage routing")
    for dst,src in (("M",None),("I_M","A_I"),("K_M","A_K")):
        a,h=(source,SOURCE) if src is None else data[src]
        require(p[dst+".input"]==h and p[dst+".inputF32"]==float_sha(a),f"{dst}: input precision/hash")
        require(p[dst+".outputF32"]==float_sha(data[dst][0],widened=True),f"{dst}: output precision/hash")
        require(int(p[dst+".clips"])==0 and float(p[dst+".independentPeak"])<=-.99,f"{dst}: native safety")
        # This particular fixture must not exercise accepted restoration: post-ACR
        # preservation of actual accepted restoration objectives is a separate future test.
        require("Restoration retained selected source PCM exactly." in p[dst+".restoration"],f"{dst}: fixture restoration not a no-op")
    for name in FINALS:
        l,p1,p2=(float(p[name+s]) for s in (".finalLufs",".finalAcrPeak",".finalFloatProjectionPeak"))
        require(all(map(math.isfinite,(l,p1,p2))) and p1<=-.99 and p2<=-.99,f"{name}: separate final guard")
    return p,data

def delta(x,y):
    ss=0.;maximum=0.;boundary=0.
    for j,(a,b) in enumerate(zip(x,y)):
        z=abs(a-b);ss+=z*z
        maximum=max(maximum,z)
        if abs(j//2-BLOCK)<=64:boundary=max(boundary,z)
    return maximum,math.sqrt(ss/len(x)),boundary

def cross(host,actual,replay):
    hp,hd=host;ap,ad=actual
    result={}
    for name in ALL:
        a,b=hd[name][0],ad[name][0]
        stats=delta(a,b);limit=STRICT if name in ("A_I","A_K") else BRIDGE
        require(all(x<=y for x,y in zip(stats,limit)),f"stage {name} differs: {stats}")
        result[name]={"maxAbs":stats[0],"rms":stats[1],"boundaryMax":stats[2],"byteIdentical":hd[name][1]==ad[name][1],"gate":"protected" if limit==STRICT else "exploratory combined"}
    for name in MASTERS:
        for suffix in (".decisions",".restoration"):
            require(hp[name+suffix]==ap[name+suffix],f"{name}: adaptive decision differs")
    for name in ("M_I","M_K"):
        ref,_=values(replay/(name+".f64"));stats=delta(ref,ad[name][0])
        require(all(x<=y for x,y in zip(stats,STRICT)),f"post-master ACR on exact actual M failed {name}: {stats}")
        result[name]["exactInputAcr"]={"maxAbs":stats[0],"rms":stats[1],"boundaryMax":stats[2]}
    return result

def main():
    if len(sys.argv)!=7:raise SystemExit("usage: verify_combined.py FIXTURE HOST RUN1 RUN2 EXACT_RUN1_M_REPLAY host|art")
    fixture,host,r1,r2,replay=map(pathlib.Path,sys.argv[1:6]);mode=sys.argv[6]
    require(mode in ("host","art"),"unknown mode")
    source,s=values(fixture);require(s==SOURCE,"wrong synthetic source")
    h=load(host,source);a=load(r1,source);b=load(r2,source)
    if mode=="art":
        require(a[0]["vm"]=="Dalvik" and b[0]["vm"]=="Dalvik" and a[0]["arch"]=="x86_64" and b[0]["arch"]=="x86_64","expected x86_64 ART")
    require(all(a[1][name][1]==b[1][name][1] for name in ALL),"repeated stage PCM differs")
    result=cross(h,a,replay)
    # Synthetic fixture only. No independent historical Python reference used here.
    print(json.dumps({"scope":mode,"sourceSha256":SOURCE,"frames":FRAMES,"repeatByteIdentical":True,"stages":result,"heapLimitBytes":int(a[0]["heapLimitBytes"]),"sampledUsedHeapBytes":[int(a[0]["sampledUsedHeapBytes"]),int(b[0]["sampledUsedHeapBytes"])],"allStageChecks":"PASS","physicalArm64Validated":False,"directHistoricalPythonComparison":False,"productionApproved":False},indent=2))
if __name__=="__main__":main()
