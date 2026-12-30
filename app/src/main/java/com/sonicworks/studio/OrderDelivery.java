package com.sonicworks.studio;

import com.sonicworks.studio.dsr.DsrGhResearchSession;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Delivery gate for a caller-owned full-track F32 candidate. No DSP, export UI or route choice. */
final class OrderDelivery {
    record Verified(Path path,String sha,String pcmSha,long bytes,int frames,double lufs,double peakDb,double maxError,String sourceSha,String candidateSha) {}
    private static void require(boolean ok,String reason)throws IOException{DsrWorkbenchSession.require(ok,reason);}
    private static int quant(float x)throws IOException{
        require(Float.isFinite(x)&&x>=-1&&x<1,"PCM24 candidate out of range");
        long q=(long)Math.rint(x*8388608.0);require(q>=-8388608&&q<=8388607,"PCM24 quantization overflow");return (int)q;
    }
    /** Gain is computed from original + selected full-track candidate and independently remeasured. */
    static Verified verify(DsrGhResearchSession.Input original,DsrGhResearchSession.Input candidate,Path originalWav,String wavSha,Path outputDir)throws IOException{
        require(original!=null&&candidate!=null&&original.rate()==48000&&candidate.rate()==48000&&original.frames()==candidate.frames(),"Full-track alignment");
        require(wavSha!=null&&wavSha.equals(DsrWorkbenchSession.hash(originalWav)),"Original WAV changed");
        require(original.equals(DsrGhResearchSession.inspect(original.file(),48000))&&candidate.equals(DsrGhResearchSession.inspect(candidate.file(),48000)),"Raw source or candidate changed");
        DsrAuditionMatch.Plan plan=DsrAuditionMatch.prepare(List.of(new DsrAuditionMatch.Named("Original",original),new DsrAuditionMatch.Named("Selected research route",candidate)));
        var matched=plan.entries().get(1);
        require(Math.abs(matched.gainDb())<=12&&Double.isFinite(matched.gainDb()),"Delivery gain invalid");
        require(outputDir.toFile().getUsableSpace()>6L*candidate.frames()+DsrWorkbenchSession.RESERVE,"Insufficient private delivery storage");
        Path target=Files.createTempFile(outputDir,"order-delivery-", ".wav");boolean complete=false;
        try{
            double gain=Math.pow(10,matched.gainDb()/20);
            byte[] read=new byte[8192*8],write=new byte[8192*6];ByteBuffer b=ByteBuffer.wrap(read).order(ByteOrder.LITTLE_ENDIAN);
            try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(candidate.file())));
                var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(target,StandardOpenOption.TRUNCATE_EXISTING)))){
                DsrWorkbenchSession.header(out,candidate.frames(),48000,24);
                for(int at=0;at<candidate.frames();){DsrWorkbenchSession.check();int n=Math.min(8192,candidate.frames()-at);in.readFully(read,0,n*8);b.clear();
                    for(int j=0;j<2*n;j++){int q=quant((float)(b.getFloat()*gain));write[j*3]=(byte)q;write[j*3+1]=(byte)(q>>8);write[j*3+2]=(byte)(q>>16);}
                    out.write(write,0,n*6);at+=n;}
                require(in.read()==-1,"Candidate grew during export");
            }
            var info=DsrWorkbenchSession.parse(target);
            require(info.frames()==candidate.frames()&&info.rate()==48000&&info.bits()==24&&info.offset()==44,"Delivery WAV format/frame mismatch");
            MessageDigest digest=DsrWorkbenchSession.digest();DeliveryMeter meter=new DeliveryMeter(48000,2);double maxError=0;
            try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(candidate.file())));var wav=new RandomAccessFile(target.toFile(),"r")){
                wav.seek(44);for(int at=0;at<candidate.frames();){DsrWorkbenchSession.check();int n=Math.min(8192,candidate.frames()-at);in.readFully(read,0,n*8);wav.readFully(write,0,n*6);digest.update(write,0,n*6);b.clear();
                    for(int j=0;j<2*n;j++){float scaled=(float)(b.getFloat()*gain);
                        int q=(write[3*j]&255)|((write[3*j+1]&255)<<8)|(write[3*j+2]<<16);
                        require(q==quant(scaled),"Delivery PCM24 readback changed");
                        maxError=Math.max(maxError,Math.abs(scaled-q/8388608.0));meter.put(q);}
                    at+=n;}
                require(in.read()==-1&&wav.read()==-1,"Delivery length mismatch");
            }
            var measured=meter.finish();
            require(maxError<=.5/8388608.0+1e-15&&Math.abs(measured.lufs()-matched.after().lufs())<=.05&&Math.abs(measured.truePeakDb()-matched.after().peakDbtpEstimate())<=.01&&measured.truePeakDb()<=-1.0,"Delivery loudness, peak or quantization gate");
            require(candidate.equals(DsrGhResearchSession.inspect(candidate.file(),48000))&&original.equals(DsrGhResearchSession.inspect(original.file(),48000))&&wavSha.equals(DsrWorkbenchSession.hash(originalWav)),"Input changed during delivery");
            String sha=DsrWorkbenchSession.hash(target);complete=true;
            return new Verified(target,sha,DsrWorkbenchSession.hex(digest.digest()),Files.size(target),candidate.frames(),measured.lufs(),measured.truePeakDb(),maxError,wavSha,candidate.sha256());
        }finally{if(!complete)Files.deleteIfExists(target);}
    }
}

