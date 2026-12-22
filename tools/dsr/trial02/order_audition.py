from pathlib import Path
import numpy as np, soundfile as sf, random, json, hashlib, wave, subprocess
from concurrent.futures import ThreadPoolExecutor
root=Path(__file__).resolve().parent; ad=root/'audition';ad.mkdir(exist_ok=True)
fs=48000; frames=10314240; start=79; length=10; gap=1
routes={'Dehiss → Valve I':'acr_dehiss/valve.f64','Valve I → dehiss':'valve_dehiss.f64','Dehiss → Tape K':'acr_dehiss/tape.f64','Tape K → dehiss':'tape_dehiss.f64'}
labels=list(routes);random.Random(20261223).shuffle(labels)
def measure(p):
 t=subprocess.run(['ffmpeg','-hide_banner','-nostats','-i',str(p),'-af','loudnorm=I=-14:TP=-1:LRA=11:print_format=json','-f','null','-'],capture_output=True,text=True,check=True).stderr;d=json.loads(t[t.rfind('{'):t.rfind('}')+1]);return {k:float(d[k]) for k in ['input_i','input_tp','input_lra']}
clips=[];paths=[]
for j,label in enumerate(labels):
 p=root/routes[label];assert p.stat().st_size==frames*16;x=np.array(np.memmap(p,dtype='<f8',mode='r',shape=(frames,2))[start*fs:(start+length)*fs]);f=np.linspace(0,1,480);x[:480]*=f[:,None];x[-480:]*=f[::-1,None];clip=ad/f'{j+1:02d}_float.wav';sf.write(clip,x,fs,subtype='DOUBLE');clips.append(x);paths.append(clip)
with ThreadPoolExecutor(max_workers=3) as ex:m=list(ex.map(measure,paths))
target=min(min(i['input_i'] for i in m),min(i['input_i']-i['input_tp']-1.10 for i in m));result=[];parts=[]
for j,(label,x,pre) in enumerate(zip(labels,clips,m)):
 gain=target-pre['input_i'];p=ad/f'{j+1:02d}_matched.wav';sf.write(p,x*10**(gain/20),fs,subtype='PCM_24');post=measure(p);read,s=sf.read(p);assert read.shape==x.shape and s==fs and abs(post['input_i']-target)<=.08 and post['input_tp']<=-1;parts.append(read)
 if j<3:parts.append(np.zeros((gap*fs,2)))
 result.append({'slot':j+1,'route':label,'source_seconds':[start,start+length],'clip_start_s':j*(length+gap),'clip_end_s':j*(length+gap)+length,'gain_db':gain,'readback':post})
combined=np.concatenate(parts);wav=ad/'blind.wav'
with wave.open(str(wav),'wb') as w:
 w.setparams((2,3,fs,0,'NONE','not compressed'))
 for j in range(4):
  with wave.open(str(ad/f'{j+1:02d}_matched.wav'),'rb') as f:w.writeframes(f.readframes(f.getnframes()))
  if j<3:w.writeframes(bytes(gap*fs*6))
out=root.parent/'SonicWorks_Dehiss_ACR_Order_Trial_02.flac';subprocess.run(['ffmpeg','-v','error','-y','-i',str(wav),'-map_metadata','-1','-c:a','flac','-compression_level','8',str(out)],check=True);a,ar=sf.read(out);assert ar==fs and np.array_equal(a,combined) and len(a)==(4*length+3*gap)*fs
receipt={'file':out.name,'bytes':out.stat().st_size,'sha256':hashlib.file_digest(open(out,'rb'),'sha256').hexdigest(),'duration_s':len(a)/fs,'source_excerpt_seconds':[start,start+length],'clip_target_lufs':target,'lossless_readback':'PASS','slots':result};(ad/'blind_key.json').write_text(json.dumps(receipt,indent=2));print(json.dumps(receipt,indent=2))
