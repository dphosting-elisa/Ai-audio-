#!/usr/bin/env python3
"""Private full-song physical-device capture; exact original Python oracle required."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import secrets
import shlex
import shutil
import subprocess
import sys
import time

ACR=Path(__file__).resolve().parent.parent/'acr'
sys.path.insert(0,str(ACR))
from capture_s23_synthetic import Device,check_file,check_verifier,save_json,MAIN,RUN_FILES
from verify_art_capture import FIXTURES,need,receipt,sha

CAPTURE_TIMEOUT=300
TRANSFER_TIMEOUT=180
VERIFY_TIMEOUT=240
HEAP_MIB=512
DEVICE_KEYS=('model','abi','sdk','build_fingerprint')
HELPER_BLOB='d09b4e0211c61fea017784c1b1910739e1969c20'


def verify_helper():
    b=(ACR/'capture_s23_synthetic.py').read_bytes()
    need(hashlib.sha1(f'blob {len(b)}\0'.encode()+b).hexdigest()==HELPER_BLOB,
         'Pinned prior synthetic capture helper changed')


def synthetic_prerequisite(a):
    p=a.synthetic_report
    need(p.is_file() and not p.is_symlink() and 0<p.stat().st_size<=65536,
         'Valid previously completed synthetic S23 report required')
    r=json.loads(p.read_text(encoding='utf-8'))
    need(r['fixture']=='synthetic' and r['source_sha256']==FIXTURES['synthetic'][1],
         'Wrong synthetic fixture')
    need(r['strict_numerical_gate_pass'] is True and r['cancellation_probe_pass'] is True and
         r['production_approved'] is False and
         r['status']=='synthetic standalone numerical gate passed; other gates outstanding',
         'Synthetic physical prerequisite did not pass')
    need(r['dex_sha256']==a.dex_sha and r['host_jar_sha256']==a.host_jar_sha,
         'Use the same checksum-pinned DEX and host comparator as synthetic run')
    m=r['device_claims']
    need(m['model'].startswith('SM-S918') and m['abi']=='arm64-v8a' and m['sdk'].isdigit() and
         int(m['sdk'])>=30 and bool(m['build_fingerprint']), 'Wrong synthetic device claims')
    return {k:m[k] for k in DEVICE_KEYS},sha(p)


def preflight(a):
    need(a.confirm_authorized_physical_device and a.confirm_same_device_as_synthetic,
         'Explicit physical-device and same-synthetic-device confirmation required')
    need(a.fixture in ('id','one'),'Historical fixture only')
    check_verifier();verify_helper()
    n,s,i,k,_=FIXTURES[a.fixture]
    # Independently recovered exact historical Python arrays, not Java anchors,
    # WAV replays alone, bridge evidence, or newly generated synthetic arrays.
    for p,h in ((a.source,s),(a.oracle_i,i),(a.oracle_k,k)):
        check_file(p,h,n*16)
    need(len({(x.stat().st_dev,x.stat().st_ino) for x in (a.source,a.oracle_i,a.oracle_k)})==3,
         'Aliased Float64 inputs')
    check_file(a.dex,a.dex_sha);check_file(a.host_jar,a.host_jar_sha)
    claims,prior_sha=synthetic_prerequisite(a)
    need(shutil.which('java') is not None,'Host Java required')
    need(not a.output.exists() and not a.output.is_symlink(),'New capture directory required')
    need(a.output.parent.is_dir() and not a.output.resolve().is_relative_to(ACR.parent.parent),
         'Keep captures outside Git')
    required=5*n*16+64*1024**2
    need(shutil.disk_usage(a.output.parent).free>=required,'Insufficient private host space')
    return n,s,i,k,claims,prior_sha,required


def capture(a,device_factory=Device,verifier_runner=subprocess.run):
    n,s,i,k,prior,prior_sha,required=preflight(a)
    dev=device_factory(a.serial)
    meta=dev.identify()
    need(all(meta[k]==prior[k] for k in DEVICE_KEYS),'Current device claims differ from synthetic prerequisite')
    need(dev.get('ro.kernel.qemu')!='1' and dev.get('ro.boot.qemu')!='1',
         'Emulator claim rejected')
    need(dev.free_bytes()>=required+a.dex.stat().st_size,'Insufficient device scratch space')
    a.output.mkdir(mode=0o700)
    root='/data/local/tmp/sonicworks-acr-full-'+secrets.token_hex(12)
    report={'scope':'authorized historical full-song standalone ARM64 shell research, not app-process validation',
            'fixture':a.fixture,'frames':n,'device_claims':meta,'runtime_claim_not_attestation':True,
            'synthetic_report_sha256':prior_sha,'same_device_operator_confirmation':True,
            'remote_dir':root,'source_sha256':s,'oracle_i_sha256':i,'oracle_k_sha256':k,
            'dex_sha256':a.dex_sha,'host_jar_sha256':a.host_jar_sha,'heap_flag_mib':HEAP_MIB,
            'strict_numerical_gate_pass':False,'production_approved':False,'staging_authorized':False}
    save_json(a.output/'STARTED.json',report)
    try:
        dev.run('shell','umask 077; mkdir '+shlex.quote(root))
        for local,name,h in ((a.source,'source.f64',s),(a.dex,'harness.jar',a.dex_sha)):
            remote=root+'/'+name
            dev.run('push',str(local),remote,timeout=TRANSFER_TIMEOUT)
            need(dev.digest(remote)==h,'Device transfer hash mismatch')
        for j in (1,2):
            target=root+'/run'+str(j);local=a.output/('run'+str(j))
            print('Capturing historical '+a.fixture+' run '+str(j),flush=True)
            start=time.monotonic()
            log=dev.shell(meta['dalvik'],'-Xmx512m','-cp',root+'/harness.jar',MAIN,
                          root+'/source.f64',target,'48000','2',str(n),s,timeout=CAPTURE_TIMEOUT)
            need('RENDER_COMPLETE (host comparison still required)' in log,'Render did not complete')
            local.mkdir(mode=0o700);(local/'command.log').write_text(log+'\n')
            for name in RUN_FILES:dev.run('pull',target+'/'+name,str(local/name),timeout=TRANSFER_TIMEOUT)
            r=receipt(local/'COMPLETE.properties')
            need(r['frames']==str(n) and r['sourceSha256']==s,'Capture identity mismatch')
            need('dalvik' in r['vm'].lower() and r['arch'].lower() in ('arm64','aarch64'),'Expected ARM64 ART claim')
            need(int(r['heapLimitBytes'])==HEAP_MIB*1024*1024 and 0<int(r['sampledUsedHeapBytes'])<=int(r['heapLimitBytes']),
                 'Unexpected heap data')
            for name,key in (('valve.f64','valveSha256'),('tape.f64','tapeSha256')):
                check_file(local/name,r[key],n*16)
            report['run'+str(j)]={'elapsed_host_seconds':round(time.monotonic()-start,3),
                'sampled_used_heap_bytes':int(r['sampledUsedHeapBytes']),'heap_limit_bytes':int(r['heapLimitBytes'])}
        log=dev.shell(meta['dalvik'],'-Xmx512m','-cp',root+'/harness.jar',MAIN,
                      root+'/source.f64',root+'/cancel','48000','2',str(n),s,
                      '--cancel-after-first-write',timeout=CAPTURE_TIMEOUT)
        (a.output/'cancellation.log').write_text(log+'\n')
        need('CANCELLATION_PROBE_PASS' in log,'Cancellation probe failed')
        dev.run('shell','test ! -e '+shlex.quote(root+'/cancel'))
        report['cancellation_probe_pass']=True
        for p,h in ((a.source,s),(a.oracle_i,i),(a.oracle_k,k)):check_file(p,h,n*16)
        check_file(a.dex,a.dex_sha);check_file(a.host_jar,a.host_jar_sha);check_verifier();verify_helper()
        need(sha(a.synthetic_report)==prior_sha,'Synthetic prerequisite changed')
        cmd=[sys.executable,str(ACR/'verify_art_capture.py'),a.fixture,str(a.source),str(a.oracle_i),
            str(a.oracle_k),str(a.output/'run1'),str(a.output/'run2'),'--classes',str(a.host_jar)]
        result=verifier_runner(cmd,capture_output=True,text=True,timeout=VERIFY_TIMEOUT)
        (a.output/'strict_verifier.log').write_text(result.stdout+result.stderr)
        need(result.returncode==0 and 'ART CAPTURE NUMERICAL GATE PASS' in result.stdout,
             'Original full-song direct-Python gate failed')
        report['strict_numerical_gate_pass']=True
        if a.cleanup:
            need(re.fullmatch(r'/data/local/tmp/sonicworks-acr-full-[0-9a-f]{24}',root) is not None,
                 'Unexpected cleanup scope')
            dev.shell('rm','-rf','--',root)
            dev.run('shell','test ! -e '+shlex.quote(root))
        report['remote_removed']=bool(a.cleanup)
        report['status']='historical standalone numerical gate passed; safety, app-process and listening gates outstanding'
        save_json(a.output/'CAPTURE_REPORT.json',report)
        print(report['status'])
        return 0
    except (OSError,ValueError,KeyError,TypeError,subprocess.SubprocessError,KeyboardInterrupt) as exc:
        # A disconnected/timed-out remote shell may still be running. Retain;
        # never search/delete other device directories or broadly kill processes.
        report['status']='failed_or_interrupted';report['remote_removed']=False
        report['error']=type(exc).__name__+': '+str(exc)[:1000]
        save_json(a.output/'FAILED.json',report)
        print('STOP: examine only this isolated scratch directory before retry: '+root,file=sys.stderr)
        return 2


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('fixture',choices=('id','one'))
    p.add_argument('--serial',required=True)
    p.add_argument('--confirm-authorized-physical-device',action='store_true')
    p.add_argument('--confirm-same-device-as-synthetic',action='store_true')
    for name in ('source','oracle-i','oracle-k','dex','host-jar','synthetic-report','output'):
        p.add_argument('--'+name,type=Path,required=True)
    p.add_argument('--dex-sha',required=True);p.add_argument('--host-jar-sha',required=True)
    p.add_argument('--cleanup',action='store_true',help='Remove only owned scratch after full successful comparison')
    try:return capture(p.parse_args())
    except (OSError,ValueError,KeyError,TypeError,subprocess.SubprocessError) as exc:
        print('PRECHECK STOP: '+str(exc),file=sys.stderr);return 2


if __name__=='__main__':raise SystemExit(main())
