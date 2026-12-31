package com.sonicworks.studio;
import java.util.Locale;
/** Evidence summary, not an audio quality score. Missing evidence never passes. */
final class ReleaseSummary {
    record Codec(int completed,int independent,int aligned,double worstPeak,long rails,long overs,long interpolated){
        String status(double ceiling){
            if(completed>0&&(worstPeak>ceiling||rails>0||overs>0||interpolated>0))return "REVIEW — measured peak/rail advisory";
            if(completed!=4||independent!=4)return "INCOMPLETE — independent float coverage";
            return "PASS — observed codec peak/rail checks";
        }
        String describe(double ceiling){
            return String.format(Locale.US,"%s; profiles %d/4, independent float %d/4, aligned %d/4; worst peak %s; rails %d, sample overs %d, interpolated overs %d.",
                status(ceiling),completed,independent,aligned,completed==0?"not measured":String.format(Locale.US,"%.3f dBTP",worstPeak),rails,overs,interpolated);
        }
    }
    static String delivery(double renderLufs,double decodedLufs,boolean shortTrack){
        if(shortTrack)return "REVIEW — short-clip loudness fallback";
        if(!Double.isFinite(renderLufs)||!Double.isFinite(decodedLufs))return "INCOMPLETE — invalid meter";
        if(renderLufs<-70&&decodedLufs<-70)return "REVIEW — both below loudness gate";
        return Math.abs(renderLufs-decodedLufs)<=.10?"PASS — decoded loudness agrees":"REVIEW — decoded loudness differs";
    }
    static String line(String x){return x==null?"":x.replace('\r',' ').replace('\n',' ');}
    static boolean sourceMatches(String stored,String actual){
        return actual!=null&&actual.matches("[0-9a-f]{64}")&&(stored==null||stored.isEmpty()||stored.equals(actual));
    }
    /** Fixed-width CSV fields, no stale or shifted columns. */
    static String csv(String... fields){
        StringBuilder b=new StringBuilder();
        for(String s:fields){if(b.length()>0)b.append(',');b.append('"').append((s==null?"":s).replace("\"","\"\"")).append('"');}
        return b.append('\n').toString();
    }
}
