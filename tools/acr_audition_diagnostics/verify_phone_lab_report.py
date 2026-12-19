#!/usr/bin/env python3
"""Consistency review of operator-pasted ACR 0.2 report. Not hardware attestation or production approval."""
import argparse
import math
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1] / "acr"))
from verify_art_capture import FIXTURES, METRICS

# Independently recorded output identities from Phase 2A/2C and Phase 2E CI
# run 50415233897. Long synthetic captures were compared to fresh Python
# arrays there; no long Python array is sent to the phone.
ANCHORS = {
    "16-second synthetic": (768137, FIXTURES["synthetic"][1],
        "59617c2dc1580523f2d3e4ae8a14c5f47164bcf7a1b12edf82dfa21f7a0a97ec",
        "bcb88b96877c6c105e391776886dc262dc2f462701be80d635ec3091c15081e0", FIXTURES["synthetic"][4]),
    "214-second synthetic": (10314240,
        "d61e4cd04d1ecdfacedaf926ff0c735c1a3ff57dd8189700f38fd173ccf6732c",
        "7fee1e6e960c7dce620f1ce6120670d0e556249a258a8c47875ffb07177ac1b9",
        "588ce5c8f9dde583429719f87f73471a01a5838249e8dfcf8a7675ed53153cf1",
        (-8.113840771601113,1.1124921616751848,2.2669880099915325,-2.1939032519065185,1.1839032519065185,-1.2817787755280416,-1.9328859481824887)),
    "274-second synthetic": (13198080,
        "94e9141a34755474f12d53fbd7d5943f19e6bfad7e09f468c15881e79992813d",
        "9ce291254a95d9918c434acc826d30fb35b9cba51207da3dad2b97d70764d328",
        "bae381350e978bc733c2c827dc38b39ca24259579457ef8fa61cc00cf63eb30e",
        (-8.148796938600091,1.1055014576722453,2.253575271611025,-2.1939032519065185,1.1839032519065185,-1.2887694795309814,-1.9462986865629996)),
    "I'd Do It All": (FIXTURES["id"][0],FIXTURES["id"][1],
        "825f48dd70b73411a97ef8601066c66c396c23c9f56931ced3e1a247543b333c",
        "a1cad9b485747708d79f66d072ff3866e9641e56c306ebdac1141cbf4701cc03",FIXTURES["id"][4]),
    "One Step Closer": (FIXTURES["one"][0],FIXTURES["one"][1],
        "bdfba7bd3afb9d4bdf51b788f27ce0c11a23542ed842f534e83e9cf58186520b",
        "92c9c6681cbe52cf60fd0bf94c38a4ff6085a388f07c47151b0964f21aabe96f",FIXTURES["one"][4]),
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def pairs(lines):
    result = {}
    for line in lines:
        if not line or line == "SonicWorks ACR Audition 0.2":
            continue
        key, eq, value = line.partition("=")
        require(eq and key and value, "Malformed report field")
        require(key not in result or result[key] == value, "Conflicting duplicate: " + key)
        result[key] = value
    return result


def sections(text):
    split = [[]]
    for line in text.strip().splitlines():
        if line.startswith("fixture="):
            split.append([])
        split[-1].append(line)
    return [pairs(lines) for lines in split]


def equal(report, key, expected):
    require(report.get(key) == str(expected), "Unexpected " + key)


def number(report, key):
    v = float(report[key])
    require(math.isfinite(v), "Nonfinite " + key)
    return v


def near(report, key, expected, tolerance):
    require(abs(number(report, key)-expected) <= tolerance, "Metric mismatch: " + key)


def resources(report, prefix=""):
    used, cap, ms = (int(report[prefix+k]) for k in ("sampledUsedHeapBytes", "heapLimitBytes", "elapsedMs"))
    require(0 < used <= cap and ms > 0, "Invalid resource receipt")
    return {"elapsed_ms": ms, "sampled_heap_bytes": used, "heap_limit_bytes": cap}


def runtime(report, arch, prefix=""):
    equal(report,prefix+"vm","Dalvik")
    equal(report,prefix+"arch",arch)


def anchor(report, arch, label):
    n,source,i,k,metrics=ANCHORS[label]
    equal(report,"fixture",label)
    for field,v in {"frames":n,"channels":2,"rate":48000,"sourceSha256":source,
                    "valveSha256":i,"tapeSha256":k,"anchorHashMatch":"true",
                    "directHistoricalPythonComparison":"false","productionApproved":"false"}.items():
        equal(report,field,v)
    runtime(report,arch)
    for key,v in zip(METRICS,metrics):
        near(report,key,v,1e-9)
    return resources(report)


def review(text, emulator=False):
    main, sep, audition = text.partition("\n--- Audition ---\n")
    blocks = sections(main)
    require(len(blocks)==3,"Expected complete short and two duration fixtures")
    short,long1,long2=blocks
    arch="x86_64" if emulator else "aarch64"
    runtime(short,arch)
    equal(short,"physicalDeviceAttested","false")
    if not emulator:
        equal(short,"manufacturer","samsung")
        equal(short,"model","SM-S918B")
    for k,v in {"frames":768137,"channels":2,"rate":48000,"schema":"acr-synthetic-app-v1",
                "repeatByteIdentical":"true","cancellationProbe":"true","scratchCleanup":"true",
                "syntheticNumericalParity":"PASS","productionApproved":"false"}.items():
        equal(short,k,v)
    n,x,i,k,values=FIXTURES["synthetic"]
    for name,h in zip(("synth.f64","synth_py_I.f64","synth_py_K.f64"),(x,i,k)):
        equal(short,name+".sha256",h)
    runs=[]
    for run in ("run1.","run2."):
        runtime(short,arch,run)
        runs.append(resources(short,run))
        for metric,v in zip(METRICS,values):
            near(short,run+metric,v,1e-9)
        for profile,h in zip(("valve","tape"),ANCHORS["16-second synthetic"][2:4]):
            equal(short,run+profile+".sha256",h)
            for name,limit in (("maxAbs",1e-10),("rms",1e-11),("boundaryMax",1e-10)):
                require(0<=number(short,run+profile+"."+name)<=limit,"Float64 tolerance failure")
    equal(long2,"deviceChecks","PASS");equal(long2,"longSyntheticAnchorHashes","PASS")
    result={"scope":"operator report consistency; not independent device capture",
            "architecture_claim":arch,"short_direct_parity_reported":True,"short_resources":runs,
            "long_anchor_resources":[anchor(long1,arch,"214-second synthetic"),anchor(long2,arch,"274-second synthetic")],
            "production_approved":False,"historical_direct_python_validation":False,"physical_device_attested":False}
    if sep:
        sub=sections(audition)
        label=sub[-1].get("fixture")
        require(label in ("16-second synthetic","I'd Do It All","One Step Closer"),"Unexpected audition fixture")
        require(len(sub)==(2 if label=="16-second synthetic" else 3),"Incomplete audition render count")
        runtime(sub[0],arch)
        equal(sub[0],"physicalDeviceAttested","false")
        for k in ("manufacturer","model","android","sdk","vm","arch"):
            equal(sub[0],k,short[k])
        for capture in sub[1:]:
            anchor(capture,arch,label)
        if label!="16-second synthetic":
            equal(sub[-1],"historicalRepeatAnchorHashes","PASS")
        expected=ANCHORS[label][-1]
        for profile,v in zip(("original","valve","tape"),expected[4:]):
            near(sub[-1],profile+"Lufs",expected[0]+expected[3],.05)
            near(sub[-1],profile+"PeakEstimateDb",v+expected[3],1e-8)
            require(number(sub[-1],profile+"PeakEstimateDb")<=-1.01+1e-8,"Peak gate")
        l=[number(sub[-1],v+"Lufs") for v in ("original","valve","tape")]
        require(max(l)-min(l)<=.05,"Loudness mismatch")
        equal(sub[-1],"auditionAdmission","PASS")
        result.update(audition_anchor_admission=label, matched_lufs=l)
    return result


if __name__=="__main__":
    import json
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("report",type=pathlib.Path)
    p.add_argument("--emulator",action="store_true",help="Explicitly review CI x86_64 rather than phone claim")
    a=p.parse_args()
    try:
        print(json.dumps(review(a.report.read_text(),a.emulator),indent=2,allow_nan=False))
    except (ValueError,KeyError,OSError) as e:
        p.exit(2,"Report rejected: "+str(e)+"\n")
