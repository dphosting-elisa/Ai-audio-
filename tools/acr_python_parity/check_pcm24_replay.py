#!/usr/bin/env python3
"""Report exact historical PCM24 export differences without changing any PCM."""
import argparse
import hashlib
import json
from pathlib import Path
import numpy as np
import soundfile as sf


def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def pcm_data(path):
    with path.open("rb") as f:
        header = f.read(12)
        if header[:4] != b"RIFF" or header[8:] != b"WAVE":
            raise ValueError("Not RIFF/WAVE")
        while True:
            c = f.read(8)
            if len(c) != 8:
                raise ValueError("No complete data chunk")
            n = int.from_bytes(c[4:], "little")
            if c[:4] == b"data":
                data = f.read(n)
                if len(data) != n:
                    raise ValueError("Truncated data chunk")
                return data
            f.seek(n + (n & 1), 1)


def check(archived, replay, entry):
    if sha(archived) != entry["sha256_wav"]:
        raise ValueError("Archived WAV identity mismatch")
    aa, bb = pcm_data(archived), pcm_data(replay)
    ah, bh = hashlib.sha256(aa).hexdigest(), hashlib.sha256(bb).hexdigest()
    if ah != entry["sha256_pcm_interleaved_s24le"]:
        raise ValueError("Archived PCM identity mismatch")
    for p in [archived, replay]:
        info = sf.info(p)
        if (info.frames, info.channels, info.samplerate, info.subtype) != (entry["frames"], 2, 48000, "PCM_24"):
            raise ValueError("Unexpected format")
    x, _ = sf.read(archived, dtype="int32")
    y, _ = sf.read(replay, dtype="int32")
    # libsndfile returns PCM24 as left-justified int32.
    d = (y.astype(np.int64) - x.astype(np.int64)) // 256
    indices = np.argwhere(d != 0)
    maximum = int(np.max(np.abs(d)))
    return {"archivedWavSha256":sha(archived),"replayedWavSha256":sha(replay),
            "archivedPCM24Sha256":ah,"replayedPCM24Sha256":bh,"pcmBytes":len(aa),
            "samples":int(d.size),"nonzeroSampleDiffs":len(indices),"maxAbsLsb":maximum,
            "rmsLsb":float(np.sqrt(np.mean(d.astype(np.float64)**2))),
            "firstDifferences":[{"frame":int(i),"channel":int(j),"replayedMinusArchivedLsb":int(d[i,j])} for i,j in indices[:20]],
            "allDifferencesOneLSB":maximum<=1}


def main():
    p=argparse.ArgumentParser(description=__doc__)
    for name in ("manifest","archived","replay","output"):
        p.add_argument("--"+name, type=Path, required=True)
    p.add_argument("--song",choices=["One_Step_Closer","Id_Do_It_All"],required=True)
    args=p.parse_args()
    if args.output.exists():
        raise ValueError("Report path must be new")
    entries=json.loads(args.manifest.read_text())[args.song]["outputs"]
    result={name:check(args.archived/e["filename"],args.replay/e["filename"],e) for name,e in entries.items()}
    args.output.write_text(json.dumps(result,indent=2,allow_nan=False)+"\n")
    print(json.dumps(result,indent=2))


if __name__=="__main__":
    main()
