#!/usr/bin/env python3
"""Host verification of a completed research capture. No audio processing."""
import argparse
import hashlib
import math
from pathlib import Path
import subprocess

# Independent reference identities from Phase 1/2A and the archived WAV replays.
# Each row: frames, source raw SHA-256, Python oracle I/K SHA-256, seven metrics.
FIXTURES = {
    'synthetic': (768137,
        '07a17753fb77d88566fb34febb859dc30e29940f825b947a3b7abe487959e7c3',
        '7f3e1f5612bf76cf4755a2783c7359201b66b38cf0491600e77501bda457560b',
        'ff6ec97a61dd49c2472ab94ae78ad99acba9d7438f8d4a608c0044f77a54a174',
        (-4.686941989494275, 1.3049437145298306, 2.651942120843059, -2.039015065231289,
         1.0290150652312888, -1.258811092732174, -1.7514296414532944)),
    'id': (10314240,
        'e87bda50a8dadf43e442c4739185f2c77b1e28bd42066deb68ada04689d39740',
        'feb6abff55d788f341b8d65dff8415ac63e663d385de914bd4b23a9dfa514198',
        '982b3702e28e75540aed4c9d64fb71a2855a61dbd50874b6d81fdddb2f046aef',
        (-14.38916147978143, 0.6354365125950068, 1.2609306241660079, 0.0,
         -1.0876959910882702, -2.5992864350606233, -2.924222687128144)),
    'one': (13198080,
        '8e7f3e03ac78766f3d822c2d8c14dd782096a7fd381d8dc552bd0916807756cc',
        '0db9c96dbafcf6c38b9aa2bf8549dbce2303f917d03bcf15150aced10890fe86',
        '83b5fe76d9a6f349af8c417e531fcd2385a37806b579839ae4c2aa6cccbdf9ad',
        (-16.200000098505157, 0.22691165465077034, 0.5537255604979912, 0.0,
         -3.5889891875426567, -4.534823440994543, -4.802535044691871)),
}
METRICS = ('referenceLufs', 'valveGainDb', 'tapeGainDb', 'commonGainDb',
           'referencePeakDb', 'valveMatchedPeakDb', 'tapeMatchedPeakDb')


def sha(path):
    digest = hashlib.sha256()
    with path.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024*1024), b''):
            digest.update(chunk)
    return digest.hexdigest()


def need(condition, message):
    if not condition:
        raise ValueError(message)


def receipt(path):
    result = {}
    for line in path.read_text(encoding='ascii').splitlines():
        if not line or line.startswith(('#', '!')):
            continue
        k, sep, v = line.partition('=')
        need(sep and k not in result, 'Malformed/duplicate receipt entry')
        result[k] = v
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('fixture', choices=FIXTURES)
    parser.add_argument('source', type=Path)
    parser.add_argument('oracle_i', type=Path)
    parser.add_argument('oracle_k', type=Path)
    parser.add_argument('runs', type=Path, nargs='+')
    parser.add_argument('--classes', required=True, help='Host classes directory or host-classes.jar')
    parser.add_argument('--desktop-smoke', action='store_true', help='Do not claim ART runtime evidence')
    args = parser.parse_args()
    n, source_sha, i_sha, k_sha, values = FIXTURES[args.fixture]
    need(len(args.runs) >= 2 and len({p.resolve() for p in args.runs}) == len(args.runs),
         'At least two distinct completed runs are required')
    for path, expected in ((args.source, source_sha), (args.oracle_i, i_sha), (args.oracle_k, k_sha)):
        need(path.stat().st_size == 16*n and sha(path) == expected, 'Wrong reference file: '+str(path))
    hashes = None
    files = set()
    for run in args.runs:
        r = receipt(run/'COMPLETE.properties')
        need(r['frames'] == str(n) and r['rate'] == '48000' and r['channels'] == '2', 'Wrong capture format')
        need(r['sourceSha256'] == source_sha, 'Wrong captured source')
        if not args.desktop_smoke:
            need('dalvik' in r['vm'].lower() and r['arch'].lower() in ('aarch64', 'arm64'),
                 'Expected ARM64 Android ART runtime claim in receipt')
        for key, expected in zip(METRICS, values):
            v = float(r[key])
            need(math.isfinite(v) and abs(v-expected) <= 1e-9, 'Metric mismatch: '+key)
        used, limit, elapsed = (int(r[key]) for key in ('sampledUsedHeapBytes', 'heapLimitBytes', 'elapsedMs'))
        need(0 < used <= limit and elapsed > 0, 'Invalid resource measurements')
        pair = []
        for file, oracle, oracle_sha, key in (
            ('valve.f64', args.oracle_i, i_sha, 'valveSha256'),
            ('tape.f64', args.oracle_k, k_sha, 'tapeSha256')):
            path = run/file
            st = path.stat()
            inode = (st.st_dev, st.st_ino)
            need(inode not in files, 'Candidate captures must not share underlying files')
            files.add(inode)
            h = sha(path)
            need(st.st_size == 16*n and h == r[key], 'Invalid captured output identity')
            subprocess.run(['java', '-cp', args.classes, 'com.sonicworks.studio.acr.AcrFloat64Check',
                            str(oracle), str(path), str(n), oracle_sha], check=True)
            pair.append(h)
        need(hashes is None or pair == hashes, 'Repeated capture is not byte-identical')
        hashes = pair
        print(f'{run.name}: {r["vm"]} {r["arch"]}; {elapsed} ms; sampled used heap {used}/{limit} bytes')
    print('DESKTOP SMOKE PASS' if args.desktop_smoke else
          'ART CAPTURE NUMERICAL GATE PASS (runtime claim, not independent device attestation)')
    print('PCM24 readback, application memory/lifecycle and listening approval are separate gates.')


if __name__ == '__main__':
    main()
