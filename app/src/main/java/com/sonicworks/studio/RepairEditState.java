package com.sonicworks.studio;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;
/** Exact selection + exclusions are one immutable edit identity. */
record RepairEditState(Edit edit,Set<CorrectionTimeline.Region> exclusions){
    static final int LIMIT=4096;
    RepairEditState{
        Objects.requireNonNull(edit);exclusions=Set.copyOf(exclusions);
        if(exclusions.size()>LIMIT)throw new IllegalArgumentException("Too many local exclusions");
        if(!exclusions.isEmpty()&&!Set.of("Restoration Lab","Impulse Repair Audition",IntegratedStudio.MODE).contains(edit.mode()))throw new IllegalArgumentException("Local exclusions require a restoration mode");
        for(var r:exclusions)if(!Set.of("Impulse repair","Plateau reconstruction").contains(r.stage())||r.startFrame()<0||r.endFrame()<=r.startFrame()||r.endFrame()>edit.end()-edit.start())throw new IllegalArgumentException("Invalid local exclusion interval");
    }
    String encode(){
        StringBuilder s=new StringBuilder();var sorted=new ArrayList<>(exclusions);sorted.sort(Comparator.comparing(CorrectionTimeline.Region::stage).thenComparingInt(CorrectionTimeline.Region::startFrame).thenComparingInt(CorrectionTimeline.Region::endFrame));
        for(var r:sorted)s.append(r.stage().equals("Impulse repair")?"I":"P").append(':').append(r.startFrame()).append(':').append(r.endFrame()).append(';');
        return s.toString();
    }
    static RepairEditState decode(Edit e,String encoded){
        if(encoded.length()>LIMIT*32)throw new IllegalArgumentException("Invalid local exclusion record");
        if(encoded.isEmpty())return new RepairEditState(e,Set.of());
        Set<CorrectionTimeline.Region> regions=new LinkedHashSet<>();
        for(String item:encoded.split(";")){
            String[] v=item.split(":",-1);
            if(v.length!=3||!Set.of("I","P").contains(v[0]))throw new IllegalArgumentException("Invalid local exclusion record");
            var r=new CorrectionTimeline.Region(v[0].equals("I")?"Impulse repair":"Plateau reconstruction",Integer.parseInt(v[1]),Integer.parseInt(v[2]));
            if(!regions.add(r)||regions.size()>LIMIT)throw new IllegalArgumentException("Duplicate or excessive local exclusion record");
        }
        return new RepairEditState(e,regions);
    }
}
