package com.sonicworks.studio.dsr;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Arrays;

/**
 * Research port of DSR01_research.py recon() (source SHA-256
 * b67ac57b2d2b4a87e688ed7408be41a632cb3def4248207164b6e14db188cd49).
 * Reconstruction-only E, pre-delivery gain; NOT C, D, G or H, NOT production mastering.
 * Whole-source quiet profile, exact frame grid, 256-frame processing with 16-frame
 * halos, nearest medians, reflect Gaussian smoothing and Float32 overlap/add retained.
 * Double FFT with explicit Float32 spectral boundary: numerical parity, not bit identity.
 */
public final class Dsr01Reconstruction {
    static final int N=4096, H=1024, B=N/2+1, PAD=N/2, BLOCK=256, HALO=16;
    static final float[] W=new float[N],W2=new float[N];
    static {for(int j=0;j<N;j++){W[j]=(float)Math.sqrt(.5-.5*Math.cos(2*Math.PI*j/N));W2[j]=W[j]*W[j];}}
    public interface Source {
        int frames();
        /** Read interleaved stereo, exactly count frames, at source position. */
        void read(int start,int count,float[] dest,int offset)throws IOException;
    }
    public interface Sink {
        /** Sequential interleaved stereo writes, exactly count frames. */
        void write(int start,int count,float[] data)throws IOException;
    }
    public record Report(int frames,int stftFrames,int sampledFrames,int quietFrames,double quietThreshold,int maxBlockFrames,int profileBytes) {}
    private Dsr01Reconstruction(){}
    static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("DSR cancelled");}
    private static int clamp(int x,int n){return Math.max(0,Math.min(n-1,x));}
    private static float clip(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
    private static int reflect(int x,int n){if(n==1)return 0;while(x<0||x>=n)x=x<0?-x-1:2*n-x-1;return x;}
    private static double quantile(float[] a,int n,double q){
        if(n<1)throw new IllegalArgumentException("Empty quantile");Arrays.sort(a,0,n);double z=(n-1)*q;int i=(int)z,j=Math.min(n-1,i+1);double f=z-i;
        // NumPy Float32 difference, linear interpolation in Float64 then Float32 cast.
        float diff=a[j]-a[i];return f>=.5?a[j]-diff*(1-f):a[i]+diff*f;
    }
    static double[] gaussianWeights(double sigma){
        int radius=(int)(4*sigma+.5);double[] w=new double[2*radius+1];double sum=0;
        for(int i=-radius;i<=radius;i++){double v=Math.exp(-.5*i*i/(sigma*sigma));w[i+radius]=v;sum+=v;}
        for(int i=0;i<w.length;i++)w[i]/=sum;return w;
    }
    static float[] gaussian1(float[] x,double sigma){
        double[] w=gaussianWeights(sigma);int r=w.length/2;float[] y=new float[x.length];
        for(int j=0;j<x.length;j++){double v=0;for(int k=-r;k<=r;k++)v+=x[reflect(j+k,x.length)]*w[k+r];y[j]=(float)v;}return y;
    }
    static float[][] gaussian2(float[][] x,double time,double freq)throws IOException{
        int n=x.length,b=x[0].length;float[][] tmp=new float[n][b],out=new float[n][b];
        double[] w=gaussianWeights(time);int r=w.length/2;
        for(int a=0;a<n;a++){check();for(int j=0;j<b;j++){double z=0;for(int k=-r;k<=r;k++)z+=x[reflect(a+k,n)][j]*w[k+r];tmp[a][j]=(float)z;}}
        for(int a=0;a<n;a++){check();out[a]=gaussian1(tmp[a],freq);}return out;
    }
    private static float median(float[] work,int size){
        // Small fixed kernels, insertion sort; includes replicated edge samples.
        for(int j=1;j<size;j++){float v=work[j];int k=j;while(k>0&&work[k-1]>v){work[k]=work[k-1];k--;}work[k]=v;}
        return work[size/2];
    }
    /** Radix-2 complex FFT. Inverse normalised once, Float32 at the same I/O boundaries. */
    static final class Fourier {
        final double[] cos=new double[N/2],sin=new double[N/2],re=new double[N],im=new double[N];
        final int[] rev=new int[N];
        Fourier(){for(int i=0;i<N/2;i++){double a=-2*Math.PI*i/N;cos[i]=Math.cos(a);sin[i]=Math.sin(a);}for(int i=0;i<N;i++)rev[i]=Integer.reverse(i)>>>20;}
        void fft(boolean inverse){
            for(int i=0;i<N;i++){int j=rev[i];if(j>i){double a=re[i];re[i]=re[j];re[j]=a;a=im[i];im[i]=im[j];im[j]=a;}}
            for(int m=2;m<=N;m*=2){int half=m/2,stride=N/m;
                for(int a=0;a<N;a+=m)for(int j=0;j<half;j++){
                    int u=a+j,v=u+half,k=j*stride;
                    double c=cos[k],s=inverse?-sin[k]:sin[k],rr=re[v]*c-im[v]*s,ii=re[v]*s+im[v]*c;
                    re[v]=re[u]-rr;im[v]=im[u]-ii;re[u]+=rr;im[u]+=ii;
                }
            }
            if(inverse){for(int i=0;i<N;i++){re[i]/=N;im[i]/=N;}}
        }
        void forward(float[] frame,int c,float[] r,float[] q){
            for(int i=0;i<N;i++){float v=frame[2*i+c]*W[i];re[i]=v;im[i]=0;}
            fft(false);
            for(int i=0;i<B;i++){r[i]=(float)re[i];q[i]=(float)im[i];}
        }
        void inverse(float[] r,float[] q,float[] gain,float[] frame,int c){
            re[0]=r[0]*gain[0];im[0]=0;re[N/2]=r[B-1]*gain[B-1];im[N/2]=0;
            for(int i=1;i<N/2;i++){float x=r[i]*gain[i],y=q[i]*gain[i];re[i]=x;im[i]=y;re[N-i]=x;im[N-i]=-y;}
            fft(true);
            for(int i=0;i<N;i++)frame[2*i+c]=(float)re[i]*W[i];
        }
    }
    /**
     * One frame of centred zero-padded source. Actual off-file frames are zero;
     * input is never resampled, scaled or altered. Offset is float index.
     */
    static void frame(Source src,int index,float[] buf)throws IOException{
        Arrays.fill(buf,0);int origin=index*H-PAD;
        int start=Math.max(0,origin),end=Math.min(src.frames(),origin+N);
        if(end>start)src.read(start,end-start,buf,(start-origin)*2);
        for(int i=0;i<2*N;i++)if(!Float.isFinite(buf[i]))throw new IOException("Nonfinite source sample");
    }
    static void power(float[] ar,float[] ai,float[] br,float[] bi,float[] p){
        for(int j=0;j<B;j++){
            float ma=(float)Math.hypot(ar[j],ai[j]),mb=(float)Math.hypot(br[j],bi[j]);
            p[j]=(ma*ma+mb*mb)*.5f;
        }
    }
    /** Preserve sample summation order of overlap/add, but keep only N live frames. */
    static final class Overlap {
        final float[] slots=new float[N*2],norm=new float[N],emit=new float[H*2];
        int next,output;final int frames;final Sink sink;
        Overlap(int frames,Sink sink){this.frames=frames;this.sink=sink;}
        void add(int start,float[] raw)throws IOException{
            if(start!=next)throw new IOException("Nonsequential STFT frame");
            for(int j=0;j<N;j++){int k=(start+j)&(N-1);slots[2*k]+=raw[2*j];slots[2*k+1]+=raw[2*j+1];norm[k]+=W2[j];}
            flush(start+H);
        }
        void flush(int end)throws IOException{
            while(next<end){int count=0;
                for(int a=next;a<Math.min(end,next+H);a++){
                    int i=a&(N-1);
                    if(a>=PAD&&a<PAD+frames){float w=norm[i];if(!(w>0))throw new IOException("Invalid overlap normalisation");emit[2*count]=slots[2*i]/w;emit[2*count+1]=slots[2*i+1]/w;
                        if(!Float.isFinite(emit[2*count])||!Float.isFinite(emit[2*count+1]))throw new IOException("Nonfinite result");count++;}
                    slots[2*i]=slots[2*i+1]=norm[i]=0;
                }
                if(count>0){sink.write(output,count,emit);output+=count;}
                next=Math.min(end,next+H);
            }
        }
    }
    public static Report render(Source source,Sink sink,int rate)throws IOException{
        int frames=source.frames();
        // Research storage admission; not a DSP limitation.
        if(rate<8000||rate>96000||frames<1||frames>15_000_000)throw new IOException("Unsupported DSR research source");
        int count=(frames+PAD+H-1)/H,selected=(count+3)/4;
        Fourier fft=new Fourier();float[] data=new float[2*N],a=new float[B],b=new float[B],c=new float[B],d=new float[B];
        float[][] profile=new float[selected][B];float[] energy=new float[selected];
        for(int s=0;s<selected;s++){check();frame(source,s*4,data);
            fft.forward(data,0,a,b);fft.forward(data,1,c,d);power(a,b,c,d,profile[s]);
            double v=0;for(int j=0;j<N;j++){float l=data[2*j]*W[j],r=data[2*j+1]*W[j];v+=(double)(l*l)+(r*r);}energy[s]=(float)(v/(2*N));
        }
        double threshold=quantile(energy.clone(),selected,.18);int quiet=0;
        for(float v:energy)if(v<=threshold)quiet++;
        float[] noise=new float[B],values=new float[quiet];for(int j=0;j<B;j++){check();int t=0;for(int i=0;i<selected;i++)if(energy[i]<=threshold)values[t++]=profile[i][j];noise[j]=(float)quantile(values,quiet,.25);}
        int profileBytes=selected*B*4;profile=null;noise=gaussian1(noise,2);
        float[] high=new float[B],low=new float[B];
        for(int j=0;j<B;j++){double f=j*(double)rate/N;high[j]=(float)Math.max(0,Math.min(1,(f-3000)/6500));low[j]=(float)Math.max(0,Math.min(1,(f-180)/500));}
        Overlap ola=new Overlap(frames,sink);float[] work=new float[15],rendered=new float[N*2];int maximum=0;
        for(int k=0;k<count;k+=BLOCK){
            check();int lo=Math.max(0,k-HALO),hi=Math.min(count,k+BLOCK+HALO),n=hi-lo;maximum=Math.max(n,maximum);
            float[][] ar=new float[n][B],ai=new float[n][B],br=new float[n][B],bi=new float[n][B],p=new float[n][B],mag=new float[n][B],g=new float[n][B];
            for(int t=0;t<n;t++){check();frame(source,lo+t,data);fft.forward(data,0,ar[t],ai[t]);fft.forward(data,1,br[t],bi[t]);power(ar[t],ai[t],br[t],bi[t],p[t]);for(int j=0;j<B;j++)mag[t][j]=(float)Math.sqrt(p[t][j]+1e-12f);}
            for(int t=0;t<n;t++){check();for(int j=0;j<B;j++){
                for(int m=0;m<13;m++)work[m]=mag[clamp(t+m-6,n)][j];float hm=median(work,13);
                for(int m=0;m<15;m++)work[m]=mag[t][clamp(j+m-7,B)];float pm=median(work,15);
                float hh=hm*hm,pp=pm*pm,harmonic=hh/(hh+pp+1e-12f),transientPart=1-harmonic;
                float ratio=clip(noise[j]/(p[t][j]+1e-12f),0,1),flux=t==0?0:clip((mag[t][j]-mag[t-1][j])/(mag[t][j]+1e-6f),0,1);
                float confidence=clip((harmonic-.55f)/.45f,0,1),smoothratio=clip(hm/(mag[t][j]+1e-6f),.6f,1.4f);
                float gain=1-(.20f+.48f*high[j])*low[j]*ratio*(.65f+.35f*harmonic);
                gain*=1+.30f*confidence*(smoothratio-1)*low[j];gain*=1+.12f*transientPart*flux*low[j];g[t][j]=gain;
            }}
            float[][] sm=gaussian2(g,.55,.65);
            for(int t=k;t<Math.min(k+BLOCK,count);t++){check();int q=t-lo;for(int j=0;j<B;j++)sm[q][j]=clip(sm[q][j],.32f,1.23f);
                fft.inverse(ar[q],ai[q],sm[q],rendered,0);fft.inverse(br[q],bi[q],sm[q],rendered,1);ola.add(t*H,rendered);}
        }
        ola.flush(PAD+frames);if(ola.output!=frames)throw new IOException("DSR frame count mismatch");
        return new Report(frames,count,selected,quiet,threshold,maximum,profileBytes);
    }
}
