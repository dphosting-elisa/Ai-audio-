package com.sonicworks.studio;

import com.sonicworks.studio.dsr.DsrGhResearchSession;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Research audition gain plan only. Uses Studio's existing streaming independent
 * meter without modifying it. One common peak-safe attenuation, no mastering DSP,
 * limiter or compression. Raw candidate files remain unchanged.
 * This plan is not the gain alignment required before historical H processing.
 */
public final class DsrAuditionMatch {
    public static final double CEILING_DBTP_EST=-1.05,TOLERANCE_LU=.05;
    public record Named(String label,DsrGhResearchSession.Input input){}
    public record Measurement(double lufs,double peakDbtpEstimate){}
    public record Entry(Named candidate,Measurement before,double gainDb,Measurement after){}
    public record Plan(double referenceLufs,double commonGainDb,double matchedTargetLufs,List<Entry> entries){}
    private DsrAuditionMatch(){}
    public static float scaleSample(float sample,double gainDb){return (float)(sample*Math.pow(10,gainDb/20));}
    public static Plan prepare(List<Named> candidates)throws IOException{
        if(candidates==null||candidates.size()<2||candidates.size()>6)throw new IOException("Choose original and one to five candidates");
        Named reference=candidates.get(0);if(reference==null||reference.input()==null)throw new IOException("Missing audition reference");
        var base=reference.input();if(base.rate()<8000||base.rate()>96000||base.frames()<1||base.frames()>18_000_000)throw new IOException("Invalid audition layout");Set<String> labels=new HashSet<>();List<Measurement> before=new ArrayList<>();
        for(Named c:candidates){
            if(c==null||c.label()==null||c.label().isBlank()||!labels.add(c.label())||c.input()==null||c.input().rate()!=base.rate()||c.input().frames()!=base.frames())throw new IOException("Invalid or unaligned audition entries");
            before.add(measure(c.input(),0));
        }
        double target=before.get(0).lufs(),peak=-Double.MAX_VALUE;double[] gains=new double[candidates.size()];
        for(int i=0;i<gains.length;i++){
            gains[i]=target-before.get(i).lufs();
            if(!Double.isFinite(gains[i])||Math.abs(gains[i])>12)throw new IOException("Research loudness adjustment exceeds 12 dB admission");
            peak=Math.max(peak,before.get(i).peakDbtpEstimate()+gains[i]);
        }
        double common=Math.min(0,CEILING_DBTP_EST-peak);List<Entry> entries=new ArrayList<>();
        for(int i=0;i<gains.length;i++){
            double gain=gains[i]+common;Measurement after=measure(candidates.get(i).input(),gain);
            if(Math.abs(after.lufs()-(target+common))>TOLERANCE_LU||after.peakDbtpEstimate()>CEILING_DBTP_EST+.001)
                throw new IOException("Matched-loudness or peak verification failed for "+candidates.get(i).label());
            entries.add(new Entry(candidates.get(i),before.get(i),gain,after));
        }
        return new Plan(target,common,target+common,List.copyOf(entries));
    }
    private static Measurement measure(DsrGhResearchSession.Input x,double gainDb)throws IOException{
        long length=x.frames()*8L;if(Files.size(x.file())!=length)throw new IOException("Audition source length changed");
        MessageDigest md;try{md=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException ex){throw new IOException(ex);}
        DeliveryMeter meter=new DeliveryMeter(x.rate(),2);
        double gain=Math.pow(10,gainDb/20);byte[] raw=new byte[32768];ByteBuffer b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);long count=0;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(x.file())))){
            while(count<length){
                AudioEngine.interrupt();int n=(int)Math.min(raw.length,length-count);in.readFully(raw,0,n);md.update(raw,0,n);b.clear();
                for(int i=0;i<n/4;i++){float v=b.getFloat();if(!Float.isFinite(v))throw new IOException("Invalid audition sample");meter.putSample((float)(v*gain));}
                count+=n;
            }
            if(in.read()!=-1)throw new IOException("Unexpected extra audition data");
        }
        StringBuilder hex=new StringBuilder(64);char[] digits="0123456789abcdef".toCharArray();for(byte v:md.digest())hex.append(digits[(v>>>4)&15]).append(digits[v&15]);
        if(!x.sha256().equals(hex.toString()))throw new IOException("Audition source hash changed");
        var m=meter.finish();
        if(m.shortTrack()||!Double.isFinite(m.lufs())||m.lufs()<=-70||!Double.isFinite(m.truePeakDb())||m.truePeakDb()<=-300)throw new IOException("No reliable integrated loudness for audition");
        return new Measurement(m.lufs(),m.truePeakDb());
    }
}
