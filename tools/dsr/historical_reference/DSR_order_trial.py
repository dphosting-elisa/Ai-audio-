from pathlib import Path
import numpy as np, soundfile as sf, scipy.signal as sig, json, gc, sys
from DSR01_research import recon,measure,details
from DSR02_noise_fingerprint import process
ROOT=Path('/mnt/data')
def bands(x,fs):
 n=fs//4; count=len(x)//n; f=np.fft.rfftfreq(n,1/fs); w=sig.windows.hann(n,sym=False).astype('float32'); mid=[]; hi=[]
 for i in range(0,count,64):
  a=x[i*n:min(i+64,count)*n].reshape(-1,n,2)*w[None,:,None]; p=np.mean(np.abs(np.fft.rfft(a,axis=1))**2,axis=2); mid.extend(p[:,(f>=200)&(f<2500)].sum(axis=1)); hi.extend(p[:,(f>=4000)&(f<12000)].sum(axis=1))
 return np.array(mid),np.array(hi)
def run(slug,path):
 x,fs=sf.read(path,dtype='float32',always_2d=True); orig=measure(path); print(slug,'source',orig,flush=True)
 d,dr=process(x,fs); print(slug,'G pre complete',flush=True)
 a=recon(d,fs); del d; gc.collect(); print(slug,'A complete',flush=True)
 r=recon(x,fs); print(slug,'reconstruction complete',flush=True)
 b,br=process(r,fs); del r; gc.collect(); print(slug,'B complete',flush=True)
 tmp=[]; ms=[]
 for tag,y in [('A',a),('B',b)]:
  p=ROOT/f'{slug}_order_{tag}_temp.wav'; sf.write(p,y,fs,subtype='FLOAT'); tmp.append(p); ms.append(measure(p))
 target=min(orig['input_i'],orig['input_i']-orig['input_tp']-1.10,*[m['input_i']-m['input_tp']-1.10 for m in ms]); report={'original':orig,'target':target,'frames':len(x),'sample_rate':fs,'versions':{}}
 mid,hi=bands(x,fs); ix=np.arange(len(mid)); ok=(ix>=4)&(ix<len(mid)-4)&(mid>max(mid.max()*1e-9,1e-16)); quiet=np.flatnonzero(ok)[np.argsort(mid[ok])[:20]]
 for tag,y,m in [('A',a,ms[0]),('B',b,ms[1]),('R',x,orig)]:
  gain=target-m['input_i']; factor=10**(gain/20); p=ROOT/f'{slug}_Order_{tag}_24bit.wav'; sf.write(p,y*factor,fs,subtype='PCM_24'); v,s=sf.read(p,dtype='float32',always_2d=True); assert s==fs and v.shape==x.shape and sf.info(p).subtype=='PCM_24' and np.isfinite(v).all(); vm=measure(p); _,vh=bands(v/factor,fs); report['versions'][tag]={**vm,**details(x,v),'file':str(p),'quiet_4_12k_change_db':float(10*np.log10(np.median(vh[quiet])/np.median(hi[quiet]))),'gain_db':gain}; del v; print(slug,tag,report['versions'][tag],flush=True)
 for p in tmp:p.unlink()
 (ROOT/f'{slug}_Order_metrics.json').write_text(json.dumps(report,indent=2)); print('DONE',slug,flush=True)
if __name__=='__main__':
 for s in sys.argv[1:]:
  if s=='id':run('Id_Do_It_All',ROOT/"I'd Do It All - SonicWorks_Clean_24bit.wav")
  if s=='mirage':run('Mirage_on_the_Plain',ROOT/'dsr_candidates/Mirage on the Plain.wav')
