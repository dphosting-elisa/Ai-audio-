import sys, hashlib
from pathlib import Path
import numpy as np
root=Path(__file__).resolve().parent; ref=root.parent/'order_reference';sys.path.insert(0,str(ref))
from SonicWorks_Hiss_Reference import read_input
src=ref/"I'd Do It All.wav"; master=ref/"I'd Do It All - SonicWorks.wav"
x=read_input(src,16);y=read_input(master,24)
corr=float(np.corrcoef(x[::20,0],y[::20,0])[0,1]);print('alignment_corr',corr,flush=True);assert corr>.999 and x.shape==y.shape==(10314240,2)
x.astype('<f8').tofile(root/'original.f64'); print(hashlib.file_digest(open(root/'original.f64','rb'),'sha256').hexdigest())
