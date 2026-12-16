"""Generate synthetic ABHR acoustic-reference fixture; no private recordings needed.
Requires numpy and scipy. Expected values pinned in HissReferenceOracleTest.
"""
import numpy as np
from scipy.ndimage import gaussian_filter as gf, maximum_filter1d as mx
from scipy.fft import rfft, irfft
from numpy.lib.stride_tricks import sliding_window_view
N=2048; H=256; fs=48000; n=16321
f=np.arange(N//2+1)*fs/N; w=np.hanning(N+1)[:-1].astype('f')
depth=np.interp(f,[0,500,850,1300,2000,3000,4600,8000,14000,18000,21000,24000],[0,0,1.5,4.5,8,11,13,13,13,12,10,10]).astype('f')
x=np.zeros((n,2),np.float32); state=216
for i in range(n):
    t=i/fs; env=max(0,min(1,(i-2500)/500,(11500-i)/1200))
    tone=env*(.15*np.sin(2*np.pi*375*t)+.025*np.sin(2*np.pi*6000*t))
    for c in range(2):
        state=(1664525*state+1013904223)&0xffffffff
        x[i,c]=tone*(1 if c==0 else .8)+(state/4294967296-.5)*.003
xp=np.pad(x,((N,N+(-n)%H),(0,0)))
X=rfft(sliding_window_view(xp,N,axis=0)[::H]*w,axis=2)
p=(abs(X)**2).mean(axis=1)
t=(np.arange(len(p))*H-N//2)/fs
floor=(-33+2*np.sin(f[None,:]/2400)+3*t[:,None]).astype('f')
def db(p):return 10*np.log10(np.maximum(1e-20,p))
def ss(x):
    v=np.clip(x,0,1);return v*v*(3-2*v)
local=db(gf(p,(1.8,1.8)))-floor
wide=db(gf(p,(3.3,6)))-floor
tonal=db(gf(p,(2.3,.6)))-floor
attack=db(mx(gf(p,(.55,1.25)),size=5,axis=0))-floor
red=gf(depth*(1-ss((np.maximum.reduce([local,wide-1.3,tonal-1.8,attack-4])-1.5)/13)),(2.6,1.5))
red*=1-ss((tonal-10)/11);red*=1-ss((attack-14)/11);red=np.minimum(red,depth)
idx=[0,1,17,127,255,256,1023,2048,2499,2500,3000,5555,10000,11499,11500,14321,16000,16320]
for strength in [8,13]:
    res=1-10**(-red*strength/13/20)
    d=irfft(X*res[:,None,:],axis=2)*w/(.375*N/H);out=np.zeros_like(xp)
    for i in range(len(d)):out[i*H:i*H+N]+=d[i].T
    y=x-out[N:N+n];diff=x-y
    print(strength,'max',float(np.max(red)*strength/13),'rms',np.sqrt(np.mean(diff.astype('d')**2)))
    print(','.join(f'{v:.10g}f' for v in y[idx].flatten()))
