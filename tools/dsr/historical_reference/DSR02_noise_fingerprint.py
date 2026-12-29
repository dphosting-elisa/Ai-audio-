import numpy as np, scipy.signal as sig, scipy.ndimage as nd, scipy.fft as fft, soundfile as sf
from pathlib import Path
import json,sys
from DSR01_research import measure,details
N=4096; H=1024; ROOT=Path('/mnt/data'); BANDS=[(3000,4000),(4000,6000),(6000,8000),(8000,10000),(10000,12000),(12000,14000),(14000,16000),(16000,20000)]
def process(x,fs):
 w=np.sqrt(sig.windows.hann(N,sym=False)).astype('float32'); f=fft.rfftfreq(N,1/fs); pad=np.pad(x,((N//2,N//2+N),(0,0))); starts=np.arange(0,len(x)+N//2,H); samples=starts[::4]; ix=np.arange(N); ps=[]
 for k in range(0,len(samples),256):
  z=fft.rfft(pad[samples[k:k+256,None]+ix]*w[None,:,None],axis=1,workers=2); ps.append(np.mean(abs(z)**2,axis=2))
 p=np.concatenate(ps); ts=samples/fs; midmask=(f>=200)&(f<2500); mid=p[:,midmask].sum(1); silence=max(mid.max()*1e-9,1e-10); valid=(ts>1)&(ts<len(x)/fs-1)&(mid>silence); qlimit=np.quantile(mid[valid],.20); quiet=valid&(mid<=qlimit); glob=nd.gaussian_filter1d(np.quantile(p[quiet],.4,axis=0).astype('float32'),2); profiles=[]
 for t in np.arange(10,len(x)/fs+20,20):
  v=valid&(abs(ts-t)<15)
  if v.sum()<20: profiles.append(glob); continue
  q=v&(mid<=np.quantile(mid[v],.20)); pr=nd.gaussian_filter1d(np.quantile(p[q],.35,axis=0).astype('float32'),2); profiles.append(np.clip(pr,glob*.35,glob*3))
 profiles=np.asarray(profiles); del p,ps
 weight=np.interp(f,[0,2200,3000,4000,5500,12000,14000,16000,20000,24000],[0,0,.12,.55,1,1,.65,.4,.20,0]).astype('float32'); out=np.zeros_like(pad); norm=np.zeros(len(pad),'float32'); w2=w*w; num=np.zeros(len(BANDS)); den=num.copy(); selected=0
 for k in range(0,len(starts),256):
  lo=max(0,k-12); hi=min(len(starts),k+268); ss=starts[lo:hi]; z=fft.rfft(pad[ss[:,None]+ix]*w[None,:,None],axis=1,workers=2); power=np.mean(abs(z)**2,axis=2); local=nd.gaussian_filter(power,(1.3,1.1)); mag=np.sqrt(power+1e-20); pos=np.clip((ss/fs-10)/20,0,len(profiles)-1); j=pos.astype(int); frac=(pos-j).astype('float32'); noise=profiles[j]*(1-frac[:,None])+profiles[np.minimum(j+1,len(profiles)-1)]*frac[:,None]
  ratio=local/np.maximum(noise,1e-20); gain=np.sqrt(np.maximum(10**(-12/10),1-1.8/np.maximum(ratio,1e-12))); near=np.clip((12-ratio)/10,0,1); near=near*near*(3-2*near); tonal=power/np.maximum(nd.gaussian_filter1d(power,4,axis=1),1e-20); protect=np.clip((tonal-1.6)/4,0,.92); flux=np.maximum(0,mag-np.roll(mag,1,axis=0))/np.maximum(mag,1e-12); flux[0]=0; attack=np.clip((flux-.25)/.55,0,.85)*np.clip((ratio-1.5)/5,0,1); gain=1-(1-gain)*near*weight[None,:]*(1-protect)*(1-attack); gain=nd.gaussian_filter(gain,(.85,.85)).astype('float32')
  sl=slice(k-lo,min(k+256,len(starts))-lo); pw=power[sl]; g=gain[sl]; t=ss[sl]/fs; me=pw[:,midmask].sum(1); q=(me<=qlimit)&(t>1)&(t<len(x)/fs-1)&(me>silence); selected+=int(q.sum())
  for i,(l,h) in enumerate(BANDS):
   b=(f>=l)&(f<h); den[i]+=pw[q][:,b].sum(dtype=np.float64); num[i]+=(pw[q][:,b]*g[q][:,b]**2).sum(dtype=np.float64)
  rec=fft.irfft(z[sl]*g[:,:,None],n=N,axis=1,workers=2)*w[None,:,None]
  for ii,s in enumerate(starts[k:k+256]): out[s:s+N]+=rec[ii]; norm[s:s+N]+=w2
 y=out[N//2:N//2+len(x)]/norm[N//2:N//2+len(x),None]; return y,{'quiet_frames':selected,'quiet_band_reduction_db':{f'{l}-{h}':float(10*np.log10(max(a,1e-30)/max(b,1e-30))) for (l,h),a,b in zip(BANDS,num,den)}}
def run(slug,src,ref):
 x,fs=sf.read(ROOT/src,dtype='float32',always_2d=True); refm=measure(ROOT/ref); xm=measure(ROOT/src); print(slug,'input',xm,'reference',refm,flush=True); y,r=process(x,fs); print(slug,'mask complete',r,flush=True); tmp=ROOT/(slug+'_DSR02_tmp.wav'); sf.write(tmp,y,fs,subtype='FLOAT'); ym=measure(tmp); adj=min(refm['input_i']-ym['input_i'],-1.05-ym['input_tp']); out=ROOT/(slug+'_DSR02_G_Fingerprint_24bit.wav'); sf.write(out,y*10**(adj/20),fs,subtype='PCM_24'); tmp.unlink(); del y; v,s=sf.read(out,dtype='float32',always_2d=True); assert v.shape==x.shape and fs==s and sf.info(out).subtype=='PCM_24' and np.isfinite(v).all(); m=measure(out); r.update({'input':xm,'reference':refm,'output':m,**details(x,v),'frames':len(v),'sample_rate':s,'gain_db':adj}); delta=x-v*10**(-adj/20); rms=np.sqrt(np.mean(delta*delta,dtype=np.float64)); peak=np.max(abs(delta)); boost=min(24.,-2-20*np.log10(max(peak,1e-12))); sf.write(ROOT/(slug+'_DSR02_Removed_Audition.flac'),delta*10**(boost/20),fs,subtype='PCM_24'); r.update({'removed_audition_boost_db':boost,'removed_rms_dbfs':float(20*np.log10(rms))}); (ROOT/(slug+'_DSR02_metrics.json')).write_text(json.dumps(r,indent=2)); print(slug,'VERIFIED',r,flush=True)
if __name__=='__main__':
 for song in sys.argv[1:]:
  if song=='id': run('Id_Do_It_All','Id_Do_It_All_C_Experimental_24bit.wav','Id_Do_It_All_C_Dehissed_24bit.wav')
  if song=='mirage': run('Mirage_on_the_Plain','Mirage_on_the_Plain_DSR01_E_Reconstruction_Only_24bit.wav','Mirage_on_the_Plain_DSR01_C_Expressive_Clean_24bit.wav')
