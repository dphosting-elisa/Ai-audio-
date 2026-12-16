"""Local necessary-condition audit for Phase 3A. No audio is uploaded.
Usage: python scripts/abhr-evidence-upper-bound.py path.wav [...]
Requires numpy, scipy and soundfile. Not a complete Java parity test.
"""
import sys
import numpy as np
import soundfile as sf
from scipy.fft import rfft
N=2048; F=8*N; rate=48000
lo=int(np.ceil(4000*N/rate)); hi=int(np.floor(12000*N/rate))
w=np.hanning(N+1)[:-1]
def db(p): return 10*np.log10(max(1e-25,p))
for path in sys.argv[1:]:
    x,sr=sf.read(path,dtype='float32',always_2d=True)
    assert sr==rate and x.shape[1] in (1,2)
    count=min(480,len(x)//F)
    starts=np.arange(count,dtype='int64')*(len(x)-F)//max(1,count-1)
    targets=[]; protected=uncertain=silent=0
    for a in starts:
        z=x[a:a+F].reshape(8,N,-1).transpose(0,2,1)
        ps=(abs(rfft(z*w,axis=-1))**2).mean(axis=1); p=ps.mean(axis=0)
        high=p[lo:hi].sum(); low=p[1:lo].sum()
        total=db(np.mean(z**2)); hf=db(2*high/(N*N*.375)); ratio=db(low)-db(high)
        flat=np.exp(np.log(np.maximum(1e-25,p[lo:hi])).mean())/max(1e-25,high/(hi-lo))
        hs=ps[:,lo:hi].sum(axis=1); station=db(hs.max())-db(hs.min())
        conc=p[lo:hi].max()/max(1e-25,high)
        if total< -100 or hf< -100: silent+=1
        elif -85<=hf<=-30 and ratio<=10 and flat>=.55 and station<=5 and conc<=.04:
            targets.append(int(a))
        elif ratio>10 or flat<.35 or station>8 or conc>.08 or hf> -30: protected+=1
        else: uncertain+=1
    thirds=len(set(min(2,3*a//len(x)) for a in targets))
    print(path, 'potential targets before profile agreement',len(targets),
          'thirds',thirds,'protected',protected,'uncertain',uncertain,'silent',silent)
