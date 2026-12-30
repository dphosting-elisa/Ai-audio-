package com.sonicworks.studio;

import java.util.*;
import static com.sonicworks.studio.RefinementDsp.*;

/** Optional audition intent, informed by four historical listening trials. Not a learned or automatic mastering rule. */
final class RefinementCalibratedAdvisor {
    record Trial(Recipe recipe,String explanation) {}
    static Trial clarity(RefinementBroadAdvisor.Advice data,int rate){
        Recipe empty=new Recipe("Reference-informed clarity",List.of(),List.of(),0,0);
        if(data==null||rate<8000||rate>192000||data.sampled()<12)
            return new Trial(empty,"Insufficient distributed evidence.");
        // Require majority eligible-window support and >=40% of all sampled windows. Rank by whole-recording vote coverage.
        // Eligible-only median can favor a band that appears in fewer musical sections.
        var best=data.evidence().stream().filter(e->e.hz()>=245&&e.hz()<=1261&&e.hz()<rate*.5&&
            e.eligible()>=Math.max(12,Math.ceil(.4*data.sampled()))&&e.medianDb()>=1.75&&
            e.votes()>=Math.ceil(.50*e.eligible())&&e.votes()>=Math.ceil(.40*data.sampled()))
            .max(Comparator.comparingInt(RefinementBroadAdvisor.Evidence::votes)
                .thenComparingDouble(RefinementBroadAdvisor.Evidence::medianDb)).orElse(null);
        if(best==null)return new Trial(empty,"No supported broad excess; clarity trial unavailable.");
        ArrayList<Filter> eq=new ArrayList<>();
        double depth=Math.rint(Math.min(1.5,.5*best.medianDb())*100)/100;
        eq.add(new Filter(Kind.PEAK,Math.rint(best.hz()*100)/100,.9,-depth));
        double lowMid=share(data,200,500)+share(data,500,1200),presence=share(data,1200,4000);
        double ratio=presence>0?lowMid/presence:0;
        // Presence is a separate explicit clarity intent. No vocal detector, target curve or
        // automatic boost. Require an occupied presence band and substantial relative low-mid energy.
        if(rate>=16000&&presence>=.03&&ratio>=1.5){
            double boost=Math.rint(Math.min(.8,.5+.1*Math.log(ratio)/Math.log(2))*100)/100;
            eq.add(new Filter(Kind.PEAK,2500,.8,boost));
        }
        String explanation=String.format(Locale.US,
            "Historical-recipe-informed optional clarity trial: %.0f Hz %+.2f dB; %d/%d sampled windows, eligible %d, median broad contrast %+.2f dB. %s Low-mid/presence energy ratio %.2f (not masking or vocal recognition). No bass or side EQ inferred.",
            best.hz(),-depth,best.votes(),data.sampled(),best.eligible(),best.medianDb(),
            eq.size()>1?String.format(Locale.US,"Explicit presence intent: 2500 Hz +%.2f dB.",eq.get(1).db()):"No presence lift offered.",ratio);
        return new Trial(new Recipe("Reference-informed clarity",eq,List.of(),0,0),explanation);
    }
    private static double share(RefinementBroadAdvisor.Advice data,double lo,double hi){
        for(var s:data.spatial())if(s.lowHz()==lo&&s.highHz()==hi)return s.share();
        return 0;
    }
}
