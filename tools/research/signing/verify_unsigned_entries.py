#!/usr/bin/env python3
"""Compare independent unsigned rebuild with the admitted public unsigned APK.
Different ZIP-container metadata is allowed only when ALL entry bytes match.
The separate Android package signature gate must still pass before signing.
"""
import argparse,hashlib,json,zipfile,pathlib
p=argparse.ArgumentParser()
p.add_argument("reference_manifest", type=pathlib.Path)
p.add_argument("candidate_unsigned_apk", type=pathlib.Path)
a=p.parse_args()
ref=json.loads(a.reference_manifest.read_text())
with zipfile.ZipFile(a.candidate_unsigned_apk) as z:
    entries=z.infolist()
    if len(entries)!=len(set(z.namelist())):raise SystemExit("Duplicate ZIP entries")
    current={i.filename:{"size":i.file_size,"sha256":hashlib.sha256(z.read(i)).hexdigest()} for i in entries}
if current!=ref["entries"]:
    print("Missing:", sorted(ref["entries"].keys()-current.keys()))
    print("Extra:", sorted(current.keys()-ref["entries"].keys()))
    print("Changed:", sorted(k for k in current.keys()&ref["entries"].keys() if current[k]!=ref["entries"][k]))
    raise SystemExit("ZIP entry byte mismatch; refuse signing")
h=hashlib.sha256(a.candidate_unsigned_apk.read_bytes()).hexdigest()
print("REFERENCE_APK_ALL_ENTRY_BYTES_MATCH=PASS")
print("Exact whole-file SHA match:",str(h==ref["unsigned_sha256"]).lower())
print("Verified candidate unsigned SHA256:",h)
