"""Unmodified original DSR02/03 processing functions on saved E, C, G and H recordings."""
from dsr_io import *
import DSR02_noise_fingerprint as g
import DSR03_musical_protection as h
root=P.Path("dsr_recovered")
e=root/"Mirage_on_the_Plain_DSR01_E_Reconstruction_Only_24bit.wav"
c=root/"Mirage_on_the_Plain_DSR01_C_Expressive_Clean_24bit.wav"
gfile=root/"Mirage_on_the_Plain_DSR02_G_Fingerprint_24bit.wav"
hfile=root/"Mirage_on_the_Plain_DSR03_H_Musical_Protection_24bit.wav"
stage=sys.argv[1];start=time.monotonic();sources=[e,c,gfile] if stage=="G" else [e,gfile,hfile]
hashes={p.name:sha(p) for p in sources};x,fs,fmt=read(e);hist,hs,hfmt=read(gfile if stage=="G" else hfile);assert fs==hs and hist.shape==x.shape
print(stage,hashes,x.shape,fs,flush=True)
with tempfile.TemporaryDirectory(prefix="dsr-replay-") as t:
 t=P.Path(t)
 if stage=="G":
  y,extra=g.process(x,fs);write(t/"pre.wav",y,fs,6)
  ym=d.measure(t/"pre.wav");refm=d.measure(c);gain=min(refm["input_i"]-ym["input_i"],-1.05-ym["input_tp"])
  extra.update({"pre_match":ym,"reference":refm,"gain_db":gain});y=y*10**(gain/20)
 else:
  stored_g,gs,_=read(gfile);assert gs==fs and stored_g.shape==x.shape
  y=h.process(x,stored_g,fs);extra={"gain_db":0,"quiet_metrics":h.quiet_metrics(x,stored_g,y,fs),"G_residual_dbfs":h.db(h.rms(x-stored_g)),"H_residual_dbfs":h.db(h.rms(x-y))};del stored_g
 write(t/"out.wav",y,fs,3);del y
 v,vs,_=read(t/"out.wav");assert vs==fs and v.shape==x.shape and np.isfinite(v).all()
 sq=ref=dot=ysq=0.;maxabs=0.;diff=0
 for pos in range(0,len(v),48000):
  a=v[pos:pos+48000].astype(np.float64);b=hist[pos:pos+48000].astype(np.float64);r=a-b;sq+=np.sum(r*r);ref+=np.sum(b*b);dot+=np.sum(a*b);ysq+=np.sum(a*a);maxabs=max(maxabs,float(np.max(abs(r))));diff+=int(np.count_nonzero(r))
 k=dot/ysq;fitted=0.
 for pos in range(0,len(v),48000):
  r=v[pos:pos+48000].astype(np.float64)*k-hist[pos:pos+48000].astype(np.float64);fitted+=np.sum(r*r)
 result={"stage":stage,"files":hashes,"replay_sha":sha(t/"out.wav"),"frames":len(x),"rate":fs,"identical_pcm":diff==0,"different_samples":diff,"relative_residual_db":10*np.log10(max(sq,1e-30)/ref),"fitted_gain_db":20*np.log10(k),"fitted_residual_db":10*np.log10(max(fitted,1e-30)/ref),"maximum_abs_error":maxabs,"replay_meters":d.measure(t/"out.wav"),"historic_meters":d.measure(gfile if stage=="G" else hfile),"additional":extra,"unchanged":all(sha(p)==hashes[p.name] for p in sources),"seconds":time.monotonic()-start,"sndfile":lib.sf_version_string().decode(),"numpy":np.__version__}
 P.Path("dsr_replay/"+stage+"_result.json").write_text(json.dumps(result,indent=2)+"\n");print(result,flush=True)
