'''H: stereo-linked protection of G candidate residual, not source separation.'''
import numpy as np, scipy.signal as sig, scipy.ndimage as nd, scipy.fft as fft, soundfile as sf
from pathlib import Path
import json,sys
from DSR01_research import measure
ROOT=Path(__file__).resolve().parent
N=4096; H=1024
def rms(x): return float(np.sqrt(np.mean(x*x,dtype=np.float64)))
def db(x): return float(20*np.log10(max(x,1e-20)))
def smooth(x):
 x=np.clip(x,0,1); return x*x*(3-2*x)
def process(x,g,fs):
 d=x-g; pad=np.pad(x,((N//2,N//2+N),(0,0))); dp=np.pad(d,((N//2,N//2+N),(0,0))); starts=np.arange(0,len(x)+N//2,H); ix=np.arange(N); w=np.sqrt(sig.windows.hann(N,sym=False)).astype('float32'); w2=w*w; f=fft.rfftfreq(N,1/fs); mid=(f>=250)&(f<4000); mids=[]
 for k in range(0,len(starts),512):
  z=fft.rfft(pad[starts[k:k+512,None]+ix]*w[None,:,None],axis=1,workers=2); mids.extend(np.mean(abs(z[:,mid,:])**2,axis=2).sum(axis=1))
 mid_db=10*np.log10(np.maximum(mids,1e-20)); valid=(starts/fs>1)&(starts/fs<len(x)/fs-1)&(mid_db>mid_db.max()-90); q10,q45=np.quantile(mid_db[valid],[.1,.45]); out=np.zeros_like(dp); norm=np.zeros(len(dp),'float32'); freq=np.interp(f,[0,3000,4500,6000,12000,15000,20000,24000],[0,0,.4,1,1,.65,.25,0]).astype('float32')
 for k in range(0,len(starts),256):
  lo=max(0,k-16); hi=min(len(starts),k+272); ss=starts[lo:hi]; a=fft.rfft(pad[ss[:,None]+ix]*w[None,:,None],axis=1,workers=2); r=fft.rfft(dp[ss[:,None]+ix]*w[None,:,None],axis=1,workers=2); p=np.mean(abs(a)**2,axis=2); mag=np.sqrt(p+1e-20)
  ridge=p/np.maximum(nd.gaussian_filter1d(p,5,axis=1),1e-20); ridge=nd.maximum_filter1d(nd.gaussian_filter1d(ridge,2,axis=0),5,axis=1); tonal=smooth((ridge-1.3)/3)
  cross=a[:,:,0]*a[:,:,1].conj(); cross=nd.gaussian_filter(cross.real,(3,2))+1j*nd.gaussian_filter(cross.imag,(3,2)); p0=nd.gaussian_filter(abs(a[:,:,0])**2,(3,2)); p1=nd.gaussian_filter(abs(a[:,:,1])**2,(3,2)); coh=np.clip(abs(cross)**2/np.maximum(p0*p1,1e-20),0,1); coherent=smooth((coh-.35)/.55)
  flux=np.maximum(0,mag-np.roll(mag,1,axis=0))/np.maximum(mag,1e-10); flux[0]=0; broad=nd.gaussian_filter1d(np.mean(flux[:,(f>=3000)&(f<14000)],axis=1),1); attack=smooth((broad-.20)/.25); activity=nd.gaussian_filter1d(mid_db[lo:hi],3); quiet=1-smooth((activity-q10)/max(q45-q10,1))
  conf=freq[None,:]*(.12+.88*quiet[:,None])*(1-.92*tonal)*(1-.80*coherent)*(1-.75*attack[:,None]); conf=np.clip(nd.gaussian_filter(conf,(.8,.8)),0,1).astype('float32'); sl=slice(k-lo,min(k+256,len(starts))-lo); v=fft.irfft(r[sl]*conf[sl,:,None],n=N,axis=1,workers=2)*w[None,:,None]
  for j,s in enumerate(starts[k:k+256]): out[s:s+N]+=v[j]; norm[s:s+N]+=w2
 residual=out[N//2:N//2+len(x)]/norm[N//2:N//2+len(x),None]; return x-residual

def quiet_metrics(x,g,y,fs):
 n=fs//4; k=len(x)//n; win=sig.windows.hann(n,sym=False).astype('float32'); fr=fft.rfftfreq(n,1/fs); mid=(fr>=250)&(fr<4000); hi=(fr>=4000)&(fr<12000); midp=[]; hp=[[],[],[]]
 for i in range(0,k,64):
  j=min(k,i+64)
  for idx,data in enumerate((x,g,y)):
   z=fft.rfft(data[i*n:j*n].reshape(j-i,n,2)*win[None,:,None],axis=1,workers=2); p=np.mean(abs(z)**2,axis=2); hp[idx].extend(p[:,hi].sum(axis=1))
   if idx==0: midp.extend(p[:,mid].sum(axis=1))
 m=np.asarray(midp); valid=np.flatnonzero((m>m.max()*1e-8)&(np.arange(k)>=4)&(np.arange(k)<k-4)); sel=valid[np.argsort(m[valid])[:20]]; p=np.asarray(hp)
 return {'G_median_db':float(np.median(10*np.log10(np.maximum(p[1,sel],1e-30)/np.maximum(p[0,sel],1e-30)))),'H_median_db':float(np.median(10*np.log10(np.maximum(p[2,sel],1e-30)/np.maximum(p[0,sel],1e-30))))}
def run(slug,src,gfile,gain):
 x,fs=sf.read(ROOT/src,dtype='float32',always_2d=True); x*=10**(gain/20); g,s=sf.read(ROOT/gfile,dtype='float32',always_2d=True); assert s==fs and g.shape==x.shape
 y=process(x,g,fs); print(slug,'processed',flush=True); path=ROOT/(slug+'_DSR03_H_Musical_Protection_24bit.wav'); sf.write(path,y,fs,subtype='PCM_24'); del y; v,s=sf.read(path,dtype='float32',always_2d=True); assert s==fs and v.shape==x.shape and sf.info(path).subtype=='PCM_24' and np.isfinite(v).all(); residual=x-v; old=x-g; boost=min(24.,-2-db(np.max(abs(residual)))); audition=ROOT/(slug+'_DSR03_H_Removed_Audition.flac'); sf.write(audition,residual*10**(boost/20),fs,subtype='PCM_24'); report={'frames':len(v),'sample_rate':s,'G_removed_rms_dbfs':db(rms(old)),'H_removed_rms_dbfs':db(rms(residual)),'H_vs_G_removed_rms_db':db(rms(residual)/rms(old)),'G_signal_difference_pct':100*rms(old)/rms(x),'H_signal_difference_pct':100*rms(residual)/rms(x),'audition_gain_db':boost,'corr':float(np.corrcoef(v.T)[0,1]),'quiet_metrics':quiet_metrics(x,g,v,fs),'output':measure(path)}; (ROOT/(slug+'_DSR03_H_metrics.json')).write_text(json.dumps(report,indent=2)); print(slug,json.dumps(report),flush=True)
if __name__=='__main__':
 for song in sys.argv[1:]:
  if song=='mirage':run('Mirage_on_the_Plain','Mirage_on_the_Plain_DSR01_E_Reconstruction_Only_24bit.wav','Mirage_on_the_Plain_DSR02_G_Fingerprint_24bit.wav',0)
  if song=='id':run('Id_Do_It_All','Id_Do_It_All_C_Experimental_24bit.wav','Id_Do_It_All_DSR02_G_Fingerprint_24bit.wav',-.35)
