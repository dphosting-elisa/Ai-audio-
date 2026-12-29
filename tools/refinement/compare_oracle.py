"""Compare the exact Java static port with the bundled independent Python reference.
No recordings are acquired or embedded. Only deterministic synthetic Float64 samples."""
import json, subprocess, sys, tempfile
from pathlib import Path
import numpy as np
from reference import static
here=Path(__file__).resolve().parent
recipes=json.loads((here/"recipes.json").read_text())
if len(sys.argv)!=2: raise SystemExit("usage: compare_oracle.py java-class-directory")
cp=str(Path(sys.argv[1]).resolve())
rows=[]
with tempfile.TemporaryDirectory() as temp:
    p=Path(temp)
    for rate in (44100,48000,96000):
        rng=np.random.default_rng(70427)
        x=rng.standard_normal((rate//2+17,2))*.09
        x[0]=[.5,-.3]
        x[200:400]=0
        x.astype("<f8").tofile(p/"in.f64")
        for i,(name,recipe) in enumerate(recipes.items()):
            subprocess.run(["java","-cp",cp,"com.sonicworks.studio.RefinementSelfTest",str(i),str(rate),str(p/"in.f64"),str(p/"out.f64")],check=True)
            y=np.fromfile(p/"out.f64",dtype="<f8").reshape(-1,2)
            expected=static(x,rate,recipe)
            assert y.shape==expected.shape and np.isfinite(y).all()
            err=y-expected
            peak=float(np.max(abs(err)));exact=bool(np.array_equal(y,expected))
            relative=None if exact else float(10*np.log10(np.sum(err*err)/np.sum(expected*expected)))
            assert peak<=1e-10 and (exact or relative<=-180),(rate,name,peak,relative)
            rows.append(dict(rate=rate,recipe=name,max_abs_error=peak,exact=exact,relative_residual_dB=relative))
print(json.dumps(rows,indent=2))
print(f"Float64 synthetic Python/Java parity: {len(rows)}/{len(rows)} PASS")
