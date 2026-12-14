package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Experimental policy: verified objective coverage, then smaller measured drift.
 * No cross-processor comparison of raw scores or claim of ideal sound. */
final class CorrectionArbitration {
    record Ranking(int index,int coverage,double drift,double attack,double crest){}
    static Comparator<Ranking> order(){return Comparator.comparingInt(Ranking::coverage).reversed().thenComparingDouble(Ranking::drift).thenComparingDouble(Ranking::attack).thenComparingDouble(Ranking::crest).thenComparingInt(Ranking::index);}
    static boolean overlap(List<CorrectionTimeline.Region> a,List<CorrectionTimeline.Region> b,int padding){
        // Masks are time sorted. Conservative time-only veto including smoothing context.
        int i=0,j=0;while(i<a.size()&&j<b.size()){
            var x=a.get(i);var y=b.get(j);
            if((long)x.endFrame()+padding<=y.startFrame())i++;
            else if((long)y.endFrame()+padding<=x.startFrame())j++;
            else return true;
        }return false;
    }
    // Broad multiband has no single center; time overlap remains a veto.
    // Local filters separated by at least 2.5 octaves may be trialed despite time overlap.
    // This is a conservative heuristic, never a substitute for cumulative verification.
    static boolean compatible(double centerA,double centerB){return centerA>0&&centerB>0&&Math.max(centerA,centerB)/Math.min(centerA,centerB)>=Math.pow(2,2.5);}
    static double retryFraction(int type){return type==0?.8:type==2?.5:0;}
    /** Cache belongs to a single finished PCM trial, never across mutable buffer reuse. */
    static final class Measures {
        final Audio audio;private ProDynamics.Bands multi;private HighFrequencyCorrection.Measure high;private AdaptiveSpectral.Measure spectral;private TonalCorrection.Measure tonal;
        Measures(Audio a){audio=a;}
        ProDynamics.Bands multi()throws IOException{if(multi==null)multi=ProDynamics.measure(audio);return multi;}
        HighFrequencyCorrection.Measure high()throws IOException{if(high==null)high=HighFrequencyCorrection.measure(audio);return high;}
        AdaptiveSpectral.Measure spectral()throws IOException{if(spectral==null)spectral=AdaptiveSpectral.measure(audio);return spectral;}
        TonalCorrection.Measure tonal()throws IOException{if(tonal==null)tonal=TonalCorrection.measureForVerification(audio);return tonal;}
    }
    static ExpansionEvidence.Check transientGuard(HighFrequencyCorrection.Measure source,HighFrequencyCorrection.Measure out){
        int n=source.energy().length,count=0;double max=0,peak=0;for(double e:source.energy())max=Math.max(max,e);
        double[] changes=new double[n*HighFrequencyCorrection.F.length];
        for(int r=0;r<n;r++)if(source.energy()[r]>Math.max(1e-8,max*.003)&&HighFrequencyCorrection.transientBlock(source,r)){
            for(int b=0;b<HighFrequencyCorrection.F.length;b++)if(source.share()[b][r]>.004){
                double v=Math.abs(ExpansionEvidence.ratio(source.share()[b][r],out.share()[b][r]));changes[count++]=v;peak=Math.max(peak,v);
            }
        }
        double p95=QualityIntelligence.percentile(changes,count,.95);
        boolean pass=count==0||p95<=.35&&peak<=1.5;
        return new ExpansionEvidence.Check(pass,String.format(Locale.US,"Protected upper-band transient distribution: %d measurements, p95 %.3f dB, worst %.3f dB; %s. No transient source classification.",count,p95,peak,count==0?"no eligible evidence":pass?"passed":"failed"));
    }
    static String centerAdvisory(Audio a)throws IOException{
        if(a.channels()!=2)return "Center presence advisory: stereo distribution unavailable for mono.";
        int rate=a.rate(),block=rate/10,n=a.frames()/block;Biquad l=SectionIntelligence.band(rate,1800,.65),r=SectionIntelligence.band(rate,1800,.65);
        double mid=0,side=0,total=0;
        for(int i=0;i<n*block;i++){if((i&16383)==0)interrupt();double x=a.pcm()[2*i],y=a.pcm()[2*i+1],u=l.tick(x),v=r.tick(y);mid+=(u+v)*(u+v)*.25;side+=(u-v)*(u-v)*.25;total+=(x*x+y*y)*.5;}
        return String.format(Locale.US,"Center presence advisory: 1.8 kHz bandpass energy %.1f%% of broadband; mid share %.1f%% of that band. Includes all centered instruments and voices; no vocal detection or boost.",100*(mid+side)/Math.max(1e-20,total),100*mid/Math.max(1e-20,mid+side));
    }
}
