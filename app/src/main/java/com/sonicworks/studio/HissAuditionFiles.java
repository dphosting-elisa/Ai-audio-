package com.sonicworks.studio;

import java.io.*;

/** Disk-backed audition only. No intermediate PCM quantization in mastering handoff. */
final class HissAuditionFiles implements AutoCloseable {
    final File original,restored,residual;
    final double originalGain,restoredGain,residualGain;
    final long revision;
    private HissAuditionFiles(File o,File r,File d,double og,double rg,double dg,long rev){
        original=o;restored=r;residual=d;originalGain=og;restoredGain=rg;residualGain=dg;revision=rev;
    }
    static HissAuditionFiles prepare(File dir,HissSession session,long token,double requestedResidualDb)throws IOException{
        if(dir==null||session==null||!Double.isFinite(requestedResidualDb)||requestedResidualDb<0||requestedResidualDb>24)
            throw new IllegalArgumentException("Invalid audition request");
        // Hold the monitor through all reads and the final fingerprint proof.
        // Do not cache validation across separate operations.
        synchronized(session){return prepareChecked(dir,session,token,requestedResidualDb);}
    }
    private static HissAuditionFiles prepareChecked(File dir,HissSession session,long token,double requestedResidualDb)throws IOException{
        var inputs=session.checkedInputs(token,false);
        HissSession.Preview p=inputs.preview();
        AudioEngine.Audio a=inputs.original(),b=p.audio();
        var m0=session.measureChecked(inputs,false);var m1=a==b?m0:session.measureChecked(inputs,true);
        double common=Math.min(m0.lufs(),m1.lufs());
        boolean match=common>-70;
        double og=Math.min(AudioEngine.amp(-.2-m0.estimatedPeak()),match?AudioEngine.amp(common-m0.lufs()):1);
        double rg=Math.min(AudioEngine.amp(-.2-m1.estimatedPeak()),match?AudioEngine.amp(common-m1.lufs()):1);
        double peak=0;
        for(int i=0;i<a.pcm().length;i++){if((i&65535)==0)AudioEngine.interrupt();peak=Math.max(peak,Math.abs((double)a.pcm()[i]-b.pcm()[i]));}
        // Conservative peak bound for arbitrary fractional-sample residual peaks; no limiter.
        double dg=Math.min(AudioEngine.amp(requestedResidualDb),peak>0?.45/peak:AudioEngine.amp(requestedResidualDb));
        long bytes=44+2L*a.pcm().length;
        if(dir.getUsableSpace()<3*bytes+16*1024L*1024)throw new IOException("Insufficient cache space for restoration audition");
        File o=null,r=null,d=null;
        try{
            o=File.createTempFile("hiss-original-",".wav",dir);r=File.createTempFile("hiss-restored-",".wav",dir);d=File.createTempFile("hiss-residual-",".wav",dir);
            try(OutputStream out=new FileOutputStream(o)){AudioEngine.writeWav(out,a,16,og,false);}
            try(OutputStream out=new FileOutputStream(r)){AudioEngine.writeWav(out,b,16,rg,false);}
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(d),65536)){writeResidual(out,a,b,dg);}
            session.checkedPreview(token);
            return new HissAuditionFiles(o,r,d,og,rg,dg,token);
        }catch(IOException|RuntimeException|Error e){delete(o);delete(r);delete(d);throw e;}
    }
    private static void le(OutputStream out,int v,int bytes)throws IOException{for(int i=0;i<bytes;i++)out.write(v>>>(8*i));}
    static void writeResidual(OutputStream out,AudioEngine.Audio a,AudioEngine.Audio b,double gain)throws IOException{
        int n=a.pcm().length*2;
        out.write(new byte[]{'R','I','F','F'});le(out,36+n,4);
        out.write(new byte[]{'W','A','V','E','f','m','t',' '});le(out,16,4);le(out,1,2);le(out,a.channels(),2);
        le(out,a.rate(),4);le(out,a.rate()*a.channels()*2,4);le(out,a.channels()*2,2);le(out,16,2);
        out.write(new byte[]{'d','a','t','a'});le(out,n,4);
        byte[] buf=new byte[32768];
        for(int base=0;base<a.pcm().length;base+=buf.length/2){
            AudioEngine.interrupt();int len=Math.min(buf.length/2,a.pcm().length-base);
            for(int i=0;i<len;i++){
                double v=((double)a.pcm()[base+i]-b.pcm()[base+i])*gain*32768;
                int q=(int)Math.max(-32768,Math.min(32767,Math.rint(v)));buf[i*2]=(byte)q;buf[i*2+1]=(byte)(q>>>8);
            }
            out.write(buf,0,len*2);
        }
        out.flush();
    }
    private static void delete(File f){if(f!=null)f.delete();}
    @Override public void close(){delete(original);delete(restored);delete(residual);}
}
