#!/usr/bin/env python3
"""Synthetic-only reference recovery diagnostics; cannot approve or replace an oracle."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import subprocess
import sys
import tempfile
import time

from verify_art_capture import FIXTURES

HERE = Path(__file__).resolve().parent
SCRIPT = HERE / 'synthetic_reference.py'
SCRIPT_BLOB = '0fcf9079baa12c6452572d4656a8417ad3aee3c5'
VERIFIER_BLOB = '481884f0c66978108200a76f574bf84237d38e93'
FILES = ('synth.f64','synth_py_I.f64','synth_py_K.f64')
# Change runtime dispatch only; never change the protected equations, parameters,
# reference inputs, gain calculations, or output bytes after generation.
CASES = (
    ('default', {}),
    ('haswell', {'OPENBLAS_CORETYPE':'Haswell'}),
    ('sandybridge', {'OPENBLAS_CORETYPE':'Sandybridge'}),
    ('nehalem', {'OPENBLAS_CORETYPE':'Nehalem'}),
    ('core2', {'OPENBLAS_CORETYPE':'Core2'}),
    ('disable-avx-dispatch', {'NPY_DISABLE_CPU_FEATURES':'AVX2,FMA3,AVX'}),
    ('sandybridge-disable-avx', {'OPENBLAS_CORETYPE':'Sandybridge','NPY_DISABLE_CPU_FEATURES':'AVX2,FMA3,AVX'}),
    ('core2-disable-avx', {'OPENBLAS_CORETYPE':'Core2','NPY_DISABLE_CPU_FEATURES':'AVX2,FMA3,AVX'}),
)
FINGERPRINT = """
import hashlib, importlib.metadata as md, json, platform, sys
from pathlib import Path
import numpy as np, scipy
from numpy._core._multiarray_umath import __cpu_features__
from scipy.signal import _sosfilt, _upfirdn_apply
from scipy.linalg import _fblas
# Record identities of the numerical binaries used, not private hostnames or paths.
modules = (np._core._multiarray_umath, _sosfilt, _upfirdn_apply, _fblas)
bins = {}
for m in modules:
    p=Path(m.__file__)
    with p.open('rb') as f: bins[m.__name__] = hashlib.file_digest(f,'sha256').hexdigest()
print(json.dumps({'python':sys.version,'platform':platform.system(),'machine':platform.machine(),
    'packages':{p:md.version(p) for p in ('numpy','scipy','pyloudnorm')},
    'cpu_features':{k:bool(v) for k,v in sorted(__cpu_features__.items())},
    'binary_sha256':bins}, sort_keys=True))
"""


def sha(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f,'sha256').hexdigest()


def blob(path):
    b = path.read_bytes()
    return hashlib.sha1(f'blob {len(b)}\0'.encode() + b).hexdigest()


def verify_pins():
    if blob(SCRIPT) != SCRIPT_BLOB or blob(HERE/'verify_art_capture.py') != VERIFIER_BLOB:
        raise ValueError('Pinned synthetic source or fixture verifier changed')


def base_environment():
    env = dict(os.environ)
    for key in ('OPENBLAS_CORETYPE','NPY_DISABLE_CPU_FEATURES','OPENBLAS_NUM_THREADS',
                'OMP_NUM_THREADS','MKL_NUM_THREADS','BLIS_NUM_THREADS','VECLIB_MAXIMUM_THREADS'):
        env.pop(key,None)
    env.update(OPENBLAS_NUM_THREADS='1',OMP_NUM_THREADS='1',MKL_NUM_THREADS='1',
               BLIS_NUM_THREADS='1',VECLIB_MAXIMUM_THREADS='1')
    return env


def run_case(name, overrides, work, timeout, hardware):
    env = base_environment()
    env.update(overrides)
    run = work/name
    info = {'case':name,'overrides':overrides}
    start = time.monotonic()
    requirements = {'Haswell':('AVX2','FMA3'),'Sandybridge':('AVX',),
                    'Nehalem':('SSE42',),'Core2':('SSSE3',)}
    if name != 'default' and (hardware['machine'] not in ('x86_64','AMD64') or
            not all(hardware['cpu_features'].get(k,False)
                    for k in requirements.get(overrides.get('OPENBLAS_CORETYPE'),()))):
        return {**info,'status':'skipped-incompatible-hardware','exact_pair':False}
    try:
        fingerprint = subprocess.run([sys.executable,'-c',FINGERPRINT],env=env,capture_output=True,
                                     text=True,check=True,timeout=timeout)
        info['runtime'] = json.loads(fingerprint.stdout)
        if info['runtime']['packages'] != {'numpy':'2.3.5','scipy':'1.17.0','pyloudnorm':'0.2.0'}:
            raise ValueError('Recorded numerical package versions required')
        # No forced processor capability above current hardware. The optional matrix
        # only selects older x86 BLAS kernels or disables NumPy dispatch features.
        if name != 'default' and info['runtime']['machine'] not in ('x86_64','AMD64'):
            raise ValueError('x86 runtime matrix unsupported here')
        result = subprocess.run([sys.executable,str(SCRIPT),str(run)],env=env,capture_output=True,
                                text=True,check=True,timeout=timeout)
        info['metrics'] = json.loads(result.stdout)
        frames,*expected,_ = FIXTURES['synthetic']
        if info['metrics']['frames'] != frames:
            raise ValueError('Unexpected fixture frames')
        info['sha256'] = {f:sha(run/f) for f in FILES}
        info['size_valid'] = all((run/f).stat().st_size == 16*frames for f in FILES)
        info['match'] = {f:info['sha256'][f] == h for f,h in zip(FILES,expected)}
        info['exact_pair'] = info['size_valid'] and all(info['match'].values())
        info['status'] = 'exact' if info['exact_pair'] else 'not-exact'
    except (OSError, subprocess.SubprocessError, ValueError, KeyError) as e:
        info.update(status='error',exact_pair=False,error=type(e).__name__+': '+str(e)[:300])
    info['elapsed_s'] = round(time.monotonic()-start,3)
    return info


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('report',type=Path)
    p.add_argument('--matrix',action='store_true',help='Bounded x86 dispatch probes; default runs baseline only')
    p.add_argument('--timeout',type=int,default=90,help='Per-process timeout in seconds (10–300)')
    p.add_argument('--recover-to',type=Path,help='Optional NEW private directory, populated only on exact match')
    a=p.parse_args()
    if not 10 <= a.timeout <= 300:
        p.error('timeout must be between 10 and 300')
    if a.report.exists() or a.report.is_symlink():
        p.error('Report destination must be new')
    if a.recover_to is not None and (a.recover_to.exists() or a.recover_to.is_symlink()):
        p.error('Recovery destination must be new')
    if a.recover_to is not None and a.recover_to.resolve().is_relative_to(HERE.parent.parent):
        p.error('Keep recovered raw files outside the repository')
    verify_pins()
    hardware=json.loads(subprocess.run([sys.executable,'-c',FINGERPRINT],env=base_environment(),capture_output=True,
                                        text=True,check=True,timeout=a.timeout).stdout)
    cases = CASES if a.matrix else CASES[:1]
    records=[]
    exact=False
    with tempfile.TemporaryDirectory(prefix='acr-runtime-probe-') as td:
        work=Path(td)
        for name,env in cases:
            record=run_case(name,env,work,a.timeout,hardware)
            records.append(record)
            print(f"{name}: {record['status']}",flush=True)
            if record['exact_pair']:
                # Exact synthetic recovery only. Nothing confers device or production trust.
                exact=True
                if a.recover_to is not None:
                    import shutil
                    a.recover_to.mkdir(mode=0o700)
                    for f in FILES:
                        dst=a.recover_to/f
                        shutil.copyfile(work/name/f,dst)
                        dst.chmod(0o400)
                        if sha(dst)!=record['sha256'][f]:
                            raise ValueError('Recovered copy checksum mismatch')
                break
    report={'schema':'acr-synthetic-runtime-recovery-v1','scope':'synthetic diagnostic only',
            'hardware':hardware,'pinned_script_blob':SCRIPT_BLOB,'pinned_verifier_blob':VERIFIER_BLOB,
            'pinned_sha256':dict(zip(FILES,FIXTURES['synthetic'][1:4])),
            'exact_recovered':exact,'android_validated':False,'production_approved':False,
            'cases':records}
    with a.report.open('x',encoding='utf-8') as f:
        json.dump(report,f,indent=2,allow_nan=False)
        f.write('\n')
    print('Exact pinned synthetic pair recovered' if exact else 'Pinned synthetic pair NOT recovered; trust gate remains closed')
    return 0 if exact else 2


if __name__=='__main__':
    raise SystemExit(main())
