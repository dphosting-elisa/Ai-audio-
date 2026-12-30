import json,subprocess, sys, pathlib, re
folder=pathlib.Path(sys.argv[1])
def meter(path):
    cmd=['ffmpeg','-hide_banner','-nostdin','-f','f32le','-ar','48000','-ac','2','-i',str(path),'-af','loudnorm=print_format=json','-f','null','-']
    p=subprocess.run(cmd,capture_output=True,text=True,check=True)
    block=re.findall(r'\{[^{}]*"input_i"[^{}]*\}',p.stderr,re.S)[-1]
    v=json.loads(block)
    return {k:float(v[k]) for k in ('input_i','input_tp','input_lra')}
for key,base in [('full','decoded.raw'),('excerpt','original-excerpt.raw')]:
    orig=meter(folder/base)
    print(key,'Original',orig)
    for plan in ('anchor','clarity'):
        result=meter(folder/(plan+('' if key=='full' else '-excerpt')+'.raw'))
        gain=orig['input_i']-result['input_i']
        print(key,plan,result,'gain to original',round(gain,3),'matched peak',round(result['input_tp']+gain,3),'LRA delta',round(result['input_lra']-orig['input_lra'],3))
