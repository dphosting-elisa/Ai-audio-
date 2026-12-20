"""Research-only owner-reported Workbench anchor binding, not a device comparator."""
import argparse
import hashlib
import json
import math
import re
from pathlib import Path

ANCHOR = {
    "label": "One Step Closer original PCM16",
    "import.wavSha256": "476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7",
    "sourceSha256": "18c1ce46044d63b0f473d51b032761d75e34326de08b365be30a34b6d1e622b7",
    "valveSha256": "16e60bf0238c300ae0c7442ad7562cff2b2aae4a1ebd21377f914f3bc47e3f31",
    "tapeSha256": "10034eaa623bea49d54cedbb802d7adb3a76fa7f677e7e5c2e24bb71a1636f83",
    "import.bits": "16", "channels": "2", "rate": "48000", "frames": "13198080",
}
# Previous full-length numerical reference comparison from phase 2M.
METRICS = {
    "I": {"maxAbs": 7.964462422904717e-14, "rms": 7.552621346980882e-15, "boundaryMax": 5.011616122096996e-14},
    "K": {"maxAbs": 1.3058998327153404e-13, "rms": 1.132278820306666e-14, "boundaryMax": 5.0334736378943035e-14},
}
def parse(text):
    if text.count("--- Audition ---") != 1 or text.count("--- Export ---") > 1:
        raise ValueError("Expected one audition section and at most one export")
    gate, rest = text.split("--- Audition ---")
    audition, sep, export = rest.partition("--- Export ---")
    def section(s, repeat_runtime=False):
        d = {}
        for line in s.splitlines():
            if "=" not in line:
                continue
            key, value = line.split("=", 1)
            if key in d:
                if repeat_runtime and key in ("arch","vm") and d[key] == value:
                    continue  # Workbench repeats matching runtime fields in this section.
                raise ValueError("Duplicate/conflicting field: " + key)
            d[key] = value
        return d
    return section(gate), section(audition, repeat_runtime=True), section(export) if sep else None

def sha(value):
    return isinstance(value,str) and re.fullmatch(r"[0-9a-f]{64}",value) is not None

def check(text):
    result = {"schema": "acr-workbench-anchor-binding-v1", "productionApproved": False,
              "physicalDeviceAttested": False, "directDevicePythonComparison": False,
              "reportSha256": hashlib.sha256(text.encode("utf-8")).hexdigest()}
    try:
        gate, a, e = parse(text)
        for key in ("deviceChecks","syntheticAnchorHashes"):
            if gate.get(key) != "PASS":
                raise ValueError(f"Device gate not passed: {key}")
        for key, value in {"captureIntegrity":"PASS", "sourceSnapshotUnchanged":"true", "auditionAdmission":"PASS", "productionApproved":"false"}.items():
            if a.get(key) != value:
                raise ValueError(f"Audition check not passed: {key}")
        if not all(sha(a.get(k)) for k in ("import.wavSha256","sourceSha256","valveSha256","tapeSha256")):
            raise ValueError("Missing/invalid SHA-256")
        if a.get("sourceSha256") != ANCHOR["sourceSha256"]:
            return dict(result, status="UNBOUND_SOURCE", reason="No matching pinned Python comparison for decoded Float64 input.")
        mismatches = [k for k,v in ANCHOR.items() if k != "label" and a.get(k) != v]
        if mismatches:
            return dict(result, status="ANCHOR_MISMATCH", mismatches=mismatches)
        if gate.get("arch") != "aarch64" or a.get("arch") != "aarch64":
            raise ValueError("Expected reported ARM64 runtime")
        if e is not None:
            profile = e.get("export.profile")
            candidates = {"VALVE_I":"valveSha256", "HYBRID_K":"tapeSha256"}
            if profile not in candidates:
                raise ValueError("Unexpected exported profile")
            for key,value in {"export.f64Sha256":a[candidates[profile]],"export.frames":a["frames"],"export.bits":"24",
                              "export.quantisation":"nearest-even; no dither; no clamp","export.localReadback":"PASS",
                              "export.destinationReadback":"PASS","exportVerification":"PASS","productionApproved":"false"}.items():
                if e.get(key) != value:
                    raise ValueError("Export mismatch: "+key)
            error = float(e.get("export.maxAbsError","nan"))
            if not sha(e.get("export.wavSha256")) or not math.isfinite(error) or not 0 <= error <= 0.5/8388608:
                raise ValueError("Invalid reported quantisation or export identity")
            result["reportedExportVerification"]="PASS"
        else:
            result["reportedExportVerification"]="NOT_PROVIDED"
        return dict(result, status="ANCHOR_BOUND_PASS", fixture=ANCHOR["label"],
                    priorDesktopPythonComparison=METRICS,
                    evidence="Owner-reported exact identities bound to independently compared desktop captures; not a direct device comparison.")
    except (ValueError,TypeError,KeyError) as exc:
        return dict(result, status="REJECTED_REPORT", reason=str(exc))

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("report",type=Path)
    args=p.parse_args()
    result=check(args.report.read_text(encoding="utf-8"))
    print(json.dumps(result,indent=2,sort_keys=True))
    return 0 if result["status"]=="ANCHOR_BOUND_PASS" else 1

if __name__=="__main__":
    raise SystemExit(main())
