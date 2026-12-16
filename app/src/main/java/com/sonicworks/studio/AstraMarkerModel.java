package com.sonicworks.studio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Read-only, bounded waveform envelope and millisecond marker editing.
 * Peak display is navigational only; no noise inference or DSP changes.
 */
final class AstraMarkerModel {
    static final int BIN_MS=10;
    record Envelope(float[] peaks,int durationMs){
        Envelope{peaks=peaks.clone();}
        @Override public float[] peaks(){return peaks.clone();}
    }
    record Mark(int startMs,int endMs){}
    private final int duration;
    private final ArrayList<Mark> marks=new ArrayList<>();
    private int cursor,length=500,viewportStart;
    AstraMarkerModel(int duration){
        if(duration<1200)throw new IllegalArgumentException("Recording too short for visual marking");
        this.duration=duration;navigate(duration/2);
    }
    static Envelope envelope(AudioEngine.Audio a)throws IOException{
        if(a==null||a.rate()!=48000||a.channels()!=2||a.frames()<57600||
                a.pcm().length>AudioEngine.MAX_SAMPLES)
            throw new IllegalArgumentException("Visual marking requires a 48 kHz stereo recording");
        int step=a.rate()*BIN_MS/1000;
        float[] peaks=new float[(a.frames()+step-1)/step];float[] x=a.pcm();
        for(int i=0;i<a.frames();i++){
            if((i&32767)==0)AudioEngine.interrupt();
            float l=x[2*i],r=x[2*i+1];
            if(!Float.isFinite(l)||!Float.isFinite(r))throw new IOException("Nonfinite waveform");
            peaks[i/step]=Math.max(peaks[i/step],Math.max(Math.abs(l),Math.abs(r)));
        }
        return new Envelope(peaks,(int)(1000L*a.frames()/a.rate()));
    }
    int duration(){return duration;}
    int cursor(){return cursor;}
    int length(){return length;}
    void cursor(int ms){cursor=Math.max(0,Math.min(duration,ms));}
    void navigate(int ms){cursor(ms);viewportStart=Math.max(0,Math.min(Math.max(0,duration-5000),cursor-2500));}
    void fineCursor(int ms){cursor(Math.max(zoomStart(),Math.min(zoomEnd(),ms)));}
    void length(int ms){length=Math.max(250,Math.min(1200,ms));}
    Mark current(){
        int start=Math.max(0,Math.min(duration-length,cursor-length/2));
        return new Mark(start,start+length);
    }
    int zoomStart(){return viewportStart;}
    int zoomEnd(){return Math.min(duration,zoomStart()+5000);}
    List<Mark> marks(){return List.copyOf(marks);}
    void add(){add(current());}
    private void add(Mark m){
        if(m.startMs<0||m.endMs>duration||m.endMs-m.startMs<250||m.endMs-m.startMs>1200)
            throw new IllegalArgumentException("Reference must be 0.25–1.20 s inside the recording.");
        if(marks.size()>=7)throw new IllegalArgumentException("Seven reference regions maximum.");
        for(Mark old:marks)if(m.startMs<old.endMs&&m.endMs>old.startMs)
            throw new IllegalArgumentException("Reference regions must not overlap.");
        marks.add(m);
    }
    void undo(){if(!marks.isEmpty())marks.remove(marks.size()-1);}
    void clear(){marks.clear();}
    void load(List<AstraProfile.Region> regions){
        var candidate=new AstraMarkerModel(duration);
        for(var r:regions)candidate.add(new Mark((int)Math.round(r.start()*1000),(int)Math.round(r.end()*1000)));
        marks.clear();marks.addAll(candidate.marks);
    }
    String text(){
        var sorted=new ArrayList<>(marks);sorted.sort(Comparator.comparingInt(Mark::startMs));
        StringBuilder out=new StringBuilder();
        for(Mark m:sorted){
            if(out.length()>0)out.append('\n');
            out.append(String.format(Locale.US,"%.3f - %.3f",m.startMs/1000.0,m.endMs/1000.0));
        }
        return out.toString();
    }
    String validatedText(){
        String result=text();AstraRegionText.parse(result,duration/1000.0);return result;
    }
}
