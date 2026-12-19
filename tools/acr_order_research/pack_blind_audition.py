"""Join five pre-rendered audition excerpts losslessly with one second of silence.
No DSP; verifies source and delivered PCM frame counts and byte-for-byte segments.
"""
import pathlib
import sys
import wave

def pack(source, output):
    source=pathlib.Path(source);output=pathlib.Path(output)
    if output.exists(): raise FileExistsError(output)
    segments=[]
    for label in "ABCDE":
        with wave.open(str(source/f"Audition_{label}.wav"),"rb") as w:
            assert (w.getnchannels(),w.getsampwidth(),w.getframerate(),w.getcomptype())==(2,3,48000,"NONE")
            n=w.getnframes()
            assert n>0
            data=w.readframes(n)
            assert len(data)==n*6
            segments.append((n,data))
    assert len({n for n,_ in segments})==1
    blank=bytes(48000*6)
    with wave.open(str(output),"wb") as w:
        w.setparams((2,3,48000,0,"NONE","not compressed"))
        for index,(n,data) in enumerate(segments):
            if index:w.writeframesraw(blank)
            w.writeframesraw(data)
    with wave.open(str(output),"rb") as w:
        assert w.getnframes()==sum(n for n,_ in segments)+4*48000
        for index,(n,data) in enumerate(segments):
            if index:assert w.readframes(48000)==blank
            assert w.readframes(n)==data
        assert not w.readframes(1)
    print(f"PASS: 5 byte-identical PCM segments, {segments[0][0]/48000:g} seconds each, 4 one-second separators, {output.stat().st_size} bytes")

if __name__=="__main__":
    if len(sys.argv)!=3:raise SystemExit("usage: pack_blind_audition.py EXCERPT_DIR NEW_WAV")
    pack(sys.argv[1],sys.argv[2])
