package com.sonicworks.studio;

import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Full-track level/section statistics and stratified windowed FFT spectral estimates. */
public final class StudioDiagnostics {
    public static final double[] EDGES={20,60,120,250,500,1000,2000,4000,8000,16000,24000};
    public record Scan(double[] bands,double[] sections,double crest,double stereoSide,double balance,double lowMonoCorrelation,double bandLimitedShare,double hum50,double hum60,int fftWindows) {
        public String summary(){
            return String.format(Locale.US,"Crest factor %.1f dB • L/R energy balance %+.2f dB\nSide/mid energy ratio %+.1f dB • low-frequency L/R correlation %.3f\n3-second RMS spread %.1f dB (relative 30 dB gate; not loudness range)\n300–3500 Hz share %.1f%% of measured 20 Hz–24 kHz energy (limited by Nyquist)\n50/60 Hz narrow-line contrast %.1f / %.1f dB (not proof of hum)\nSpectrum: %d distributed FFT windows",crest,balance,stereoSide,lowMonoCorrelation,spread(sections),bandLimitedShare*100,hum50,hum60,fftWindows);
        }
    }
    static double spread(double[] a){
        double hi=-300;
        for(double v:a)if(Double.isFinite(v)&&v>-299)hi=Math.max(hi,v);
        if(hi<=-299)return 0;
        double lo=hi,gate=hi-30;
        for(double v:a)if(Double.isFinite(v)&&v>=gate&&v>-299)lo=Math.min(lo,v);
        return hi-lo;
    }
    // Immutable, bounded plans for common FFT sizes. The recurrence is exactly the
    // original butterfly recurrence, evaluated once per size rather than once per group.
    private static final FftPlan[] FFT_PLANS=new FftPlan[5]; // 2048..32768, ~1.25 MiB maximum
    private static final class FftPlan {
        final int[] reverse;
        final double[] wr,wi;
        FftPlan(int n){
            reverse=new int[n];wr=new double[n-1];wi=new double[n-1];
            int shift=32-Integer.numberOfTrailingZeros(n);
            for(int i=0;i<n;i++)reverse[i]=Integer.reverse(i)>>>shift;
            for(int len=2;len<=n;len<<=1){
                int half=len/2,offset=half-1;
                double ang=-2*Math.PI/len,wr0=Math.cos(ang),wi0=Math.sin(ang),r=1,j=0;
                for(int k=0;k<half;k++){wr[offset+k]=r;wi[offset+k]=j;double w=r*wr0-j*wi0;j=r*wi0+j*wr0;r=w;}
            }
        }
        void apply(double[] re,double[] im){
            int n=re.length;
            for(int i=1;i<n;i++){int j=reverse[i];if(i<j){double x=re[i];re[i]=re[j];re[j]=x;x=im[i];im[i]=im[j];im[j]=x;}}
            for(int len=2;len<=n;len<<=1){
                int half=len/2,offset=half-1;
                for(int i=0;i<n;i+=len)for(int k=0;k<half;k++){
                    int u=i+k,v=u+half;double r=wr[offset+k],j=wi[offset+k];
                    double rr=r*re[v]-j*im[v],ii=r*im[v]+j*re[v];re[v]=re[u]-rr;im[v]=im[u]-ii;re[u]+=rr;im[u]+=ii;
                }
            }
        }
    }
    private static synchronized FftPlan fftPlan(int n){
        if(n<2048||n>32768||(n&(n-1))!=0)return null;
        int slot=Integer.numberOfTrailingZeros(n)-11;
        if(FFT_PLANS[slot]==null){
            try{FFT_PLANS[slot]=new FftPlan(n);}catch(OutOfMemoryError ignored){return null;}
        }
        return FFT_PLANS[slot];
    }
    static void fft(double[] re,double[] im){
        FftPlan p=fftPlan(re.length);
        if(p==null)fftUncached(re,im);else p.apply(re,im);
    }
    // Original implementation retained as fallback and exact regression oracle.
    static void fftUncached(double[] re,double[] im){
        int n=re.length;
        for(int i=1,j=0;i<n;i++){int b=n>>1;for(; (j&b)!=0;b>>=1)j^=b;j^=b;if(i<j){double x=re[i];re[i]=re[j];re[j]=x;x=im[i];im[i]=im[j];im[j]=x;}}
        for(int len=2;len<=n;len<<=1){double ang=-2*Math.PI/len,wr0=Math.cos(ang),wi0=Math.sin(ang);
            for(int i=0;i<n;i+=len){double wr=1,wi=0;for(int k=0;k<len/2;k++){int u=i+k,v=u+len/2;double rr=wr*re[v]-wi*im[v],ii=wr*im[v]+wi*re[v];re[v]=re[u]-rr;im[v]=im[u]-ii;re[u]+=rr;im[u]+=ii;double w=wr*wr0-wi*wi0;wi=wr*wi0+wi*wr0;wr=w;}}}
    }
    private static double lineContrast(double[] p,int rate,int n,double f){
        int k=(int)Math.round(f*n/rate);if(k<2||k+4>=p.length)return 0;
        double central=p[k-1]+p[k]+p[k+1],other=(p[k-4]+p[k-3]+p[k+3]+p[k+4])*.75;
        if(central<1e-15)return 0;return clamp(10*Math.log10(central/Math.max(1e-15,other)),0,60);
    }
    record Spectrum(double[] bands,double voice,double hum50,double hum60,int windows){}
    interface WindowReader{void read(long start,int length,float[] out)throws IOException;}
    static Spectrum spectrum(int rate,int ch,long frames,WindowReader reader)throws IOException{
        int n=8192;while(n<rate/4&&n<65536)n<<=1;
        int windows=(int)Math.min(96,Math.max(1,(frames+n-1)/n));
        float[] pcm=new float[n*ch];
        double[] re=new double[n],im=new double[n],power=new double[n/2+1],window=new double[n];
        for(int i=0;i<n;i++)window[i]=.5-.5*Math.cos(2*Math.PI*i/(n-1));
        for(int w=0;w<windows;w++){
            interrupt();long start=windows==1?0:(long)w*Math.max(0,frames-n)/(windows-1);
            int length=(int)Math.min(n,frames-start);reader.read(start,length,pcm);
            for(int c=0;c<ch;c++){
                Arrays.fill(im,0);for(int i=0;i<n;i++)re[i]=i<length?pcm[i*ch+c]*window[i]:0;
                fft(re,im);for(int k=0;k<power.length;k++)power[k]+=re[k]*re[k]+im[k]*im[k];
            }
        }
        double[] bands=new double[EDGES.length-1];double total=0,voice=0;int bin=0;
        for(int k=1;k<power.length;k++){
            double hz=k*(double)rate/n;if(hz<20||hz>=EDGES[EDGES.length-1])continue;
            while(bin<bands.length-1&&hz>=EDGES[bin+1])bin++;
            bands[bin]+=power[k];total+=power[k];if(hz>=300&&hz<=3500)voice+=power[k];
        }
        for(int i=0;i<bands.length;i++)bands[i]=total>0?bands[i]/total:0;
        return new Spectrum(bands,total>0?voice/total:0,lineContrast(power,rate,n,50),lineContrast(power,rate,n,60),windows);
    }
    /** Identical spectrum bands without unrelated full-track section/stereo statistics. */
    static double[] spectralBands(Audio a)throws IOException{
        int ch=a.channels();
        return spectrum(a.rate(),ch,a.frames(),(start,len,out)->System.arraycopy(a.pcm(),(int)start*ch,out,0,len*ch)).bands();
    }
    public static Scan scan(Audio a)throws IOException{
        int rate=a.rate(),ch=a.channels(),frames=a.frames();
        Spectrum spec=spectrum(rate,ch,frames,(start,len,out)->System.arraycopy(a.pcm(),(int)start*ch,out,0,len*ch));
        double[] sections=new double[(frames+3*rate-1)/(3*rate)];
        double l2=0,r2=0,mid=0,side=0,lfL=0,lfR=0,ll=0,rr=0,lr=0,sum=0,peak=0,chunk=0;int count=0,idx=0;
        double alpha=1-Math.exp(-2*Math.PI*120/rate);
        for(int i=0;i<frames;i++){
            if((i&16383)==0)interrupt();double l=a.pcm()[i*ch],r=ch==2?a.pcm()[i*ch+1]:l;
            l2+=l*l;r2+=r*r;mid+=(l+r)*(l+r);side+=(l-r)*(l-r);
            lfL+=alpha*(l-lfL);lfR+=alpha*(r-lfR);ll+=lfL*lfL;rr+=lfR*lfR;lr+=lfL*lfR;
            double p=(l*l+r*r)*.5;sum+=p;chunk+=p;count++;peak=Math.max(peak,Math.max(Math.abs(l),Math.abs(r)));
            if(count==3*rate||i==frames-1){sections[idx++]=db(Math.sqrt(chunk/count));chunk=0;count=0;}
        }
        double rms=db(Math.sqrt(sum/Math.max(1,frames)));
        return new Scan(spec.bands(),sections,peak>0?db(peak)-rms:0,db(Math.sqrt(side/Math.max(1e-20,mid))),l2+r2>1e-15?10*Math.log10(Math.max(1e-20,l2)/Math.max(1e-20,r2)):0,ll*rr>1e-20?lr/Math.sqrt(ll*rr):0,spec.voice(),spec.hum50(),spec.hum60(),spec.windows());
    }
    /** Broad reference suggestions, anchored to mid band, with no gain or target matching. */
    public static double[] referenceShelves(Scan source,Scan ref){
        double[] s=source.bands(),r=ref.bands();
        double sm=s[4]+s[5]+s[6],rm=r[4]+r[5]+r[6];
        double[] out=new double[2];
        if(sm<.005||rm<.005)return out;
        double sl=s[0]+s[1]+s[2],rl=r[0]+r[1]+r[2],sh=s[7]+s[8],rh=r[7]+r[8];
        if(sl>.005&&rl>.005)out[0]=clamp(5*Math.log10((rl/rm)/(sl/sm)),-2,2);
        if(sh>.005&&rh>.005)out[1]=clamp(5*Math.log10((rh/rm)/(sh/sm)),-2,2);
        return out;
    }
    /** Explicit user-selected hum notch. No automatic claim that the tone is noise. */
    public static void hum(Audio a,int hz,double strength)throws IOException{
        if((hz!=50&&hz!=60)||strength<=0)return;
        int ch=a.channels(),rate=a.rate();Biquad[][] filters=new Biquad[ch][3];
        for(int c=0;c<ch;c++)for(int k=0;k<3;k++){
            double w=2*Math.PI*hz*(k+1)/rate,al=Math.sin(w)/(2*35),cos=Math.cos(w);
            filters[c][k]=new Biquad(1,-2*cos,1,1+al,-2*cos,1-al);
        }
        double mix=clamp(strength,0,1)*.85;
        for(int i=0;i<a.frames();i++){
            if((i&16383)==0)interrupt();for(int c=0;c<ch;c++){int j=i*ch+c;double dry=a.pcm()[j],wet=dry;for(Biquad f:filters[c])wet=f.tick(wet);a.pcm()[j]=(float)(dry+(wet-dry)*mix);}
        }
    }
}
