package com.sonicworks.studio;

import java.io.InterruptedIOException;
import java.util.*;
import static com.sonicworks.studio.RefinementDsp.*;

/** Target-free broad spectral contrast and selectable spatial intent. Research, not a quality classifier. */
final class RefinementBroadAdvisor {
    private static final int N=8192, MAX_WINDOWS=256, BANDS=25;
    private static final double EDGE=Math.pow(2,1.0/6);
    private static final double[] C=new double[BANDS];
    private static final double[] SP_EDGES={20,100,200,500,1200,4000,8000};
    static {for(int i=0;i<C.length;i++)C[i]=1000*Math.pow(2,(i-12)/3.0);}
    record Evidence(double hz,int eligible,int votes,double medianDb) {}
    record Spatial(double lowHz,double highHz,double share,double sideMidDb) {}
    record Advice(Recipe tonal,List<Evidence> evidence,List<Spatial> spatial,Filter openPresence,Filter focusPresence,Filter focusBass,int sampled,int active) {
        String describe(){
            StringBuilder b=new StringBuilder(String.format(Locale.US,"Broad shape research: %d/%d active distributed windows.",active,sampled));
            b.append(tonal.bypass()?" No persistent broad excess proposal.":" Optional broad tonal trial (not a defect diagnosis):");
            for(Filter f:tonal.eq())b.append(String.format(Locale.US," %.0f Hz %+.2f dB (Q %.2f);",f.hz(),f.db(),f.q()));
            for(Evidence e:evidence)b.append(String.format(Locale.US,"\n%.0f Hz broad contrast %+.2f dB, %d/%d eligible windows above 1.75 dB",e.hz(),e.medianDb(),e.votes(),e.eligible()));
            b.append("\nFrequency-dependent stereo (sampled energy; not psychoacoustic width):");
            for(Spatial s:spatial)b.append(s.share()>0?String.format(Locale.US,"\n%.0f–%.0f Hz: energy %.1f%%, side/mid %+.1f dB",s.lowHz(),s.highHz(),s.share()*100,s.sideMidDb()):String.format(Locale.US,"\n%.0f–%.0f Hz: no measured energy",s.lowHz(),s.highHz()));
            b.append("\nOpening/focusing is an explicit creative audition intent, never an automatic widening decision.");
            return b.toString();
        }
    }
    private static void fft(double[] re,double[] im){
        int n=re.length;
        for(int i=1,j=0;i<n;i++){int bit=n>>>1;for(;(j&bit)!=0;bit>>>=1)j^=bit;j^=bit;if(i<j){double t=re[i];re[i]=re[j];re[j]=t;}}
        for(int len=2;len<=n;len<<=1){double a=-2*Math.PI/len,cr=Math.cos(a),ci=Math.sin(a);for(int i=0;i<n;i+=len){double wr=1,wi=0;for(int k=0;k<len/2;k++){int x=i+k,y=x+len/2;double tr=wr*re[y]-wi*im[y],ti=wr*im[y]+wi*re[y];re[y]=re[x]-tr;im[y]=im[x]-ti;re[x]+=tr;im[x]+=ti;double next=wr*cr-wi*ci;wi=wr*ci+wi*cr;wr=next;}}}
    }
    private static double db(double e){return 10*Math.log10(Math.max(1e-30,e));}
    private static double sum(double[] a,int lo,int hi){double s=0;for(int i=lo;i<hi;i++)s+=a[i];return s;}
    private static double median(double[] a,int n){Arrays.sort(a,0,n);return (a[(n-1)/2]+a[n/2])*.5;}
    private static Advice empty(){return new Advice(new Recipe("Broad tonal trial",List.of(),List.of(),0,0),List.of(),List.of(),null,null,null,0,0);}
    static Advice analyse(float[] pcm,int rate)throws InterruptedIOException{
        if(pcm.length==0||(pcm.length&1)!=0||rate<8000||rate>192000)throw new IllegalArgumentException("Invalid stereo PCM");
        for(int j=0;j<pcm.length;j++){if((j&65535)==0)interrupt();if(!Float.isFinite(pcm[j]))throw new IllegalArgumentException("Nonfinite source");}
        int frames=pcm.length/2;if(frames<N)return empty();
        int n=Math.min(MAX_WINDOWS,Math.max(1,frames/N));
        double[][] energy=new double[n][BANDS],sm=new double[n][SP_EDGES.length-1],ss=new double[n][SP_EDGES.length-1];
        double[] power=new double[n],re=new double[N],im=new double[N],sr=new double[N],si=new double[N],hann=new double[N];
        int[] band=new int[N/2+1],sb=new int[N/2+1],counts=new int[BANDS];Arrays.fill(band,-1);Arrays.fill(sb,-1);
        for(int k=1;k<band.length;k++){double hz=k*(double)rate/N;for(int i=0;i<C.length;i++)if(hz>=C[i]/EDGE&&hz<C[i]*EDGE&&C[i]*EDGE<rate*.5){band[k]=i;counts[i]++;break;}for(int i=0;i<SP_EDGES.length-1;i++)if(hz>=SP_EDGES[i]&&hz<SP_EDGES[i+1]&&SP_EDGES[i+1]<rate*.5){sb[k]=i;break;}}
        for(int j=0;j<N;j++)hann[j]=.5-.5*Math.cos(2*Math.PI*j/(N-1));
        double max=0;
        for(int w=0;w<n;w++){
            interrupt();int start=n==1?0:(int)((long)w*(frames-N)/(n-1));Arrays.fill(im,0);Arrays.fill(si,0);double p=0;
            for(int j=0;j<N;j++){double l=pcm[(start+j)*2],r=pcm[(start+j)*2+1];re[j]=(l+r)*.5*hann[j];sr[j]=(l-r)*.5*hann[j];p+=(l*l+r*r)*.5;}
            power[w]=p/N;max=Math.max(max,power[w]);fft(re,im);fft(sr,si);
            double total=0;for(int k=0;k<=N/2;k++){double m=re[k]*re[k]+im[k]*im[k],s=sr[k]*sr[k]+si[k]*si[k];total+=m+s;if(band[k]>=0)energy[w][band[k]]+=m+s;if(sb[k]>=0){sm[w][sb[k]]+=m;ss[w][sb[k]]+=s;}}
            if(total>0){for(int i=0;i<BANDS;i++)energy[w][i]/=total;for(int i=0;i<sm[w].length;i++){sm[w][i]/=total;ss[w][i]/=total;}}
        }
        boolean[] active=new boolean[n];int act=0;for(int w=0;w<n;w++)if(power[w]>Math.max(max*.01,1e-8)){active[w]=true;act++;}
        List<Evidence> ev=new ArrayList<>(),rank=new ArrayList<>();
        for(int i=4;i<C.length-4;i++){
            double c=C[i];if(c<245||c>1261)continue;
            boolean resolution=true;for(int j=i-4;j<=i+4;j++)if(counts[j]<2)resolution=false;if(!resolution)continue;
            double[] contrast=new double[n];int used=0,votes=0;
            for(int w=0;w<n;w++)if(active[w]){
                double lo=sum(energy[w],i-4,i-1),mid=sum(energy[w],i-1,i+2),hi=sum(energy[w],i+2,i+5);
                // Disallow isolated tones/sparse shoulders. No flat target or genre baseline.
                if(lo>.012&&hi>.012&&mid>.02){double d=db(mid)-.5*(db(lo)+db(hi));contrast[used++]=d;if(d>=1.75)votes++;}
            }
            if(used==0)continue;double med=median(contrast,used);Evidence e=new Evidence(c,used,votes,med);ev.add(e);
            if(used>=Math.max(12,Math.ceil(.4*n))&&med>=1.75&&votes>=Math.ceil(.55*used))rank.add(e);
        }
        rank.sort(Comparator.comparingDouble((Evidence e)->e.medianDb()*e.votes()/e.eligible()).reversed());
        List<Filter> selected=new ArrayList<>();
        for(Evidence e:rank){if(selected.size()>=2)break;boolean separated=true;for(Filter f:selected)if(Math.abs(Math.log(e.hz()/f.hz())/Math.log(2))<.95)separated=false;
            if(separated)selected.add(new Filter(Kind.PEAK,Math.rint(e.hz()*100)/100,.9,-Math.rint(Math.min(1.25,.32*e.medianDb())*100)/100));}
        List<Spatial> spatial=new ArrayList<>();
        for(int i=0;i<SP_EDGES.length-1;i++){double m=0,s=0;for(int w=0;w<n;w++)if(active[w]){m+=sm[w][i];s+=ss[w][i];}
            spatial.add(new Spatial(SP_EDGES[i],SP_EDGES[i+1],(m+s)/Math.max(1,act),db(s)-db(m)));}
        Spatial p=spatial.get(4),bass=spatial.get(1),deep=spatial.get(0);
        Filter open=null,focus=null,low=null;boolean enough=act>=12&&act>=Math.ceil(n*.35);
        // These suggestions only exist for measured signal-bearing bands. Opposite intentions
        // may both be available: measurements cannot determine aesthetic preference.
        if(enough&&p.share()>=.03&&p.sideMidDb()>=-18&&p.sideMidDb()<=-3&&2000<rate*.5)
            open=new Filter(Kind.PEAK,2000,.9,.6);
        if(enough&&p.share()>=.03&&p.sideMidDb()>=-10&&2000<rate*.5)
            focus=new Filter(Kind.PEAK,2000,.9,-.6);
        if(enough&&bass.share()>=.025&&deep.share()>=.015&&bass.sideMidDb()>=-10&&bass.sideMidDb()-deep.sideMidDb()>=4&&150<rate*.5)
            low=new Filter(Kind.LOW,150,.707,-.5);
        return new Advice(new Recipe("Broad tonal trial",selected,List.of(),0,0),List.copyOf(ev),List.copyOf(spatial),open,focus,low,n,act);
    }
}
