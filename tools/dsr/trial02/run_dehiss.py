from pathlib import Path
import sys,hashlib,time,json
import numpy as np
root=Path(__file__).resolve().parent;ref=root.parent/'order_reference';sys.path.insert(0,str(ref))
from SonicWorks_Hiss_Reference import read_input,clean
src=ref/"I'd Do It All.wav"; master=ref/"I'd Do It All - SonicWorks.wav"
def sha(p):
 with open(p,'rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
x=read_input(src,16); mode=sys.argv[1]
if mode=='master':
 y=read_input(master,24); assert np.corrcoef(x[::20,0],y[::20,0])[0,1]>.999
 out1=root/'dehiss.f64';out2=root/'existing_master_dehiss.f64'
elif mode in ('valve','tape'):
 raw=root/'acr_original'/f'{mode}.f64';y=np.memmap(raw,dtype='<f8',mode='r',shape=x.shape).astype('f4');out1=root/f'dehiss_repeat_{mode}.f64';out2=root/f'{mode}_dehiss.f64'
else:raise ValueError(mode)
assert x.shape==y.shape==(10314240,2) and np.isfinite(x).all() and np.isfinite(y).all();start=time.monotonic();a,b=clean(x,y)
for z,p in [(a,out1),(b,out2)]:
 assert z.shape==x.shape and np.isfinite(z).all() and np.max(np.abs(z))<1;z.astype('<f8').tofile(p)
receipt={'mode':mode,'source_wav_sha256':sha(src),'reference_script_sha256':sha(ref/'SonicWorks_Hiss_Reference.py'),'first':{'name':out1.name,'sha256':sha(out1)},'second':{'name':out2.name,'sha256':sha(out2)},'elapsed_s':time.monotonic()-start};(root/f'dehiss_{mode}_receipt.json').write_text(json.dumps(receipt,indent=2));print(json.dumps(receipt,indent=2),flush=True)
