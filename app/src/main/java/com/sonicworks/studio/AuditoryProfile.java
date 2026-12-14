package com.sonicworks.studio;
import java.util.Locale;

/** Coarse ERB-distance spectral competition advisory on existing averaged third-octave energy.
 *  Not an auditory threshold, calibrated SPL model, temporal masking model or source separator. */
final class AuditoryProfile {
    static double erb(double hz){return 21.4*Math.log10(1+.00437*hz);}
    record Reading(int count,double median,double p90,int strongest,double strongestRatio){
        String describe(){return count==0?"Auditory-band advisory: insufficient populated bands.":String.format(Locale.US,"Auditory-band advisory: %d populated bands; median neighboring-energy ratio %.2f dB, p90 %.2f dB; highest ratio near %.0f Hz (%.2f dB). ERB-distance weighted spectral competition only; no calibrated masking threshold or automatic EQ.",count,median,p90,QualityIntelligence.CENTERS[strongest],strongestRatio);}
    }
    static Reading assess(QualityIntelligence.Signature s){return assess(s.average());}
    static Reading assess(double[] energy){
        double[] ratios=new double[energy.length];int used=0,strongest=0;double max=-Double.MAX_VALUE;
        for(int k=0;k<energy.length;k++)if(energy[k]>.008){
            double sum=0;for(int j=0;j<energy.length;j++)if(j!=k){
                double dist=erb(QualityIntelligence.CENTERS[k])-erb(QualityIntelligence.CENTERS[j]);
                // Heuristic asymmetric spread, wider from lower towards higher frequency.
                double weight=Math.exp(-Math.abs(dist)/(dist>0?1.8:1.1));sum+=weight*Math.max(0,energy[j]);
            }
            double ratio=ExpansionEvidence.ratio(sum,energy[k]);ratios[used++]=ratio;if(ratio>max){max=ratio;strongest=k;}
        }
        return new Reading(used,QualityIntelligence.percentile(ratios,used,.5),QualityIntelligence.percentile(ratios,used,.9),strongest,used==0?0:max);
    }
}
