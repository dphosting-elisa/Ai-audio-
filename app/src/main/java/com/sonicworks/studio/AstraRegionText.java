package com.sonicworks.studio;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** UI text parser. Engine performs the same independent validity and spectral checks. */
final class AstraRegionText {
    private AstraRegionText(){}
    static List<AstraProfile.Region> parse(String input,double duration){
        if(input==null||input.length()>2000||!Double.isFinite(duration)||duration<=0)
            throw new IllegalArgumentException("Invalid reference text or duration.");
        ArrayList<AstraProfile.Region> out=new ArrayList<>();
        for(String raw:input.split("\\R")){
            String line=raw.trim();if(line.isEmpty())continue;
            String[] pair=line.split("[-–—]",-1);
            if(pair.length!=2)throw new IllegalArgumentException("Use one start - end range per line.");
            double a=time(pair[0]),b=time(pair[1]);
            if(a<0||b>duration||b-a<.25-1e-9||b-a>1.2+1e-9)
                throw new IllegalArgumentException("References must be 0.25–1.20 s and inside the recording.");
            out.add(new AstraProfile.Region(a,b));
        }
        if(out.size()<4||out.size()>7)throw new IllegalArgumentException("Enter four to seven reference ranges.");
        out.sort(Comparator.comparingDouble(AstraProfile.Region::start));
        boolean[] thirds=new boolean[3];
        for(int i=0;i<out.size();i++){
            var r=out.get(i);
            if(i>0&&r.start()<out.get(i-1).end())throw new IllegalArgumentException("Reference ranges must not overlap.");
            thirds[Math.min(2,(int)(3*(r.start()+r.end())/(2*duration)))]=true;
        }
        int n=0;for(boolean b:thirds)if(b)n++;
        if(n<2)throw new IllegalArgumentException("Select reference ranges across at least two thirds of the track.");
        return List.copyOf(out);
    }
    private static double time(String raw){
        String s=raw.trim();
        if(!s.matches("[0-9]+(:[0-9]{1,2})?(\\.[0-9]+)?"))
            throw new IllegalArgumentException("Use seconds or m:ss.s timestamps.");
        try{
            String[] p=s.split(":");double v=Double.parseDouble(p[p.length-1]);
            if(p.length==2){if(v>=60)throw new IllegalArgumentException("Seconds must be less than 60.");v+=60*Double.parseDouble(p[0]);}
            if(!Double.isFinite(v))throw new IllegalArgumentException("Invalid timestamp.");
            return v;
        }catch(NumberFormatException e){throw new IllegalArgumentException("Invalid timestamp.");}
    }
}
