package com.sonicworks.studio;
import java.io.IOException;
import static com.sonicworks.studio.AudioEngine.*;
/** Gain-aligned residual monitor; never substitutes for the selected master. */
final class DeltaMonitor {
    record Result(Audio audio,double sourceGain,double residualRms,double previewGain){}
    // The alternate is read twice in bounded blocks. Preserve the original scalar
    // accumulation order, double residual RMS, float conversion and dual peak safety.
    static Result createStored(AlternateStorage stored,Audio other,boolean storedIsSource,int start,double requestedDb)throws IOException{
        int ch=other.channels(),rate=other.rate(),frames=storedIsSource?other.frames():stored.frames();
        int sourceFrames=storedIsSource?stored.frames():other.frames();
        if(stored.rate()!=rate||stored.channels()!=ch||start<0||(long)start+frames>sourceFrames)throw new IOException("Delta source/master alignment mismatch");
        stored.verifyRead();int blockFrames=8192;float[] block=new float[blockFrames*ch];double xx=0,xy=0;
        for(int pos=0;pos<frames;pos+=blockFrames){
            int n=Math.min(blockFrames,frames-pos);stored.readFrames(pos+(storedIsSource?start:0),n,block);
            for(int i=0;i<n*ch;i++){double x=storedIsSource?block[i]:other.pcm()[(start+pos)*ch+i],y=storedIsSource?other.pcm()[pos*ch+i]:block[i];xx+=x*x;xy+=x*y;}
        }
        double gain=xx>1e-20?clamp(xy/xx,0,16):0;long samples=(long)frames*ch;
        if(availableHeap()<samples*4+32L*1024*1024)throw new IOException("Not enough memory for full-length delta residual");
        float[] out=new float[(int)samples];double sum=0,peak=0;
        for(int pos=0;pos<frames;pos+=blockFrames){
            int n=Math.min(blockFrames,frames-pos);stored.readFrames(pos+(storedIsSource?start:0),n,block);
            for(int i=0;i<n*ch;i++){double x=storedIsSource?block[i]:other.pcm()[(start+pos)*ch+i],y=storedIsSource?other.pcm()[pos*ch+i]:block[i];double v=y-x*gain;out[pos*ch+i]=(float)v;sum+=v*v;peak=Math.max(peak,Math.abs(v));}
        }
        stored.verifyRead();Audio result=new Audio(out,rate,ch);double ip=Math.max(estimatedPeak(result,peak),amp(ExportGuard.peak(result)));
        return new Result(result,gain,db(Math.sqrt(sum/Math.max(1,samples))),Math.min(amp(clamp(requestedDb,0,24)),amp(-1.2)/Math.max(1e-20,ip)));
    }
    static Result create(Audio source,Audio master,int start)throws IOException{return create(source,master,start,0);}
    static Result create(Audio source,Audio master,int start,double requestedDb)throws IOException{
        if(source.rate()!=master.rate()||source.channels()!=master.channels()||start<0||start+master.frames()>source.frames())throw new IOException("Delta source/master alignment mismatch");
        int offset=start*source.channels(),n=master.pcm().length;double xx=0,xy=0;
        for(int i=0;i<n;i++){if((i&65535)==0)interrupt();double x=source.pcm()[offset+i],y=master.pcm()[i];xx+=x*x;xy+=x*y;}
        // Least-squares scalar removes constant gain differences; no time shifting or filtering.
        double gain=xx>1e-20?clamp(xy/xx,0,16):0;
        Runtime runtime=Runtime.getRuntime();long free=runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory());
        if(free<(long)n*4+32L*1024*1024)throw new IOException("Not enough memory for full-length delta preview");
        float[] out=new float[n];double sum=0,peak=0;
        for(int i=0;i<n;i++){if((i&65535)==0)interrupt();double v=master.pcm()[i]-source.pcm()[offset+i]*gain;out[i]=(float)v;sum+=v*v;peak=Math.max(peak,Math.abs(v));}
        // Monitor-only bounded amplification, with independent peak estimate and dither margin.
        Audio result=new Audio(out,master.rate(),master.channels());double ip=Math.max(estimatedPeak(result,peak),amp(ExportGuard.peak(result)));
        return new Result(result,gain,db(Math.sqrt(sum/Math.max(1,n))),Math.min(amp(clamp(requestedDb,0,24)),amp(-1.2)/Math.max(1e-20,ip)));
    }
}
