#!/usr/bin/env python3
"""Bind independent full-song numerical receipts to previously reported phone hashes.
The two prior reports are owner supplied, not independently attested. This proof
does NOT say the numerical comparator ran on Android or retrieve raw Android PCM.
"""
import argparse
import json
import math
from pathlib import Path

LIMITS={"maxAbs":1e-10,"rms":1e-11,"boundaryMax":1e-10}


def assert_true(gate,message):
    if not gate:
        raise ValueError(message)


def load(p):
    return json.loads(p.read_text())


def numerical(d):
    assert_true(d["rate"]==48000 and d["channels"]==2 and d["frames"]>0,"format")
    assert_true(d["sourceUnchanged"] and d["originalScriptUnchanged"] and d["nativeCapturesUnchanged"],"identity")
    assert_true(d["environment"]["allRecordedFilterCoefficientsExact"],"coefficients")
    assert_true(not d["directComparatorOnAndroid"] and not d["rawDeviceCaptureRetrieved"] and not d["productionApproved"],"scope")
    assert_true(set(d["outputs"])=={"Valve_I","Tape_Hybrid_K"},"profile set")
    for name,r in d["outputs"].items():
        assert_true(r["frames"]==d["frames"] and r["nativeAnchorExact"] and r["nativeF64Sha256"]==r["expectedNativeSha256"],"capture")
        assert_true(r["passes"] and all(math.isfinite(r[k]) and 0<=r[k]<=v for k,v in LIMITS.items()),"numerical tolerance "+name)
    return d


def anchored(d,frames,source,i,k):
    numerical(d)
    assert_true(d["frames"]==frames and d["sourceF64Sha256"]==source,"input identity")
    assert_true(d["outputs"]["Valve_I"]["nativeF64Sha256"]==i and d["outputs"]["Tape_Hybrid_K"]["nativeF64Sha256"]==k,"phone anchor identity")


def main():
    p=argparse.ArgumentParser(description=__doc__)
    for k in ("chain","audition","original","master","historical-one","historical-id","output"):
        p.add_argument("--"+k,type=Path,required=True)
    args=p.parse_args()
    assert_true(not args.output.exists(),"Output path must be new")
    chain=load(args.chain); c=chain["fullSong"]; a=load(args.audition)
    assert_true(chain["outcome"]==chain["anchorHashes"]=="PASS" and chain["sourceUnchanged"] and chain["scratchCleanup"] and not chain["physicalDeviceAttested"],"owner chain receipt")
    assert_true(a["historicalRepeatAnchorHashes"]=="PASS" and a["auditionAdmission"]=="PASS" and not a["physicalDeviceAttested"],"owner audition receipt")
    for key in ("valveSha256","tapeSha256"):
        assert_true(a["historicalRun1"][key]==a["historicalRun2"][key],"owner audition repeat")
    def h(key):
        n=c["captures"][key]
        assert_true(n["expectedSha256"]==n["observedSha256"],"owner hash")
        return n["observedSha256"]
    raw=load(args.original); master=load(args.master); one=load(args.historical_one); other=load(args.historical_id)
    anchored(raw,c["frames"],c["sourceSha256"],h("A_I"),h("A_K"))
    anchored(master,c["frames"],h("M"),h("M_I"),h("M_K"))
    anchored(one,a["frames"],a["sourceSha256"],a["historicalRun1"]["valveSha256"],a["historicalRun1"]["tapeSha256"])
    numerical(other)
    assert_true(one["historicalWavMatches"]=={"Valve_I":True,"Tape_Hybrid_K":True},"One Step Closer replay")
    assert_true(set(other["historicalWavMatches"])=={"Valve_I","Tape_Hybrid_K"},"Id historical WAV gate missing")
    values=[r["outputs"][name] for r in (raw,master,one,other) for name in ("Valve_I","Tape_Hybrid_K")]
    result={"ownerPhoneAnchoredComparisons":6,"ownerPhoneAnchoredNumericalParity":"PASS","desktopOnlyAdditionalComparisons":2,
            "allEightNumericalComparisons":"PASS","largestError":max(r["maxAbs"] for r in values),
            "largestRms":max(r["rms"] for r in values),"largestBoundaryError":max(r["boundaryMax"] for r in values),
            "historicalWavReplay":{"One_Step_Closer":one["historicalWavMatches"],"Id_Do_It_All":other["historicalWavMatches"]},
            "allHistoricalWavReplayExact":all(one["historicalWavMatches"].values()) and all(other["historicalWavMatches"].values()),
            "directComparatorOnAndroid":False,"rawDeviceCaptureRetrieved":False,"physicalDeviceAttested":False,"productionApproved":False}
    args.output.write_text(json.dumps(result,indent=2,allow_nan=False)+"\n"); print(json.dumps(result,indent=2))


if __name__=="__main__":
    main()
