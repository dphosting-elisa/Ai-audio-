package com.sonicworks.studio;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

/** Research-only port of the acoustic trial's distributed low-percentile estimator.
 * A candidate is NOT proof of hiss. Never automatically pass this result to mastering.
 */
final class HissProfileCandidate {
    private static final int N=HissSpectralCore.N,H=HissSpectralCore.H,B=HissSpectralCore.B;
    private static final int RATE=48000,REGION=10*RATE;
    private static final int LO=(int)Math.ceil(4000.0*N/RATE),HI=(int)Math.floor(12000.0*N/RATE);
    private static final double[] WINDOW=new double[N];
    static {for(int i=0;i<N;i++)WINDOW[i]=.5-.5*Math.cos(2*Math.PI*i/N);}
    record Estimate(Frozen profile,int anchors,int examined,String detail) {
        boolean available(){return profile!=null;}
    }
    static final class Frozen implements HissSpectralCore.Profile {
        private final double[] time;
        private final float[][] anchors;
        Frozen(double[] time,float[][] anchors){
            if(time.length<1||time.length!=anchors.length)throw new IllegalArgumentException("Anchor dimensions");
            this.time=time.clone();this.anchors=new float[anchors.length][];
            for(int i=0;i<time.length;i++){
                if(!Double.isFinite(time[i])||(i>0&&time[i]<=time[i-1])||anchors[i].length!=B)throw new IllegalArgumentException("Invalid anchor");
                this.anchors[i]=anchors[i].clone();
                for(float v:this.anchors[i])if(!Float.isFinite(v))throw new IllegalArgumentException("Nonfinite anchor");
            }
        }
        @Override public void fill(double t,float[] row){
            if(!Double.isFinite(t)||row.length!=B)throw new IllegalArgumentException("Invalid profile row");
            int last=time.length-1;
            if(t<=time[0]){System.arraycopy(anchors[0],0,row,0,B);return;}
            if(t>=time[last]){System.arraycopy(anchors[last],0,row,0,B);return;}
            int i=Arrays.binarySearch(time,t);
            if(i>=0){System.arraycopy(anchors[i],0,row,0,B);return;}
            int hi=-i-1,lo=hi-1;double f=(t-time[lo])/(time[hi]-time[lo]);
            for(int b=0;b<B;b++)row[b]=(float)(anchors[lo][b]+f*((double)anchors[hi][b]-anchors[lo][b]));
        }
        @Override public double db(double t,int b){
            if(!Double.isFinite(t)||b<0||b>=B)throw new IllegalArgumentException("Invalid profile query");
            if(t<=time[0])return anchors[0][b];int last=time.length-1;
            if(t>=time[last])return anchors[last][b];
            int i=Arrays.binarySearch(time,t);
            if(i>=0)return anchors[i][b];
            int hi=-i-1,lo=hi-1;double f=(t-time[lo])/(time[hi]-time[lo]);
            return anchors[lo][b]+f*((double)anchors[hi][b]-anchors[lo][b]);
        }
    }
    private HissProfileCandidate(){}
    private static void check()throws IOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Profile cancelled");}
    static Estimate estimate(float[] pcm,int rate,int ch)throws IOException{
        if(pcm==null||rate!=RATE||(ch!=1&&ch!=2)||pcm.length==0||pcm.length%ch!=0)
            throw new IllegalArgumentException("Unsupported research input");
        check();for(int i=0;i<pcm.length;i++){if((i&65535)==0)check();if(!Float.isFinite(pcm[i]))throw new IOException("Nonfinite input");}
        int frames=pcm.length/ch,examined=0;
        if(frames<=3L*REGION+N)return new Estimate(null,0,0,"Fewer than four possible distributed regions; no candidate.");
        ArrayList<Double> times=new ArrayList<>();ArrayList<float[]> anchors=new ArrayList<>();
        double[] re=new double[N],im=new double[N];
        for(long a=0;a<frames;a+=REGION){
            check();int start=(int)a,end=(int)Math.min(frames,a+REGION),length=end-start;
            if(length<N)continue;examined++;
            // Entirely digital silence needs no FFT or profile.
            boolean nonzero=false;for(int i=start*ch;i<end*ch;i++)if(pcm[i]!=0){nonzero=true;break;}
            if(!nonzero)continue;
            int rows=(length-N)/H+1;float[][] p=new float[rows][B];
            for(int t=0;t<rows;t++){
                check();int pos=start+t*H;
                for(int c=0;c<ch;c++){
                    Arrays.fill(im,0);for(int i=0;i<N;i++)re[i]=pcm[(pos+i)*ch+c]*WINDOW[i];
                    StudioDiagnostics.fft(re,im);
                    for(int b=0;b<B;b++)p[t][b]+=(float)((re[b]*re[b]+im[b]*im[b])/ch);
                }
            }
            float[] anchor=anchor(p);
            if(anchor!=null){anchors.add(anchor);times.add((start+(double)end)/(2*RATE));}
        }
        if(anchors.size()<4)return new Estimate(null,anchors.size(),examined,"Insufficient usable regions; no candidate.");
        double[] t=new double[times.size()];for(int i=0;i<t.length;i++)t[i]=times.get(i);
        return new Estimate(fit(t,anchors.toArray(new float[0][])),anchors.size(),examined,
                "Low-percentile candidate only; quiet music, intentional ambience and noise are not separated. Independent evidence required.");
    }
    static float[] anchor(float[][] p)throws IOException{
        boolean[] good=new boolean[p.length];int count=0;
        for(int t=0;t<p.length;t++){check();double sum=0;for(float v:p[t])sum+=v;good[t]=sum/B>1e-7;if(good[t])count++;}
        if(count<20)return null;
        float[][] smooth=HissSpectralCore.gaussian(p,4,5);count=0;
        for(int t=0;t<p.length;t++){double sum=0;for(int b=LO;b<=HI;b++)sum+=smooth[t][b];good[t]&=sum/(HI-LO+1)>1e-9;if(good[t])count++;}
        if(count<20)return null;
        float[] values=new float[count],log=new float[B];double index=.03*(count-1);int i=(int)Math.floor(index);double frac=index-i;
        for(int b=0;b<B;b++){
            check();int k=0;for(int t=0;t<p.length;t++)if(good[t])values[k++]=smooth[t][b];
            Arrays.sort(values);double q=values[i]+frac*((double)values[Math.min(i+1,count-1)]-values[i]);
            log[b]=(float)(10*Math.log10(Math.max(1e-20,q)));
        }
        // scipy gaussian_filter1d(sigma=10, reflect, truncate=4)
        double[] kernel=new double[81];double total=0;for(int j=-40;j<=40;j++){kernel[j+40]=Math.exp(-.5*j*j/100.0);total+=kernel[j+40];}
        float[] out=new float[B];for(int b=0;b<B;b++){double sum=0;for(int j=-40;j<=40;j++){int k=b+j;if(k<0)k=-k-1;if(k>=B)k=2*B-k-1;sum+=kernel[j+40]*log[k];}out[b]=(float)(sum/total);}
        return out;
    }
    static Frozen fit(double[] time,float[][] anchors){
        if(time.length<4||time.length!=anchors.length)throw new IllegalArgumentException("Four anchors required");
        Integer[] order=new Integer[time.length];double[] score=new double[time.length];
        for(int i=0;i<time.length;i++){order[i]=i;for(int b=LO;b<=HI;b++)score[i]+=anchors[i][b];score[i]/=HI-LO+1;}
        Arrays.sort(order,Comparator.comparingDouble(i->score[i]));
        int count=Math.max(4,time.length/3);float[][] capped=new float[time.length][B];float[] tmp=new float[count];
        for(int b=0;b<B;b++){
            for(int i=0;i<count;i++)tmp[i]=anchors[order[i]][b];Arrays.sort(tmp);
            double ref=count%2==1?tmp[count/2]:((double)tmp[count/2-1]+tmp[count/2])/2;
            for(int i=0;i<time.length;i++)capped[i][b]=(float)Math.max(ref-3,Math.min(ref+3.2,anchors[i][b]));
        }
        return new Frozen(time,capped);
    }
}
