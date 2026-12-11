import pathlib, subprocess, re, json
files=list(pathlib.Path(".").glob("**/meter-fixtures/*.wav"))
assert len(files)==4, f"Expected 4 meter fixtures, got {len(files)}"
rows=[]
for p in sorted(files):
    lufs, peak=map(float,p.with_suffix(".txt").read_text().split())
    r=subprocess.run(["ffmpeg","-hide_banner","-nostats","-i",str(p),"-af","loudnorm=I=-14:TP=-1:LRA=11:print_format=json","-f","null","-"],capture_output=True,text=True,check=True)
    matches=re.findall(r'\{\s*"input_i"[\s\S]*?\}',r.stderr)
    ref=json.loads(matches[-1])
    i,tp=float(ref["input_i"]),float(ref["input_tp"])
    row={"fixture":p.name,"studio_lufs":lufs,"ffmpeg_lufs":i,"lufs_difference":round(lufs-i,4),"studio_estimated_peak":peak,"ffmpeg_true_peak":tp,"peak_difference":round(peak-tp,4),"within_trial_tolerance":abs(lufs-i)<=.35 and abs(peak-tp)<=.5}
    rows.append(row)
    print(json.dumps(row))
pathlib.Path("meter-validation.json").write_text(json.dumps(rows,indent=2))
# Diagnostic first: record differences before choosing conformance thresholds.
if not all(r["within_trial_tolerance"] for r in rows): print("::warning::Meter cross-check outside provisional tolerance; investigate before claiming conformance.")
