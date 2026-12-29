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
