"""Verify private full-song workers against Phase 2J known native PCM hashes.
No private audio leaves the local machine. Valid only for the original tested song.
"""
import array
import hashlib
import json
import math
import pathlib
import sys

FRAMES=13198080
SOURCE="18c1ce46044d63b0f473d51b032761d75e34326de08b365be30a34b6d1e622b7"
EXPECTED_MASTER={
 "M":"20412bc7be7672e82dc58f4cc2f20220a458af04110aeeaffc53c6b0acafc8fc",
 "I_M":"007706a8b0fd652007baf1228d918f3dca0e4346d647109cc98aca1e2e19fc10",
 "K_M":"f6078f6daf9d99d02578bdc099e6bf8f0036389d44af3c48d6550a3d2c1708de"}
EXPECTED_PAIR={
 "A":("16e60bf0238c300ae0c7442ad7562cff2b2aae4a1ebd21377f914f3bc47e3f31","10034eaa623bea49d54cedbb802d7adb3a76fa7f677e7e5c2e24bb71a1636f83"),
 "M_A":("affb5c1dbe6baf136d40016dc3ad9f3045463695e1e74d861934886832dfed27","3bcec05352d8369e3cef1d167ec07e8e909bb980ff49a243fac506c1f2c9c07a")}
def require(ok,msg):
    if not ok:raise ValueError(msg)
def receipt(d):
    p={}
    for line in (d/"COMPLETE.properties").read_text().splitlines():
        if line and not line.startswith(("#","!")):
            k,v=line.split("=",1);require(k not in p,"duplicate key");p[k]=v
    require(p.get("sourceUnchanged")=="true" and p.get("productionApproved")=="false" and p.get("frames")==str(FRAMES),str(d)+" invalid receipt")
    require(0<int(p["sampledUsedHeapBytes"])<=int(p["heapLimitBytes"])==536870912,"heap limit")
    return p
def hashes(path,f32=False):
    require(path.stat().st_size==FRAMES*16,"wrong file length")
    d=hashlib.sha256();f=hashlib.sha256()
    with path.open("rb") as r:
        while b:=r.read(16*16384):
            d.update(b);v=array.array("d");v.frombytes(b)
            if sys.byteorder!="little":v.byteswap()
            require(all(map(math.isfinite,v)),"nonfinite")
            if f32:
                q=array.array("f",v)
                require(all(a==b for a,b in zip(v,q)),"not exact Float32 widening")
                if sys.byteorder!="little":q.byteswap()
                f.update(q.tobytes())
    return d.hexdigest(),f.hexdigest() if f32 else None
def main():
    if len(sys.argv)!=3:raise SystemExit("usage: verify_private_workers.py PRIVATE_SOURCE.F64 WORKER_ROOT")
    src,root=map(pathlib.Path,sys.argv[1:])
    require((root/"COMPLETE.txt").exists(),"incomplete worker run")
    require(hashes(src)[0]==SOURCE,"wrong original recording")
    actual={};result={}
    for name in ("M","A","I_M","K_M","M_A"):
        d=root/name;p=receipt(d)
        expected_in={"M":SOURCE,"A":SOURCE,"I_M":actual.get("A_I"),"K_M":actual.get("A_K"),"M_A":actual.get("M")}[name]
        require(p["sourceSha256"]==expected_in,f"{name}: disconnected stage input")
        if name in EXPECTED_MASTER:
            raw,f32=hashes(d/"output.f64",True)
            require(raw==p["output.f64.sha256"] and f32==p["master.outputF32"]==EXPECTED_MASTER[name],f"{name}: mismatch to Phase 2J baseline")
            require(int(p["master.clips"])==0 and float(p["master.independentPeak"])<=-.99,f"{name}: native verification")
            require("Corrective stages accepted 1 of 4." in p["master.decisions"] and "Arbitration selected High-frequency 10000 Hz" in p["master.decisions"],"different Studio decision")
            actual[name]=raw;result[name]={"phase2jNativeF32Identical":True,"f32Sha256":f32}
        else:
            for profile,expected in zip("IK",EXPECTED_PAIR[name]):
                h,_=hashes(d/(profile+".f64"))
                require(h==p[profile+".f64.sha256"]==expected,f"{name}/{profile}: protected pair mismatch")
                candidate=(name+"_"+profile) if name=="A" else "M_"+profile
                actual[candidate]=h;result[candidate]={"phase2jNativeF64Identical":True,"f64Sha256":h}
        result[name+"_workerHeapBytes"]=int(p["sampledUsedHeapBytes"])
    for name in ("M","I_M","K_M","M_I","M_K"):
        p=receipt(root/("audit_"+name))
        require(p["sourceSha256"]==actual[name],f"{name}: disconnected final check")
        l,pk,ip=(float(p[x]) for x in ("lufs","acrPeak","floatProjectionPeak"))
        require(all(map(math.isfinite,(l,pk,ip))) and pk<=-.99 and ip<=-.99,f"{name}: final diagnostic")
        result[name+"_audit"]={"lufs":l,"acrPeak":pk,"floatProjectionPeak":ip,"heapBytes":int(p["sampledUsedHeapBytes"])}
    print(json.dumps({"scope":"private desktop full-song fresh 512 MiB stage workers","frames":FRAMES,"sourceUnchanged":True,"allSevenNativePhase2jHashesMatch":True,"stages":result,"productionApproved":False,"physicalDeviceValidated":False},indent=2))
if __name__=="__main__": main()
