"""Offline reference DSP, not a trained automatic mastering system.
Requires numpy/scipy. Inputs are floating-point stereo PCM at the source sample rate.
"""
import numpy as np
from scipy import signal

def biquad(kind, frequency, q, db, sr):
    if not (0<frequency<sr/2 and q>0 and np.isfinite(db)): raise ValueError("invalid EQ")
    a=10**(db/40); w=2*np.pi*frequency/sr; al=np.sin(w)/(2*q); c=np.cos(w)
    if kind=="peak":
        v=[1+al*a,-2*c,1-al*a,1+al/a,-2*c,1-al/a]
    elif kind=="low":
        b=2*np.sqrt(a)*al
        v=[a*((a+1)-(a-1)*c+b),2*a*((a-1)-(a+1)*c),a*((a+1)-(a-1)*c-b),(a+1)+(a-1)*c+b,-2*((a-1)+(a+1)*c),(a+1)+(a-1)*c-b]
    else: raise ValueError("unknown filter")
    return np.array(v,dtype=np.float64)/v[3]

def chain(x, filters, sr):
    if not filters:return x.copy()
    return signal.sosfilt(np.stack([biquad(*spec,sr) for spec in filters]),x,axis=0)

def static(x, sr, recipe):
    """EQ on L/R, side-only EQ, fixed gain. Float64 until final result."""
    x=np.asarray(x,dtype=np.float64)
    if x.ndim!=2 or x.shape[1]!=2 or len(x)==0 or not np.isfinite(x).all():raise ValueError("finite stereo PCM required")
    y=chain(x,recipe["eq"],sr)
    y*=10**(recipe.get("pre_spatial_gain_dB",0)/20)
    m=(y[:,0]+y[:,1])/2
    s=(y[:,0]-y[:,1])/2
    s=chain(s,recipe["side"],sr)
    z=np.column_stack((m+s,m-s))*10**(recipe.get("post_gain_dB",0)/20)
    if not np.isfinite(z).all():raise ValueError("nonfinite result")
    return z

def dynamic(x, sr, fc, q=1.25, cap_db=1.5, threshold_percentile=85, attack_ms=30, release_ms=140):
    """Linked dynamic parallel bell reduction: x + (g-1)*bandpass(x).
    Offline analysis of full-track active block energy ratios; no make-up or limiter.
    Same control for L/R. Bypass when no meaningful excess exists.
    """
    x=np.asarray(x,dtype=np.float64)
    if x.ndim!=2 or x.shape[1]!=2 or len(x)==0 or not np.isfinite(x).all():raise ValueError("finite stereo PCM required")
    if not (0<fc<sr/2 and 0<q and 0<=cap_db<=1.5 and 50<=threshold_percentile<=99 and attack_ms>0 and release_ms>0):raise ValueError("invalid dynamic spec")
    b,a=signal.iirpeak(fc,q,fs=sr)
    bp=signal.lfilter(b,a,x,axis=0)
    hop=max(1,round(.02*sr))
    n=int(np.ceil(len(x)/hop));pad=n*hop-len(x)
    wide=(np.pad(np.sum(x*x,axis=1),(0,pad)).reshape(n,hop).mean(axis=1))/2
    band=(np.pad(np.sum(bp*bp,axis=1),(0,pad)).reshape(n,hop).mean(axis=1))/2
    eps=1e-20;ratio=10*np.log10((band+eps)/(wide+eps))
    active=wide>max(eps,wide.max()*.001)
    if active.sum()<30 or cap_db==0:return x.copy(),{"bypassed":True,"reason":"insufficient active frames or zero cap"}
    threshold=float(np.percentile(ratio[active],threshold_percentile))
    spread=float(np.percentile(ratio[active],95)-np.percentile(ratio[active],50))
    if spread<4:return x.copy(),{"bypassed":True,"reason":"limited variation","spread_dB":spread}
    # Absolute band energy gate excludes very quiet frames that only appear relatively dominant.
    gate=band>=np.percentile(band[active],45)
    target=np.where(active&gate,np.clip((ratio-threshold)*.45,0,cap_db),0)
    ga=np.exp(-hop/(sr*attack_ms/1000));gr=np.exp(-hop/(sr*release_ms/1000))
    env=np.empty(n);prev=0.
    for i,t in enumerate(target):
        a=ga if t>prev else gr
        prev=a*prev+(1-a)*t;env[i]=prev
    # Apply delayed block controls with one-block linear interpolation; causal given buffer.
    vals=np.concatenate(([0.],env))
    red=np.interp(np.arange(len(x)),np.arange(n+1)*hop,vals)
    y=x + (10**(-red[:,None]/20)-1)*bp
    metrics={"bypassed":False,"frequency_Hz":fc,"q":q,"threshold_ratio_dB":threshold,"spread_dB":spread,"peak_control_reduction_dB":float(red.max()),"mean_control_reduction_dB":float(red.mean()),"fraction_above_0_25dB":float(np.mean(red>.25)),"fraction_above_0_5dB":float(np.mean(red>.5)),"attack_ms":attack_ms,"release_ms":release_ms,"cap_dB":cap_db}
    return y, metrics
