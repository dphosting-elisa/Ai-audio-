#!/usr/bin/env python3
"""Research-only host safety audit; never changes or approves protected ACR PCM."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import tempfile
import wave
import numpy as np
from scipy.signal import firwin, resample_poly
import soundfile as sf

RATE = 48000
CHUNK = 48000
FACTOR = 16
CONTEXT = 64
CEILING_DB = -1.0
TAPS = firwin(2 * CONTEXT * FACTOR + 1, 1 / FACTOR, window=('kaiser', 12.0))


def need(condition, message):
    if not condition:
        raise ValueError(message)


def sha(path):
    d = hashlib.sha256()
    with path.open('rb') as f:
        for data in iter(lambda: f.read(1024 * 1024), b''):
            d.update(data)
    return d.hexdigest()


def estimate_peak(frames, read):
    peak = 0.0
    for a in range(0, frames, CHUNK):
        b = min(frames, a + CHUNK)
        left, right = max(0, a - CONTEXT), min(frames, b + CONTEXT)
        x = read(left, right)
        need(x.shape == (right-left, 2) and np.isfinite(x).all(), 'Invalid PCM')
        y = resample_poly(x, FACTOR, 1, axis=0, window=TAPS)
        peak = max(peak, float(np.max(np.abs(y[(a-left)*FACTOR:(b-left)*FACTOR]))))
    return 20 * math.log10(peak) if peak else None


def audit(path, expected, frames, gain):
    need(path.is_file() and path.stat().st_size == frames * 16, 'Wrong raw PCM size')
    need(sha(path) == expected.lower(), 'Input SHA-256 mismatch')
    x = np.memmap(path, dtype='<f8', mode='r', shape=(frames, 2))
    def read(a, b):
        return np.asarray(x[a:b]) * gain
    before = estimate_peak(frames, read)
    # Temporary host PCM24 conversion, not Android export and not a new master.
    with tempfile.TemporaryDirectory(prefix='acr-peak-') as scratch:
        wav = Path(scratch) / 'readback.wav'
        with sf.SoundFile(wav, 'w', RATE, 2, subtype='PCM_24', format='WAV') as f:
            for a in range(0, frames, CHUNK):
                v = read(a, min(a+CHUNK, frames))
                need(np.isfinite(v).all() and np.max(np.abs(v)) < 1, 'Sample overload/nonfinite PCM')
                f.write(v)
        max_lsb = 0.0
        with wave.open(str(wav), 'rb') as f:
            need((f.getframerate(), f.getnchannels(), f.getsampwidth(), f.getnframes()) ==
                 (RATE, 2, 3, frames), 'PCM24 header mismatch')
            def decode(a, b):
                f.setpos(a)
                raw = np.frombuffer(f.readframes(b-a), dtype=np.uint8).reshape(-1, 3).astype(np.int32)
                v = raw[:, 0] | (raw[:, 1] << 8) | (raw[:, 2] << 16)
                return ((v ^ 0x800000) - 0x800000).reshape(-1, 2) / 8388608.0
            for a in range(0, frames, CHUNK):
                b = min(a+CHUNK, frames)
                error = float(np.max(np.abs(decode(a,b)-read(a,b)))) * 8388608.0
                max_lsb = max(max_lsb, error)
            after = estimate_peak(frames, decode)
        need(max_lsb <= 1.000001, 'PCM24 readback exceeds one LSB')
    del x
    need(sha(path) == expected.lower(), 'Source/candidate changed during audit')
    return {'sha256': expected.lower(), 'independent_16x_peak_dbfs': before,
            'pcm24_readback_16x_peak_dbfs': after, 'pcm24_max_error_lsb': max_lsb,
            'peak_gate_pass': before is not None and after is not None and
                              max(before, after) <= CEILING_DB}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('source', type=Path)
    p.add_argument('valve', type=Path)
    p.add_argument('tape', type=Path)
    p.add_argument('--frames', type=int, required=True)
    p.add_argument('--source-sha', required=True)
    p.add_argument('--valve-sha', required=True)
    p.add_argument('--tape-sha', required=True)
    p.add_argument('--common-gain-db', type=float, required=True)
    a = p.parse_args()
    need(19200 <= a.frames <= RATE*1800, 'Unsupported duration')
    need(math.isfinite(a.common_gain_db) and a.common_gain_db <= 0, 'Invalid common gain')
    common = 10 ** (a.common_gain_db / 20)
    need(0 < common <= 1, 'Invalid playback gain')
    paths = (a.source, a.valve, a.tape)
    need(len({(x.stat().st_dev,x.stat().st_ino) for x in paths}) == 3, 'Aliased PCM')
    result = {name: audit(path, expected, a.frames, gain)
              for name, path, expected, gain in zip(('original','valve','tape'), paths,
                  (a.source_sha,a.valve_sha,a.tape_sha),(common,1.,1.))}
    passed = all(v['peak_gate_pass'] for v in result.values())
    print(json.dumps({'scope':'Host-only independent peak estimate and temporary PCM24 readback; not ART or device export proof',
                      'frames':a.frames,'common_gain_db':a.common_gain_db,'peak_ceiling_dbfs':CEILING_DB,
                      'profiles':result,'passed':passed}, indent=2, allow_nan=False))
    return 0 if passed else 2


if __name__ == '__main__':
    raise SystemExit(main())
