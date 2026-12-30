import pathlib, subprocess, json, re, numpy as np, sys, hashlib
folder=pathlib.Path(sys.argv[1])
names=['O','R','C','RC','CR']
files={k:folder/(k+'.raw') for k in names}
expected=11756160*8
for v in files.values(): assert v.stat().st_size==expected
def meter(path):
    p=subprocess.run(['ffmpeg','-hide_banner','-nostdin','-f','f32le','-ar','48000','-ac','2','-i',str(path),'-af','loudnorm=print_format=json','-f','null','-'],capture_output=True,text=True,check=True)
    v=json.loads(re.findall(r'\{[^{}]*"input_i"[^{}]*\}',p.stderr,re.S)[-1])
    return {k:float(v[k]) for k in ('input_i','input_tp','input_lra')}
# Concurrent meters reduce wall-clock; fixed raw read-only inputs.
from concurrent.futures import ThreadPoolExecutor
with ThreadPoolExecutor(max_workers=3) as pool: measurements=dict(zip(names,pool.map(meter,(files[n] for n in names))))
gains={k:measurements['O']['input_i']-m['input_i'] for k,m in measurements.items()}
headroom=min(0, -1.05-max(measurements[k]['input_tp']+gains[k] for k in names))
pcm={k:np.memmap(files[k],mode='r',dtype='<f4').reshape(-1,2) for k in names}
def stats(x):
    l=r=lr=peak=0.
    for i in range(0,len(x),65536):
        a=x[i:i+65536].astype(np.float64); assert np.isfinite(a).all()
        l+=(a[:,0]*a[:,0]).sum();r+=(a[:,1]*a[:,1]).sum();lr+=(a[:,0]*a[:,1]).sum();peak=max(peak,abs(a).max())
    return lr/np.sqrt(l*r),10*np.log10((l+r+2*lr)/(2*(l+r))),20*np.log10(peak/np.sqrt((l+r)/(2*len(x))))
for k in names:
    corr,mono,crest=stats(pcm[k]);m=measurements[k]
    print(f"{k} lufs={m['input_i']:.2f} gain={gains[k]+headroom:+.2f} matchedPeakCalculated={m['input_tp']+gains[k]+headroom:.2f} LRA={m['input_lra']:.2f} correlation={corr:.7f} monoLoss={mono:.5f} crest={crest:.5f}",flush=True)
print('Shared headroom',headroom, 'matched target (from independent rounded input meter)',measurements['O']['input_i']+headroom)
def diff(a,b):
    pa=pb=dot=dr=peak=0.
    for i in range(0,len(pcm[a]),65536):
        x=pcm[a][i:i+65536].astype(np.float64)*10**((gains[a]+headroom)/20)
        y=pcm[b][i:i+65536].astype(np.float64)*10**((gains[b]+headroom)/20)
        z=x-y;pa+=(x*x).sum();pb+=(y*y).sum();dot+=(x*y).sum();dr+=(z*z).sum();peak=max(peak,abs(z).max())
    print(f'{a} vs {b} relativeResidualDb={10*np.log10(dr/pa):.8f} RMS%={100*np.sqrt(dr/pa):.8f} similarity={dot/np.sqrt(pa*pb):.12f} maxAbsFS={peak:.9f}')
for a,b in [('RC','CR'),('O','R'),('O','C'),('R','RC'),('C','CR')]:diff(a,b)
