from pathlib import Path
import numpy as np, json, hashlib, subprocess
from concurrent.futures import ThreadPoolExecutor
root=Path(__file__).resolve().parent; fs=48000; frames=10314240
routes={'Original':'original.f64','D':'dehiss.f64','I':'acr_original/valve.f64','K':'acr_original/tape.f64','D_I':'acr_dehiss/valve.f64','D_K':'acr_dehiss/tape.f64','I_D':'valve_dehiss.f64','K_D':'tape_dehiss.f64'}
# D is the unchanged saved recording-specific Python hiss reference, not a new or production DSP stage.
def sha(p):
 with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def load(p):return np.memmap(root/p,dtype='<f8',mode='r',shape=(frames,2))
def measure(p,raw=True):
 cmd=['ffmpeg','-hide_banner','-nostats']+(['-f','f64le','-ar','48000','-ac','2'] if raw else [])+['-i',str(p),'-af','loudnorm=I=-14:TP=-1:LRA=11:print_format=json','-f','null','-'];t=subprocess.run(cmd,capture_output=True,text=True,check=True).stderr; d=json.loads(t[t.rfind('{'):t.rfind('}')+1]);return {k:float(d[k]) for k in ['input_i','input_tp','input_lra']}
# 250 ms fixed Hann FFT energy per channel averaged. Absolute units are not treated as hiss or isolated instruments.
n=fs//4; bins=np.fft.rfftfreq(n,1/fs);win=np.hanning(n);count=frames//n
bands=[(250,4000),(4000,12000),(12000,20000)]
def spectral(x):
 out=[]
 for i in range(0,count,48):
  end=min(i+48,count);a=np.asarray(x[i*n:end*n]).reshape(-1,n,2)*win[None,:,None];p=np.abs(np.fft.rfft(a,axis=1))**2; p=np.mean(p,axis=2);out.extend(np.stack([p[:,(bins>=l)&(bins<h)].sum(1) for l,h in bands],axis=1))
 return np.asarray(out)
def rms(x):return np.sqrt(np.mean(x*x,dtype=np.float64))
def db(v):return 10*np.log10(np.maximum(v,1e-30))
x=load(routes['Original']);xp=spectral(x); t=np.arange(count)*n/fs;quiet_intervals=[(12,13.1),(26.5,27),(27.6,28.2),(34.6,35.15),(81.85,82.25),(86.75,87.5),(152,152.75),(195,197),(211.5,212),(213,213.4)]
quiet=np.any([(t>=a)&(t+n/fs<=b+1e-9) for a,b in quiet_intervals],axis=0); valid=(t>1)&(t<frames/fs-1); active=valid&(xp[:,0]>=np.median(xp[valid,0]))&~quiet
assert quiet.sum()>10 and active.sum()>300
with ThreadPoolExecutor(max_workers=3) as ex: measurements=list(ex.map(lambda p:measure(root/p),routes.values()))
target=min(min(m['input_i'] for m in measurements),min(m['input_i']-m['input_tp']-1.1 for m in measurements));ref_factor=10**((target-measurements[0]['input_i'])/20)
result={'target_lufs':target,'source_quiet_windows':int(quiet.sum()),'source_active_windows':int(active.sum()),'quiet_intervals_s':quiet_intervals,'bands_hz':bands,'routes':{}}
for (name,path),m in zip(routes.items(),measurements):
 y=load(path);g=10**((target-m['input_i'])/20);yp=spectral(y); ratio=yp*g*g/np.maximum(xp*ref_factor*ref_factor,1e-30)
 q=np.median(db(ratio[quiet]),axis=0);a=np.median(db(ratio[active]),axis=0)
 # Exact aligned, gain-matched global difference metrics (difference is not quality score).
 sum_x2=sum_y2=sum_xy=sum_e2=0.
 for k in range(0,frames,fs*5):
  u=np.asarray(x[k:k+fs*5])*ref_factor;v=np.asarray(y[k:k+fs*5])*g
  sum_x2+=float(np.sum(u*u));sum_y2+=float(np.sum(v*v));sum_xy+=float(np.sum(u*v));sum_e2+=float(np.sum((v-u)**2))
 result['routes'][name]={'raw_sha256':sha(root/path),'before_match':m,'gain_db':target-m['input_i'],'estimated_matched_tp_db':m['input_tp']+target-m['input_i'],'quiet_band_median_change_db':q.tolist(),'active_band_median_change_db':a.tolist(),'relative_difference_rms_percent':100*np.sqrt(sum_e2/sum_x2),'normalized_waveform_dot':sum_xy/np.sqrt(sum_x2*sum_y2)}
 print(name, result['routes'][name],flush=True)
for name,p,q in [('I','D_I','I_D'),('K','D_K','K_D')]:
 a=result['routes'][p];b=result['routes'][q]
 # compare full-loudness matched difference between two routes (not exact no-gain parity)
 u=load(routes[p]);v=load(routes[q]);ga=10**(a['gain_db']/20);gb=10**(b['gain_db']/20);s=0.;e=0.
 for k in range(0,frames,fs*5):
  x1=np.asarray(u[k:k+fs*5])*ga;x2=np.asarray(v[k:k+fs*5])*gb;s+=float(np.sum(x1*x1));e+=float(np.sum((x1-x2)**2))
 result.setdefault('order_pairs',{})[name]={'order_difference_rms_percent_of_dehiss_first':100*np.sqrt(e/s),'quiet_4_12k_dehiss_first_minus_dehiss_last_db':a['quiet_band_median_change_db'][1]-b['quiet_band_median_change_db'][1],'active_4_12k_dehiss_first_minus_dehiss_last_db':a['active_band_median_change_db'][1]-b['active_band_median_change_db'][1]}
# repeated dehiss(x) must be exact across both runs; source identity retained.
assert sha(root/'dehiss.f64')==sha(root/'dehiss_repeat_valve.f64')==sha(root/'dehiss_repeat_tape.f64');result['source_dehiss_repeat_hashes']='PASS'
(root/'order_metrics.json').write_text(json.dumps(result,indent=2));print('PAIR SUMMARY',json.dumps(result['order_pairs'],indent=2),flush=True)
