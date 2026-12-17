package com.sonicworks.studio;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Arrays;

/**
 * Isolated 48 kHz research core. Not called by any production workflow.
 * The caller must supply a separately validated, immutable FFT-power dB profile.
 * No noise detection, loudness normalization, peak certification or auto acceptance here.
 */
final class HissSpectralCore {
    static final int N=2048,H=256,B=N/2+1,HALO=60;
    private static final int BLOCK=256;
    private static final double[] WINDOW=new double[N];
    private static final double[] HZ={0,500,850,1300,2000,3000,4600,8000,14000,18000,21000,24000};
    private static final double[] DEPTH={0,0,1.5,4.5,8,11,13,13,13,12,10,10};
    static {for(int i=0;i<N;i++)WINDOW[i]=.5-.5*Math.cos(2*Math.PI*i/N);}
    interface Profile {
        double db(double seconds,int bin);
        default void fill(double seconds,float[] row){for(int b=0;b<row.length;b++)row[b]=(float)db(seconds,b);}
    }
    record Result(float[] pcm,double maximumMaskDb){}
    private HissSpectralCore(){}
    private static void check()throws IOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Hiss trial cancelled");
    }
    static double depth(int bin){
        double f=bin*48000.0/N;
        for(int j=1;j<HZ.length;j++)if(f<=HZ[j])return DEPTH[j-1]+(DEPTH[j]-DEPTH[j-1])*(f-HZ[j-1])/(HZ[j]-HZ[j-1]);
        return DEPTH[DEPTH.length-1];
    }
    private static double db(double p){return 10*Math.log10(Math.max(1e-20,p));}
    private static double ss(double x){x=Math.max(0,Math.min(1,x));return x*x*(3-2*x);}
    // Exact saturated branches only; preserve the original nonlinear function for
    // every unsaturated cell. NaN handling is retained for defensive equivalence.
    static float reductionCell(double dep,double f,float local,float wide,double td,double ad){
        double protect=Math.max(td-1.8,ad-4);
        if((protect>=14.5||dep==0)&&!Double.isNaN(protect)&&!Float.isNaN(local)&&!Float.isNaN(wide))
            return (float)(dep*0.0);
        double localActivity=db(local)-f;
        if(localActivity>=14.5&&!Float.isNaN(wide)&&!Double.isNaN(protect))return (float)(dep*0.0);
        double activity=Math.max(Math.max(localActivity,db(wide)-f-1.3),protect);
        return (float)(dep*(1-ss((activity-1.5)/13)));
    }
    // scipy ndimage default half-sample symmetric extension, truncate=4.
    private static int reflect(int i,int n){while(i<0||i>=n)i=i<0?-i-1:2*n-i-1;return i;}
    private static double[] kernel(double sigma){
        int r=(int)(4*sigma+.5);double[] k=new double[2*r+1];double sum=0;
        for(int i=-r;i<=r;i++){k[i+r]=Math.exp(-.5*i*i/(sigma*sigma));sum+=k[i+r];}
        for(int i=0;i<k.length;i++)k[i]/=sum;return k;
    }
    static float[][] gaussian(float[][] src,double time,double freq)throws IOException{
        try(var timing=RestorationTrace.span("All Gaussian smoothing (profile and render)")){
        int rows=src.length,cols=src[0].length;
        float[][] tmp=new float[rows][cols],out=new float[rows][cols];
        double[] kt=kernel(time),kf=kernel(freq);int rt=kt.length/2,rf=kf.length/2;
        // Preserve the per-bin accumulation order while moving row reflection out
        // of the inner loop. Contiguous time-pass accesses also improve cache locality.
        GaussianWorkers.rows(rows,cols,(from,to)->{
        double[] accum=new double[cols];
        for(int t=from;t<to;t++){
            check();Arrays.fill(accum,0);
            for(int k=-rt;k<=rt;k++){
                double weight=kt[k+rt];float[] row=src[reflect(t+k,rows)];
                for(int b=0;b<cols;b++)accum[b]+=weight*row[b];
            }
            for(int b=0;b<cols;b++)tmp[t][b]=(float)accum[b];
        }
        });
        // Frequency pass uses contiguous row traversal, with each bin receiving
        // the same double additions in the same k order as the protected implementation.
        // Padded scratch uses identical half-sample reflection, including tiny matrices.
        GaussianWorkers.rows(rows,cols,(from,to)->{
        double[] accum=new double[cols];
        float[] padded=new float[cols+2*rf];
        for(int t=from;t<to;t++){
            check();float[] row=tmp[t],dest=out[t];
            System.arraycopy(row,0,padded,rf,cols);
            for(int b=0;b<rf;b++){
                padded[b]=row[reflect(b-rf,cols)];
                padded[rf+cols+b]=row[reflect(cols+b,cols)];
            }
            Arrays.fill(accum,0);
            for(int k=0;k<kf.length;k++){
                double weight=kf[k];
                for(int b=0;b<cols;b++)accum[b]+=weight*padded[b+k];
            }
            for(int b=0;b<cols;b++)dest[b]=(float)accum[b];
        }
        });
        return out;
        }
    }
    private static void fftFrame(float[] x,int ch,int c,int start,double[] re,double[] im){
        Arrays.fill(im,0);
        int frames=x.length/ch;
        for(int i=0;i<N;i++){int pos=start+i;re[i]=pos>=0&&pos<frames?x[pos*ch+c]*WINDOW[i]:0;}
        StudioDiagnostics.fft(re,im);
    }
    /** No mutations of input. Only a bounded frame block, halo, and one output PCM allocation. */
    static Result render(float[] source,int rate,int ch,double strength,Profile profile)throws IOException{
        return render(source,rate,ch,strength,profile,BLOCK);
    }
    // Alternate block sizes are available only for chunk-invariance tests.
    static Result render(float[] source,int rate,int ch,double strength,Profile profile,int block)throws IOException{
        return renderInternal(source,source,rate,ch,strength,profile,block,false);
    }
    /** Original Python smoothing policy; research only. Caller verifies alignment and profile identity. */
    static Result renderAstra(float[] maskSource,float[] source,int rate,int ch,double strength,Profile profile)throws IOException{
        return renderInternal(maskSource,source,rate,ch,strength,profile,BLOCK,true);
    }
    private static Result renderInternal(float[] maskSource,float[] source,int rate,int ch,double strength,Profile profile,int block,boolean astra)throws IOException{
        if(maskSource==null||source==null||maskSource.length!=source.length||rate!=48000||(ch!=1&&ch!=2)||source.length==0||source.length%ch!=0||
                !Double.isFinite(strength)||strength<0||strength>13||block<1||block>512)
            throw new IllegalArgumentException("Unsupported research input or strength");
        check();
        for(int i=0;i<source.length;i++){if((i&65535)==0)check();if(!Float.isFinite(source[i]))throw new IOException("Nonfinite input");}
        if(maskSource!=source)for(int i=0;i<maskSource.length;i++){if((i&65535)==0)check();if(!Float.isFinite(maskSource[i]))throw new IOException("Nonfinite mask source");}
        float[] out=source.clone();
        if(strength==0)return new Result(out,0);
        if(profile==null)throw new IllegalArgumentException("Validated profile required");
        int frames=source.length/ch;
        int total=(int)(((long)frames+H-1)/H)+N/H+1;
        double[] dep=new double[B];
        for(int b=0;b<B;b++)dep[b]=depth(b);
        double[][] ring=new double[ch][N],inverse=new double[Math.min(64,block)*ch][N];double max=0;
        // Only retain power rows needed by the next block. Rows are immutable after
        // construction; all Gaussian passes create independent temporary/output matrices.
        float[][] priorPower=null;int priorStart=0;
        for(int first=0;first<total;first+=block){
            check();
            int end=Math.min(total,first+block),a=Math.max(0,first-HALO),z=Math.min(total,end+HALO),rows=z-a;
            float[][] power=new float[rows][],floor=new float[rows][B];
            try(var timing=RestorationTrace.span("Render power FFT and profile rows")){
            final float[][] previous=priorPower;
            final int previousStart=priorStart;
            GaussianWorkers.rows(rows,B,(from,to)->{
                double[] re=new double[N],im=new double[N];
                for(int t=from;t<to;t++){
                    check();int start=(a+t)*H-N;
                    int old=a+t-previousStart;
                    if(previous!=null&&old>=0&&old<previous.length){
                        power[t]=previous[old];
                    }else{
                        power[t]=new float[B];
                        for(int c=0;c<ch;c++){
                            fftFrame(maskSource,ch,c,start,re,im);
                            for(int b=0;b<B;b++)power[t][b]+=(float)((re[b]*re[b]+im[b]*im[b])/ch);
                        }
                    }
                }
            });
            // Keep profile callbacks serial; callers are not required to be thread safe.
            for(int t=0;t<rows;t++){
                check();int start=(a+t)*H-N;
                profile.fill((start+N/2)/48000.0,floor[t]);
                for(float p:floor[t])if(!Float.isFinite(p)||p< -200||p>100)throw new IOException("Invalid external profile");
            }
            }
            int nextStart=Math.max(0,end-HALO);
            priorStart=nextStart;
            priorPower=end<total?Arrays.copyOfRange(power,nextStart-a,rows):null;
            float[][] local=gaussian(power,1.8,1.8),wide=gaussian(power,3.3,6),
                    tonal=gaussian(power,2.3,.6),attack=gaussian(power,.55,1.25);
            float[][] reduction=new float[rows][B],attackDb=new float[rows][B],tonalDb=new float[rows][B];
            try(var timing=RestorationTrace.span("Render nonlinear mask construction")){
            GaussianWorkers.rows(rows,B,(from,to)->{
                for(int t=from;t<to;t++){
                    check();
                    float[] a0=attack[reflect(t-2,rows)],a1=attack[reflect(t-1,rows)],
                            a2=attack[t],a3=attack[reflect(t+1,rows)],a4=attack[reflect(t+2,rows)];
                    float[] floorRow=floor[t],localRow=local[t],wideRow=wide[t],tonalRow=tonal[t],
                            reductionRow=reduction[t],tdRow=tonalDb[t],adRow=attackDb[t];
                    for(int b=0;b<B;b++){
                        double peak=Math.max(Math.max(Math.max(Math.max(Math.max(0.0,a0[b]),a1[b]),a2[b]),a3[b]),a4[b]);
                        double f=floorRow[b],td=db(tonalRow[b])-f,ad=db(peak)-f;
                        reductionRow[b]=reductionCell(dep[b],f,localRow[b],wideRow[b],td,ad);
                        tdRow[b]=(float)td;adRow[b]=(float)ad;
                    }
                }
            });
            }
            float[][] smoothed=gaussian(reduction,2.6,1.5);
            // Bounded block of gain rows, independent of FFT and serial overlap-add.
            // Keep the original per-bin double formula and per-frame maximum.
            int count=end-first,offset=first-a;
            double[][] gains=new double[count][B];
            double[] maxima=new double[count];
            try(var timing=RestorationTrace.span("Render residual gain conversion")){
                GaussianWorkers.rows(count,B,(from,to)->{
                    for(int i=from;i<to;i++){
                        check();int k=offset+i;double rowMax=0;
                        float[] smoothRow=smoothed[k],tdRow=tonalDb[k],adRow=attackDb[k];
                        double[] residual=gains[i];
                        for(int b=0;b<B;b++){
                            double raw=smoothRow[b]*(1-ss((tdRow[b]-10)/11))*(1-ss((adRow[b]-14)/11));
                            double cut=(astra?Math.max(0,raw):Math.min(dep[b],Math.max(0,raw)))*strength/13;
                            rowMax=Math.max(rowMax,cut);
                            residual[b]=cut==0?0:1-Math.pow(10,-cut/20);
                        }
                        maxima[i]=rowMax;
                    }
                });
            }
            // Transform independent frames in bounded tiles; keep overlap-add
            // strictly serial in the protected frame/channel/sample order.
            // One tile of inverse real samples is at most 2 MiB (stereo).
            for(int tile=first;tile<end;tile+=64){
                check();
                final int tileStart=tile,tileCount=Math.min(64,end-tile);
                final int gainOffset=tileStart-first;
                try(var timing=RestorationTrace.span("Residual forward and inverse FFT")){
                    GaussianWorkers.rows(tileCount,B,(from,to)->{
                        double[] im=new double[N];
                        for(int j=from;j<to;j++){
                            check();int start=(tileStart+j)*H-N;
                            double[] residual=gains[gainOffset+j];
                            for(int c=0;c<ch;c++){
                                double[] re=inverse[j*ch+c];
                                fftFrame(source,ch,c,start,re,im);
                                for(int k=0;k<N;k++){double gain=residual[Math.min(k,N-k)];re[k]*=gain;im[k]*=-gain;}
                                StudioDiagnostics.fft(re,im);
                            }
                        }
                    });
                }
                try(var timing=RestorationTrace.span("Residual serial overlap-add")){
                    for(int j=0;j<tileCount;j++){
                        check();int start=(tileStart+j)*H-N;
                        max=Math.max(max,maxima[gainOffset+j]);
                        for(int c=0;c<ch;c++){
                            double[] re=inverse[j*ch+c];
                            for(int i=0;i<N;i++){
                                int pos=start+i;
                                if(pos>=0&&pos<frames)ring[c][pos&(N-1)]+=re[i]*WINDOW[i]/(N*.375*(N/H));
                            }
                        }
                        for(int pos=Math.max(0,start);pos<Math.min(frames,start+H);pos++){
                            int slot=pos&(N-1);
                            for(int c=0;c<ch;c++){
                                double v=source[pos*ch+c]-ring[c][slot];ring[c][slot]=0;
                                if(!Double.isFinite(v)||Math.abs(v)>1)throw new IOException("Candidate exceeds sample rails");
                                out[pos*ch+c]=(float)v;
                            }
                        }
                    }
                }
            }
        }
        return new Result(out,max);
    }
}
