import numpy as np, hashlib, json, random, subprocess
from pathlib import Path
import soundfile as sf
from concurrent.futures import ThreadPoolExecutor
from DSR01_research import measure
root=Path(__file__).resolve().parent; ad=root/'audition'; ad.mkdir(exist_ok=True)
fs=48000;frames=13198080;start=208;length=12;gap=1
routes={'Original':'original.f64','DSR01 reconstruction only':'recon.f64','ACR Valve I only':'acr_original/valve.f64','ACR Hybrid Tape K only':'acr_original/tape.f64','DSR01 reconstruction → Valve I':'acr_recon/valve.f64','DSR01 reconstruction → Hybrid Tape K':'acr_recon/tape.f64'}
# Blind order fixed by reproducible seed; not printed in user-facing summary.
labels=list(routes);random.Random(20261222).shuffle(labels)
clips=[];metrics=[]
for j,label in enumerate(labels):
 p=root/routes[label]; assert p.stat().st_size==frames*16; raw=np.memmap(p,dtype='<f8',mode='r',shape=(frames,2));x=np.array(raw[start*fs:(start+length)*fs]);assert np.isfinite(x).all()
 # identical 10 ms boundary ramps for playback only; no EQ, limiter, or restoration
 fade=np.linspace(0,1,480);x[:480]*=fade[:,None];x[-480:]*=fade[::-1,None];clip=ad/f'{j+1:02d}_float.wav';sf.write(clip,x,fs,subtype='DOUBLE');clips.append(x);metrics.append(clip)
with ThreadPoolExecutor(max_workers=3) as pool: m=list(pool.map(measure,metrics))
target=min(min(i['input_i'] for i in m),min(i['input_i']-i['input_tp']-1.10 for i in m)); report=[];parts=[]
for i,(label,x,pre) in enumerate(zip(labels,clips,m)):
 gain=target-pre['input_i']; y=x*10**(gain/20);q=ad/f'{i+1:02d}_matched.wav';sf.write(q,y,fs,subtype='PCM_24');post=measure(q);r,_=sf.read(q,dtype='float64',always_2d=True);assert abs(post['input_i']-target)<=.08 and post['input_tp']<=-1.0 and r.shape==x.shape
 report.append({'slot':i+1,'route':label,'excerpt_source_seconds':[start,start+length],'clip_start_s':i*(length+gap),'clip_end_s':i*(length+gap)+length,'gain_db':gain,'readback':post,'raw_sha256':hashlib.file_digest(open(root/routes[label],'rb'),'sha256').hexdigest()});parts.append(r); 
 if i+1<len(labels):parts.append(np.zeros((gap*fs,2)))
# Encode exactly the integer PCM24 from the matched individual clips, plus silence.
combined=np.concatenate(parts);wav=ad/'blind_pcm24.wav'
import wave
with wave.open(str(wav),'wb') as writer:
 writer.setparams((2,3,fs,0,'NONE','not compressed'))
 for i in range(6):
  with wave.open(str(ad/f'{i+1:02d}_matched.wav'),'rb') as f:
   assert f.getnchannels()==2 and f.getsampwidth()==3 and f.getframerate()==fs and f.getnframes()==length*fs
   writer.writeframes(f.readframes(f.getnframes()))
  if i<5:writer.writeframes(bytes(gap*fs*6))
out=root.parent/'SonicWorks_DSR_ACR_Blind_Trial_01.flac';subprocess.run(['ffmpeg','-v','error','-y','-i',str(wav),'-map_metadata','-1','-c:a','flac','-compression_level','8',str(out)],check=True)
a,ar=sf.read(wav);b,br=sf.read(out);assert ar==br==fs and np.array_equal(a,b) and np.array_equal(a,combined), 'lossless readback mismatch';assert len(a)==(6*length+5*gap)*fs
res={'file':out.name,'bytes':out.stat().st_size,'sha256':hashlib.file_digest(open(out,'rb'),'sha256').hexdigest(),'duration_s':len(a)/fs,'source':{'start_s':start,'length_s':length,'selection':'highest DSR residual times 1 s RMS contrast among 12 s windows excluding first/last portions; no vocal-content claim'},'clip_target_lufs':target,'lossless_readback':'PASS','slots':report};(ad/'blind_key.json').write_text(json.dumps(res,indent=2));print(json.dumps(res,indent=2))
