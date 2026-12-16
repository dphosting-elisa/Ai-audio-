package com.sonicworks.studio;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Research-only independent evidence. Stationary broadband energy is not proof of unwanted hiss. */
final class HissEvidence {
    static final int RATE=48000,N=2048,FRAMES=8*N,MAX_WINDOWS=480;
    private static final int B=N/2+1,LO=(int)Math.ceil(4000.0*N/RATE),HI=(int)Math.ceil(12000.0*N/RATE);
    private static final double[] W=new double[N];
    static {for(int i=0;i<N;i++)W[i]=.5-.5*Math.cos(2*Math.PI*i/N);}
    enum Kind { QUIET_BROADBAND, PROTECTED, UNCERTAIN, SILENT }
    record Region(int start,Kind kind,double hfDb,double lowToHighDb,double totalDb,
                  double flatness,double stationarityDb,double concentration,int matchedBands){}
    record Evidence(List<Region> regions,int targets,int protectedCount,int occupiedThirds,
                    double activeContrastDb,boolean supported,String detail){
        Evidence {regions=List.copyOf(regions);}
    }
    private HissEvidence(){}
    private static void check()throws IOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Hiss evidence cancelled");}
    private static double db(double x){return 10*Math.log10(Math.max(1e-25,x));}
    private static double median(double[] x,int n){
        Arrays.sort(x,0,n);return n%2==1?x[n/2]:(x[n/2-1]+x[n/2])/2;
    }
    static Evidence inspect(float[] source,int rate,int ch,HissSpectralCore.Profile profile)throws IOException{
        if(source==null||rate!=RATE||(ch!=1&&ch!=2)||source.length%ch!=0||profile==null)
            throw new IllegalArgumentException("Unsupported evidence input");
        check();
        for(int i=0;i<source.length;i++){if((i&65535)==0)check();if(!Float.isFinite(source[i]))throw new IOException("Nonfinite source");}
        int frames=source.length/ch,count=Math.min(MAX_WINDOWS,frames/FRAMES);
        ArrayList<Region> regions=new ArrayList<>();
        double[] re=new double[N],im=new double[N],p=new double[B];
        for(int k=0;k<count;k++){
            check();int start=count==1?0:(int)((long)k*(frames-FRAMES)/(count-1));
            Arrays.fill(p,0);double min=Double.POSITIVE_INFINITY,max=0,sum=0;
            for(int t=0;t<8;t++){
                check();double hf=0;int pos=start+t*N;
                for(int c=0;c<ch;c++){
                    Arrays.fill(im,0);for(int i=0;i<N;i++){double v=source[(pos+i)*ch+c];sum+=v*v;re[i]=v*W[i];}
                    StudioDiagnostics.fft(re,im);
                    for(int b=0;b<B;b++){double v=(re[b]*re[b]+im[b]*im[b])/ch;p[b]+=v/8;if(b>=LO&&b<HI)hf+=v;}
                }
                min=Math.min(min,hf);max=Math.max(max,hf);
            }
            double low=0,high=0,largest=0,logSum=0;
            for(int b=1;b<LO;b++)low+=p[b];
            double[] bands=new double[8],expected=new double[8];
            for(int b=LO;b<HI;b++){
                double v=p[b];high+=v;largest=Math.max(largest,v);
                logSum+=Math.log(Math.max(1e-25,v));
                int band=Math.min(7,(int)((b*RATE/(double)N-4000)/1000));
                bands[band]+=v;
                // Average profile over the same eight subwindow centres.
                for(int t=0;t<8;t++){
                    double q=profile.db((start+(t+.5)*N)/RATE,b);
                    if(!Double.isFinite(q)||q< -200||q>100)throw new IOException("Invalid frozen profile");
                    expected[band]+=Math.pow(10,q/10)/8;
                }
            }
            double totalDb=db(sum/(FRAMES*(double)ch)),hfDb=db(2*high/(N*N*.375));
            double ratio=db(low)-db(high),flat=Math.exp(logSum/(HI-LO))/Math.max(1e-25,high/(HI-LO));
            double stationary=db(max)-db(min),concentration=largest/Math.max(1e-25,high);
            int matched=0;for(int i=0;i<8;i++){double delta=db(bands[i])-db(expected[i]);if(delta>=-8&&delta<=8)matched++;}
            Kind kind;
            if(totalDb< -100||hfDb< -100)kind=Kind.SILENT;
            else if(hfDb>=-85&&hfDb<=-30&&ratio<=10&&flat>=.55&&stationary<=5&&concentration<=.04&&matched>=7)
                kind=Kind.QUIET_BROADBAND;
            else if(ratio>10||flat<.35||stationary>8||concentration>.08||hfDb> -30)kind=Kind.PROTECTED;
            else kind=Kind.UNCERTAIN;
            regions.add(new Region(start,kind,hfDb,ratio,totalDb,flat,stationary,concentration,matched));
        }
        int nt=0,np=0,thirds=0;boolean[] occupied=new boolean[3];
        double[] target=new double[count],active=new double[count];
        for(Region r:regions){
            if(r.kind==Kind.QUIET_BROADBAND){target[nt++]=r.totalDb;occupied[Math.min(2,(int)(3L*r.start/Math.max(1,frames)))]=true;}
            if(r.kind==Kind.PROTECTED)active[np++]=r.totalDb;
        }
        for(boolean b:occupied)if(b)thirds++;
        double contrast=nt>0&&np>0?median(active,np)-median(target,nt):0;
        boolean supported=nt>=4&&np>=4&&thirds>=2&&nt*2<=count&&contrast>=12;
        return new Evidence(regions,nt,np,thirds,contrast,supported,
            supported?"Distributed quiet broadband evidence with active contrast; audition required, not a noise classification.":
            "Insufficient independent broadband evidence for adaptive selection. Manual trial only.");
    }
}
