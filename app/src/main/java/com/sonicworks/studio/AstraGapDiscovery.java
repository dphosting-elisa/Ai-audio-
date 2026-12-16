package com.sonicworks.studio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Research proposal of exposed upper-band gaps; not a noise classifier or approval.
 * Deliberately independent of the strict existing Adaptive evidence gate.
 * No profile ceiling, render, UI or mastering caller.
 */
final class AstraGapDiscovery {
    static final int RATE=48000,WINDOW_FRAMES=24000,STEP=12000;
    private static final int N=2048,H=1024,B=N/2+1,MAX_WINDOWS=5000;
    private static final int LO=(int)Math.ceil(4000.0*N/RATE),HI=(int)Math.floor(12000.0*N/RATE)+1;
    private static final double[] W=new double[N];
    static{for(int i=0;i<N;i++)W[i]=.5-.5*Math.cos(2*Math.PI*i/N);}
    record Window(int start,double totalDb,double highDb,double flatness,double spreadDb,
                  double concentration,double lowHighDb){}
    record Proposal(List<Window> selected,int eligible,int examined,double referenceHighDb,
                    boolean distributed,String detail){
        Proposal{selected=List.copyOf(selected);}
    }
    private AstraGapDiscovery(){}
    private static double db(double x){return 10*Math.log10(Math.max(1e-25,x));}
    private static double quantile(double[] x,int n,double f){
        Arrays.sort(x,0,n);double q=f*(n-1);int i=(int)Math.floor(q);
        return x[i]+(q-i)*(x[Math.min(i+1,n-1)]-x[i]);
    }
    static Proposal scan(AudioEngine.Audio a)throws IOException{
        if(a==null||a.rate()!=RATE||a.channels()!=2||a.pcm().length%2!=0)
            throw new IllegalArgumentException("Research gap scan requires 48 kHz stereo");
        int frames=a.frames(),count=frames<WINDOW_FRAMES?0:(frames-WINDOW_FRAMES)/STEP+1;
        if(count>MAX_WINDOWS)throw new IOException("Research scan window budget exceeded");
        float[] x=a.pcm();
        for(int i=0;i<x.length;i++){if((i&65535)==0)AudioEngine.interrupt();if(!Float.isFinite(x[i]))throw new IOException("Nonfinite source");}
        ArrayList<Window> windows=new ArrayList<>(count);
        double[] re=new double[N],im=new double[N],avg=new double[B];
        int rows=(WINDOW_FRAMES-N)/H+1;
        double[] high=new double[rows],power=new double[B];
        for(int k=0;k<count;k++){
            AudioEngine.interrupt();int start=k*STEP;double energy=0;
            for(int i=2*start;i<2*(start+WINDOW_FRAMES);i++)energy+=(double)x[i]*x[i];
            double total=db(energy/(2.0*WINDOW_FRAMES));
            if(total<=-90){windows.add(new Window(start,total,-250,0,0,0,0));continue;}
            Arrays.fill(avg,0);
            for(int t=0;t<rows;t++){
                AudioEngine.interrupt();Arrays.fill(power,0);int at=start+t*H;
                for(int c=0;c<2;c++){
                    Arrays.fill(im,0);for(int j=0;j<N;j++)re[j]=x[2*(at+j)+c]*W[j];
                    StudioDiagnostics.fft(re,im);
                    for(int b=0;b<B;b++)power[b]+=(re[b]*re[b]+im[b]*im[b])*.5;
                }
                double h=0;for(int b=0;b<B;b++){avg[b]+=power[b]/rows;if(b>=LO&&b<HI)h+=power[b];}
                high[t]=db(h);
            }
            double low=0,h=0,max=0,log=0;
            for(int b=1;b<LO;b++)low+=avg[b];
            for(int b=LO;b<HI;b++){h+=avg[b];max=Math.max(max,avg[b]);log+=Math.log(Math.max(1e-25,avg[b]));}
            double spread=quantile(high,rows,.9)-quantile(high,rows,.1);
            double flat=Math.exp(log/(HI-LO))/Math.max(1e-25,h/(HI-LO));
            windows.add(new Window(start,total,db(2*h/(N*N*.375)),flat,spread,max/Math.max(1e-25,h),db(low)-db(h)));
        }
        return rank(windows,frames);
    }
    // Fixed, provisional research criteria. Source-only; no candidate PCM used.
    static Proposal rank(List<Window> windows,int frames)throws IOException{
        int n=windows.size();
        if(n>MAX_WINDOWS||frames<0)throw new IllegalArgumentException("Invalid scan");
        double[] eligibleHigh=new double[n];int count=0;
        for(int i=0;i<n;i++){
            AudioEngine.interrupt();Window w=windows.get(i);
            if(w.start()!=i*STEP||(long)w.start()+WINDOW_FRAMES>frames||
                    !Double.isFinite(w.totalDb())||!Double.isFinite(w.highDb())||!Double.isFinite(w.flatness())||
                    !Double.isFinite(w.spreadDb())||!Double.isFinite(w.concentration())||!Double.isFinite(w.lowHighDb()))
                throw new IllegalArgumentException("Invalid window");
            if(w.totalDb()>-90&&w.highDb()>-100)eligibleHigh[count++]=w.highDb();
        }
        if(count<8)return new Proposal(List.of(),0,n,-250,false,"Insufficient non-silent windows");
        double cutoff=Math.min(-30,quantile(eligibleHigh,count,.2));
        ArrayList<Window> candidates=new ArrayList<>();double[] near=new double[81];
        for(int i=0;i<n;i++){
            AudioEngine.interrupt();Window w=windows.get(i);
            if(w.totalDb()<=-90||w.highDb()<=-100||w.highDb()>cutoff||w.flatness()<.6||
                    w.spreadDb()>5||w.concentration()>.10)continue;
            int m=0;for(int j=Math.max(0,i-40);j<Math.min(n,i+41);j++){
                double v=windows.get(j).highDb();if(v>-100)near[m++]=v;
            }
            if(m>0&&quantile(near,m,.5)-w.highDb()>=6)candidates.add(w);
        }
        if(candidates.isEmpty())return new Proposal(List.of(),0,n,-250,false,"No exposed upper-band gap proposals");
        double[] values=new double[candidates.size()];for(int i=0;i<values.length;i++)values[i]=candidates.get(i).highDb();
        double center=quantile(values,values.length,.5);
        Window[] best=new Window[7];
        for(Window w:candidates){
            double d=Math.abs(w.highDb()-center);if(d>6)continue;
            int slot=Math.min(6,(int)(7L*(w.start()+WINDOW_FRAMES/2)/frames));
            if(best[slot]==null||d<Math.abs(best[slot].highDb()-center))best[slot]=w;
        }
        ArrayList<Window> selected=new ArrayList<>();
        for(Window w:best)if(w!=null){
            // Adjacent buckets can share overlapping windows; keep only disjoint regions.
            if(!selected.isEmpty()&&w.start()<selected.get(selected.size()-1).start()+WINDOW_FRAMES)continue;
            selected.add(w);
        }
        boolean[] thirds=new boolean[3];for(Window w:selected)thirds[Math.min(2,(int)(3L*(w.start()+WINDOW_FRAMES/2)/frames))]=true;
        int occupied=0;for(boolean b:thirds)if(b)occupied++;
        boolean distributed=selected.size()>=4&&occupied>=2;
        return new Proposal(selected,candidates.size(),n,center,distributed,distributed?
                "Distributed exposed upper-band candidates; NOT proof of unwanted noise. Independent profile and audition required.":
                "Insufficient distributed upper-band candidates; no automatic recommendation.");
    }
}
