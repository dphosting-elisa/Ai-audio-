package com.sonicworks.studio;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;
/** Separate directional benefit from processing cost. No subjective quality claim. */
final class CreativeEvaluation {
    record Assessment(double directional,double spectralDrift,double eventImprovement,double attackLoss,double extraCost,boolean eligible){
        String describe(){return String.format(Locale.US,"Creative evaluation v2: directional %.3f; normalized spectral drift %.3f dB; high-event improvement %.3f dB; attack loss %.2f dB; extra technical cost %.3f; %s. Signal proxies only.",directional,spectralDrift,eventImprovement,attackLoss,extraCost,eligible?"eligible":"not eligible");}
    }
    static Assessment assess(QualityIntelligence.Signature src,QualityIntelligence.Signature out,ProducerPro.Plan plan,ProducerTone.Choice c,Metrics before,Metrics after,double scoreDelta,double attackLoss){
        double directional=ProducerTone.benefit(c,out,before,after);
        if(c.mode().equals("None")&&plan.mix().equals("Stereo Precision"))directional=Math.max(0,(before.correlation()-after.correlation())*20);
        double event=plan.detail().equals("Intelligent De-Esser")?src.highEvent()-out.highEvent():0;
        double drift=0,weight=0;double[] s=src.average(),o=out.average();
        for(int i=0;i<s.length;i++)if(s[i]>.004){double d=10*Math.log10(Math.max(1e-8,o[i])/s[i]);drift+=s[i]*d*d;weight+=s[i];}
        drift=Math.sqrt(drift/Math.max(1e-12,weight));
        double benefit=Math.max(0,directional)+clamp(event*.2,0,.5);
        boolean eligible=plan.active()&&src.broadband()&&benefit>.15&&directional>=-.10&&event>=-.75&&drift<=1.25&&attackLoss<=1&&scoreDelta<=.35&&after.correlation()>=before.correlation()-.06;
        return new Assessment(directional,drift,event,attackLoss,scoreDelta,eligible);
    }
}
