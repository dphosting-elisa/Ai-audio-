package com.sonicworks.studio.dsr;

import java.io.IOException;
import java.util.Arrays;
import static com.sonicworks.studio.dsr.Dsr01Reconstruction.N;
import static com.sonicworks.studio.dsr.Dsr01Reconstruction.H;
import static com.sonicworks.studio.dsr.Dsr01Reconstruction.B;
import static com.sonicworks.studio.dsr.Dsr01Reconstruction.PAD;

/**
 * Historical DSR01 dehiss() only, or the second step of C after E.
 * This is not Studio's existing dehiss. Source SHA-256
 * b67ac57b2d2b4a87e688ed7408be41a632cb3def4248207164b6e14db188cd49.
 * Preserve scipy.signal.stft/istft Hann grid and spectrum scaling;
 * original p orientation is [frequency,time], not [time,frequency].
 * Bounded-memory quiet profile and chunked masks with exact Gaussian halos.
 */
public final class Dsr01Dehiss {
    private static final int BLOCK=256, HALO=16;
    private static final float[] WIN=new float[N],WIN2=new float[N];
    private static final int[][] BANDS={{3000,5000},{5000,8000},{8000,12000},{12000,16000},{16000,20000}};
    static {for(int j=0;j<N;j++){WIN[j]=(float)(.5-.5*Math.cos(2*Math.PI*j/N));WIN2[j]=WIN[j]*WIN[j];}}
    public record Report(int frames,int stftFrames,int quietFrames,int maxBlockFrames,int profileBytes,double[] quietBandReductionsDb){}
    private Dsr01Dehiss(){}
    private static int reflect(int x,int n){if(n==1)return 0;while(x<0||x>=n)x=x<0?-x-1:2*n-1-x;return x;}
    private static float clip(float a,float lo,float hi){return Math.max(lo,Math.min(hi,a));}
    private static double quantile(float[] a,double q){
        Arrays.sort(a);double z=(a.length-1)*q;int i=(int)z,j=Math.min(a.length-1,i+1);double f=z-i;
        float diff=a[j]-a[i];return f>=.5?a[j]-diff*(1-f):a[i]+diff*f;
    }
    private static float median(float[] a){
        Arrays.sort(a);int j=a.length/2;return (a.length&1)==1?a[j]:(a[j-1]+a[j])*.5f;
    }
    private static void forward(Dsr01Reconstruction.Fourier fft,float[] frame,int c,float[] r,float[] q){
        for(int j=0;j<N;j++){fft.re[j]=frame[2*j+c]*WIN[j];fft.im[j]=0;}
        fft.fft(false);
        for(int j=0;j<B;j++){r[j]=(float)fft.re[j]/2048f;q[j]=(float)fft.im[j]/2048f;}
    }
    private static void inverse(Dsr01Reconstruction.Fourier fft,float[] r,float[] q,float[] gain,float[] frame,int c){
        fft.re[0]=r[0]*gain[0];fft.im[0]=0;fft.re[N/2]=r[B-1]*gain[B-1];fft.im[N/2]=0;
        for(int i=1;i<N/2;i++){float x=r[i]*gain[i],y=q[i]*gain[i];fft.re[i]=x;fft.im[i]=y;fft.re[N-i]=x;fft.im[N-i]=-y;}
        fft.fft(true);
        for(int i=0;i<N;i++){float v=(float)fft.re[i]*2048f;frame[2*i+c]=v*WIN[i];}
    }
    private static void powerFrame(Dsr01Reconstruction.Source src,int index,float[] frame,Dsr01Reconstruction.Fourier fft,
                                    float[] ar,float[] ai,float[] br,float[] bi,float[] p)throws IOException{
        Dsr01Reconstruction.frame(src,index,frame);
        forward(fft,frame,0,ar,ai);forward(fft,frame,1,br,bi);
        Dsr01Reconstruction.power(ar,ai,br,bi,p);
    }
    private static float sumBand(float[] p,double[] f,int lo,int hi){
        float v=0;for(int j=0;j<B;j++)if(f[j]>=lo&&f[j]<hi)v+=p[j];return v;
    }
    // scipy gaussian_filter applies axes in original order: frequency, then time.
    private static float[][] smoothPower(float[][] p,double fsigma,double tsigma)throws IOException{
        int n=p.length;float[][] tmp=new float[n][B],out=new float[n][B];double[] fw=Dsr01Reconstruction.gaussianWeights(fsigma),tw=Dsr01Reconstruction.gaussianWeights(tsigma);
        int fr=fw.length/2,tr=tw.length/2;
        for(int i=0;i<n;i++){Dsr01Reconstruction.check();for(int j=0;j<B;j++){
            double v=0;for(int k=-fr;k<=fr;k++)v+=p[i][reflect(j+k,B)]*fw[k+fr];tmp[i][j]=(float)v;
        }}
        for(int i=0;i<n;i++){Dsr01Reconstruction.check();for(int j=0;j<B;j++){
            double v=0;for(int k=-tr;k<=tr;k++)v+=tmp[reflect(i+k,n)][j]*tw[k+tr];out[i][j]=(float)v;
        }}return out;
    }
    /** Original fade promotes gains to Float64 before the final two-axis smoothing. */
    private static float[][] smoothGain(double[][] p)throws IOException{
        int n=p.length;double[][] tmp=new double[n][B];float[][] out=new float[n][B];
        double[] fw=Dsr01Reconstruction.gaussianWeights(.8),tw=Dsr01Reconstruction.gaussianWeights(1);
        int fr=fw.length/2,tr=tw.length/2;
        for(int i=0;i<n;i++){Dsr01Reconstruction.check();for(int j=0;j<B;j++){
            double v=0;for(int k=-fr;k<=fr;k++)v+=p[i][reflect(j+k,B)]*fw[k+fr];tmp[i][j]=v;
        }}
        for(int i=0;i<n;i++){Dsr01Reconstruction.check();for(int j=0;j<B;j++){
            double v=0;for(int k=-tr;k<=tr;k++)v+=tmp[reflect(i+k,n)][j]*tw[k+tr];out[i][j]=(float)v;
        }}return out;
    }
    private static final class Overlap {
        final float[] slots=new float[N*2],norm=new float[N],emit=new float[H*2];
        final int frames;final Dsr01Reconstruction.Sink sink;int next,out;
        Overlap(int frames,Dsr01Reconstruction.Sink sink){this.frames=frames;this.sink=sink;}
        void add(int start,float[] data)throws IOException{
            if(start!=next)throw new IOException("Nonsequential dehiss frame");
            for(int j=0;j<N;j++){int i=(start+j)&(N-1);slots[2*i]+=data[2*j];slots[2*i+1]+=data[2*j+1];norm[i]+=WIN2[j];}
            flush(start+H);
        }
        void flush(int end)throws IOException{
            while(next<end){int count=0,until=Math.min(end,next+H);
                for(int a=next;a<until;a++){int i=a&(N-1);
                    if(a>=PAD&&a<PAD+frames){float w=norm[i];if(!(w>1e-10f))throw new IOException("Invalid Hann normalisation");emit[2*count]=slots[2*i]/w;emit[2*count+1]=slots[2*i+1]/w;
                        if(!Float.isFinite(emit[2*count])||!Float.isFinite(emit[2*count+1]))throw new IOException("Nonfinite dehiss output");count++;}
                    slots[2*i]=slots[2*i+1]=norm[i]=0;
                }
                if(count>0){sink.write(out,count,emit);out+=count;}next=until;
            }
        }
    }
    public static Report render(Dsr01Reconstruction.Source source,Dsr01Reconstruction.Sink sink,int rate)throws IOException{
        int frames=source.frames();
        if(rate<8000||rate>96000||frames<4096||frames>15_000_000)throw new IOException("Unsupported historical dehiss research source");
        // scipy stft boundary=zeros, padded=True: ceil(original frames / hop)+1.
        int count=(frames+H-1)/H+1;
        double last=(count-1)*H/(double)rate;
        boolean[] valid=new boolean[count],quiet=new boolean[count];int nv=0;
        for(int i=0;i<count;i++){double t=i*H/(double)rate;if(t>1&&t<last-1){valid[i]=true;nv++;}}
        if(nv==0)throw new IOException("Historical dehiss requires frames inside the one-second edge exclusions");
        Dsr01Reconstruction.Fourier fft=new Dsr01Reconstruction.Fourier();
        float[] data=new float[2*N],ar=new float[B],ai=new float[B],br=new float[B],bi=new float[B],p=new float[B],energy=new float[count],values=new float[nv];
        double[] f=new double[B],fade=new double[B];for(int j=0;j<B;j++){f[j]=j*(double)rate/N;double x=Math.max(0,Math.min(1,(f[j]-2200)/3000));fade[j]=x*x*(3-2*x);}
        int v=0;for(int i=0;i<count;i++)if(valid[i]){Dsr01Reconstruction.check();powerFrame(source,i,data,fft,ar,ai,br,bi,p);values[v++]=energy[i]=sumBand(p,f,200,5000);}
        double threshold=quantile(values,.12);int nq=0;for(int i=0;i<count;i++)if(valid[i]&&energy[i]<=threshold){quiet[i]=true;nq++;}
        if(nq==0)throw new IOException("No historical quiet frames");
        // Silence/ties can select all frames; avoid a large profile allocation for
        // those inputs. This application-level admission does not alter DSP.
        long profileSize=(long)nq*B*4;
        if(profileSize>48L*1024*1024)throw new IOException("Historical quiet-profile research memory limit");
        float[][] qp=new float[nq][B];int at=0;
        for(int i=0;i<count;i++)if(quiet[i]){Dsr01Reconstruction.check();powerFrame(source,i,data,fft,ar,ai,br,bi,qp[at++]);}
        float[] profile=new float[B],qcol=new float[nq];for(int j=0;j<B;j++){Dsr01Reconstruction.check();for(int i=0;i<nq;i++)qcol[i]=qp[i][j];profile[j]=(float)quantile(qcol,.45);}
        qp=null;profile=Dsr01Reconstruction.gaussian1(profile,2);
        float floor=(float)Math.pow(10,-13/10.0);double[] rw=Dsr01Reconstruction.gaussianWeights(4);int rr=rw.length/2;
        int maxBlock=0;float[][] before=new float[BANDS.length][nq],after=new float[BANDS.length][nq];int qi=0;
        Overlap ola=new Overlap(frames,sink);float[] rendered=new float[N*2];
        for(int k=0;k<count;k+=BLOCK){
            Dsr01Reconstruction.check();int lo=Math.max(0,k-HALO),hi=Math.min(count,k+BLOCK+HALO),n=hi-lo;maxBlock=Math.max(maxBlock,n);
            float[][] a=new float[n][B],b=new float[n][B],c=new float[n][B],d=new float[n][B],power=new float[n][B];
            for(int i=0;i<n;i++){Dsr01Reconstruction.check();powerFrame(source,lo+i,data,fft,a[i],b[i],c[i],d[i],power[i]);}
            float[][] local=smoothPower(power,1,1.3);double[][] g=new double[n][B];
            for(int i=0;i<n;i++){Dsr01Reconstruction.check();for(int j=0;j<B;j++){
                float base=(float)Math.sqrt(Math.max(floor,1f-2.2f*profile[j]/Math.max(local[i][j],1e-20f)));
                double avg=0;for(int h=-rr;h<=rr;h++)avg+=power[i][reflect(j+h,B)]*rw[h+rr];
                float ratio=power[i][j]/Math.max((float)avg,1e-20f);
                float protect=clip((ratio-2.5f)/6f,0,.85f);
                float gain=1f-(1f-base)*(1f-protect);
                g[i][j]=1-(1f-gain)*fade[j];
            }}
            float[][] gain=smoothGain(g);
            for(int i=k;i<Math.min(k+BLOCK,count);i++){Dsr01Reconstruction.check();int t=i-lo;
                if(quiet[i]){
                    for(int band=0;band<BANDS.length;band++){float old=0,now=0;int lower=BANDS[band][0],upper=BANDS[band][1];
                        for(int j=0;j<B;j++)if(f[j]>=lower&&f[j]<upper){float pv=power[t][j],gg=gain[t][j];old+=pv;now+=pv*(gg*gg);}
                        before[band][qi]=old;after[band][qi]=now;
                    }qi++;
                }
                inverse(fft,a[t],b[t],gain[t],rendered,0);inverse(fft,c[t],d[t],gain[t],rendered,1);ola.add(i*H,rendered);
            }
        }
        ola.flush(PAD+frames);if(ola.out!=frames||qi!=nq)throw new IOException("Historical dehiss output/quiet count mismatch");
        // Undefined if the band is silent; no artificial reduction of silence reported.
        double[] reductions=new double[BANDS.length];for(int i=0;i<BANDS.length;i++){float old=median(before[i]),now=median(after[i]);reductions[i]=old>0&&now>0?10*Math.log10(now/(double)Math.max(old,1e-30f)):Double.NaN;}
        return new Report(frames,count,nq,maxBlock,(int)profileSize,reductions);
    }
}
