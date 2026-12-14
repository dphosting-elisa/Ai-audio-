package com.sonicworks.studio;
import static com.sonicworks.studio.AudioEngine.*;
import java.util.Locale;

/** Evidence-selected production trial, not genre classification or a learned preference model. */
final class ProducerPro {
    record Plan(String mix,String detail,String reason){
        boolean active(){return !mix.isEmpty()||!detail.isEmpty();}
        String describe(){return "Auto Producer Pro: "+(mix.isEmpty()?"mix polish skipped":mix)+(detail.isEmpty()?"":" + "+detail)+". "+reason;}
    }
    static Plan choose(QualityIntelligence.Signature s,ProducerTone.Choice c,Metrics before,int channels){
        if(!s.broadband())return new Plan("","","Insufficient broadband evidence.");
        String mix=switch(c.mode()){case "Creative Clarity"->"Dynamic Presence";case "Creative Depth"->channels==2?"Stereo Precision":"";case "Creative Warmth"->"Harshness Control";case "Section Master"->"Dynamic Presence";default->"";};
        String detail=s.highEvent()>5.5?"Intelligent De-Esser":"";
        if(mix.isEmpty()&&channels==2&&before.correlation()>.88&&ProducerTone.sum(s.average(),2,6)<.45)mix="Stereo Precision";
        return new Plan(mix,detail,"Broadband spectral ratios and event evidence; modest trial strengths. No automatic harmonic or bass boost.");
    }
    static double benefit(Plan plan,ProducerTone.Choice c,QualityIntelligence.Signature source,QualityIntelligence.Signature out,Metrics before,Metrics after){
        double b=ProducerTone.benefit(c,out,before,after);
        if(c.mode().equals("None")&&plan.mix().equals("Stereo Precision"))b=Math.max(0,(before.correlation()-after.correlation())*20);
        if(plan.detail().equals("Intelligent De-Esser"))b+=Math.max(0,Math.min(.5,(source.highEvent()-out.highEvent())*.2));
        return b;
    }
}
