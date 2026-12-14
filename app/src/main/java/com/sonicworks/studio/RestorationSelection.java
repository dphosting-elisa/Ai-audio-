package com.sonicworks.studio;
import java.util.*;
/** Exact local target interval exclusions; identical time/type across channels is one group. */
final class RestorationSelection {
    static LocalRestoration.Plan filter(LocalRestoration.Plan p,Set<CorrectionTimeline.Region> excluded){
        ArrayList<LocalRestoration.Event> keep=new ArrayList<>();int clips=0,clicks=0;
        for(var e:p.events()){
            var key=new CorrectionTimeline.Region(e.clip()?"Plateau reconstruction":"Impulse repair",e.start(),e.end());
            if(excluded.contains(key))continue;
            keep.add(e);if(e.clip())clips++;else clicks++;
        }
        return new LocalRestoration.Plan(List.copyOf(keep),clips,clicks,p.refused());
    }
    static CorrectionTimeline.Region localKey(CorrectionTimeline.Region r){
        String stage=r.stage().startsWith("Restore: ")?r.stage().substring(9):r.stage();
        if(!stage.equals("Impulse repair")&&!stage.equals("Plateau reconstruction"))return null;
        return new CorrectionTimeline.Region(stage,r.startFrame(),r.endFrame());
    }
}
