"""Local real-recording reference comparison (numpy/scipy/soundfile). No audio upload.
Usage: python scripts/abhr-acoustic-reference-check.py original.wav saved_strong.wav [original.wav saved_strong.wav ...]
Python reproduction of the current profile/core equations, not JVM parity.
"""
import numpy as np, soundfile as sf, sys, time
from scipy.fft import rfft,irfft
from scipy.ndimage import gaussian_filter as gf, gaussian_filter1d as gf1, maximum_filter1d as mx
from numpy.lib.stride_tricks import sliding_window_view as sw
from scipy.interpolate import interp1d
N=2048; H=256; fs=48000; B=N//2+1
w=np.hanning(N+1)[:-1].astype('f'); f=np.arange(B)*fs/N
lo=int(np.ceil(4000*N/fs)); hi=int(np.floor(12000*N/fs))+1
dep=np.interp(f,[0,500,850,1300,2000,3000,4600,8000,14000,18000,21000,24000],[0,0,1.5,4.5,8,11,13,13,13,12,10,10]).astype('f')
def db(p): return 10*np.log10(np.maximum(1e-20,p))
def ss(x):
    v=np.clip(x,0,1); return v*v*(3-2*v)
def fft(x): return rfft(sw(x,N,axis=0)[::H]*w,axis=2,workers=2)
def profile(x):
    a=[]; t=[]
    for start in range(0,len(x),480000):
        end=min(len(x),start+480000); z=x[start:end]
        if len(z)<N or not np.any(z): continue
        p=(abs(fft(z))**2).mean(axis=1); good=p.mean(axis=1)>1e-7
        if good.sum()<20: continue
        smooth=gf(p,(4,5)); good &= smooth[:,lo:hi].mean(axis=1)>1e-9
        if good.sum()<20: continue
        a.append(gf1(db(np.percentile(smooth[good],3,axis=0)),10)); t.append((start+end)/2/fs)
    a=np.array(a); assert len(a)>=4
    ref=np.median(a[np.argsort(a[:,lo:hi].mean(axis=1),kind='stable')[:max(4,len(a)//3)]],axis=0)
    a=np.clip(a,ref-3,ref+3.2).astype('f')
    return interp1d(t,a,axis=0,bounds_error=False,fill_value=(a[0],a[-1])),len(a)
def render(x,prof,depth):
    xp=np.pad(x,((N,N+(-len(x))%H),(0,0))); o=np.zeros_like(xp); total=(len(xp)-N)//H+1
    for first in range(0,total,1300):
        end=min(total,first+1300); a=max(0,first-60); z=min(total,end+60)
        X=fft(xp[a*H:(z-1)*H+N]); p=(abs(X)**2).mean(axis=1)
        floor=prof((np.arange(a,z)*H-N//2)/fs).astype('f')
        local=db(gf(p,(1.8,1.8)))-floor; wide=db(gf(p,(3.3,6)))-floor
        tonal=db(gf(p,(2.3,.6)))-floor; attack=db(mx(gf(p,(.55,1.25)),size=5,axis=0))-floor
        activity=np.maximum.reduce([local,wide-1.3,tonal-1.8,attack-4])
        red=gf(dep*(1-ss((activity-1.5)/13)),(2.6,1.5)); red*=1-ss((tonal-10)/11); red*=1-ss((attack-14)/11); red=np.minimum(dep,np.maximum(0,red))*depth/13
        delta=irfft(X[first-a:end-a]*(1-10**(-red[first-a:end-a,None,:]/20)),axis=2,workers=2)*w/(.375*N/H)
        for k in range(N//H):
            group=delta[k::N//H].transpose(0,2,1).reshape(-1,x.shape[1]); idx=(first+k)*H; o[idx:idx+len(group)]+=group
    return x-o[N:N+len(x)]
if __name__=='__main__':
    if len(sys.argv)<3 or len(sys.argv)%2!=1: raise SystemExit(__doc__)
    for fn,ref in zip(sys.argv[1::2],sys.argv[2::2]):
        start=time.monotonic(); x,sr=sf.read(fn,dtype='float32',always_2d=True); assert sr==fs
        p,k=profile(x); y=render(x,p,13); r,sr=sf.read(ref,dtype='float32',always_2d=True); assert sr==fs and r.shape==x.shape
        d=y-r; err=np.sqrt(np.mean(d*d,dtype='d')); res=np.sqrt(np.mean((x-r)**2,dtype='d'))
        print(fn,'anchors',k,'max error',np.max(abs(d)),'RMS error dBFS',20*np.log10(max(err,1e-20)),'error relative to removed signal dB',20*np.log10(max(err,1e-20)/max(res,1e-20)),'seconds',time.monotonic()-start,flush=True)
