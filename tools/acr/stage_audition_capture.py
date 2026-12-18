#!/usr/bin/env python3
"""Private research staging only. Never installs, exports, or enables production ACR."""
import argparse
import hashlib
import json
import math
import os
from pathlib import Path
import shutil
import stat
import subprocess
import sys
import tempfile

from verify_art_capture import FIXTURES, need, receipt, sha

HERE = Path(__file__).resolve().parent
CORE = HERE.parent.parent / 'app/src/main/java/com/sonicworks/studio/acr'
PINS = {
    CORE / 'AcrReference.java': '9a6019372f7e520b4dfebb8763f4ac87c34f6e80',
    CORE / 'AcrCoefficients.java': '6b894043c3f538e52a1875730d58f1a9780408da',
    HERE / 'AcrFloat64Check.java': '478bd9ba4cf2c38816731e7db87c7cf4627e10c3',
    HERE / 'verify_art_capture.py': '481884f0c66978108200a76f574bf84237d38e93',
    HERE / 'audit_audition_capture.py': '9035006be143eccdec6609c46983add198957857',
}
FORMAT = '48k-stereo-f64-research-v1'
CHUNK = 1024 * 1024


def blob(data):
    return hashlib.sha1(f'blob {len(data)}\0'.encode() + data).hexdigest()


def verify_code():
    for path, expected in PINS.items():
        need(blob(path.read_bytes()) == expected, 'Research code identity mismatch: ' + path.name)


def snapshot(source, target, size, seen, expected=None):
    # Do not follow symlinks, accept aliases, overwrite files, or copy special files.
    # Private fixed-size snapshots are the only bytes used by the validation gates.
    with os.fdopen(os.open(source, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK), 'rb') as src:
        st = os.fstat(src.fileno())
        inode = (st.st_dev, st.st_ino)
        need(stat.S_ISREG(st.st_mode) and inode not in seen, 'Invalid or aliased input: '+str(source))
        seen.add(inode)
        need(st.st_size == size, 'Unexpected input size: '+str(source))
        digest = hashlib.sha256()
        with target.open('xb') as dst:
            os.chmod(target, 0o600)
            remaining = size
            while remaining:
                data = src.read(min(CHUNK, remaining))
                need(bool(data), 'Truncated input')
                dst.write(data)
                digest.update(data)
                remaining -= len(data)
            need(not src.read(1), 'Input grew during copy')
        after = os.fstat(src.fileno())
        need((st.st_size, st.st_mtime_ns, st.st_ctime_ns) ==
             (after.st_size, after.st_mtime_ns, after.st_ctime_ns), 'Input changed during copy')
        actual = digest.hexdigest()
        need(expected is None or actual == expected, 'Pinned identity mismatch: '+str(source))
        return actual


def run_checked(command, env=None):
    result = subprocess.run(command, capture_output=True, text=True, env=env)
    if result.returncode != 0:
        raise ValueError('Validation command failed: ' + result.stdout + result.stderr)
    return result.stdout


def numerical_gate(root, fixture, desktop_smoke):
    # Compile the pinned comparator in private scratch; do not accept arbitrary classpaths.
    classes = root / 'classes'
    classes.mkdir(mode=0o700)
    sources = root / 'java'
    sources.mkdir(mode=0o700)
    java_paths = []
    for path in (CORE/'AcrReference.java', CORE/'AcrCoefficients.java', HERE/'AcrFloat64Check.java'):
        data = path.read_bytes()
        need(blob(data) == PINS[path], 'Comparator source identity mismatch')
        copy = sources/path.name
        copy.write_bytes(data)
        java_paths.append(str(copy))
    run_checked(['javac','--release','17','-d',str(classes),*java_paths])
    command = [sys.executable, str(HERE/'verify_art_capture.py'), fixture,
               str(root/'source.f64'),str(root/'oracle_i.f64'),str(root/'oracle_k.f64'),
               str(root/'run'),str(root/'repeat'),'--classes',str(classes)]
    if desktop_smoke:
        command.append('--desktop-smoke')
    log = run_checked(command)
    marker = 'DESKTOP SMOKE PASS' if desktop_smoke else 'ART CAPTURE NUMERICAL GATE PASS'
    need(marker in log, 'Missing successful numerical gate result')
    return log


def safety_gate(root, frames, hashes, shift):
    result = run_checked([sys.executable, str(HERE/'audit_audition_capture.py'),
                          str(root/'source.f64'),str(root/'run/valve.f64'),str(root/'run/tape.f64'),
                          '--frames',str(frames),'--source-sha',hashes[0],
                          '--valve-sha',hashes[1],'--tape-sha',hashes[2],'--common-gain-db',str(shift)],
                         env={**os.environ, 'TMPDIR':str(root.resolve())})
    audit = json.loads(result)
    need(audit['passed'] is True and audit['frames'] == frames and audit['common_gain_db'] == shift,
         'Invalid safety gate result')
    for variant, h in zip(('original','valve','tape'), hashes):
        need(audit['profiles'][variant]['sha256'] == h and audit['profiles'][variant]['peak_gate_pass'] is True,
             'Safety gate identity mismatch')
    return audit


def stage(fixture, source, oracle_i, oracle_k, runs, output, desktop_smoke=False):
    verify_code()
    frames, source_sha, i_sha, k_sha, _ = FIXTURES[fixture]
    size = 16 * frames
    output = Path(output)
    need(output.name == 'acr-capture', 'Destination basename must be acr-capture')
    need(not os.path.lexists(output), 'Destination must not exist')
    need(output.parent.is_dir(), 'Destination parent must exist')
    need(not output.resolve().is_relative_to(HERE.parent.parent), 'Stage outside the Git checkout')
    need(len(runs) == 2 and len({p.resolve() for p in runs}) == 2, 'Two distinct runs required')
    need(all(p.is_dir() and not p.is_symlink() for p in runs), 'Invalid capture directories')
    # Seven raw snapshots, one temporary PCM24 audit file, plus reserve.
    need(shutil.disk_usage(output.parent).free >= 7*size + 6*frames + 64*1024**2,
         'Insufficient private scratch space')
    with tempfile.TemporaryDirectory(prefix='.acr-stage-', dir=output.parent) as scratch:
        root = Path(scratch)
        # Keep all source/receipt/candidate aliases separate, including the two oracle inputs.
        seen = set()
        expected = {}
        for path, name, h in ((source,'source.f64',source_sha),
                              (oracle_i,'oracle_i.f64',i_sha),(oracle_k,'oracle_k.f64',k_sha)):
            expected[name] = snapshot(path,root/name,size,seen,h)
        for path, name in zip(runs, ('run','repeat')):
            (root/name).mkdir(mode=0o700)
            rr = path/'COMPLETE.properties'
            count = rr.lstat().st_size
            need(0 < count <= 16384, 'Invalid receipt length')
            key = name+'/COMPLETE.properties'
            expected[key] = snapshot(rr,root/key,count,seen)
            r = receipt(root/key)
            for filename, field in (('valve.f64','valveSha256'),('tape.f64','tapeSha256')):
                key = name+'/'+filename
                expected[key] = snapshot(path/filename,root/key,size,seen,r[field])
        # Parse only the strict ASCII subset also interpreted identically by Java Properties.
        for name in ('run','repeat'):
            content = (root/name/'COMPLETE.properties').read_text(encoding='ascii')
            for line in content.splitlines():
                if not line or line.startswith(('#','!')):
                    continue
                k, sep, v = line.partition('=')
                need(sep and k.isascii() and k.isalnum() and v == v.strip() and
                     '\\' not in v and all(32 <= ord(c) <= 126 for c in v),
                     'Unsupported receipt syntax')
        log = numerical_gate(root,fixture,desktop_smoke)
        r = receipt(root/'run/COMPLETE.properties')
        hashes = [source_sha,r['valveSha256'],r['tapeSha256']]
        shift = float(r['commonGainDb'])
        need(math.isfinite(shift) and shift <= 0, 'Invalid common playback shift')
        audit = safety_gate(root,frames,hashes,shift)
        for name, h in expected.items():
            need(sha(root/name) == h, 'Private snapshot changed during validation: '+name)
        verify_code()
        report = {
            'scope':'Desktop smoke only; no manifest issued' if desktop_smoke else
                    'Private research audition only; receipt runtime claim is not device attestation',
            'fixture':fixture,'frames':frames,'source_sha256':source_sha,
            'snapshot_sha256':expected,'numerical_gate_log':log,'host_safety_audit':audit,
            'android_device_validation_completed':False,'production_approved':False,
        }
        if desktop_smoke:
            print(json.dumps(report,indent=2,allow_nan=False))
            return False
        # No existing destination can be replaced. Publish the trusted marker LAST.
        output.mkdir(mode=0o700)
        try:
            os.rename(root/'source.f64',output/'source.f64')
            os.rename(root/'run',output/'run')
            (output/'VALIDATION.json').write_text(json.dumps(report,indent=2,allow_nan=False)+'\n')
            os.chmod(output/'VALIDATION.json',0o600)
            manifest = root/'TRUSTED.properties'
            manifest.write_text(f'format={FORMAT}\nframes={frames}\nsourceSha256={hashes[0]}\n'
                                f'valveSha256={hashes[1]}\ntapeSha256={hashes[2]}\n',encoding='ascii')
            os.chmod(manifest,0o600)
            os.rename(manifest,output/'TRUSTED.properties')
        except BaseException:
            shutil.rmtree(output)
            raise
        print('Private research capture staged; no APK, installation or production approval.')
        return True


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('fixture',choices=FIXTURES)
    p.add_argument('source',type=Path)
    p.add_argument('oracle_i',type=Path)
    p.add_argument('oracle_k',type=Path)
    p.add_argument('run1',type=Path)
    p.add_argument('run2',type=Path)
    p.add_argument('output',type=Path)
    p.add_argument('--desktop-smoke',action='store_true',help='Run gates without publishing any trust manifest')
    p.add_argument('--confirm-private-art-capture', action='store_true',
                   help='Operator confirms the independently obtained physical device capture origin')
    a = p.parse_args()
    if not a.desktop_smoke and not a.confirm_private_art_capture:
        p.error('Manifest publication requires explicit physical-capture origin confirmation')
    try:
        stage(a.fixture,a.source,a.oracle_i,a.oracle_k,(a.run1,a.run2),a.output,a.desktop_smoke)
    except (OSError, ValueError, KeyError) as exc:
        print('STAGING REJECTED: '+str(exc),file=sys.stderr)
        return 2
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
