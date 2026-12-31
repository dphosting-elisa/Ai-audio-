package com.sonicworks.studio;
import java.util.*;

final class ResultSummary {
    static String decision(AudioEngine.Result r){
        ArrayList<String> lines=new ArrayList<>();
        for(String line:r.report().split("\n")){
            if(line.startsWith("Integrated restoration: ")||line.startsWith("Integrated restoration re-verification: ")||line.startsWith("Integrated final verification: ")||line.startsWith("Local repairs accepted ")||line.startsWith("Corrective stages accepted ")||line.startsWith("Arbitration selected ")||line.startsWith("No verified repair: ")||line.startsWith("Final peak and metrics verification "))lines.add(line);
        }
        if(lines.isEmpty())lines.add("See technical report for processing decisions.");
        lines.add("Mapped target intervals: "+r.timeline().size());
        return String.join(" | ",lines);
    }
    static String describe(AudioEngine.Result r,String mode){
        var stages=new LinkedHashMap<String,Integer>();
        for(var region:r.timeline())stages.merge(region.stage(),1,Integer::sum);
        StringBuilder s=new StringBuilder(String.format(Locale.US,"%s\nLoudness %.2f → %.2f LUFS | estimated peak %.2f dBTP\nStereo correlation %.3f | near-full-scale samples %d\n",mode,r.before().lufs(),r.after().lufs(),r.after().estimatedPeak(),r.after().correlation(),r.after().clips()));
        for(String line:r.report().split("\n"))if(line.startsWith("Integrated restoration: ")||line.startsWith("Integrated restoration re-verification: ")||line.startsWith("Integrated final verification: ")||line.startsWith("Local repairs accepted ")||line.startsWith("Corrective stages accepted ")||line.startsWith("Arbitration selected ")||line.startsWith("No verified repair: "))s.append(line).append('\n');
        s.append(String.format(Locale.US,"Loudness change %+.2f LU | measured sample peak %.2f dBFS | RMS %.2f dBFS\n",r.after().lufs()-r.before().lufs(),r.after().samplePeak(),r.after().rms()));
        s.append("Delivery checks: ").append(r.after().clips()==0?"no near-full-scale samples":"near-full-scale samples present").append("; estimated peak ").append(String.format(Locale.US,"%.2f dBTP",r.after().estimatedPeak())).append(". Audition before export.\n");
        for(String line:r.report().split("\n"))if(line.startsWith("Cumulative restoration accepted")||line.startsWith("Cumulative complement refused")||line.startsWith("User-excluded local repair"))s.append(line).append('\n');
        if(stages.isEmpty())s.append("No mapped local correction intervals. Global processing, if any, is not included in the timeline.\n");
        else{for(var e:stages.entrySet())s.append(e.getKey()).append(": ").append(e.getValue()).append(" target intervals\n");}
        if(r.alternateName()!=null)s.append("Available alternate audition: ").append(r.alternateName()).append(".\n");
        return s.append("Compare with original before export. Full diagnostics remain available below; copy report includes every technical detail.").toString();
    }
}
