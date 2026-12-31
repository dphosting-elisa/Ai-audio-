import pathlib, subprocess, re, json
files=list(pathlib.Path(".").glob("**/meter-fixtures/*.wav"))
assert len(files)==10, f"Expected 10 meter fixtures, got {len(files)}"
delivery=list(pathlib.Path(".").glob("**/delivery-meter-fixtures/*.wav"))
assert len(delivery)==4, f"Expected 4 delivery meter fixtures, got {len(delivery)}"
files+=delivery
rows=[]
for p in sorted(files):
    lufs, peak=map(float,p.with_suffix(".txt").read_text().split())
    args=["ffmpeg","-hide_banner","-nostats","-i",str(p)]
    e=subprocess.run(args+["-af","ebur128=peak=true","-f","null","-"],capture_output=True,text=True,check=True)
    summary=e.stderr.rsplit("Summary:",1)[-1]
    i=float(re.search(r'\bI:\s*(-?\d+(?:\.\d+)?)\s*LUFS',summary).group(1))
    tp=float(re.search(r'Peak:\s*(-?\d+(?:\.\d+)?)\s*dBFS',summary).group(1))
    r=subprocess.run(args+["-af","loudnorm=I=-14:TP=-1:LRA=11:print_format=json","-f","null","-"],capture_output=True,text=True,check=True)
    ref=json.loads(re.findall(r'\{\s*"input_i"[\s\S]*?\}',r.stderr)[-1])
    row={"fixture":p.name,"studio_lufs":lufs,"ebur128_lufs":i,"lufs_difference":round(lufs-i,4),"studio_estimated_peak":peak,"ebur128_true_peak":tp,"peak_difference":round(peak-tp,4),"loudnorm_input_i":float(ref["input_i"]),"loudnorm_input_tp":float(ref["input_tp"]),"ffmpeg_filter_lufs_difference":round(i-float(ref["input_i"]),4),"within_trial_tolerance":abs(lufs-i)<=.35 and abs(peak-tp)<=.5}
    rows.append(row)
    print(json.dumps(row))
pathlib.Path("meter-validation.json").write_text(json.dumps(rows,indent=2))
if not all(r["within_trial_tolerance"] for r in rows): print("::warning::Meter cross-check outside provisional tolerance; investigate before claiming conformance.")

assert all(r["within_trial_tolerance"] for r in rows if r["fixture"].startswith("delivery-")), "Delivery meter reference tolerance exceeded"
