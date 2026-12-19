"""Check research report integrity. This is NOT a listening test or production safety proof."""
import math
import pathlib
import re
import sys

NAMES = {"M","I_M","K_M","M_I","M_K"}
CAND = re.compile(r"^candidate=(\w+) storage=(f32|f64) nativeLufs=(-?[\d.]+) nativePeak=(-?[\d.]+) auditionGain=(-?[\d.]+) matchedLufs=(-?[\d.]+) matchedPeak=(-?[\d.]+) sha256=([0-9a-f]{64})$",re.M)
DELTA = re.compile(r"^delta=(\w+):(\w+) matchedRms=([\d.eE+-]+) matchedMax=([\d.eE+-]+)$",re.M)
MAST = re.compile(r"^master=(\w+) elapsedMs=\d+ outputF32=([0-9a-f]{64}) lufs=([\d.eE+-]+) estimatedPeak=([\d.eE+-]+) clips=(\d+)$",re.M)
ACR = re.compile(r"^acr=(\w+) I_f64=([0-9a-f]{64}) K_f64=([0-9a-f]{64})$",re.M)

def verify(report):
    def require(ok,message):
        if not ok: raise ValueError(message)
    require("sourceUnchanged=true\nproductionApproved=false\nresearchRun=COMPLETE" in report,"Incomplete run")
    require("explicitDehiss=false" in report,"Unspecified dehiss")
    target=re.findall(r"^auditionTarget=(-?[\d.]+)$",report,re.M)
    require(len(target)==1,"Missing target")
    target=float(target[0])
    rows=CAND.findall(report)
    require(len(rows)==5 and {r[0] for r in rows}==NAMES,"Missing candidate")
    h={}
    for name,storage,l,p,g,ml,mp,sha in rows:
        l,p,g,ml,mp=map(float,(l,p,g,ml,mp))
        require(all(map(math.isfinite,(l,p,g,ml,mp))),"Nonfinite metric")
        require(storage==("f64" if name in ("M_I","M_K") else "f32"),"Wrong final precision")
        require(g<=1e-7 and abs(l+g-target)<1e-6 and abs(ml-target)<=.02 and mp<=-.99,"Match failed")
        h[name]=sha
    m=MAST.findall(report)
    require(len(m)==3 and {r[0] for r in m}=={"M","I_M","K_M"},"Master branch incomplete")
    for name,sha,l,p,clips in m:
        require(h[name]==sha and int(clips)==0 and math.isfinite(float(l)) and float(p)<=-.99,"Master native output failed")
    a=ACR.findall(report)
    require(len(a)==2 and {r[0] for r in a}=={"A","M_A"},"Pair anchors incomplete")
    for label,i,k in a:
        if label=="M_A":require(h["M_I"]==i and h["M_K"]==k,"Final ACR Float64 anchor mismatch")
    pairs=set()
    for a,b,rms,maximum in DELTA.findall(report):
        key=frozenset((a,b));rms,maximum=float(rms),float(maximum)
        require(a in NAMES and b in NAMES and a!=b and key not in pairs and math.isfinite(rms) and math.isfinite(maximum) and 0<=rms<=maximum,"Invalid residual")
        pairs.add(key)
    require(len(pairs)==10,"Residual matrix incomplete")
    return True

if __name__=="__main__":
    if len(sys.argv)!=2:raise SystemExit("usage: verify_master_order.py REPORT")
    verify(pathlib.Path(sys.argv[1]).read_text())
    print("PASS — five candidates, three master stages, two protected pairs, final precision, loudness & peak estimates, complete residual matrix")
