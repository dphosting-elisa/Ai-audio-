package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.*;
import java.nio.file.*;

/** Research-only raw handoff. Exact protected paired processing is never altered or shortened. */
public final class OrderAcrBridge {
    public enum Profile { VALVE_I("ACR Valve I",1), HYBRID_K("ACR Hybrid Tape K",2);
        public final String label;final int slot;Profile(String label,int slot){this.label=label;this.slot=slot;}
    }
    public record Capture(float[] excerpt,String inputF64Sha,String valveF64Sha,String tapeF64Sha,
                          String selectedF64Sha,String downstreamF32Sha,double commonGainDb,
                          AcrAuditionSession.Measurements measurements) {}
    private OrderAcrBridge(){}
    private static void require(boolean b,String message)throws IOException{if(!b)throw new IOException(message);}
    public static Capture render(Path rawF32,String expected,int frames,Profile profile,Path scratch,
                                  int start,int count,Path downstream,UnifiedAcrBridge.Progress progress)throws Exception{
        require(profile!=null&&UnifiedAcrBridge.supported(48000,2,24,frames),"Unsupported order capture");
        require(count>0&&count<=48000*20&&start>=0&&(long)start+count<=frames,"Invalid order excerpt");
        require(Files.size(rawF32)==8L*frames&&expected.equals(WorkbenchIo.hash(rawF32)),"Raw order input identity mismatch");
        require(downstream==null||!Files.exists(downstream),"Downstream snapshot exists");
        UnifiedAcrBridge.gate(scratch,progress);
        // All files belong to the caller's private research session; delete the complete
        // F64 pair after extracting the selected profile. Never quantize between stages.
        Path work=Files.createTempDirectory(scratch,"order-acr-pair-");boolean keep=false;
        try{
            Path input=work.resolve("source.f64"),run=work.resolve("pair");
            require(work.toFile().getUsableSpace()>48L*frames+(downstream==null?0:8L*frames)+64L*1024*1024,"Insufficient scratch for protected order capture");
            byte[] ib=new byte[8192*8],ob=new byte[8192*16];
            ByteBuffer src=ByteBuffer.wrap(ib).order(ByteOrder.LITTLE_ENDIAN),dst=ByteBuffer.wrap(ob).order(ByteOrder.LITTLE_ENDIAN);
            try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(rawF32)));
                var out=new BufferedOutputStream(Files.newOutputStream(input,StandardOpenOption.CREATE_NEW))){
                for(int at=0;at<frames;){WorkbenchIo.check();int n=Math.min(8192,frames-at);in.readFully(ib,0,n*8);src.clear();dst.clear();
                    for(int j=0;j<n*2;j++){float x=src.getFloat();require(Float.isFinite(x),"Nonfinite order input");dst.putDouble((double)x);}
                    out.write(ob,0,n*16);at+=n;}
                require(in.read()==-1,"Trailing order input bytes");
            }
            require(expected.equals(WorkbenchIo.hash(rawF32)),"Order input changed during widening");
            String raw64=AcrArtHarness.scan(input,frames,null);
            progress.update("Rendering protected full-recording Valve I and Hybrid Tape K pair");
            AcrArtHarness.render(input,run,48000,2,frames,raw64,false);
            String valve=AcrArtHarness.scan(run.resolve("valve.f64"),frames,null),tape=AcrArtHarness.scan(run.resolve("tape.f64"),frames,null);
            float[] excerpt=new float[count*2],buffer=new float[AcrAuditionSession.MAX_READ*2];
            String downstreamSha=null;double common;AcrAuditionSession.Measurements m;
            try(AcrAuditionSession session=AcrAuditionSession.open(input,run,frames,raw64,valve,tape)){
                m=session.measurements();common=session.commonGainDb();
                if(downstream!=null){
                    byte[] bytes=new byte[AcrAuditionSession.MAX_READ*8];ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
                    // session.read returns selected protected F64 output rounded only to
                    // downstream Float32; its ACR candidate already includes shared headroom.
                    try(var out=new BufferedOutputStream(Files.newOutputStream(downstream,StandardOpenOption.CREATE_NEW))){
                        for(int at=0;at<frames;){WorkbenchIo.check();int n=Math.min(AcrAuditionSession.MAX_READ,frames-at);
                            require(session.read(profile.slot,at,buffer,n)==n,"Short protected downstream read");
                            b.clear();for(int j=0;j<n*2;j++)b.putFloat(buffer[j]);out.write(bytes,0,n*8);
                            int from=Math.max(at,start),to=Math.min(at+n,start+count);
                            if(to>from)System.arraycopy(buffer,2*(from-at),excerpt,2*(from-start),2*(to-from));at+=n;
                        }
                    }
                    require(Files.size(downstream)==8L*frames,"Downstream capture length");
                    downstreamSha=WorkbenchIo.hash(downstream);
                }else for(int at=0;at<count;){WorkbenchIo.check();int n=Math.min(AcrAuditionSession.MAX_READ,count-at);
                    require(session.read(profile.slot,start+at,buffer,n)==n,"Short protected excerpt read");
                    System.arraycopy(buffer,0,excerpt,2*at,2*n);at+=n;
                }
            }
            AcrArtHarness.scan(run.resolve(profile==Profile.VALVE_I?"valve.f64":"tape.f64"),frames,profile==Profile.VALVE_I?valve:tape);
            require(expected.equals(WorkbenchIo.hash(rawF32)),"Order source changed during ACR");
            WorkbenchIo.check();
            var result=new Capture(excerpt,raw64,valve,tape,profile==Profile.VALVE_I?valve:tape,downstreamSha,common,m);
            keep=true;return result;
        }finally{
            try{WorkbenchIo.remove(work);}finally{if(!keep&&downstream!=null)Files.deleteIfExists(downstream);}
        }
    }
}
