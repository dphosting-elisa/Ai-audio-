"""Direct historical DSR02/03 process() comparison, supplied data only; no delivery matching."""
import hashlib,json,os,pathlib,subprocess,sys,tempfile,types
import numpy as np,scipy
p=pathlib.Path(__file__).resolve().parent
ref=pathlib.Path(os.environ.get("DSR_REFERENCE",str(p.parent/"historical_reference"))).resolve()
for file,h in {"DSR01_research.py":"b67ac57b2d2b4a87e688ed7408be41a632cb3def4248207164b6e14db188cd49","DSR02_noise_fingerprint.py":"71df97f0e430bd678dcb419259eb107cba2b28bbbb1d5b742cc068bf117eff77","DSR03_musical_protection.py":"76c3d47dd4babaf115c80f426b9c24d96ccc3a6d3d785d1d514f55e751fb36cb"}.items():
 assert hashlib.sha256((ref/file).read_bytes()).hexdigest()==h
sys.modules["soundfile"]=types.ModuleType("soundfile");sys.path.insert(0,str(ref))
import DSR02_noise_fingerprint as gref,DSR03_musical_protection as href
classes=pathlib.Path(sys.argv[1]).resolve()
rng=np.random.default_rng(5027)
def synthetic(n,fs):
 t=np.arange(n,dtype=np.float64)/fs
 amp=.025+.95*(.5+.5*np.sin(2*np.pi*.47*t))**2
 a=np.column_stack((.13*np.sin(2*np.pi*207*t)+.065*np.sin(2*np.pi*6521*t),.11*np.sin(2*np.pi*207*t+.13)+.03*np.sin(2*np.pi*8279*t+.4)))*amp[:,None]
 # Nonstationary quiet floor plus independent broadband bursts.
 a+=rng.normal(0,.005,(n,2))*(.3+.7*(.5+.5*np.sin(2*np.pi*.09*t)))[:,None]
 a[::33001,0]+=.22;a[-1,1]=-.2
 return a.astype(np.float32)
def sha(path):
 with open(path,"rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def metrics(z,y):
 sq=refe=0.;mx=0.;exact=0
 for pos in range(0,len(y),48000):
  a=z[pos:pos+48000].astype(np.float64);b=y[pos:pos+48000].astype(np.float64);d=a-b
  sq+=float(np.sum(d*d));refe+=float(np.sum(b*b));mx=max(mx,float(np.max(abs(d))));exact+=int(np.count_nonzero(d==0))
 return dict(relative_residual_db=(10*np.log10(sq/refe) if sq and refe else None),max_abs_error=mx,exact_samples=exact)
def run(name,x,fs,aligned=None,mode="G"):
 with tempfile.TemporaryDirectory(prefix="dsr-gh-") as td:
  td=pathlib.Path(td);i=td/"input.f32";o=td/"output.f32";x.astype("<f4",copy=False).tofile(i);h=sha(i)
  if mode=="G":
   y,details=gref.process(x,fs);args=[]
  else:
   assert aligned is not None and aligned.shape==x.shape
   ap=td/"aligned.f32";aligned.astype("<f4",copy=False).tofile(ap);ah=sha(ap)
   y=href.process(x,aligned,fs);details={};args=[str(ap)]
  assert y.shape==x.shape and np.isfinite(y).all()
  proc=subprocess.run(["java","-Xmx128m","-cp",str(classes),"com.sonicworks.studio.dsr.DsrGhCli",str(i),str(o),str(fs),mode,*args],check=True,text=True,capture_output=True)
  assert o.stat().st_size==i.stat().st_size and sha(i)==h and len(list(td.iterdir()))==(2 if mode=="G" else 3)
  if mode=="H":assert sha(ap)==ah
  z=np.memmap(o,dtype="<f4",mode="r",shape=x.shape);assert np.isfinite(z).all()
  r=metrics(z,y);r.update(name=name,mode=mode,frames=len(x),rate=fs,base_sha=h,aligned_g_sha=(ah if mode=="H" else None),python_details=details,java_report=proc.stdout.strip())
  if mode=="G":
   vals=[float(a) for a in next(l.split("=")[1] for l in proc.stdout.splitlines() if l.startswith("quiet_band_reductions_db=")).strip("[]").split(", ")]
   r["g_band_max_difference_db"]=max(abs(a-b) for a,b in zip(vals,details["quiet_band_reduction_db"].values()))
   q=int(next(l.split("quiet_frames=")[1].split()[0] for l in proc.stdout.splitlines() if "quiet_frames=" in l))
   r["quiet_frames_match"]=q==details["quiet_frames"]
  else:
   # Residual is H's purpose, compare the removed signal (not only dominant source).
   r["removed_residual_comparison"]=metrics(x-z,x-y)
  print(json.dumps(r),flush=True)
  assert r["max_abs_error"]<=2e-5 and (r["max_abs_error"]==0 or (r["relative_residual_db"] is not None and r["relative_residual_db"]<=-90)),r
  if mode=="G":assert r["g_band_max_difference_db"]<=.01 and r["quiet_frames_match"],r
  else:
   removed=r["removed_residual_comparison"]
   assert removed["max_abs_error"]==0 or (removed["relative_residual_db"] is not None and removed["relative_residual_db"]<=-75),r
  return r,y if mode=="G" else None
rows=[]
if len(sys.argv)>2:
 fs=int(sys.argv[4]);x=np.memmap(sys.argv[2],dtype="<f4",mode="r").reshape(-1,2);aligned=np.memmap(sys.argv[3],dtype="<f4",mode="r").reshape(-1,2)
 for mode in sys.argv[5:] or ["G","H"]:
  r,y=run("authorized historical Mirage (raw Float32)",x,fs,aligned,mode);rows.append(r);del y
else:
 for fs,n in [(44100,44100*4+17),(48000,48000*7+599),(96000,96000*3+9),(48000,48000*24+17)]:
  x=synthetic(n,fs);r,g=run("synthetic profile/block grid",x,fs);rows.append(r);r,_=run("synthetic supplied aligned G",x,fs,g,"H");rows.append(r)
 x=synthetic(48000*3+101,48000);r,_=run("identical input and G (zero residual)",x,48000,x,"H");rows.append(r)
print(json.dumps(dict(numpy=np.__version__,scipy=scipy.__version__,results=rows),indent=2),flush=True)
print("DSR G/H direct numerical comparisons "+str(len(rows))+"/"+str(len(rows))+" PASS",flush=True)
