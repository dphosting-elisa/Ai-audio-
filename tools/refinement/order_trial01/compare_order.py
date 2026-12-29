import json,hashlib,subprocess,re
from pathlib import Path
import numpy as np
D=Path('order_research');N=13198080;rate=48000
rows={}
for line in (D/'metrics.tsv').read_text().splitlines():
 name,lufs,peak=line.split('\t');rows[name]={'lufs':float(lufs),'peak':float(peak)}
ref=rows[str(D/'original.f64')]['lufs']
gains={k:ref-v['lufs'] for k,v in rows.items()}
common=min(0.,-1.01-max(v['peak']+gains[k] for k,v in rows.items()))
names={'O':'original.f64','R':'refined.f64','I':'acr_original/valve.f64','K':'acr_original/tape.f64','R-I':'acr_refined/valve.f64','R-K':'acr_refined/tape.f64','I-R':'valve_then_refined.f64','K-R':'tape_then_refined.f64'}
report={'source_lufs':ref,'common_attenuation_db':common,'routes':{},'order_differences':{}}
for name,rel in names.items():
 p=D/rel;row=rows[str(p)]
 g=gains[str(p)]+common
 x=np.memmap(p,dtype='<f8',mode='r',shape=(N,2))
 lr=0.;l2=0.;r2=0.;m2=0.;s2=0.
 for k in range(0,N,48000):
  a=x[k:k+48000];l,r=a.T;l2+=float(np.dot(l,l));r2+=float(np.dot(r,r));lr+=float(np.dot(l,r));m=(l+r)*.5;s=(l-r)*.5;m2+=float(np.dot(m,m));s2+=float(np.dot(s,s))
 ff=subprocess.run(['ffmpeg','-hide_banner','-nostats','-f','f64le','-ar',str(rate),'-ac','2','-i',str(p),'-af','ebur128=peak=true','-f','null','-'],capture_output=True,text=True,check=True)
 summary=ff.stderr.split('Summary:')[-1]
 lra=float(re.search(r'LRA:\s*([-\d.]+) LU',summary)[1]);ffpeak=float(re.search(r'Peak:\s*([-\d.]+) dBFS',summary)[1])
 report['routes'][name]={'raw_hash':hashlib.file_digest(p.open('rb'),'sha256').hexdigest(),'frames':N,'acr_meter_lufs_before_final_match':row['lufs'],'constant_final_gain_db':g,'matched_peak_ACR_estimate_db':row['peak']+g,'ffmpeg_lra_estimate_LU':lra,'ffmpeg_true_peak_estimate_before_match_db':ffpeak,'correlation':lr/np.sqrt(l2*r2),'mono_loss_db':10*np.log10(m2/((l2+r2)*.5)),'side_mid_db':10*np.log10(s2/m2)}
 print(name,report['routes'][name],flush=True)
for label,a,b in [('Valve I','R-I','I-R'),('Hybrid Tape K','R-K','K-R')]:
 aa=np.memmap(D/names[a],dtype='<f8',mode='r',shape=(N,2));bb=np.memmap(D/names[b],dtype='<f8',mode='r',shape=(N,2))
 ga=10**(report['routes'][a]['constant_final_gain_db']/20);gb=10**(report['routes'][b]['constant_final_gain_db']/20)
 sq=0.;base=0.;peak=0.;dot=0.;bsq=0.
 for j in range(0,N,48000):
  x=aa[j:j+48000]*ga;y=bb[j:j+48000]*gb;d=x-y;sq+=float(np.sum(d*d));base+=float(np.sum(x*x));bsq+=float(np.sum(y*y));dot+=float(np.sum(x*y));peak=max(peak,float(np.max(np.abs(d))))
 # Distributed spectral windows: relative residual by band, not audibility.
 n=8192;window=np.hanning(n);freq=np.fft.rfftfreq(n,1/rate);edges=[20,100,200,500,1200,4000,8000,16000,24001];band=[(freq>=l)&(freq<h) for l,h in zip(edges[:-1],edges[1:])]
 ed=np.zeros(len(band));eb=np.zeros(len(band))
 for j in np.linspace(0,N-n,192).astype(int):
  x=aa[j:j+n]*ga;y=bb[j:j+n]*gb
  d=np.abs(np.fft.rfft((x-y)*window[:,None],axis=0))**2;e=np.abs(np.fft.rfft(x*window[:,None],axis=0))**2
  for i,v in enumerate(band):ed[i]+=d[v].sum();eb[i]+=e[v].sum()
 report['order_differences'][label]={'rms_relative_percent':100*np.sqrt(sq/base),'relative_residual_db':10*np.log10(sq/base),'max_abs_fs':peak,'matched_waveform_similarity':dot/np.sqrt(base*bsq),'band_relative_residual_db':{f'{l}-{h}':float(10*np.log10(max(ee,1e-30)/max(be,1e-30))) for l,h,ee,be in zip(edges[:-1],edges[1:],ed,eb)}}
 print(label,report['order_differences'][label],flush=True)
(D/'order_results.json').write_text(json.dumps(report,indent=2)+'\n')
