"""Direct pre-delivery parity against unchanged original DSR01 dehiss()/recon()+dehiss()."""
import os,sys,pathlib,types,tempfile,subprocess,hashlib,json,warnings
import numpy as np,scipy
p=pathlib.Path(__file__).resolve().parent
ref=pathlib.Path(os.environ.get("DSR_REFERENCE",str(p.parent/"historical_reference"))).resolve()
assert hashlib.sha256((ref/"DSR01_research.py").read_bytes()).hexdigest()=="b67ac57b2d2b4a87e688ed7408be41a632cb3def4248207164b6e14db188cd49"
sys.modules["soundfile"]=types.ModuleType("soundfile");sys.path.insert(0,str(ref))
import DSR01_research as orig
cls=pathlib.Path(sys.argv[1]).resolve()
rng=np.random.default_rng(31742)
def synthetic(n,fs):
 t=np.arange(n,dtype=np.float64)/fs
 x=np.column_stack((.14*np.sin(2*np.pi*217*t)+.04*np.sin(2*np.pi*6171*t),.12*np.sin(2*np.pi*217*t+.13)+.025*np.sin(2*np.pi*7217*t+.4)))
 x*= (.07+.93*(.5+.5*np.sin(2*np.pi*.71*t)))[:,None]
 x+=rng.normal(0,.005,(n,2));x[::40171,0]+=.25;x[-1,1]=-.2
 return x.astype(np.float32)
def hash_file(p):
 h=hashlib.sha256()
 with open(p,"rb") as f:
  while b:=f.read(1048576):h.update(b)
 return h.hexdigest()
def metrics(z,y):
 sq=refe=0.;mx=0.;exact=0
 for pos in range(0,len(y),48000):
  a=z[pos:pos+48000].astype(np.float64);b=y[pos:pos+48000].astype(np.float64);d=a-b
  sq+=float(np.sum(d*d));refe+=float(np.sum(b*b));mx=max(mx,float(np.max(abs(d))));exact+=int(np.count_nonzero(d==0))
 return dict(relative_residual_db=(10*np.log10(max(sq,1e-300)/refe) if refe>0 else None),max_abs_error=mx,exact_samples=exact)
def run(name,x,fs,mode):
 with tempfile.TemporaryDirectory(prefix="dsr01-dehiss-") as d:
  d=pathlib.Path(d);i=d/"input.f32";o=d/"output.f32";x.astype("<f4",copy=False).tofile(i);h=hash_file(i)
  src=x if mode=="D" else orig.recon(x,fs)
  with warnings.catch_warnings():
   warnings.simplefilter("ignore",RuntimeWarning)
   y,red=orig.dehiss(src,fs)
  assert y.shape==x.shape and np.isfinite(y).all()
  proc=subprocess.run(["java","-Xmx128m","-cp",str(cls),"com.sonicworks.studio.dsr.Dsr01DehissCli",str(i),str(o),str(fs),mode],check=True,text=True,capture_output=True)
  assert o.stat().st_size==i.stat().st_size and hash_file(i)==h and len(list(d.iterdir()))==2
  z=np.memmap(o,dtype="<f4",mode="r",shape=x.shape);assert np.isfinite(z).all()
  r=metrics(z,y)
  line=next(l for l in proc.stdout.splitlines() if l.startswith("quiet_band_reductions_db="))
  java_red=[float(v) for v in line.split("=")[1].strip("[]").split(", ")]
  # Only defined comparable bands; suppress undefined zero-energy reductions.
  # Original returns -inf for a zero numerator; Java explicitly marks undefined.
  assert all(np.isfinite(a)==np.isfinite(b) for a,b in zip(java_red,red)),(java_red,red)
  diffs=[abs(a-b) for a,b in zip(java_red,red) if np.isfinite(a) and np.isfinite(b)]
  r.update(name=name,mode=mode,frames=len(x),rate=fs,input_sha=h,band_reduction_python=[a if np.isfinite(a) else None for a in red],max_band_difference_db=max(diffs,default=0.),java_report=proc.stdout.strip())
  print(json.dumps(r),flush=True)
  assert r["max_abs_error"]<=2e-5 and (r["max_abs_error"]==0 or (r["relative_residual_db"] is not None and r["relative_residual_db"]<=-90)),r
  assert r["max_band_difference_db"]<=.01,r
  return r
rows=[]
if len(sys.argv)>2:
 path=pathlib.Path(sys.argv[2]);fs=int(sys.argv[3]);x=np.memmap(path,dtype="<f4",mode="r").reshape(-1,2)
 for mode in sys.argv[4:] or ["D","C"]: rows.append(run("authorized full recording (raw Float32)",x,fs,mode))
else:
 fs=48000
 rows.append(run("silence",np.zeros((fs*3+1,2),np.float32),fs,"D"))
 edge=np.zeros((fs*3+73,2),np.float32);edge[0]=[.3,-.2];edge[-1]=[-.1,.25];rows.append(run("edge impulses",edge,fs,"D"))
 for rate,n in [(44100,44100*3+599),(48000,48000*7+17),(96000,96000*3+9)]:
  x=synthetic(n,rate);rows.append(run("nonaligned / block grid",x,rate,"D"))
  if rate==48000:rows.append(run("cross-block chain",x,rate,"C"))
 print("Synthetic source durations exceed original one-second edge exclusions.",flush=True)
print(json.dumps({"numpy":np.__version__,"scipy":scipy.__version__,"results":rows},indent=2),flush=True)
print("DSR01 C/D direct numerical comparisons "+str(len(rows))+"/"+str(len(rows))+" PASS",flush=True)
