#!/usr/bin/env python3
"""Fresh duration-matched synthetic Python references. Never substitutes historical music."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import subprocess
import sys
import tempfile

ACR=Path(__file__).resolve().parent.parent/'acr'
sys.path.insert(0,str(ACR))
from probe_reference_runtime import verify_pins, base_environment, FILES, FINGERPRINT, run_case
from verify_art_capture import FIXTURES, METRICS, need, sha

LENGTHS={'214s':10314240,'274s':13198080}
DURATION_ANCHOR='sr=48000; n=sr*16+137; t=np.arange(n,dtype=np.int64)'
IO_ANCHOR="x.astype('<f8').tofile(p/'synth.f64');"
# Only fixture construction changes. Dyadic level variations, brief quiet sections,
# and distinct impulses at every 15 s boundary. The DSP suffix begins unchanged.
FIXTURE_INSERT="""for a in range(0,n,720000):
 b=min(n,a+720000); level=(1.,.25,.0625,.5)[(a//720000)%4]
 x[a:b]*=level
 if b-a>24000: x[a+12000:a+24000]*=.015625
 if a: x[a-3:a+3,0]=.97; x[a+1,1]=-.98
"""


def template(frames):
    need(frames in LENGTHS.values(),'Only two approved synthetic lengths')
    verify_pins()
    text=(ACR/'synthetic_reference.py').read_text()
    need(text.count(DURATION_ANCHOR)==1 and text.count(IO_ANCHOR)==1,'Protected template anchor mismatch')
    before,after=text.split(IO_ANCHOR)
    before=before.replace(DURATION_ANCHOR,f'sr=48000; n={frames}; t=np.arange(n,dtype=np.int64)',1)
    edited=before+FIXTURE_INSERT+IO_ANCHOR+after
    need(edited.split(IO_ANCHOR)[1]==after,'Protected DSP suffix changed')
    return edited


def check_baseline(path):
    n,*hashes,_=FIXTURES['synthetic']
    for name,h in zip(FILES,hashes):
        p=path/name
        need(p.is_file() and not p.is_symlink() and p.stat().st_size==n*16 and sha(p)==h,
             'Exact original synthetic baseline required: '+name)


def expected_metrics(raw):
    need(len(raw['gains'])==2 and len(raw['peaks'])==3,'Malformed reference metrics')
    shift=raw['shift']
    # Harness stores the three estimated peaks BEFORE the shared final gain.
    # "Matched" means per-profile loudness-matched, not post-common headroom.
    vals=(raw['ref'],*raw['gains'],shift,*raw['peaks'])
    need(all(math.isfinite(v) for v in vals),'Nonfinite reference metric')
    return dict(zip(METRICS,vals))


def generate(fixture,baseline,output):
    frames=LENGTHS[fixture]
    check_baseline(baseline)
    # Re-run original synthetic fixture on this exact host, not only check a
    # previously copied reference archive. No new stress reference on drift.
    with tempfile.TemporaryDirectory(prefix='acr-long-runtime-gate-') as td:
        hardware=json.loads(subprocess.run([sys.executable,'-c',FINGERPRINT],
                  env=base_environment(),capture_output=True,text=True,check=True,timeout=60).stdout)
        gate=run_case('default',{},Path(td),90,hardware)
        need(gate['exact_pair'],'Current runtime failed the exact original synthetic gate')
    need(not output.exists() and not output.is_symlink(),'New private reference directory required')
    need(output.parent.is_dir(),'Reference parent must exist')
    script=template(frames)
    # Work on a temporary copy. Only the input fixture prefix was changed.
    with tempfile.TemporaryDirectory(prefix='acr-long-template-') as tmp:
        p=Path(tmp)/'synthetic_long.py'; p.write_text(script)
        r=subprocess.run([sys.executable,str(p),str(output)],env=base_environment(),
                          capture_output=True,text=True,timeout=240,check=True)
    raw=json.loads(r.stdout)
    need(raw['frames']==frames,'Unexpected synthetic duration')
    h={}
    for f in FILES:
        path=output/f
        need(path.stat().st_size==16*frames,'Invalid raw Float64 size')
        h[f]=sha(path)
    manifest={'scope':'fresh synthetic duration stress; NOT a historical oracle',
              'fixture':fixture,'frames':frames,'sample_rate':48000,'channels':2,
              'sha256':h,'metrics':expected_metrics(raw),
              'fixture_script_sha256':hashlib.sha256(script.encode()).hexdigest(),
              'historical_oracle':False,'physical_arm64_validated':False,'production_approved':False}
    (output/'REFERENCE.json').write_text(json.dumps(manifest,indent=2,allow_nan=False)+'\n')
    print(json.dumps(manifest,indent=2,allow_nan=False),flush=True)


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('fixture',choices=LENGTHS)
    p.add_argument('baseline',type=Path)
    p.add_argument('output',type=Path)
    a=p.parse_args()
    try:generate(a.fixture,a.baseline,a.output)
    except (OSError,ValueError,KeyError,subprocess.SubprocessError) as e:
        print('LONG REFERENCE STOP: '+str(e),file=sys.stderr)
        return 2
    return 0


if __name__=='__main__':raise SystemExit(main())
