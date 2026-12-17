import numpy as np, pyloudnorm as pyln, json
from scipy import signal
from pathlib import Path
import sys
p=Path(sys.argv[1]); p.mkdir(parents=True,exist_ok=False)
sr=48000; n=sr*16+137; t=np.arange(n,dtype=np.int64)
x=np.column_stack((((t*17)%256-128)/256.,((t*31)%512-256)/512.)); x[:12000]*=.015625; x[-12345:]*=.125; x[719997:720003,0]=.97; x[720001,1]=-.98
x.astype('<f8').tofile(p/'synth.f64'); ys=[np.empty_like(x),np.empty_like(x)]; low=signal.butter(2,110,fs=sr,output='sos'); hp=signal.butter(2,15,btype='highpass',fs=sr,output='sos'); meter=pyln.Meter(sr); block=sr*15
for a in range(0,n,block):
 b=min(a+block,n);l=max(0,a-sr);r=min(n,b+sr);v=x[l:r];hi=v-signal.sosfiltfilt(low,v,axis=0);u=signal.resample_poly(hi,8,1,axis=0,window=('kaiser',9.0))
 for y,(d,bias,mix) in zip(ys,[(3.2,.32,.50),(4.,0.,.65)]):
  z=(np.tanh(d*u+bias)-np.tanh(bias))/(d*(1-np.tanh(bias)**2));z=signal.resample_poly(z,1,8,axis=0,window=('kaiser',9.0))[:len(v)];delta=signal.sosfiltfilt(hp,z-hi,axis=0);y[a:b]=(v+mix*delta)[a-l:b-l]
def peak(y):
 m=0.
 for a in range(0,len(y),block):
  b=min(a+block,len(y)); l=max(0,a-64); r=min(len(y),b+64);z=signal.resample_poly(y[l:r],4,1,axis=0,window=('kaiser',9.0));m=max(m,float(np.max(np.abs(z[(a-l)*4:(b-l)*4]))))
 return 20*np.log10(m)
ref=meter.integrated_loudness(x);gains=[]
for y in ys:
 g=ref-meter.integrated_loudness(y);gains.append(g);y*=10**(g/20)
peaks=[peak(y) for y in [x]+ys]; shift=min(0,-1.01-max(peaks)); idx=[0,1,11999,12000,719997,719999,720000,720001,720002,n-2,n-1]
for y,k in zip(ys,['I','K']):y*=10**(shift/20);y.astype('<f8').tofile(p/f'synth_py_{k}.f64')
print(json.dumps(dict(frames=n,ref=ref,gains=gains,peaks=peaks,shift=shift,indices=idx,values=[y[idx].tolist() for y in ys]),indent=2))
