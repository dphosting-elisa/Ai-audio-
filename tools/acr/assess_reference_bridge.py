#!/usr/bin/env python3
"""Separate historical Java-anchor continuity research; never creates TRUSTED.properties."""
import argparse
from contextlib import contextmanager
import hashlib
import json
import math
import os
from pathlib import Path
import stat
import sys

import numpy as np
from verify_art_capture import FIXTURES, METRICS, receipt

HERE = Path(__file__).resolve().parent
VERIFIER_BLOB = '481884f0c66978108200a76f574bf84237d38e93'
PINNED_EVIDENCE = {
    HERE/'verify_art_capture.py':VERIFIER_BLOB,
    HERE.parent.parent/'docs/acr-ik-phase2a-float64-validation.md':'c58c322d7afbbf2745fb56e75da1563a84ad2f3f',
    HERE.parent.parent/'docs/acr-ik-phase2b-art-harness.md':'6d322b6d77793967dba84a243b90ea91b709f831',
}
# Exact bridge output bytes and previously measured maximum against the original
# independent Python capture. These are historical evidence, NOT new Python oracles.
# Sources: docs/acr-ik-phase2a-float64-validation.md, acr-ik-phase2b-art-harness.md.
ANCHORS = {
    'synthetic': (
        ('59617c2dc1580523f2d3e4ae8a14c5f47164bcf7a1b12edf82dfa21f7a0a97ec',1.811328864675943e-13),
        ('bcb88b96877c6c105e391776886dc262dc2f462701be80d635ec3091c15081e0',4.912736883966318e-13)),
    'id': (
        ('825f48dd70b73411a97ef8601066c66c396c23c9f56931ced3e1a247543b333c',1.9417800700693988e-13),
        ('a1cad9b485747708d79f66d072ff3866e9641e56c306ebdac1141cbf4701cc03',3.0125901773203623e-13)),
    'one': (
        ('bdfba7bd3afb9d4bdf51b788f27ce0c11a23542ed842f534e83e9cf58186520b',8.863049183460703e-14),
        ('92c9c6681cbe52cf60fd0bf94c38a4ff6085a388f07c47151b0964f21aabe96f',1.602641630515933e-13)),
}
# Use only the previous maximum, rounded up substantially for every recording.
# max bounds RMS and the boundary subset as well. New comparison uses an
# even stricter maximum budget than the original RMS gate, plus headroom.
HISTORICAL_RESERVE = 1e-12
NEW_MAX_LIMIT = 8e-12
ORIGINAL_MAX_LIMIT = 1e-10
ORIGINAL_RMS_LIMIT = 1e-11
BLOCK = 720000
CHUNK = 48000


def need(condition, message):
    if not condition:
        raise ValueError(message)


def verify_pins():
    for path,pin in PINNED_EVIDENCE.items():
        b=path.read_bytes()
        need(hashlib.sha1(f'blob {len(b)}\0'.encode()+b).hexdigest()==pin,
             'Historical evidence identity changed: '+path.name)


@contextmanager
def regular(path, size):
    fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,'rb') as f:
        before=os.fstat(f.fileno())
        need(stat.S_ISREG(before.st_mode) and before.st_size==size,'Invalid file size/type: '+str(path))
        yield f,(before.st_dev,before.st_ino)
        after=os.fstat(f.fileno())
        need((before.st_size,before.st_mtime_ns,before.st_ctime_ns)==
             (after.st_size,after.st_mtime_ns,after.st_ctime_ns),'File changed during read')


def identity(path, size, expected):
    d=hashlib.sha256()
    with regular(path,size) as (f,inode):
        while data:=f.read(1024*1024):
            d.update(data)
    need(d.hexdigest()==expected,'Pinned source identity mismatch')
    return inode


def compare(anchor, candidate, frames, expected_anchor, expected_candidate, historical_max):
    need(0<=historical_max<HISTORICAL_RESERVE,'Prior maximum exceeds conservative reserve')
    ah,ch=hashlib.sha256(),hashlib.sha256()
    max_error=boundary_error=0.
    squares=[]
    with regular(anchor,16*frames) as (a,ia), regular(candidate,16*frames) as (c,ic):
        need(ia!=ic,'Anchor and candidate must be different underlying files')
        for start in range(0,frames,CHUNK):
            count=min(CHUNK,frames-start)
            ab,cb=a.read(16*count),c.read(16*count)
            need(len(ab)==len(cb)==16*count,'Truncated capture')
            ah.update(ab);ch.update(cb)
            x=np.frombuffer(ab,dtype='<f8').reshape(-1,2)
            y=np.frombuffer(cb,dtype='<f8').reshape(-1,2)
            need(np.isfinite(x).all() and np.isfinite(y).all(),'Nonfinite capture')
            with np.errstate(over='ignore',invalid='ignore'):
                d=np.abs(y-x)
            need(np.isfinite(d).all(),'Nonfinite difference')
            m=float(np.max(d))
            max_error=max(max_error,m)
            # A single global max decides the gate; RMS and edge max are diagnostic only.
            # Guard overflow for arbitrary invalid large differences before squaring.
            need(m<=1.,'Excessive comparison difference')
            squares.append(float(np.sum(d*d,dtype=np.float64)))
            f=np.arange(start,start+count)
            mod=f%BLOCK
            mask=((f>=BLOCK)&(mod<64))|((mod>=BLOCK-64)&(f-mod+BLOCK<frames))
            if np.any(mask):
                boundary_error=max(boundary_error,float(np.max(d[mask])))
        need(not a.read(1) and not c.read(1),'Trailing samples')
    need(ah.hexdigest()==expected_anchor,'Not the previously verified Java anchor')
    need(ch.hexdigest()==expected_candidate,'Capture output hash mismatch')
    # nextafter rounds reported subtraction upwards (except exact zero).
    # Reserve 1e-12 for the historical maximum and a further ~1e-12
    # margin below the original 1e-11 RMS gate. No tolerance is relaxed.
    upper=math.nextafter(max_error,math.inf) if max_error else 0.
    combined=math.nextafter(HISTORICAL_RESERVE+upper,math.inf)
    return {'anchor_sha256':ah.hexdigest(),'candidate_sha256':ch.hexdigest(),
            'previous_measured_max':historical_max,'max_abs':max_error,
            'rms':math.sqrt(math.fsum(squares)/(2*frames)),'boundary_max':boundary_error,
            'conditional_original_error_upper_bound_all_norms':combined,
            'within_strict_bridge_budget':upper<=NEW_MAX_LIMIT and
            combined<=ORIGINAL_RMS_LIMIT and combined<=ORIGINAL_MAX_LIMIT},ia,ic


def assess(fixture,source,anchors,runs,desktop=False):
    n,source_sha,*_,metrics=FIXTURES[fixture]
    need(len(runs)==2 and len({p.resolve() for p in runs})==2,'Exactly two distinct completed runs required')
    need(all(p.is_dir() and not p.is_symlink() for p in runs),'Invalid run directory')
    source_inode=identity(source,16*n,source_sha)
    identities={source_inode}
    hashes=None
    checks=[]
    anchor_inodes=None
    for run in runs:
        rr=run/'COMPLETE.properties'
        need(not rr.is_symlink() and rr.is_file() and rr.stat().st_size<=16384,'Invalid receipt')
        r=receipt(rr)
        need(r['frames']==str(n) and r['rate']=='48000' and r['channels']=='2','Wrong capture format')
        need(r['sourceSha256']==source_sha,'Wrong captured source')
        if not desktop:
            need('dalvik' in r['vm'].lower() and r['arch'].lower() in ('aarch64','arm64'),
                 'Expected ARM64 ART claim; not hardware attestation')
        for key,expected in zip(METRICS,metrics):
            v=float(r[key])
            need(math.isfinite(v) and abs(v-expected)<=1e-9,'Metric mismatch: '+key)
        used,limit,elapsed=(int(r[k]) for k in ('sampledUsedHeapBytes','heapLimitBytes','elapsedMs'))
        need(0<used<=limit and elapsed>0,'Invalid resource measurements')
        out=[]
        current_anchors=[]
        for anchor,(h,prior),filename,key in zip(anchors,ANCHORS[fixture],
                     ('valve.f64','tape.f64'),('valveSha256','tapeSha256')):
            record,ia,ic=compare(anchor,run/filename,n,h,r[key],prior)
            need(ic not in identities and ia!=source_inode,'Aliased capture')
            identities.add(ic)
            current_anchors.append(ia)
            out.append(record)
        need(len(set(current_anchors))==2 and not any(i in identities for i in current_anchors),
             'Anchors alias a source or candidate')
        need(anchor_inodes is None or anchor_inodes==current_anchors,'Changed anchors')
        anchor_inodes=current_anchors
        pair=[o['candidate_sha256'] for o in out]
        need(hashes is None or hashes==pair,'Repeat runs differ')
        hashes=pair
        checks.append({'vm':r['vm'],'arch':r['arch'],'profiles':out})
    need(identity(source,16*n,source_sha)==source_inode,'Source identity changed')
    return {'scope':'Separate conditional historical-Java-anchor continuity diagnostic; not original oracle recovery',
            'fixture':fixture,'frames':n,'source_sha256':source_sha,'desktop_smoke':desktop,
            'historical_reserve':HISTORICAL_RESERVE,'new_max_limit':NEW_MAX_LIMIT,
            'conditional_bound_pass':all(p['within_strict_bridge_budget'] for c in checks for p in c['profiles']),
            'original_oracle_directly_compared':False,'strict_staging_authorized':False,
            'android_validated':False,'production_approved':False,'runs':checks}


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('fixture',choices=FIXTURES)
    p.add_argument('source',type=Path)
    p.add_argument('anchor_i',type=Path)
    p.add_argument('anchor_k',type=Path)
    p.add_argument('runs',nargs=2,type=Path)
    p.add_argument('--desktop-smoke',action='store_true')
    a=p.parse_args()
    try:
        verify_pins()
        report=assess(a.fixture,a.source,(a.anchor_i,a.anchor_k),a.runs,a.desktop_smoke)
        print(json.dumps(report,indent=2,allow_nan=False))
        return 0 if report['conditional_bound_pass'] else 2
    except (OSError,ValueError,KeyError) as e:
        print('DIAGNOSTIC REJECTED: '+str(e),file=sys.stderr)
        return 2


if __name__=='__main__':
    raise SystemExit(main())
