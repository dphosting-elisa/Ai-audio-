"""Minimal local libsndfile 1.2.2 ABI adapter for the historical research script.
Not the python-soundfile package. Only the calls/dtypes used by DSR are provided.
"""
from ctypes import *
from pathlib import Path
from types import SimpleNamespace
import numpy as np
class SF_INFO(Structure):
    _fields_=[('frames',c_int64),('samplerate',c_int),('channels',c_int),('format',c_int),('sections',c_int),('seekable',c_int)]
lib=CDLL('libsndfile.so.1')
lib.sf_open.argtypes=[c_char_p,c_int,POINTER(SF_INFO)];lib.sf_open.restype=c_void_p
lib.sf_close.argtypes=[c_void_p];lib.sf_close.restype=c_int
lib.sf_strerror.argtypes=[c_void_p];lib.sf_strerror.restype=c_char_p
lib.sf_version_string.restype=c_char_p
for kind in ('float','double'):
    for action in ('read','write'):
        f=getattr(lib,f'sf_{action}f_{kind}');f.argtypes=[c_void_p,c_void_p,c_int64];f.restype=c_int64
subtypes={'PCM_16':2,'PCM_24':3,'FLOAT':6,'DOUBLE':7}
def _open(path,mode,inf):
    h=lib.sf_open(str(path).encode(),mode,byref(inf))
    if not h:raise OSError(lib.sf_strerror(None).decode())
    return h
def read(path,dtype='float64',always_2d=False):
    inf=SF_INFO();h=_open(path,0x10,inf)
    try:
        a=np.empty((inf.frames,inf.channels),dtype=dtype,order='C');kind={'float32':'float','float64':'double'}[a.dtype.name]
        if getattr(lib,'sf_readf_'+kind)(h,a.ctypes.data,len(a))!=len(a):raise IOError('partial read')
        return (a if always_2d or inf.channels!=1 else a[:,0]),inf.samplerate
    finally:lib.sf_close(h)
def write(path,data,samplerate,subtype='PCM_16'):
    a=np.ascontiguousarray(data);inf=SF_INFO(0,int(samplerate),a.shape[1] if a.ndim==2 else 1,0x010000|subtypes[subtype],0,0);h=_open(path,0x20,inf)
    try:
        kind={'float32':'float','float64':'double'}[a.dtype.name]
        if getattr(lib,'sf_writef_'+kind)(h,a.ctypes.data,len(a))!=len(a):raise IOError('partial write')
    finally:
        if lib.sf_close(h):raise IOError('close failed')
def info(path):
    inf=SF_INFO();h=_open(path,0x10,inf);lib.sf_close(h);return SimpleNamespace(frames=inf.frames,channels=inf.channels,samplerate=inf.samplerate,subtype=next((k for k,v in subtypes.items() if v==inf.format&0xffff),'unknown'))
