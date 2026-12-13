package com.sonicworks.studio;
import java.util.*;

final class ResultSummary {
    static String describe(AudioEngine.Result r,String mode){
        var stages=new LinkedHashMap<String,Integer>();
        for(var region:r.timeline())stages.merge(region.stage(),1,Integer::sum);
        StringBuilder s=new StringBuilder(String.format(Locale.US,"%s\nLoudness %.2f → %.2f LUFS | estimated peak %.2f dBTP\nStereo correlation %.3f | near-full-scale samples %d\n",mode,r.before().lufs(),r.after().lufs(),r.after().estimatedPeak(),r.after().correlation(),r.after().clips()));
        for(String line:r.report().split("\n"))if(line.startsWith("Corrective stages accepted ")){s.append(line).append('\n');break;}
        if(stages.isEmpty())s.append("No mapped local correction intervals. Global processing, if any, is not included in the timeline.\n");
        else{for(var e:stages.entrySet())s.append(e.getKey()).append(": ").append(e.getValue()).append(" target intervals\n");}
        return s.append("Compare with original before export. Full diagnostics remain available below; copy report includes every technical detail.").toString();
    }
}
