package com.sonicworks.studio;
import java.util.*;

/** Accepted control targets, not an exact sample-difference or audible-effect map. */
final class CorrectionTimeline {
    record Region(String stage,int startFrame,int endFrame){
        String label(int rate,int offset){if((endFrame-startFrame)/(double)rate<.01)return String.format(Locale.US,"%s | %.6f–%.6f s | frames %d–%d (exclusive end)",stage,(startFrame+(long)offset)/(double)rate,(endFrame+(long)offset)/(double)rate,startFrame+(long)offset,endFrame+(long)offset);return String.format(Locale.US,"%s | %s–%s",stage,clock((startFrame+(long)offset)/(double)rate),clock((endFrame+(long)offset)/(double)rate));}
    }
    static String clock(double seconds){long cs=Math.round(seconds*100);return String.format(Locale.US,"%02d:%02d.%02d",cs/6000,(cs/100)%60,cs%100);}
    static List<Region> regions(String stage,boolean[] mask,int block,int frames){
        ArrayList<Region> out=new ArrayList<>();int start=-1;
        for(int i=0;i<=mask.length;i++){boolean on=i<mask.length&&mask[i];if(on&&start<0)start=i;if(!on&&start>=0){int from=(int)Math.min(frames,(long)start*block),to=(int)Math.min(frames,(long)i*block);if(to>from)out.add(new Region(stage,from,to));start=-1;}}
        return List.copyOf(out);
    }
    static boolean[] union(boolean[][] masks){int n=0;for(boolean[] m:masks)n=Math.max(n,m.length);boolean[] result=new boolean[n];for(boolean[] m:masks)for(int i=0;i<m.length;i++)result[i]|=m[i];return result;}
    static String describe(List<Region> regions,int rate,int offset){
        if(regions.isEmpty())return "Correction timeline: no mapped local targets. Global stages, if any, are not mapped.";
        StringBuilder s=new StringBuilder("Correction timeline: accepted control targets (source time; smoothing and gain compensation may affect audio outside these intervals). "+regions.size()+" contiguous intervals.\\n");
        int n=Math.min(40,regions.size());for(int i=0;i<n;i++)s.append(regions.get(i).label(rate,offset)).append('\n');
        if(n<regions.size())s.append("Report limited to first 40; full timeline available in Studio.");
        return s.toString().replace("\\n","\n").trim();
    }
}
