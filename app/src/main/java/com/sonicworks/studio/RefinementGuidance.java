package com.sonicworks.studio;

import java.util.Locale;
import static com.sonicworks.studio.RefinementDsp.*;

/** Research audition-routing policy only. Votes estimate persistence, not musical quality. */
final class RefinementGuidance {
    static final double COVERAGE_MARGIN=.15;
    record Choice(Recipe recipe,String reason,double narrowCoverage,double broadCoverage) {}
    static Choice choose(RefinementAdvisor.Advice narrow,RefinementBroadAdvisor.Advice broad){
        double nc=narrowCoverage(narrow),bc=broadCoverage(broad);
        if(narrow.recipe().bypass()&&broad.tonal().bypass())
            return new Choice(narrow.recipe(),"Bypass — no supported research proposal",nc,bc);
        // Compare whole-recording vote coverage rather than incomparable narrow and broad contrast dB.
        // A broad multi-filter plan uses its weakest supported bell. In an ambiguous case,
        // keep the existing single-bell route first. The other route remains selectable.
        boolean overlap=false;
        for(Filter n:narrow.recipe().eq())for(Filter b:broad.tonal().eq())
            if(Math.abs(Math.log(n.hz()/b.hz())/Math.log(2))<=.5)overlap=true;
        boolean useBroad=!broad.tonal().bypass()&&(narrow.recipe().bypass()||(!overlap&&bc>nc+COVERAGE_MARGIN));
        Recipe selected=useBroad?broad.tonal():narrow.recipe();
        String reason=String.format(Locale.US,
            "%s first audition — distributed-window vote coverage: narrow %.0f%%, broad %.0f%%. %s Coverage is not a quality score; compare with Original.",
            useBroad?"Broad tonal":"Narrow contrast",nc*100,bc*100,overlap?" Overlapping stereo evidence; narrower trial retained.":"");
        return new Choice(selected,reason,nc,bc);
    }
    private static double narrowCoverage(RefinementAdvisor.Advice a){
        if(a.recipe().bypass()||a.windows()<=0)return 0;
        var fs=a.recipe().eq().isEmpty()?a.recipe().side():a.recipe().eq();
        var ev=a.recipe().eq().isEmpty()?a.spatial():a.stereo();
        double coverage=1;
        for(Filter f:fs){
            double v=0;for(var e:ev)if(Math.abs(e.hz()-f.hz())<.01)v=Math.max(v,e.votes()/(double)a.windows());
            coverage=Math.min(coverage,v);
        }
        return coverage;
    }
    private static double broadCoverage(RefinementBroadAdvisor.Advice a){
        if(a.tonal().bypass()||a.sampled()<=0)return 0;
        double coverage=1;
        for(Filter f:a.tonal().eq()){
            double v=0;for(var e:a.evidence())if(Math.abs(e.hz()-f.hz())<.011)v=Math.max(v,e.votes()/(double)a.sampled());
            coverage=Math.min(coverage,v);
        }
        return coverage;
    }
}
