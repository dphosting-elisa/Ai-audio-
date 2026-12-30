package com.sonicworks.studio;

import java.io.InterruptedIOException;
import java.util.*;
import static com.sonicworks.studio.RefinementDsp.*;

/** Low-storage excerpt from a continuous full-source filter state. Never a delivery render. */
final class RefinementExcerpt {
    static final int SECONDS=20;
    record Range(int start,int frames) {}
    record Samples(Range range,float[] original,float[] refined) {}
    record Section(int start,double power) {}
    static Range select(float[] pcm,int rate)throws InterruptedIOException{
        if(rate<8000||rate>192000||pcm.length==0||(pcm.length&1)!=0)throw new IllegalArgumentException("Invalid stereo source");
        int total=pcm.length/2,count=Math.min(total,rate*SECONDS);
        if(total<3L*rate)throw new IllegalArgumentException("At least 3 seconds required for audition");
        ArrayList<Section> sections=new ArrayList<>();
        // Distributed consecutive 20-second candidates, plus tail. Sample power only.
        // Select upper-middle active energy; not a chorus/vocal/genre detector.
        for(int start=0;;){
            interrupt();double sum=0;int used=0;
            for(int f=start;f<start+count;f+=16){if((used&4095)==0)interrupt();double l=pcm[2*f],r=pcm[2*f+1];if(!Double.isFinite(l)||!Double.isFinite(r))throw new IllegalArgumentException("Nonfinite source");sum+=(l*l+r*r)*.5;used++;}
            sections.add(new Section(start,sum/used));
            if(start==total-count)break;
            start=(int)Math.min((long)total-count,(long)start+count);
        }
        double max=sections.stream().mapToDouble(Section::power).max().orElse(0);
        if(max<=1e-8)throw new IllegalArgumentException("No active excerpt");
        var active=sections.stream().filter(s->s.power()>=Math.max(1e-8,max*.001)).sorted(
            Comparator.comparingDouble(Section::power).thenComparingInt(Section::start)).collect(java.util.stream.Collectors.toList());
        return new Range(active.get((int)Math.round(.66*(active.size()-1))).start(),count);
    }
    static Samples render(float[] pcm,int rate,Recipe recipe,Range range)throws InterruptedIOException{
        if(pcm.length==0||(pcm.length&1)!=0||range.start()<0||range.frames()<1||range.frames()>rate*SECONDS||
            (long)range.start()+range.frames()>pcm.length/2||recipe.bypass())
            throw new IllegalArgumentException("Invalid excerpt");
        int from=range.start(),end=from+range.frames();
        float[] orig=Arrays.copyOfRange(pcm,from*2,end*2),out=new float[orig.length];
        State state=new State(recipe,rate);
        for(int frame=0;frame<end;frame++){
            if((frame&16383)==0)interrupt();
            state.tick(pcm[2*frame],pcm[2*frame+1]);
            if(frame>=from){
                int i=(frame-from)*2;
                out[i]=(float)state.l;out[i+1]=(float)state.r;
                if(!Float.isFinite(out[i])||!Float.isFinite(out[i+1]))throw new IllegalArgumentException("Nonfinite excerpt output");
            }
        }
        return new Samples(range,orig,out);
    }
}
