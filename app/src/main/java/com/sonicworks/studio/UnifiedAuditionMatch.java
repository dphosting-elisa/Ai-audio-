package com.sonicworks.studio;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Multi-candidate excerpt audition only. One attenuation-only match; verify actual PCM24 readback. */
final class UnifiedAuditionMatch {
    static final double CEILING=-1.05,TOLERANCE=.05;
    record Candidate(String name,float[] pcm,String provenance) {}
    record Clip(String name,Path path,String sha,double lufs,double peakDb,double gainDb,String provenance) {}
    record Plan(List<Clip> clips,int frames,int rate,double targetLufs,double headroomDb,String report) {}
    private static void require(boolean ok,String reason)throws IOException{if(!ok)throw new IOException(reason);}
    static Plan prepare(List<Candidate> candidates,int rate,Path dir)throws IOException{
        require(candidates!=null&&candidates.size()>=2&&candidates.size()<=5,"Choose original and one to four alternatives");
        require(rate==48000,"Unified audition requires 48 kHz");
        int samples=candidates.get(0).pcm().length;
        require((samples&1)==0&&samples>=6L*rate&&samples<=40L*rate,"Invalid excerpt length");
        int count=candidates.size();double[] lufs=new double[count],peak=new double[count],gains=new double[count];
        Set<String> names=new HashSet<>();double target=Double.POSITIVE_INFINITY,maxPeak=Double.NEGATIVE_INFINITY;
        for(int i=0;i<count;i++){
            var c=candidates.get(i);
            require(c.pcm().length==samples&&c.name()!=null&&!c.name().isBlank()&&names.add(c.name()),"Candidate alignment or identity mismatch");
            Audio a=new Audio(c.pcm(),rate,2);lufs[i]=analyse(a,false).lufs();peak[i]=ExportGuard.peak(a);
            require(Double.isFinite(lufs[i])&&lufs[i]>-70&&Double.isFinite(peak[i]),"Candidate excerpt is silent or nonfinite: "+c.name());
            target=Math.min(target,lufs[i]);
        }
        for(int i=0;i<count;i++){gains[i]=target-lufs[i];maxPeak=Math.max(maxPeak,peak[i]+gains[i]);}
        require(Arrays.stream(gains).allMatch(x->Double.isFinite(x)&&x>=-6),"Excerpt candidate loudness difference exceeds 6 dB; no match admitted");
        double headroom=Math.min(0,CEILING-maxPeak);target+=headroom;
        require(Double.isFinite(headroom)&&headroom>=-12,"Excessive common headroom");
        long bytes=44L+3L*samples;
        require(dir.toFile().getUsableSpace()>=bytes*count+16L*1024*1024,"Insufficient private audition storage");
        List<Clip> clips=new ArrayList<>();double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        StringBuilder report=new StringBuilder(String.format(Locale.US,"Unified SAME-PASSAGE audition: %.3f LUFS target; %.3f dB shared headroom.\nActual 24-bit local WAV readback (4× independent peak estimate; not certified).\n",target,headroom));
        for(int i=0;i<count;i++){
            var c=candidates.get(i);double gainDb=gains[i]+headroom,gain=Math.pow(10,gainDb/20);
            require(gain<=1&&gain>0,"Invalid audition attenuation");
            Path file=dir.resolve("slot-"+i+".wav");
            try(OutputStream out=Files.newOutputStream(file,StandardOpenOption.CREATE_NEW)){writeWav(out,new Audio(c.pcm(),rate,2),24,gain,false);}
            var wav=DsrWorkbenchSession.parse(file);
            require(wav.rate()==rate&&wav.bits()==24&&wav.frames()==samples/2,"Audition readback format mismatch");
            Audio decoded=readWav(file.toFile());
            require(decoded.pcm().length==samples,"Audition sample count mismatch");
            for(int s=0;s<samples;s++){
                if((s&65535)==0)DsrWorkbenchSession.check();
                double q=Math.rint(c.pcm()[s]*gain*8388608.0);
                require(Double.isFinite(q)&&q>=-8388608&&q<=8388607&&decoded.pcm()[s]==(float)(q/8388608.0),"Audition quantization mismatch");
            }
            double lu=analyse(decoded,false).lufs(),pk=ExportGuard.peak(decoded);
            require(Double.isFinite(lu)&&Math.abs(lu-target)<=TOLERANCE&&Double.isFinite(pk)&&pk<=CEILING+.02,"Audition level or peak gate failed: "+c.name());
            low=Math.min(low,lu);high=Math.max(high,lu);
            String sha=DsrWorkbenchSession.hash(file);
            clips.add(new Clip(c.name(),file,sha,lu,pk,gainDb,c.provenance()));
            report.append(String.format(Locale.US,"%s: %.3f LUFS / %.3f dBTP estimate; excerpt gain %+.3f dB\n%s\nAudition WAV SHA-256: %s\n",c.name(),lu,pk,gainDb,c.provenance(),sha));
        }
        require(high-low<=TOLERANCE,"Audition readback loudness spread failed");
        report.append("Source/candidate alignment and quantization: PASS. Preview only; no master/export admission or subjective winner.");
        return new Plan(List.copyOf(clips),samples/2,rate,target,headroom,report.toString());
    }
}
