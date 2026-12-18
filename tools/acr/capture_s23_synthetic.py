#!/usr/bin/env python3
"""Explicitly authorized, synthetic-only S23 Ultra ART capture. No app installation."""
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
from verify_art_capture import FIXTURES, need, receipt, sha

HERE = Path(__file__).resolve().parent
VERIFIER_BLOB = '481884f0c66978108200a76f574bf84237d38e93'
FRAMES, SOURCE_SHA, I_SHA, K_SHA, _ = FIXTURES['synthetic']
MAIN = 'com.sonicworks.studio.acr.AcrArtHarness'
LIMIT = 512
MAX_SECONDS = 180
RUN_FILES = ('COMPLETE.properties','valve.f64','tape.f64')


def check_file(path, expected, size=None):
    need(re.fullmatch(r'[0-9a-f]{64}', expected) is not None,'Expected lowercase SHA-256')
    need(path.is_file() and not path.is_symlink(),'Expected regular non-symlink file: '+str(path))
    need(size is None or path.stat().st_size==size,'Unexpected size: '+str(path))
    need(sha(path)==expected,'Checksum mismatch: '+str(path))


def check_verifier():
    b=(HERE/'verify_art_capture.py').read_bytes()
    need(hashlib.sha1(f'blob {len(b)}\0'.encode()+b).hexdigest()==VERIFIER_BLOB,
         'Pinned strict verifier changed')


class Device:
    def __init__(self,serial,adb='adb'):
        need(re.fullmatch(r'[A-Za-z0-9_.:-]{1,128}',serial) is not None,'Invalid explicit serial')
        self.prefix=[adb,'-s',serial]

    def run(self,*args,timeout=30):
        result=subprocess.run(self.prefix+list(args),capture_output=True,text=True,timeout=timeout)
        need(result.returncode==0,'ADB command failed: '+result.stderr[-500:])
        return result.stdout.strip()

    def shell(self,*args,timeout=30):
        # Exactly one quoted remote command; no user-controlled remote paths.
        return self.run('shell',shlex.join(args),timeout=timeout)

    def get(self,key):
        return self.shell('getprop',key)

    def identify(self):
        need(self.run('get-state')=='device','Selected ADB device is not authorized/online')
        model=self.get('ro.product.model')
        abi=self.get('ro.product.cpu.abi')
        sdk=self.get('ro.build.version.sdk')
        need(model.startswith('SM-S918') and abi=='arm64-v8a' and sdk.isdigit() and int(sdk)>=30,
             'Expected physical Galaxy S23 Ultra model and ARM64 Android claim')
        fingerprint=self.get('ro.build.fingerprint')
        need(bool(fingerprint),'Missing device build fingerprint')
        # No rooted device required and no other application data queried.
        executables=self.run('shell','command -v dalvikvm64 || command -v dalvikvm').splitlines()
        need(len(executables)==1 and re.fullmatch(r'/(?:[A-Za-z0-9_.-]+/)+dalvikvm(?:64)?',executables[0]),
             'No supported Dalvik executable; stop, do not install an APK')
        return {'model':model,'abi':abi,'sdk':sdk,'build_fingerprint':fingerprint,
                'dalvik':executables[0],'runtime_claim_not_attestation':True}

    def digest(self,path):
        result=self.shell('toybox','sha256sum',path).split()
        need(result and re.fullmatch(r'[0-9a-f]{64}',result[0]),'No remote SHA-256')
        return result[0]

    def free_bytes(self):
        lines=self.shell('df','-k','/data/local/tmp').splitlines()
        need(len(lines)>=2,'Cannot determine device scratch space')
        fields=lines[-1].split()
        need(len(fields)>=6 and fields[3].isdigit(),'Cannot parse device free space')
        return int(fields[3])*1024


def preflight(a):
    need(a.confirm_authorized_physical_device,'Explicit device authorization flag required')
    check_verifier()
    for f,h in ((a.source,SOURCE_SHA),(a.oracle_i,I_SHA),(a.oracle_k,K_SHA)):
        check_file(f,h,FRAMES*16)
    check_file(a.dex,a.dex_sha)
    check_file(a.host_jar,a.host_jar_sha)
    # Host verifier will execute this independently checked JAR; no borrowed classpath.
    need(shutil.which('java') is not None,'Host Java required')
    need(not a.output.exists() and not a.output.is_symlink(),'New local output directory required')
    need(a.output.parent.is_dir(),'Output parent must exist')
    need(not a.output.resolve().is_relative_to(HERE.parent.parent),'Keep captures outside repo')
    required=5*FRAMES*16+64*1024**2
    need(shutil.disk_usage(a.output.parent).free>=required,'Insufficient host space')
    return required


def save_json(path,data):
    with path.open('x',encoding='utf-8') as f:
        json.dump(data,f,indent=2,allow_nan=False)
        f.write('\n')


def capture(a,device_factory=Device):
    required=preflight(a)
    dev=device_factory(a.serial)
    meta=dev.identify()
    need(dev.free_bytes()>=required+a.dex.stat().st_size,'Insufficient device space')
    a.output.mkdir(mode=0o700)
    root='/data/local/tmp/sonicworks-acr-'+secrets.token_hex(12)
    report={'scope':'authorized standalone synthetic shell research; not application-process validation',
            'device_claims':meta,'remote_dir':root,'fixture':'synthetic',
            'source_sha256':SOURCE_SHA,'dex_sha256':a.dex_sha,'host_jar_sha256':a.host_jar_sha,
            'heap_flag_mib':LIMIT,'production_approved':False,'strict_numerical_gate_pass':False}
    save_json(a.output/'STARTED.json',report)
    try:
        # New research-owned directory only. No app files, settings, or packages changed.
        dev.run('shell','umask 077; mkdir '+shlex.quote(root))
        for local,remote,h in ((a.source,root+'/source.f64',SOURCE_SHA),(a.dex,root+'/harness.jar',a.dex_sha)):
            dev.run('push',str(local),remote,timeout=90)
            need(dev.digest(remote)==h,'Device transfer checksum mismatch')
        for n in (1,2):
            target=root+'/run'+str(n)
            print('Capturing synthetic run '+str(n),flush=True)
            start=time.monotonic()
            log=dev.shell(meta['dalvik'],'-Xmx512m','-cp',root+'/harness.jar',MAIN,
                          root+'/source.f64',target,'48000','2',str(FRAMES),SOURCE_SHA,timeout=MAX_SECONDS)
            need('RENDER_COMPLETE (host comparison still required)' in log,'Harness did not complete')
            local=a.output/('run'+str(n))
            local.mkdir(mode=0o700)
            (local/'command.log').write_text(log+'\n',encoding='utf-8')
            for name in RUN_FILES:
                dev.run('pull',target+'/'+name,str(local/name),timeout=90)
                need((local/name).is_file(),'Missing pulled capture file')
            r=receipt(local/'COMPLETE.properties')
            for fname,key in (('valve.f64','valveSha256'),('tape.f64','tapeSha256')):
                check_file(local/fname,r[key],FRAMES*16)
            need('dalvik' in r['vm'].lower() and r['arch'].lower() in ('arm64','aarch64'),
                 'Capture runtime claim not ARM64 ART')
            report['run'+str(n)]={'elapsed_host_seconds':round(time.monotonic()-start,3),
                                  'sampled_used_heap_bytes':int(r['sampledUsedHeapBytes']),
                                  'heap_limit_bytes':int(r['heapLimitBytes'])}
        # Cancellation probe is synthetic and has its own new directory. Stop on failure.
        cancelled=dev.shell(meta['dalvik'],'-Xmx512m','-cp',root+'/harness.jar',MAIN,
                            root+'/source.f64',root+'/cancel','48000','2',str(FRAMES),SOURCE_SHA,
                            '--cancel-after-first-write',timeout=MAX_SECONDS)
        need('CANCELLATION_PROBE_PASS' in cancelled,'Cancellation probe failed')
        dev.run('shell','test ! -e '+shlex.quote(root+'/cancel'))
        report['cancellation_probe_pass']=True
        check_file(a.source,SOURCE_SHA,FRAMES*16)
        check_file(a.dex,a.dex_sha)
        check_file(a.host_jar,a.host_jar_sha)
        check_verifier()
        expected_command=[sys.executable,str(HERE/'verify_art_capture.py'),'synthetic',str(a.source),
                          str(a.oracle_i),str(a.oracle_k),str(a.output/'run1'),str(a.output/'run2'),
                          '--classes',str(a.host_jar)]
        result=subprocess.run(expected_command,capture_output=True,text=True,timeout=MAX_SECONDS)
        (a.output/'strict_verifier.log').write_text(result.stdout+result.stderr,encoding='utf-8')
        need(result.returncode==0 and 'ART CAPTURE NUMERICAL GATE PASS' in result.stdout,
             'Original direct-Python numerical gate failed')
        report['strict_numerical_gate_pass']=True
        # Remove only the unique test directory after completed captures and preserved evidence.
        if a.cleanup:
            need(re.fullmatch(r'/data/local/tmp/sonicworks-acr-[0-9a-f]{24}',root) is not None,'Invalid cleanup scope')
            dev.shell('rm','-rf','--',root)
            dev.run('shell','test ! -e '+shlex.quote(root))
            report['remote_removed']=True
        else:
            report['remote_removed']=False
        report['status']='synthetic standalone numerical gate passed; other gates outstanding'
        save_json(a.output/'CAPTURE_REPORT.json',report)
        print(report['status'])
        return 0
    except (OSError,ValueError,KeyError,subprocess.SubprocessError,KeyboardInterrupt) as e:
        # Remote process may outlive host timeout/disconnect. Never kill broadly or delete on failure.
        report['status']='failed_or_interrupted'
        report['error']=type(e).__name__+': '+str(e)[:1000]
        report['remote_removed']=False
        save_json(a.output/'FAILED.json',report)
        print('STOP: inspect only the created test directory before any retry. '+root,file=sys.stderr)
        return 2


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--serial',required=True,help='Explicit authorized ADB device serial')
    p.add_argument('--confirm-authorized-physical-device',action='store_true')
    p.add_argument('--source',type=Path,required=True)
    p.add_argument('--oracle-i',type=Path,required=True)
    p.add_argument('--oracle-k',type=Path,required=True)
    p.add_argument('--dex',type=Path,required=True)
    p.add_argument('--dex-sha',required=True,help='Independently recorded CI DEX JAR SHA-256')
    p.add_argument('--host-jar',type=Path,required=True)
    p.add_argument('--host-jar-sha',required=True,help='Independently recorded CI host JAR SHA-256')
    p.add_argument('--output',type=Path,required=True,help='New private local directory outside Git')
    p.add_argument('--cleanup',action='store_true',help='Delete only the created device test directory on success')
    args=p.parse_args()
    try:
        return capture(args)
    except (OSError,ValueError,KeyError,subprocess.SubprocessError) as e:
        print('PRECHECK STOP: '+str(e),file=sys.stderr)
        return 2


if __name__=='__main__':
    raise SystemExit(main())
