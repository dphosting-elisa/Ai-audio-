package com.sonicworks.studio.dsr;

import java.io.IOException;
import java.util.Arrays;
import static com.sonicworks.studio.dsr.Dsr01Reconstruction.*;

/** Historical DSR02 G process(), pre-delivery. Not a general mastering preset.
 * SHA-256 of original Python: 71df97f0e430bd678dcb419259eb107cba2b28bbbb1d5b742cc068bf117eff77.
 * The source is the historical first reconstruction input, not automatically raw audio.
 * Sqrt-Hann STFT, 20-second fingerprint profiles and exact protection masks.
 */
public final class Dsr02Fingerprint {
    private static final int G_HALO=12;
    private static final int[][] BANDS={{3000,4000},{4000,6000},{6000,8000},{8000,10000},{10000,12000},{12000,14000},{14000,16000},{16000,20000}};
    private static final double[] FREQ={0,2200,3000,4000,5500,12000,14000,16000,20000,24000},WEIGHT={0,0,.12,.55,1,1,.65,.4,.20,0};
    private Dsr02Fingerprint(){}
    public record Report(int frames,int stftFrames,int sampledFrames,int profileCount,int quietFrames,int maxBlockFrames,int sampledProfileBytes,double[] quietBandReductionDb){}
    // G/H stand-alone research admission allows the recovered 342-second Mirage anchor.
    // Does not change the 15m-frame admission of DSR01 E/C/D.
    static void validate(Source source,int rate)throws IOException{
        if(source.frames()<1||source.frames()>18_000_000||rate<8000||rate>96000)throw new IOException("Unsupported historical G/H research source");
    }
    static float clip(float a,float lo,float hi){return Math.max(lo,Math.min(hi,a));}
    static float smooth(float a){float x=clip(a,0,1);return x*x*(3-2*x);}
    static int reflect(int a,int n){if(n==1)return 0;while(a<0||a>=n)a=a<0?-a-1:2*n-a-1;return a;}
    static float interpolate(double f,double[] xs,double[] ys){
        if(f<=xs[0])return (float)ys[0];
        for(int i=1;i<xs.length;i++)if(f<=xs[i])return (float)(ys[i-1]+(f-xs[i-1])*(ys[i]-ys[i-1])/(xs[i]-xs[i-1]));
        return (float)ys[ys.length-1];
    }
    static double quantile(float[] values,int n,double q)throws IOException{
        if(n==0)throw new IOException("Historical active/quiet profile not available");
        Arrays.sort(values,0,n);double x=(n-1)*q;int i=(int)x,j=Math.min(i+1,n-1);double a=x-i;float d=values[j]-values[i];
        return a>=.5?values[j]-d*(1-a):values[i]+d*a;
    }
    static float sum(float[] a,double[] f,int lower,int upper){
        float v=0;for(int j=0;j<a.length;j++)if(f[j]>=lower&&f[j]<upper)v+=a[j];return v;
    }
    private static float[] profile(float[][] p,boolean[] mask,int n,double q)throws IOException{
        float[] values=new float[n],out=new float[B];for(int j=0;j<B;j++){check();int a=0;for(int i=0;i<mask.length;i++)if(mask[i])values[a++]=p[i][j];out[j]=(float)quantile(values,n,q);}
        return gaussian1(out,2);
    }
    public static Report render(Source source,Sink sink,int rate)throws IOException{
        validate(source,rate);int frames=source.frames(),count=(frames+PAD+H-1)/H,selected=(count+3)/4;
        long profileBytes=(long)selected*B*4;if(profileBytes>48L*1024*1024)throw new IOException("G quiet-profile storage limit");
        double[] f=new double[B];float[] weight=new float[B];for(int j=0;j<B;j++){f[j]=j*(double)rate/N;weight[j]=interpolate(f[j],FREQ,WEIGHT);}
        Fourier fft=new Fourier();float[] data=new float[N*2],a=new float[B],b=new float[B],c=new float[B],d=new float[B];
        float[][] sampled=new float[selected][B];float[] mid=new float[selected],tmp=new float[selected];boolean[] valid=new boolean[selected],quiet=new boolean[selected];float max=0;
        for(int i=0;i<selected;i++){check();frame(source,i*4,data);fft.forward(data,0,a,b);fft.forward(data,1,c,d);power(a,b,c,d,sampled[i]);mid[i]=sum(sampled[i],f,200,2500);max=Math.max(max,mid[i]);}
        double duration=frames/(double)rate;float silence=(float)Math.max(max*1e-9f,1e-10f);int nvalid=0;
        for(int i=0;i<selected;i++){double t=i*4*H/(double)rate;if(t>1&&t<duration-1&&mid[i]>silence){valid[i]=true;tmp[nvalid++]=mid[i];}}
        double limit=quantile(tmp,nvalid,.20);int nq=0;for(int i=0;i<selected;i++)if(valid[i]&&mid[i]<=limit){quiet[i]=true;nq++;}
        float[] global=profile(sampled,quiet,nq,.4);int nprofiles=(int)Math.ceil((duration+20-10)/20);float[][] profiles=new float[nprofiles][];
        for(int p=0;p<nprofiles;p++){check();double t=10+p*20;int n=0;for(int i=0;i<selected;i++)if(valid[i]&&Math.abs(i*4*H/(double)rate-t)<15)tmp[n++]=mid[i];
            if(n<20){profiles[p]=global;continue;}double localLimit=quantile(tmp,n,.20);Arrays.fill(quiet,false);int m=0;
            for(int i=0;i<selected;i++)if(valid[i]&&Math.abs(i*4*H/(double)rate-t)<15&&mid[i]<=localLimit){quiet[i]=true;m++;}
            float[] pr=profile(sampled,quiet,m,.35);for(int j=0;j<B;j++)pr[j]=clip(pr[j],global[j]*.35f,global[j]*3f);profiles[p]=pr;
        }
        sampled=null;Overlap ola=new Overlap(frames,sink);float[] rendered=new float[N*2];
        double[] num=new double[BANDS.length],den=new double[BANDS.length];int quietTotal=0,maxBlock=0;
        float floor=(float)Math.pow(10,-12/10.0);
        for(int k=0;k<count;k+=BLOCK){
            check();int lo=Math.max(0,k-G_HALO),hi=Math.min(count,k+BLOCK+G_HALO),n=hi-lo;maxBlock=Math.max(maxBlock,n);
            float[][] ar=new float[n][B],ai=new float[n][B],br=new float[n][B],bi=new float[n][B],p=new float[n][B],mag=new float[n][B],gain=new float[n][B];
            for(int i=0;i<n;i++){check();frame(source,lo+i,data);fft.forward(data,0,ar[i],ai[i]);fft.forward(data,1,br[i],bi[i]);power(ar[i],ai[i],br[i],bi[i],p[i]);for(int j=0;j<B;j++)mag[i][j]=(float)Math.sqrt(p[i][j]+1e-20f);}
            float[][] local=gaussian2(p,1.3,1.1);
            for(int i=0;i<n;i++){check();double pos=Math.max(0,Math.min(profiles.length-1,((lo+i)*H/(double)rate-10)/20));int pi=(int)pos;float frac=(float)(pos-pi);
                float[] tone=gaussian1(p[i],4);
                for(int j=0;j<B;j++){
                    float noise=profiles[pi][j]*(1-frac)+profiles[Math.min(pi+1,profiles.length-1)][j]*frac;
                    float ratio=local[i][j]/Math.max(noise,1e-20f),g=(float)Math.sqrt(Math.max(floor,1-1.8f/Math.max(ratio,1e-12f)));
                    float near=smooth((12-ratio)/10f),tonal=p[i][j]/Math.max(tone[j],1e-20f),protect=clip((tonal-1.6f)/4,0,.92f);
                    float flux=i==0?0:Math.max(0,mag[i][j]-mag[i-1][j])/Math.max(mag[i][j],1e-12f);
                    float attack=clip((flux-.25f)/.55f,0,.85f)*clip((ratio-1.5f)/5,0,1);
                    gain[i][j]=1-(1-g)*near*weight[j]*(1-protect)*(1-attack);
                }
            }
            float[][] g=gaussian2(gain,.85,.85);
            for(int i=k;i<Math.min(k+BLOCK,count);i++){check();int z=i-lo;float me=sum(p[z],f,200,2500);double t=i*H/(double)rate;
                if(me<=limit&&me>silence&&t>1&&t<duration-1){quietTotal++;for(int band=0;band<BANDS.length;band++)for(int j=0;j<B;j++)if(f[j]>=BANDS[band][0]&&f[j]<BANDS[band][1]){float w=p[z][j];den[band]+=w;num[band]+=w*(g[z][j]*g[z][j]);}}
                fft.inverse(ar[z],ai[z],g[z],rendered,0);fft.inverse(br[z],bi[z],g[z],rendered,1);ola.add(i*H,rendered);
            }
        }
        ola.flush(PAD+frames);if(ola.output!=frames)throw new IOException("G output length mismatch");
        double[] reductions=new double[BANDS.length];for(int i=0;i<reductions.length;i++)reductions[i]=10*Math.log10(Math.max(num[i],1e-30)/Math.max(den[i],1e-30));
        return new Report(frames,count,selected,nprofiles,quietTotal,maxBlock,(int)profileBytes,reductions);
    }
}
