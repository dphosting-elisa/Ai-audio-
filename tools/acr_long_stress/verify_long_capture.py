#!/usr/bin/env python3
"""Compare fresh long synthetic x86_64 ART captures; no historical/ARM64 admission."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import subprocess
import sys
from long_reference import ACR, LENGTHS, FILES, template
from verify_art_capture import METRICS, need, receipt, sha

COMPARATOR_BLOB='478bd9ba4cf2c38816731e7db87c7cf4627e10c3'
VERIFIER_BLOB='481884f0c66978108200a76f574bf84237d38e93'


def blob(p):
    b=p.read_bytes()
    return hashlib.sha1(f'blob {len(b)}\0'.encode()+b).hexdigest()


def check_manifest(m):
    need(m['fixture'] in LENGTHS and m['frames']==LENGTHS[m['fixture']],
         'Unexpected approved synthetic length')
    need(m['scope']=='fresh synthetic duration stress; NOT a historical oracle' and
         m['historical_oracle'] is False and m['production_approved'] is False and
         m['physical_arm64_validated'] is False,'Historical/production scope confusion')
    need(m['sample_rate']==48000 and m['channels']==2,'Wrong synthetic format')
    need(m['fixture_script_sha256']==hashlib.sha256(template(m['frames']).encode()).hexdigest(),
         'Wrong synthetic fixture script')
    need(set(m['metrics'])==set(METRICS) and all(math.isfinite(v) for v in m['metrics'].values()),
         'Missing or nonfinite original metrics')
    need(set(m['sha256'])==set(FILES),'Wrong raw identity set')


def check_receipt(r,m,heap):
    need('dalvik' in r['vm'].lower() and r['arch'].lower() in ('x86_64','amd64'),
         'Expected x86_64 Dalvik emulator; no physical claim')
    need(r['frames']==str(m['frames']) and r['rate']=='48000' and r['channels']=='2',
         'Incorrect captured format')
    need(r['sourceSha256']==m['sha256']['synth.f64'],'Wrong captured source')
    for k,v in m['metrics'].items():
        x=float(r[k])
        need(math.isfinite(x) and abs(x-v)<=1e-9,'Metric mismatch: '+k)
    used,limit,elapsed=(int(r[k]) for k in ('sampledUsedHeapBytes','heapLimitBytes','elapsedMs'))
    need(0<used<=limit and limit==heap*1024*1024 and elapsed>0,'Invalid or unexpected heap measurements')


def verify(a):
    need(blob(ACR/'AcrFloat64Check.java')==COMPARATOR_BLOB and
         blob(ACR/'verify_art_capture.py')==VERIFIER_BLOB,'Protected comparator/verifier changed')
    m=json.loads((a.reference/'REFERENCE.json').read_text());check_manifest(m)
    meta=json.loads(a.metadata.read_text())
    need(meta['serial']=='emulator-5554' and meta['qemu']=='1' and meta['abi']=='x86_64' and
         meta['sdk']=='34' and bool(meta['fingerprint']) and meta['physical_arm64_validated'] is False and
         meta['production_approved'] is False,'Expected isolated API34 x86_64 CI emulator')
    need(sha(a.host_jar)==meta['host_jar_sha256'],'Host comparator hash mismatch')
    for f,h in m['sha256'].items():
        p=a.reference/f
        need(p.stat().st_size==16*m['frames'] and sha(p)==h,'Reference file mismatch '+f)
    need(len(a.runs)==2 and len({p.resolve() for p in a.runs})==2,'Two unique captures required')
    hashes=None; inodes=set()
    for run,heap in zip(a.runs,(512,256)):
        r=receipt(run/'COMPLETE.properties');check_receipt(r,m,heap); pair=[]
        for fname,oracle,key in (('valve.f64','synth_py_I.f64','valveSha256'),('tape.f64','synth_py_K.f64','tapeSha256')):
            candidate=run/fname
            n=candidate.stat(); inode=(n.st_dev,n.st_ino)
            need(inode not in inodes and n.st_size==16*m['frames'] and sha(candidate)==r[key],
                 'Invalid capture file identity')
            inodes.add(inode)
            result=subprocess.run(['java','-cp',str(a.host_jar),'com.sonicworks.studio.acr.AcrFloat64Check',
                   str(a.reference/oracle),str(candidate),str(m['frames']),m['sha256'][oracle]],
                   capture_output=True,text=True,timeout=180)
            print(result.stdout,end='')
            if result.stderr:print(result.stderr,file=sys.stderr,end='')
            need(result.returncode==0 and 'Float64 research gate: PASS' in result.stdout,'Original comparator failed')
            pair.append(r[key])
        need(hashes is None or pair==hashes,'Heap-limit repeatability mismatch')
        hashes=pair
        print(f'{m["fixture"]} {heap} MiB: {r["elapsedMs"]} ms, sampled heap {r["sampledUsedHeapBytes"]}/{r["heapLimitBytes"]} bytes')
    print('LONG SYNTHETIC X86_64 ART NUMERICAL DIAGNOSTIC PASS: '+m['fixture'])
    print('No historical song or physical ARM64 gate passed; no staging or production admission.')


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('metadata',type=Path);p.add_argument('reference',type=Path)
    p.add_argument('host_jar',type=Path);p.add_argument('runs',type=Path,nargs=2)
    try:verify(p.parse_args())
    except (OSError,ValueError,KeyError,subprocess.SubprocessError) as e:
        print('LONG CAPTURE STOP: '+str(e),file=sys.stderr);return 2
    return 0


if __name__=='__main__':raise SystemExit(main())
