#!/usr/bin/env python3
"""Synthetic x86-64 emulator diagnostics; separate from the protected ARM64 admission gate."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import sys

ACR = Path(__file__).resolve().parent.parent / 'acr'
sys.path.insert(0, str(ACR))
from verify_art_capture import FIXTURES, need, receipt, sha

VERIFIER_BLOB = '481884f0c66978108200a76f574bf84237d38e93'
COMPARATOR_BLOB = '478bd9ba4cf2c38816731e7db87c7cf4627e10c3'


def blob(p):
    b = p.read_bytes()
    return hashlib.sha1(f'blob {len(b)}\0'.encode()+b).hexdigest()


def check_emulator(meta, runs):
    need(meta['serial'] == 'emulator-5554', 'Explicit CI emulator serial required')
    need(meta['qemu'] == '1' and meta['abi'] == 'x86_64' and meta['sdk'] == '34',
         'Expected Android 34 x86_64 emulator runtime claims')
    need(bool(meta['fingerprint']), 'Missing build fingerprint')
    need(meta['cancellation_probe'] is True, 'Cancellation probe must succeed')
    need(len(runs)==2 and len({p.resolve() for p in runs})==2,
         'Two distinct emulator captures required')
    for run in runs:
        r=receipt(run/'COMPLETE.properties')
        need('dalvik' in r['vm'].lower() and r['arch'].lower() in ('x86_64','amd64'),
             'Expected x86_64 Dalvik runtime claim; no ARM64 promotion')


def verify(a, runner=subprocess.run):
    need(blob(ACR/'verify_art_capture.py')==VERIFIER_BLOB and
         blob(ACR/'AcrFloat64Check.java')==COMPARATOR_BLOB, 'Protected verifier/comparator changed')
    meta=json.loads(a.metadata.read_text())
    check_emulator(meta,a.runs)
    n,*hashes,_=FIXTURES['synthetic']
    for path,h in zip((a.source,a.oracle_i,a.oracle_k),hashes):
        need(path.is_file() and path.stat().st_size==16*n and sha(path)==h,
             'Original pinned synthetic source/oracle required')
    need(sha(a.host_jar)==meta['host_jar_sha256'],'Packaged comparator hash mismatch')
    # The unchanged verifier's desktop-smoke flag omits only the ARM64 claim check.
    # Its full per-sample, boundary, metric, repeatability and resource checks still run.
    # Emulator identity is checked above, not passed off as a physical device.
    cmd=[sys.executable,str(ACR/'verify_art_capture.py'),'synthetic',
         str(a.source),str(a.oracle_i),str(a.oracle_k),
         *(str(p) for p in a.runs),'--classes',str(a.host_jar),'--desktop-smoke']
    result=runner(cmd,capture_output=True,text=True,timeout=180)
    print(result.stdout, end='')
    if result.stderr: print(result.stderr,file=sys.stderr,end='')
    need(result.returncode==0 and 'DESKTOP SMOKE PASS' in result.stdout,
         'Unchanged numerical comparator failed')
    print('X86_64 ANDROID EMULATOR SYNTHETIC DIAGNOSTIC PASS')
    print('Not physical ARM64 evidence, not app-process validation, no staging or production approval.')


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('metadata',type=Path)
    p.add_argument('source',type=Path)
    p.add_argument('oracle_i',type=Path)
    p.add_argument('oracle_k',type=Path)
    p.add_argument('host_jar',type=Path)
    p.add_argument('runs',type=Path,nargs=2)
    try: verify(p.parse_args())
    except (OSError,ValueError,KeyError,subprocess.SubprocessError) as e:
        print('EMULATOR DIAGNOSTIC STOP: '+str(e),file=sys.stderr)
        return 2
    return 0


if __name__=='__main__':raise SystemExit(main())
