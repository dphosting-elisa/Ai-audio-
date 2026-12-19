#!/usr/bin/env python3
"""Bounded independent host safety-audit orchestration; no changes to audit math or DSP."""
import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import hashlib
import importlib.metadata as md
import json
import math
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time

HERE=Path(__file__).resolve().parent
AUDIT=HERE.parent/'acr/audit_audition_capture.py'
AUDIT_BLOB='9035006be143eccdec6609c46983add198957857'
PACKAGES={'numpy':'2.3.5','scipy':'1.17.0','soundfile':'0.13.1'}
NAMES=('original','valve','tape')
FIXTURES={
    'one': (13198080,0.0,(
        '8e7f3e03ac78766f3d822c2d8c14dd782096a7fd381d8dc552bd0916807756cc',
        'bdfba7bd3afb9d4bdf51b788f27ce0c11a23542ed842f534e83e9cf58186520b',
        '92c9c6681cbe52cf60fd0bf94c38a4ff6085a388f07c47151b0964f21aabe96f')),
    'id': (10314240,0.0,(
        'e87bda50a8dadf43e442c4739185f2c77b1e28bd42066deb68ada04689d39740',
        '825f48dd70b73411a97ef8601066c66c396c23c9f56931ced3e1a247543b333c',
        'a1cad9b485747708d79f66d072ff3866e9641e56c306ebdac1141cbf4701cc03')),
    'synthetic': (768137,-2.039015065231289,(
        '07a17753fb77d88566fb34febb859dc30e29940f825b947a3b7abe487959e7c3',
        '59617c2dc1580523f2d3e4ae8a14c5f47164bcf7a1b12edf82dfa21f7a0a97ec',
        'bcb88b96877c6c105e391776886dc262dc2f462701be80d635ec3091c15081e0'))
}


def need(ok,message):
    if not ok: raise ValueError(message)


def verify_environment():
    b=AUDIT.read_bytes()
    need(hashlib.sha1(f'blob {len(b)}\0'.encode()+b).hexdigest()==AUDIT_BLOB,
         'Unchanged audit source required')
    need({p:md.version(p) for p in PACKAGES}==PACKAGES,'Pinned numerical dependency versions required')


def worker(fixture,profile,path):
    verify_environment()
    sys.path.insert(0,str(AUDIT.parent))
    from audit_audition_capture import audit
    n,shift,hashes=FIXTURES[fixture]
    idx=NAMES.index(profile)
    need(path.is_file() and not path.is_symlink(),'Regular non-symlink raw file required')
    result=audit(path,hashes[idx],n,10**(shift/20) if idx==0 else 1.)
    print(json.dumps(result,allow_nan=False))
    return 0 if result['peak_gate_pass'] else 2


def validate_receipt(result,expected):
    need(result['sha256']==expected,'Wrong returned raw identity')
    values=[result['independent_16x_peak_dbfs'],result['pcm24_readback_16x_peak_dbfs']]
    need(all(isinstance(v,(float,int)) and math.isfinite(v) for v in values),'Nonfinite peak')
    lsb=result['pcm24_max_error_lsb']
    need(math.isfinite(lsb) and 0<=lsb<=1.000001,'Readback error')
    need(result['peak_gate_pass'] is (max(values)<=-1.0),'Peak result inconsistent')


def one(fixture,profile,path,output,timeout):
    idx=NAMES.index(profile)
    start=time.monotonic()
    record={'profile':profile,'status':'not-complete'}
    # Dedicated temporary directory per process, cleaned even if timed out.
    with tempfile.TemporaryDirectory(prefix='scratch-'+profile+'-',dir=output) as temp:
        env={**os.environ,'OPENBLAS_NUM_THREADS':'1','OMP_NUM_THREADS':'1','TMPDIR':temp}
        try:
            r=subprocess.run([sys.executable,str(Path(__file__).resolve()),'--worker',fixture,profile,str(path)],
                env=env,capture_output=True,text=True,timeout=timeout)
            record['exit_code']=r.returncode
            if r.returncode not in (0,2):
                record['status']='execution-error'
                record['diagnostic']=r.stderr[-1000:]
            else:
                result=json.loads(r.stdout)
                validate_receipt(result,FIXTURES[fixture][2][idx])
                need((r.returncode==0)==result['peak_gate_pass'],'Exit status inconsistent')
                record['audit']=result
                record['status']='passed' if r.returncode==0 else 'peak-rejected'
        except subprocess.TimeoutExpired:
            record['status']='timeout'
        except (OSError,ValueError,KeyError,TypeError) as exc:
            record['status']='diagnostic-error'
            record['diagnostic']=str(exc)[:1000]
    record['elapsed_seconds']=round(time.monotonic()-start,3)
    (output/(profile+'.json')).write_text(json.dumps(record,indent=2,allow_nan=False)+'\n')
    print(profile+': '+record['status']+' ('+str(record['elapsed_seconds'])+' s)',flush=True)
    return record


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('fixture',choices=FIXTURES)
    p.add_argument('source',type=Path); p.add_argument('valve',type=Path); p.add_argument('tape',type=Path)
    p.add_argument('output',type=Path,help='New private directory outside Git')
    p.add_argument('--timeout',type=int,default=240,help='Per-profile seconds, 90–360')
    p.add_argument('--workers',type=int,choices=(1,2,3),default=3)
    a=p.parse_args()
    verify_environment()
    need(90<=a.timeout<=360,'Invalid timeout')
    paths=(a.source,a.valve,a.tape)
    need(all(x.is_file() and not x.is_symlink() for x in paths),'Regular non-symlink raw files required')
    need(len({(x.stat().st_dev,x.stat().st_ino) for x in paths})==3,'Aliased PCM')
    need(all(x.stat().st_size==16*FIXTURES[a.fixture][0] for x in paths),'Wrong raw size')
    need(not a.output.exists() and not a.output.is_symlink(),'New output directory required')
    need(a.output.parent.is_dir() and not a.output.resolve().is_relative_to(HERE.parent.parent),
         'Keep private evidence outside Git')
    a.output.mkdir(mode=0o700)
    records={}
    with ThreadPoolExecutor(max_workers=a.workers) as pool:
        tasks=[pool.submit(one,a.fixture,name,path.resolve(),a.output,a.timeout) for name,path in zip(NAMES,paths)]
        for fut in as_completed(tasks):
            r=fut.result();records[r['profile']]=r
    n,shift,_=FIXTURES[a.fixture]
    result={'scope':'Independent host-only peak and PCM24 audit of pinned historical Java anchors; not Android export or trust',
           'fixture':a.fixture,'frames':n,'common_gain_db':shift,'peak_ceiling_dbfs':-1.0,
           'audit_source_blob':AUDIT_BLOB,'packages':PACKAGES,'timeout_per_profile':a.timeout,'workers':a.workers,
           'profiles':{k:records[k] for k in NAMES},'passed':all(records[k]['status']=='passed' for k in NAMES),
           'physical_arm64_validated':False,'production_approved':False}
    (a.output/'AUDIT.json').write_text(json.dumps(result,indent=2,allow_nan=False)+'\n')
    print(json.dumps(result,indent=2,allow_nan=False))
    return 0 if result['passed'] else 2


if __name__=='__main__':
    try:
        if len(sys.argv)==5 and sys.argv[1]=='--worker':
            raise SystemExit(worker(sys.argv[2],sys.argv[3],Path(sys.argv[4])))
        raise SystemExit(main())
    except (OSError,ValueError,KeyError) as exc:
        print('AUDIT STOP: '+str(exc),file=sys.stderr)
        raise SystemExit(2)
