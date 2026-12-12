package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Sampled short-time spectral contrast, not source separation or a calibrated auditory model. */
final class AdaptiveSpectral {
    static final double[] F=QualityIntelligence.CENTERS;
    static final int[] SEARCH={3,4,5,6,7,13,14,15,16,17};
    record Measure(double[][][] share,double[][] energy,double[][] crest,double[][] concentration){}
    record Plan(Measure source,int band,double hz,double q,boolean[] eligible,boolean[] targets,int hits,int controls,double median,double threshold,double cut,double score){
        boolean active(){return band>=0&&hits>=4&&controls>=8&&cut>0;}
        String describe(){return active()?String.format(Locale.US,"Adaptive spectral contrast %.0f Hz, Q %.2f; %d target / %d comparison half-second regions; baseline %.2f dB, threshold %.2f dB; max cut %.2f dB. Three sampled spectra per region; no vocal or sibilance classification.",hz,q,hits,controls,median,threshold,cut):"No sustained qualifying low-mid or upper-band contrast with adequate shoulders and comparison regions.";}
    }
    static Measure measure(Audio a)throws IOException{
        int rate=a.rate(),ch=a.channels(),block=rate/2,n=a.frames()/block,fft=2048;
        while(fft<rate/12&&fft<16384)fft*=2;
        double[][][] shares=new double[n][3][F.length];double[][] energy=new double[n][3],crest=new double[n][3],concentration=new double[n][3];
        double[] re=new double[fft],im=new double[fft],power=new double[fft/2+1],win=new double[fft];int[] assignment=new int[power.length];Arrays.fill(assignment,-1);
        for(int i=0;i<fft;i++)win[i]=.5-.5*Math.cos(2*Math.PI*i/(fft-1));
        for(int k=1;k<power.length;k++){double hz=k*(double)rate/fft;for(int b=0;b<F.length;b++)if(F[b]*QualityIntelligence.EDGE<rate*.48&&hz>=F[b]/QualityIntelligence.EDGE&&hz<F[b]*QualityIntelligence.EDGE){assignment[k]=b;break;}}
        for(int r=0;r<n;r++)for(int w=0;w<3;w++){
            interrupt();int start=r*block+(block-fft)*w/2;double sum=0,peak=0;
            Arrays.fill(power,0);
            for(int c=0;c<ch;c++){
                Arrays.fill(im,0);for(int i=0;i<fft;i++){double x=a.pcm()[(start+i)*ch+c];sum+=x*x;peak=Math.max(peak,Math.abs(x));re[i]=x*win[i];}
                StudioDiagnostics.fft(re,im);for(int k=1;k<power.length;k++)power[k]+=re[k]*re[k]+im[k]*im[k];
            }
            energy[r][w]=sum/(fft*(double)ch);crest[r][w]=db(peak/Math.max(1e-15,Math.sqrt(energy[r][w])));
            double total=0,largest=0;for(int k=1;k<power.length;k++){double hz=k*(double)rate/fft;if(hz<60||hz>Math.min(16000,rate*.48))continue;total+=power[k];largest=Math.max(largest,power[k]);if(assignment[k]>=0)shares[r][w][assignment[k]]+=power[k];}
            concentration[r][w]=largest/Math.max(1e-20,total);
            for(int b=0;b<F.length;b++)shares[r][w][b]/=Math.max(1e-20,total);
        }
        return new Measure(shares,energy,crest,concentration);
    }
    static double prominence(double[] s,int b){return ExpansionEvidence.ratio(s[b],Math.sqrt(Math.max(1e-10,s[b-1]*s[b+1])));}
    static double presence(double[] s){double sum=0;for(int b=0;b<F.length;b++)if(F[b]>=1000&&F[b]<=3500)sum+=s[b];return sum;}
    static boolean usable(Measure m,int r,int w,int b,double max){
        double[] s=m.share()[r][w];
        return m.energy()[r][w]>Math.max(1e-8,max*.003)&&m.crest()[r][w]<=18&&m.concentration()[r][w]<.55&&s[b-1]>.004&&s[b+1]>.004&&presence(s)>.015;
    }
    static Plan plan(Measure m,double strength,boolean strict){var ranked=ranked(m,strength,strict);int n=m.share().length;return ranked.isEmpty()?new Plan(m,-1,0,0,new boolean[n],new boolean[n],0,0,0,0,0,0):ranked.get(0);}
    static List<Plan> ranked(Measure m,double strength,boolean strict){
        int n=m.share().length;double max=0;for(double[] row:m.energy())for(double x:row)max=Math.max(max,x);
        ArrayList<Plan> candidates=new ArrayList<>();
        if(strength<=0)return candidates;
        for(int b:SEARCH){
            boolean[] eligible=new boolean[n],raw=new boolean[n],targets=new boolean[n];double[] vals=new double[n],shares=new double[n];int used=0;
            for(int r=0;r<n;r++){
                boolean ok=true;double v=0,s=0;for(int w=0;w<3;w++){ok&=usable(m,r,w,b,max);v+=prominence(m.share()[r][w],b);s+=m.share()[r][w][b];}
                if(ok){eligible[r]=true;vals[used]=v/3;shares[used++]=s/3;}
            }
            if(used<20)continue;
            double med=QualityIntelligence.percentile(vals,used,.5),medShare=QualityIntelligence.percentile(shares,used,.5),threshold=Math.max(strict?5:4.5,med+(strict?4:3.5));
            for(int r=0;r<n;r++)if(eligible[r]){
                boolean all=true;for(int w=0;w<3;w++){double[] s=m.share()[r][w];all&=prominence(s,b)>=threshold&&s[b]>=Math.max(.035,medShare*1.4);}
                raw[r]=all;
            }
            int hits=0;double excess=0,shoulder=0;
            for(int r=0;r<n;r++)if(raw[r]&&((r>0&&raw[r-1])||(r+1<n&&raw[r+1]))){
                targets[r]=true;hits++;for(int w=0;w<3;w++){double[] s=m.share()[r][w];excess+=prominence(s,b)-med;shoulder+=Math.max(s[b-1],s[b+1])/Math.max(1e-10,s[b]);}
            }
            int controls=used-hits;if(hits<4||controls<8||hits>used*.30)continue;
            double score=excess/(3*hits)*Math.sqrt(hits/(double)used),q=shoulder/(3*hits)>.5?1.15:1.8;
            double cut=Math.min(strict?.55:.75,1.2*strength);
            candidates.add(new Plan(m,b,F[b],q,eligible,targets,hits,controls,med,threshold,cut,score));
        }
        candidates.sort(Comparator.comparingDouble(Plan::score).reversed());return List.copyOf(candidates);
    }
    static String describeRanking(List<Plan> plans){StringJoiner s=new StringJoiner(", ");for(Plan p:plans)s.add(String.format(Locale.US,"%.0f Hz (score %.3f, %d targets)",p.hz(),p.score(),p.hits()));return s.toString();
    }
    static String apply(Audio a,Plan p)throws IOException{
        if(!p.active())return p.describe();int rate=a.rate(),ch=a.channels(),block=rate/2;
        Biquad[] f=new Biquad[ch];for(int c=0;c<ch;c++)f[c]=SectionIntelligence.band(rate,p.hz(),p.q());
        double g=0,goal=0,cut=amp(-p.cut())-1,attack=1-Math.exp(-1.0/(rate*.09)),release=1-Math.exp(-1.0/(rate*.16));
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();if(i%block==0){int r=i/block;goal=r<p.targets().length&&p.targets()[r]?cut:0;}g+=(goal<g?attack:release)*(goal-g);for(int c=0;c<ch;c++){int j=i*ch+c;double x=a.pcm()[j];a.pcm()[j]=(float)(x+g*f[c].tick(x));}}
        return p.describe();
    }
    static ExpansionEvidence.Check verify(Plan p,Measure out,boolean strict){
        if(!p.active())return new ExpansionEvidence.Check(false,"No active spectral plan");
        int b=p.band(),nt=0,no=0;double benefit=0,bg=0,detailLoss=0,shareReduction=0,flank=0;
        for(int r=0;r<p.eligible().length;r++)if(p.eligible()[r])for(int w=0;w<3;w++){
            double[] s=p.source().share()[r][w],o=out.share()[r][w];double d=prominence(s,b)-prominence(o,b);
            if(p.targets()[r]){nt++;benefit+=d;shareReduction+=ExpansionEvidence.ratio(s[b],o[b]);detailLoss+=Math.max(0,ExpansionEvidence.ratio(presence(s),presence(o)));flank+=Math.max(Math.abs(ExpansionEvidence.ratio(s[b-1],o[b-1])),Math.abs(ExpansionEvidence.ratio(s[b+1],o[b+1])));}
            else{no++;bg+=Math.abs(d);}
        }
        benefit/=Math.max(1,nt);bg/=Math.max(1,no);shareReduction/=Math.max(1,nt);detailLoss/=Math.max(1,nt);flank/=Math.max(1,nt);
        // A band reduction is not sufficient if its neighboring detail is reduced as much.
        boolean pass=nt>=12&&no>=24&&benefit>=(strict?.18:.14)&&shareReduction>=.15&&bg<=(strict?.10:.15)&&benefit-bg>=.10&&detailLoss<=.15&&flank<=.45;
        return new ExpansionEvidence.Check(pass,String.format(Locale.US,"Frozen spectral contrast reduction %.3f dB (%d target spectra); comparison change %.3f dB (%d); target share reduction %.3f dB; presence share loss %.3f dB; shoulder change %.3f dB. Not a perceptual listening score.",benefit,nt,bg,no,shareReduction,detailLoss,flank));
    }
}
