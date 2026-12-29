import numpy as np, soundfile as sf, scipy.signal as sig, scipy.ndimage as nd, scipy.fft as fft, subprocess, json, os, gc
from pathlib import Path
N=4096; H=1024

def measure(path):
 s=subprocess.run(['ffmpeg','-hide_banner','-nostats','-i',str(path),'-af','loudnorm=I=-14:TP=-1:LRA=11:print_format=json','-f','null','-'],capture_output=True,text=True,check=True).stderr
 d=json.loads(s[s.rfind('{'):s.rfind('}')+1]); return {k:float(d[k]) for k in ['input_i','input_tp','input_lra']}

def recon(x,sr):
 w=np.sqrt(sig.windows.hann(N,sym=False)).astype('float32'); f=fft.rfftfreq(N,1/sr)
 pad=np.pad(x,((N//2,N//2+N),(0,0))); starts=np.arange(0,len(x)+N//2,H); sel=starts[::4]; m=[]; energies=[]
 for j in range(0,len(sel),128):
  a=pad[sel[j:j+128,None]+np.arange(N)[None,:]]*w[None,:,None]; z=fft.rfft(a,axis=1,workers=2); m.append(np.mean(abs(z)**2,axis=2)); energies.extend(np.mean(a*a,axis=(1,2)))
 m=np.concatenate(m); energies=np.array(energies); quiet=m[energies<=np.quantile(energies,.18)]; noise=nd.gaussian_filter1d(np.quantile(quiet,.25,axis=0).astype('float32'),2)
 high=np.clip((f-3000)/6500,0,1).astype('float32'); low=np.clip((f-180)/500,0,1).astype('float32'); out=np.zeros_like(pad); norm=np.zeros(len(pad),np.float32)
 for k in range(0,len(starts),256):
  lo=max(0,k-16); hi=min(len(starts),k+256+16); ss=starts[lo:hi]; ix=ss[:,None]+np.arange(N)[None,:]; a=pad[ix]*w[None,:,None]; z=fft.rfft(a,axis=1,workers=2); power=np.mean(abs(z)**2,axis=2); mag=np.sqrt(power+1e-12)
  hm=nd.median_filter(mag,size=(13,1),mode='nearest'); pm=nd.median_filter(mag,size=(1,15),mode='nearest'); harmonic=hm**2/(hm**2+pm**2+1e-12); transient=1-harmonic
  ratio=np.clip(noise[None,:]/(power+1e-12),0,1); flux=np.clip((mag-np.roll(mag,1,axis=0))/(mag+1e-6),0,1); flux[0]=0
  confidence=np.clip((harmonic-.55)/.45,0,1); smoothratio=np.clip(hm/(mag+1e-6),.6,1.4)
  g=1-(.20+.48*high[None,:])*low[None,:]*ratio*(.65+.35*harmonic); g*=1+.30*confidence*(smoothratio-1)*low[None,:]; g*=1+.12*transient*flux*low[None,:]; g=np.clip(nd.gaussian_filter(g,sigma=(.55,.65)).astype('float32'),.32,1.23)
  sl=slice(k-lo,min(k+256,len(starts))-lo); rec=fft.irfft(z[sl]*g[sl,:,None],n=N,axis=1,workers=2)*w[None,:,None]
  for t,s in enumerate(starts[k:k+256]): out[s:s+N]+=rec[t]
  for s in starts[k:k+256]: norm[s:s+N]+=w*w
 return out[N//2:N//2+len(x)]/norm[N//2:N//2+len(x),None]

def dehiss(x,fs):
 f,t,zl=sig.stft(x[:,0],fs,nperseg=N,noverlap=N-H); _,_,zr=sig.stft(x[:,1],fs,nperseg=N,noverlap=N-H); p=(np.abs(zl)**2+np.abs(zr)**2)*.5
 e=p[(f>=200)&(f<5000)].sum(axis=0); valid=(t>1)&(t<t[-1]-1); quiet=valid&(e<=np.quantile(e[valid],.12)); profile=nd.gaussian_filter1d(np.quantile(p[:,quiet],.45,axis=1).astype('float32'),2.0)
 local=nd.gaussian_filter(p,(1.0,1.3)); gain=np.sqrt(np.maximum(10**(-13/10),1-2.2*profile[:,None]/np.maximum(local,1e-20))); ratio=p/np.maximum(nd.gaussian_filter1d(p,4,axis=0),1e-20); protect=np.clip((ratio-2.5)/6,0,.85); gain=1-(1-gain)*(1-protect); fade=np.clip((f-2200)/3000,0,1); fade=fade*fade*(3-2*fade); gain=1-(1-gain)*fade[:,None]; gain=nd.gaussian_filter(gain,(.8,1.0)).astype('float32')
 reductions=[]
 for lo,hi in [(3000,5000),(5000,8000),(8000,12000),(12000,16000),(16000,20000)]:
  mask=(f>=lo)&(f<hi); old=p[mask][:,quiet]; new=old*gain[mask][:,quiet]**2; reductions.append(float(10*np.log10(np.median(new.sum(axis=0))/max(np.median(old.sum(axis=0)),1e-30))))
 y=np.empty_like(x)
 for c,z in enumerate([zl,zr]):
  z*=gain; _,v=sig.istft(z,fs,nperseg=N,noverlap=N-H); y[:,c]=v[:len(x)]
 return y,reductions

def details(x,y):
 alpha=np.sum(x*y,dtype=np.float64)/np.sum(x*x,dtype=np.float64); residual=100*np.sqrt(np.mean((y-alpha*x)**2,dtype=np.float64)/np.mean((alpha*x)**2,dtype=np.float64)); return dict(corr=float(np.corrcoef(y.T)[0,1]),residual_pct=float(residual),sample_peak=float(20*np.log10(np.max(np.abs(y)))))

def run(path,slug):
 root=Path('/mnt/data'); x,fs=sf.read(path,dtype='float32',always_2d=True); orig=measure(path); print(slug,'original',orig,details(x,x),flush=True)
 c=recon(x,fs); print(slug,'reconstruction',details(x,c),flush=True); c,redc=dehiss(c,fs); print(slug,'C dehiss',redc,flush=True); d,redd=dehiss(x,fs); print(slug,'D dehiss',redd,flush=True)
 tmpc=root/f'{slug}_C_float.tmp.wav'; tmpd=root/f'{slug}_D_float.tmp.wav'; sf.write(tmpc,c,fs,subtype='FLOAT'); sf.write(tmpd,d,fs,subtype='FLOAT'); cm=measure(tmpc); dm=measure(tmpd)
 target=min(orig['input_i'],cm['input_i']-1.08-cm['input_tp'],dm['input_i']-1.08-dm['input_tp'],orig['input_i']-1.08-orig['input_tp']); report={'source':orig,'target':target,'source_corr':details(x,x)['corr'],'C_quiet_band_reductions':redc,'D_quiet_band_reductions':redd}
 for lab,y,meas in [('C_Expressive_Clean',c,cm),('D_Dehiss_Only',d,dm)]:
  y*=10**((target-meas['input_i'])/20); out=root/f'{slug}_DSR01_{lab}_24bit.wav'; sf.write(out,y,fs,subtype='PCM_24'); m=measure(out); read,s=sf.read(out,dtype='float32'); assert s==fs and read.shape==x.shape and sf.info(out).subtype=='PCM_24' and np.isfinite(read).all(); report[lab]={**m,**details(x,read),'file':str(out),'frames':len(read)}; print(slug,lab,report[lab],flush=True); del read
 if abs(target-orig['input_i'])>.05:
  ref=root/f'{slug}_DSR01_Reference_Matched_24bit.wav'; sf.write(ref,x*10**((target-orig['input_i'])/20),fs,subtype='PCM_24'); report['matched_reference']={'file':str(ref),**measure(ref)}
 tmpc.unlink();tmpd.unlink(); (root/f'{slug}_DSR01_metrics.json').write_text(json.dumps(report,indent=2)); print('DONE',slug,flush=True)
if __name__=='__main__':
 for file,slug in [("Whiskey's My Friend.wav","Whiskeys_My_Friend"),("Boots On Vinyl.wav","Boots_On_Vinyl")]: run(Path('/mnt/data/dsr_candidates')/file,slug)
