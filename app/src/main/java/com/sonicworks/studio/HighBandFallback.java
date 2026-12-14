package com.sonicworks.studio;
import java.util.*;

/** Alternatives are mutually exclusive detector plans, not additional objectives. */
final class HighBandFallback {
    record Option(String label,HighFrequencyCorrection.Plan plan){}
    static boolean same(HighFrequencyCorrection.Plan a,HighFrequencyCorrection.Plan b){
        return a.band()==b.band()&&Arrays.equals(a.target(),b.target())&&Arrays.equals(a.eligible(),b.eligible())&&a.cut()==b.cut();
    }
    static List<Option> options(List<NormalizedHighBand.Ranked> ranked,HighFrequencyCorrection.Plan legacy){
        ArrayList<Option> out=new ArrayList<>();
        for(int i=0;i<Math.min(2,ranked.size());i++)out.add(new Option("Normalized rank "+(i+1),ranked.get(i).plan()));
        if(legacy.active()&&out.stream().noneMatch(x->same(x.plan(),legacy)))out.add(new Option("Legacy fallback",legacy));
        return List.copyOf(out);
    }
    // Prefer a robust pass, but never discard a valid borderline pass just for lack of margin.
    static boolean robust(double margin){return margin>=.01;}
    static boolean prefer(double candidate,double previous){return candidate>previous;}
}
