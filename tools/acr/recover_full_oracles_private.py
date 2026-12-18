#!/usr/bin/env python3
"""Offline-only exact Float64 recovery from the original protected ZIP on a compatible host."""
import argparse
import hashlib
import importlib.metadata as md
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

from verify_art_capture import FIXTURES, need, sha
from probe_reference_runtime import verify_pins, run_case, FINGERPRINT, base_environment

HERE=Path(__file__).resolve().parent
ARCHIVE_SHA='f37a5fc8805463e522120b4ff3796b53c5d260f2413fa309eb8266ca547e381e'
PREFIX='SonicWorks_ACR_I_K/'
TRIALS={'id':('Id_Do_It_All','ACR_full_research.py'),
        'one':('One_Step_Closer','ACR_one_step_research.py')}
PACKAGES={'numpy':'2.3.5','scipy':'1.17.0','soundfile':'0.13.1','pyloudnorm':'0.2.0'}


def instrument(source,directory):
    # Exactly three I/O-only insertions, matching the earlier capture point.
    # No equations, filter calls, gain operations, or quantisation changed.
    pairs=(("p=Path('/mnt/data')","p=Path("+repr(str(directory))+")"),
           ('N=len(x);',"x.astype('<f8',copy=False).tofile(p/'source.f64'); N=len(x);"),
           (' y*=common\n'," y*=common\n y.astype('<f8',copy=False).tofile(p/(name+'_py.f64'))\n"))
    for old,new in pairs:
        need(source.count(old)==1,'Original script anchor not unique')
        source=source.replace(old,new,1)
    return source


def archive_contents(archive):
    need(sha(archive)==ARCHIVE_SHA,'Exact original ZIP SHA-256 required')
    with zipfile.ZipFile(archive) as z:
        lines=z.read(PREFIX+'SHA256SUMS.txt').decode('ascii').splitlines()
        need(len(lines)==17,'Unexpected archive count')
        members={}
        for line in lines:
            digest,name=line.split(maxsplit=1)
            need(name not in members,'Duplicate archive member')
            data=z.read(PREFIX+name)
            need(hashlib.sha256(data).hexdigest()==digest,'Archive member mismatch: '+name)
            members[name]=data
    return members


def exact_synthetic(temp,timeout):
    # Use the exact same environment for the gate and subsequent private replay.
    env=base_environment()
    runtime=json.loads(subprocess.run([sys.executable,'-c',FINGERPRINT],env=env,
                       capture_output=True,text=True,check=True,timeout=timeout).stdout)
    record=run_case('default',{},temp,timeout,runtime)
    need(record['exact_pair'],'Synthetic oracle mismatch: no private song replay attempted')
    return record,env


def recover(a):
    verify_pins()
    need(not a.output.exists() and not a.output.is_symlink(),'New output directory required')
    need(a.output.parent.is_dir(),'Output parent must exist')
    need(not a.output.resolve().is_relative_to(HERE.parent.parent),'Keep private recordings outside Git')
    try:
        versions={k:md.version(k) for k in PACKAGES}
    except md.PackageNotFoundError as e:
        raise ValueError('Missing recorded numerical dependency: '+str(e)) from e
    need(versions==PACKAGES,'Recorded dependency versions required')
    members=archive_contents(a.archive)
    manifest=json.loads(members['verification/audio_manifest.json'])
    n,rawsha,isha,ksha,_=FIXTURES[a.fixture]
    trial,script=TRIALS[a.fixture]
    m=manifest[trial]
    need(shutil.disk_usage(a.output.parent).free>=5*n*16+128*1024**2,'Insufficient scratch space')
    with tempfile.TemporaryDirectory(prefix='.acr-private-replay-',dir=a.output.parent) as td:
        work=Path(td).resolve()
        print('Testing exact synthetic reference before reading private song audio',flush=True)
        runtime,env=exact_synthetic(work,a.timeout)
        song=work/'song';song.mkdir(mode=0o700)
        # No transfer, no network, no CI or external publication.
        path=a.inputs/m['input']['filename']
        need(path.is_file() and not path.is_symlink(),'Original input WAV required')
        need(sha(path)==m['input']['sha256_wav'],'Historical source WAV mismatch')
        copy=song/path.name
        shutil.copyfile(path,copy)
        need(sha(copy)==m['input']['sha256_wav'],'Source changed during copy')
        text=members['original_source/'+script].decode('utf-8')
        capture=song/'capture.py'
        capture.write_text(instrument(text,song),encoding='utf-8')
        print('Replaying protected full-song script locally',flush=True)
        result=subprocess.run([sys.executable,str(capture)],env=env,capture_output=True,
                              text=True,timeout=a.timeout,check=True)
        expected={'source.f64':rawsha,'Valve_I_py.f64':isha,'Tape_Hybrid_K_py.f64':ksha}
        for k,h in expected.items():
            p=song/k
            need(p.stat().st_size==16*n and sha(p)==h,'Unquantised original oracle mismatch: '+k)
        for entry in m['outputs'].values():
            need(sha(song/entry['filename'])==entry['sha256_wav'],'Historical WAV mismatch')
        need(sha(copy)==m['input']['sha256_wav'],'Replay modified protected input')
        # Only exact outputs published into private new directory; no staging admission.
        a.output.mkdir(mode=0o700)
        try:
            for name in expected:
                target=a.output/name
                (song/name).rename(target);target.chmod(0o400)
                need(sha(target)==expected[name],'Published oracle copy mismatch')
            receipt={'scope':'Exact historical Python full-song oracle recovery, not Android trust',
                     'fixture':a.fixture,'frames':n,'archive_sha256':ARCHIVE_SHA,
                     'raw_sha256':expected,'historical_wav_sha256':{
                         k:e['sha256_wav'] for k,e in m['outputs'].items()},
                     'synthetic_exact':runtime,'replay_stdout':result.stdout,
                     'android_validated':False,'production_approved':False}
            with (a.output/'RECOVERY.json').open('x') as f:json.dump(receipt,f,indent=2,allow_nan=False)
        except BaseException:
            shutil.rmtree(a.output)
            raise
    print('Exact historical full-song oracle recovered; no upload or trust manifest.')


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('fixture',choices=TRIALS)
    p.add_argument('archive',type=Path)
    p.add_argument('inputs',type=Path)
    p.add_argument('output',type=Path)
    p.add_argument('--timeout',type=int,default=900,help='Bounded seconds per subprocess (90–1800)')
    a=p.parse_args()
    if not 90<=a.timeout<=1800:p.error('Invalid timeout')
    try:recover(a)
    except (OSError,ValueError,KeyError,subprocess.SubprocessError) as e:
        print('RECOVERY STOPPED: '+str(e),file=sys.stderr)
        return 2
    return 0


if __name__=='__main__':raise SystemExit(main())
