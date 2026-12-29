"""Read-only historical DSR01 replay. Uses original DSP functions, actual libsndfile C float I/O, original FFmpeg loudnorm and gain formula. No reconstruction of unavailable material."""
import sys, ctypes as C, pathlib as P, hashlib, types, json, gc, tempfile, time, subprocess
import numpy as np
from ctypes.util import find_library
# C library used by historical Python soundfile, not a DSP substitute.
class Info(C.Structure):
    _fields_=[("frames",C.c_longlong),("samplerate",C.c_int),("channels",C.c_int),("format",C.c_int),("sections",C.c_int),("seekable",C.c_int)]
lib=C.CDLL(find_library("sndfile"))
lib.sf_open.argtypes=[C.c_char_p,C.c_int,C.POINTER(Info)];lib.sf_open.restype=C.c_void_p
lib.sf_close.argtypes=[C.c_void_p];lib.sf_close.restype=C.c_int
lib.sf_readf_float.argtypes=[C.c_void_p,C.c_void_p,C.c_longlong];lib.sf_readf_float.restype=C.c_longlong
lib.sf_writef_float.argtypes=[C.c_void_p,C.c_void_p,C.c_longlong];lib.sf_writef_float.restype=C.c_longlong
lib.sf_version_string.restype=C.c_char_p
def read(path):
    i=Info(); h=lib.sf_open(str(path).encode(),0x10,C.byref(i));assert h
    try:
        a=np.empty((i.frames,i.channels),np.float32);assert lib.sf_readf_float(h,a.ctypes.data,i.frames)==i.frames
        return a,i.samplerate,i.format
    finally:assert lib.sf_close(h)==0
def write(path,a,fs,subtype):
    a=np.ascontiguousarray(a,dtype=np.float32);i=Info(0,fs,a.shape[1],0x10000|subtype,0,0);h=lib.sf_open(str(path).encode(),0x20,C.byref(i));assert h
    try:assert lib.sf_writef_float(h,a.ctypes.data,len(a))==len(a)
    finally:assert lib.sf_close(h)==0
def sha(p):
    with open(p,'rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
# Module import only; the original DSP functions do not call soundfile.
sys.modules["soundfile"]=types.ModuleType("soundfile")
sys.path.insert(0,str(P.Path("dsr_recovered").resolve()))
import DSR01_research as d
def log(x):print(x,flush=True)
src=P.Path(sys.argv[1]);hist=P.Path(sys.argv[2]);result=P.Path(sys.argv[3]);input_hash=sha(src);historical_hash=sha(hist)
x,fs,fmt=read(src);h,hfs,hfmt=read(hist);assert fs==hfs and x.shape==h.shape
log({"source":input_hash,"historical":historical_hash,"frames":len(x),"fs":fs,"sndfile":lib.sf_version_string().decode(),"numpy":np.__version__})
start=time.monotonic();orig=d.measure(src)
with tempfile.TemporaryDirectory(prefix="dsr01-") as t:
    t=P.Path(t);r=d.recon(x,fs);log("Reconstruction completed "+str(time.monotonic()-start))
    c,redc=d.dehiss(r,fs);del r;gc.collect();log("C reconstruction + dehiss completed "+str(time.monotonic()-start))
    write(t/"c.wav",c,fs,6);cm=d.measure(t/"c.wav")
    dd,redd=d.dehiss(x,fs);write(t/"d.wav",dd,fs,6);dm=d.measure(t/"d.wav");del dd;gc.collect();log("D dehiss-only matched gain companion completed")
    target=min(orig["input_i"],cm["input_i"]-1.08-cm["input_tp"],dm["input_i"]-1.08-dm["input_tp"],orig["input_i"]-1.08-orig["input_tp"])
    gain=target-cm["input_i"];c*=10**(gain/20);write(t/"output.wav",c,fs,3);del c
    y,yfs,yfmt=read(t/"output.wav");assert y.shape==x.shape and np.isfinite(y).all() and yfs==fs
    # Compare quantized samples as provided, then scalar-fit diagnostic only.
    sq=0.;ref=0.;dot=0.;ysq=0.;maxabs=0.;nonexact=0
    for pos in range(0,len(y),48000):
        a=y[pos:pos+48000].astype(np.float64);b=h[pos:pos+48000].astype(np.float64);e=a-b
        sq+=np.sum(e*e);ref+=np.sum(b*b);ysq+=np.sum(a*a);dot+=np.sum(a*b);maxabs=max(maxabs,float(np.max(abs(e))));nonexact+=int(np.count_nonzero(e))
    k=dot/ysq;fitted=0.
    for pos in range(0,len(y),48000):
        e=y[pos:pos+48000].astype(np.float64)*k-h[pos:pos+48000].astype(np.float64);fitted+=np.sum(e*e)
    report={"source_sha":input_hash,"historical_sha":historical_hash,"replay_wav_sha":sha(t/"output.wav"),"frames":len(x),"rate":fs,"source_format":fmt,"historical_format":hfmt,"source_meters":orig,"candidate_C_before_match":cm,"companion_D_before_match":dm,"target_lufs":target,"applied_gain_db":gain,"replay_meters":d.measure(t/"output.wav"),"historical_meters":d.measure(hist),"C_quiet_reduction":redc,"D_quiet_reduction":redd,"exact_pcm_samples":nonexact==0,"different_samples":nonexact,"relative_residual_db":10*np.log10(max(sq,1e-30)/ref),"fitted_gain_db":20*np.log10(k),"fitted_residual_db":10*np.log10(max(fitted,1e-30)/ref),"max_abs_error":maxabs,"source_unchanged":sha(src)==input_hash,"historical_unchanged":sha(hist)==historical_hash,"seconds":time.monotonic()-start,"sndfile":lib.sf_version_string().decode(),"numpy":np.__version__}
    result.write_text(json.dumps(report,indent=2)+"\n");log(report)
