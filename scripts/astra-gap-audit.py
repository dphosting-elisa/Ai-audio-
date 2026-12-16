"""Astra candidate-gap research audit. Local only; no audio uploads.
Usage: python scripts/astra-gap-audit.py original.wav [other.wav ...]
Requires numpy, scipy, soundfile. Python spectral approximation, not Java parity.
"""
import sys,numpy as np,soundfile as sf
from scipy.fft import rfft
N=2048; H=1024; fs=48000; w=np.hanning(N+1)[:-1].astype('f')
lo=int(np.ceil(4000*N/fs)); hi=int(np.floor(12000*N/fs))+1
def db(x):return 10*np.log10(np.maximum(1e-25,x))
def features(z):
    total=db(np.mean(z*z))
    if total<=-90:return np.array([total,-250,0,0,0,0])
    p=(abs(rfft(np.lib.stride_tricks.sliding_window_view(z,N,axis=0)[::H]*w,axis=2))**2).mean(axis=1)
    av=p.mean(axis=0); hf=p[:,lo:hi].sum(axis=1); h=av[lo:hi]; low=av[1:lo].sum(); high=h.sum()
    return np.array([total,db(2*high/(N*N*.375)),np.exp(np.log(np.maximum(1e-25,h)).mean())/max(h.mean(),1e-25),
                     np.percentile(db(hf),90)-np.percentile(db(hf),10),h.max()/max(high,1e-25),db(low)-db(high)])
def scan(x):
    starts=np.arange(0,len(x)-24000+1,12000); v=np.array([features(x[a:a+24000]) for a in starts])
    if len(v)==0:return 0,[],None
    valid=(v[:,0]>-90)&(v[:,1]>-100)
    if valid.sum()<8:return 0,[],None
    cutoff=min(-30,np.percentile(v[valid,1],20)); eligible=[]
    for i,z in enumerate(v):
        near=v[max(0,i-40):min(len(v),i+41),1];near=near[near>-100]
        if valid[i] and z[1]<=cutoff and z[2]>=.6 and z[3]<=5 and z[4]<=.10 and len(near) and np.median(near)-z[1]>=6:eligible.append(i)
    if not eligible:return 0,[],None
    center=np.median(v[eligible,1]);chosen=[]
    for b in range(7):
        inds=[i for i in eligible if min(6,7*(starts[i]+12000)//len(x))==b and abs(v[i,1]-center)<=6]
        if inds:
            i=min(inds,key=lambda i:abs(v[i,1]-center))
            if not chosen or starts[i]>=starts[chosen[-1]]+24000:chosen.append(i)
    return len(eligible),[(float(starts[i]/fs),float(v[i,1])) for i in chosen],float(center)
if __name__=='__main__':
    for path in sys.argv[1:]:
        x,sr=sf.read(path,dtype='float32',always_2d=True)
        assert sr==fs and x.shape[1]==2
        print(path,scan(x),flush=True)
