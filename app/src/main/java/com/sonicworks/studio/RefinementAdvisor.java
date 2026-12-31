package com.sonicworks.studio;

import java.io.InterruptedIOException;
import java.util.*;
import static com.sonicworks.studio.RefinementDsp.*;

/** Evidence-only suggestions. Never a genre target, vocal detector or automatic mastering decision. */
final class RefinementAdvisor {
    static final double[] CENTERS={125,160,200,250,315,400,500,630,800,1000,1250,1600,2000,2500,3150,4000,5000,6300,8000};
    static final int N=4096,MAX_WINDOWS=128;
    record Evidence(double hz,int active,int votes,double contrastDb,double sideMidDb) {}
    record Advice(Recipe recipe,String reason,List<Evidence> stereo,List<Evidence> spatial,int windows){
        boolean proposed(){return !recipe.bypass();}
    }
    private static double db(double e){return 10*Math.log10(Math.max(e,1e-30));}
    private static void fft(double[] re,double[] im){
        for(int i=1,j=0;i<N;i++){int bit=N>>>1;for(;(j&bit)!=0;bit>>>=1)j^=bit;j^=bit;if(i<j){double t=re[i];re[i]=re[j];re[j]=t;}}
        for(int len=2;len<=N;len<<=1){double a=-2*Math.PI/len,cr=Math.cos(a),ci=Math.sin(a);for(int i=0;i<N;i+=len){double wr=1,wi=0;for(int k=0;k<len/2;k++){int x=i+k,y=x+len/2;double tr=wr*re[y]-wi*im[y],ti=wr*im[y]+wi*re[y];re[y]=re[x]-tr;im[y]=im[x]-ti;re[x]+=tr;im[x]+=ti;double next=wr*cr-wi*ci;wi=wr*ci+wi*cr;wr=next;}}}
    }
    static Advice analyse(float[] pcm,int rate)throws InterruptedIOException{
        if(pcm.length==0||(pcm.length&1)!=0||rate<8000||rate>192000)throw new IllegalArgumentException("Invalid stereo source");
        int frames=pcm.length/2;
        for(int i=0;i<pcm.length;i++){if((i&65535)==0)interrupt();if(!Float.isFinite(pcm[i]))throw new IllegalArgumentException("Nonfinite source");}
        if(frames<N)return empty("Too short for reliable distributed spectral evidence.",0);
        int n=Math.min(MAX_WINDOWS,Math.max(1,frames/N));
        double[] power=new double[n],mr=new double[N],mi=new double[N],sr=new double[N],si=new double[N],hann=new double[N];
        double[][] m=new double[n][CENTERS.length],s=new double[n][CENTERS.length];
        int[] band=new int[N/2],count=new int[CENTERS.length];Arrays.fill(band,-1);
        for(int k=1;k<band.length;k++){double f=k*(double)rate/N;for(int j=0;j<CENTERS.length;j++)if(f>=CENTERS[j]/Math.pow(2,1.0/6)&&f<CENTERS[j]*Math.pow(2,1.0/6)&&CENTERS[j]*Math.pow(2,1.0/6)<rate*.5){band[k]=j;count[j]++;break;}}
        for(int j=0;j<N;j++)hann[j]=.5-.5*Math.cos(2*Math.PI*j/(N-1));
        double max=0;
        for(int w=0;w<n;w++){
            interrupt();int start=n==1?0:(int)((long)w*(frames-N)/(n-1));Arrays.fill(mi,0);Arrays.fill(si,0);
            double sum=0;
            for(int j=0;j<N;j++){double l=pcm[(start+j)*2],r=pcm[(start+j)*2+1];mr[j]=(l+r)*.5*hann[j];sr[j]=(l-r)*.5*hann[j];sum+=(l*l+r*r)*.5;}
            power[w]=sum/N;max=Math.max(max,power[w]);fft(mr,mi);fft(sr,si);
            for(int k=1;k<band.length;k++){int b=band[k];if(b>=0){m[w][b]+=mr[k]*mr[k]+mi[k]*mi[k];s[w][b]+=sr[k]*sr[k]+si[k]*si[k];}}
        }
        List<Evidence> stereo=new ArrayList<>(),spatial=new ArrayList<>();Evidence best=null,bestSide=null;
        for(int b=1;b<CENTERS.length-1;b++){
            if(count[b-1]<2||count[b]<2||count[b+1]<2)continue;
            int active=0,sv=0,ss=0;double sumContrast=0,sumSide=0,sumRatio=0;
            for(int w=0;w<n;w++){
                if(power[w]<Math.max(1e-8,max*.01))continue;
                double total=0;for(int j=0;j<CENTERS.length;j++)total+=m[w][j]+s[w][j];
                double lo=m[w][b-1]+s[w][b-1],hi=m[w][b+1]+s[w][b+1],center=m[w][b]+s[w][b];
                // Demand music-like broadband context, not a lone tone or near-silent shoulder.
                if(total<=0||lo<total*.01||hi<total*.01||center<total*.025)continue;
                double contrast=db(center/count[b])-.5*(db(lo/count[b-1])+db(hi/count[b+1]));
                double sideContrast=db(s[w][b]/count[b])-.5*(db(s[w][b-1]/count[b-1])+db(s[w][b+1]/count[b+1]));
                double ratio=db(s[w][b])-db(m[w][b]);active++;sumContrast+=contrast;sumSide+=sideContrast;sumRatio+=ratio;
                if(contrast>=4)sv++;
                if(sideContrast>=5&&ratio>=0&&s[w][b-1]>=total*.005&&s[w][b+1]>=total*.005)ss++;
            }
            if(active==0)continue;
            Evidence e=new Evidence(CENTERS[b],active,sv,sumContrast/active,sumRatio/active);
            Evidence se=new Evidence(CENTERS[b],active,ss,sumSide/active,sumRatio/active);
            stereo.add(e);spatial.add(se);
            // Narrow, sustained contrast only. Deliberately do not propose bass, top-end boosts or widening.
            if(e.hz()>=250&&e.hz()<=4000&&active>=12&&active>=Math.ceil(n*.35)&&sv>=Math.ceil(active*.75)&&e.contrastDb()>=5&&
                (best==null||e.contrastDb()>best.contrastDb()))best=e;
            if(se.hz()>=200&&se.hz()<=3150&&active>=12&&active>=Math.ceil(n*.35)&&ss>=Math.ceil(active*.75)&&se.contrastDb()>=5&&se.sideMidDb()>=0&&
                (bestSide==null||se.contrastDb()>bestSide.contrastDb()))bestSide=se;
        }
        // At most ONE proposed bell. Avoid stacking effects on the same evidence.
        List<Filter> eq=List.of(),side=List.of();String reason;
        if(best!=null&&(bestSide==null||best.contrastDb()>=bestSide.contrastDb())){
            eq=List.of(new Filter(Kind.PEAK,best.hz(),1.15,-.75));
            reason=String.format(Locale.US,"Stereo local band contrast %.1f dB at %.0f Hz (%d/%d eligible windows). Proposed −0.75 dB only; may be intentional music.",best.contrastDb(),best.hz(),best.votes(),best.active());
        }else if(bestSide!=null){
            side=List.of(new Filter(Kind.PEAK,bestSide.hz(),1.15,-.75));
            reason=String.format(Locale.US,"Localized side contrast %.1f dB at %.0f Hz (%d/%d eligible windows), side/mid %.1f dB. Proposed side-only −0.75 dB; audition required.",bestSide.contrastDb(),bestSide.hz(),bestSide.votes(),bestSide.active(),bestSide.sideMidDb());
        }else reason="No sufficiently supported local spectral excess. No correction proposed.";
        return new Advice(new Recipe("Conservative advisory",eq,side,0,0),reason,List.copyOf(stereo),List.copyOf(spatial),n);
    }
    private static Advice empty(String reason,int n){return new Advice(new Recipe("Bypass",List.of(),List.of(),0,0),reason,List.of(),List.of(),n);}
}
