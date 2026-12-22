import sys, json, gc, time, hashlib
from pathlib import Path
import numpy as np
import soundfile as sf
root=Path(__file__).resolve().parent
ref=root.parent/'dsr_reference'
sys.path.insert(0,str(ref))
# The original DSR script itself remains unchanged, with only I/O and the historical run orchestration external.
from DSR01_research import recon,dehiss,measure,details
src=ref/'One Step Closer.wav'; historical=ref/'One_Step_Closer_DSR01_C_Expressive_Clean_24bit.wav'
def sha(p):
    with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
assert sha(src)=='476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7'
assert sha(historical)=='bfc0d74cc60eb823a6d85d08ffcde144872457dc6c14be3c527fc4fcc5f7e02e'
x,fs=sf.read(src,dtype='float32',always_2d=True); orig=measure(src); print('original',orig,flush=True)
t=time.monotonic(); e=recon(x,fs); assert e.shape==x.shape and np.isfinite(e).all(); print('recon complete',round(time.monotonic()-t,2),details(x,e),flush=True)
sf.write(root/'recon_only_float.wav',e,fs,subtype='FLOAT'); em=measure(root/'recon_only_float.wav');print('recon only',em,flush=True)
c,redc=dehiss(e,fs);del e;gc.collect();print('C dehiss complete',redc,flush=True)
sf.write(root/'C_float.wav',c,fs,subtype='FLOAT');cm=measure(root/'C_float.wav');del c;gc.collect()
d,redd=dehiss(x,fs);print('D dehiss complete',redd,flush=True);sf.write(root/'D_float.wav',d,fs,subtype='FLOAT');dm=measure(root/'D_float.wav');del d;gc.collect()
# Exact original run's common target expression, using its own FFmpeg measure function.
target=min(orig['input_i'],cm['input_i']-1.08-cm['input_tp'],dm['input_i']-1.08-dm['input_tp'],orig['input_i']-1.08-orig['input_tp'])
c,_=sf.read(root/'C_float.wav',dtype='float32');c*=10**((target-cm['input_i'])/20);out=root/'replayed_C.wav';sf.write(out,c,fs,subtype='PCM_24');del c
v,_=sf.read(out,dtype='float64',always_2d=True);h,_=sf.read(historical,dtype='float64',always_2d=True);assert v.shape==h.shape==x.shape
q=np.rint((v-h)*8388608).astype(np.int64);m=int(np.count_nonzero(q)); rms=float(np.sqrt(np.mean((v-h)**2)));maxdiff=int(np.max(np.abs(q)))
report={'original_wav_sha256':sha(src),'historical_wav_sha256':sha(historical),'replayed_wav_sha256':sha(out),'source_unchanged':sha(src)=='476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7','byte_identical':sha(out)==sha(historical),'pcm24_changed_samples':m,'pcm24_total_channel_samples':int(q.size),'pcm24_max_lsb_difference':maxdiff,'difference_rms':rms,'original_metrics':orig,'recon_only':em,'replay_C':measure(out),'historical_C':measure(historical),'target_lufs':target,'C_quiet_band_reductions_db':redc,'D_quiet_band_reductions_db':redd,'elapsed_s':round(time.monotonic()-t,2)}
(root/'replay_result.json').write_text(json.dumps(report,indent=2));print(json.dumps(report,indent=2),flush=True)
