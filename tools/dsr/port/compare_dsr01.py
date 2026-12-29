"""Reference comparison of Java reconstruction-only E against the original Python recon().
Original source is imported unchanged; music is not acquired or included. Optional local authorized raw/WAV.
"""
import sys, os, types, tempfile, pathlib, subprocess, json, hashlib
import numpy as np, scipy
p=pathlib.Path(__file__).resolve().parent
# Original recon does not use soundfile; placeholder permits import without changing it.
sys.modules["soundfile"]=types.ModuleType("soundfile")
ref=pathlib.Path(os.environ.get("DSR_REFERENCE",str(p.parent/"historical_reference"))).resolve()
sys.path.insert(0,str(ref))
import DSR01_research as orig
assert hashlib.sha256((ref/"DSR01_research.py").read_bytes()).hexdigest()=="b67ac57b2d2b4a87e688ed7408be41a632cb3def4248207164b6e14db188cd49"
cls=pathlib.Path(sys.argv[1]).resolve()
rng=np.random.default_rng(19724)
def synthetic(n,fs):
 t=np.arange(n,dtype=np.float64)/fs
 x=np.column_stack((.13*np.sin(2*np.pi*217*t)+.08*np.sin(2*np.pi*611*t)+.032*np.sin(2*np.pi*4171*t),.11*np.sin(2*np.pi*217*t+.12)+.063*np.sin(2*np.pi*797*t)+.026*np.sin(2*np.pi*6217*t+.4)))
 x*= (.12+.88*(.5+.5*np.sin(2*np.pi*.71*t)))[:,None];x+=rng.normal(0,.0025,(n,2));x[::40171,0]+=.3;x[-1,1]=-.2
 return x.astype(np.float32)
def metrics(y,x):
 sq=refe=0.;mx=0.;nonexact=0
 for pos in range(0,len(y),48000):
  a=y[pos:pos+48000].astype(np.float64);b=x[pos:pos+48000].astype(np.float64);d=a-b
  sq+=float(np.sum(d*d));refe+=float(np.sum(b*b));mx=max(mx,float(np.max(abs(d))));nonexact+=int(np.count_nonzero(d))
 return dict(relative_residual_db=(10*np.log10(max(sq,1e-300)/refe) if refe>0 else None),max_abs_error=mx,exact_samples=int(y.size)-nonexact)
def run(name,x,fs):
 n=len(x)
 with tempfile.TemporaryDirectory(prefix="dsr01-port-") as d:
  d=pathlib.Path(d);i=d/"in.f32";o=d/"out.f32";x.astype("<f4",copy=False).tofile(i)
  h=hashlib.sha256(i.read_bytes()).hexdigest()
  y=orig.recon(x,fs)
  assert y.shape==x.shape and np.isfinite(y).all()
  ja=subprocess.run(["java","-Xmx128m","-cp",str(cls),"com.sonicworks.studio.dsr.Dsr01Cli",str(i),str(o),str(fs)],check=True,text=True,capture_output=True)
  z=np.memmap(o,dtype="<f4",mode="r",shape=x.shape)
  assert np.isfinite(z).all() and h==hashlib.sha256(i.read_bytes()).hexdigest()
  r=metrics(z,y);r.update(name=name,frames=n,rate=fs,input_sha=h,java_report=ja.stdout.strip())
  print(json.dumps(r),flush=True)
  # Numerical, pre-delivery port evidence, no bit-exact claim.
  assert r["max_abs_error"]<=2e-5 and (r["max_abs_error"]==0 or (r["relative_residual_db"] is not None and r["relative_residual_db"]<=-90)),r
  return r
rows=[]
if len(sys.argv)>2:
 path=pathlib.Path(sys.argv[2]);rate=int(sys.argv[3]);x=np.memmap(path,dtype="<f4",mode="r").reshape(-1,2)
 rows.append(run("authorized full recording (raw Float32)",x,rate))
else:
 fs=48000
 rows.append(run("silent",np.zeros((10001,2),np.float32),fs))
 edge=np.zeros((13108,2),np.float32);edge[0]=[.3,-.2];edge[-1]=[-.1,.25];rows.append(run("edge impulses",edge,fs))
 rows.append(run("nonaligned 44.1k",synthetic(44100*3+5,44100),44100))
 rows.append(run("cross-block 48k",synthetic(48000*7+17,48000),48000))
 rows.append(run("96k cross-block",synthetic(96000*3+9,96000),96000))
 x=synthetic(48000*2+3,48000);rows.append(run("channel-swapped",x[:,::-1].copy(),48000))
print(json.dumps({"numpy":np.__version__,"scipy":scipy.__version__,"results":rows},indent=2),flush=True)
print("DSR01 E direct numerical comparisons "+str(len(rows))+"/"+str(len(rows))+" PASS",flush=True)
