package com.sonicworks.studio.dsr;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import static com.sonicworks.studio.dsr.Dsr01ResearchSession.Mode.*;

public final class Dsr01SessionSmoke {
    static void require(boolean condition,String reason){if(!condition)throw new AssertionError(reason);}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("dsr01-session-smoke-"),src=root.resolve("source.f32");int frames=144017;
        try{
            ByteBuffer pcm=ByteBuffer.allocate(frames*8).order(ByteOrder.LITTLE_ENDIAN);
            for(int i=0;i<frames;i++){
                double envelope=.2+.8*(.5+.5*Math.sin(i*.00017));
                pcm.putFloat((float)(envelope*.17*Math.sin(i*.032)+.003*Math.sin(i*.89)));
                pcm.putFloat((float)(envelope*.13*Math.sin(i*.045)+.005*Math.cos(i*.77)));
            }
            Files.write(src,pcm.array(),StandardOpenOption.CREATE_NEW);
            String hash=Dsr01Cli.hash(src),cHash;Path ePath;
            try(var session=new Dsr01ResearchSession(src,48000,root)){
                require(hash.equals(session.sourceSha256()),"Source identity");
                var e=session.render(E_RECONSTRUCTION);ePath=e.rawFloat32();
                var c=session.render(C_EXPRESSIVE_CLEAN);cHash=c.sha256();
                var d=session.render(D_DEHISS);
                for(var candidate:new Dsr01ResearchSession.Candidate[]{e,c,d}){
                    require(candidate.frames()==frames&&Files.size(candidate.rawFloat32())==frames*8L,"Candidate length");
                    require(candidate.sha256().equals(Dsr01Cli.hash(candidate.rawFloat32())),"Candidate readback");
                }
                require(c.reconstruction()!=null&&c.dehiss()!=null&&d.reconstruction()==null,"C and D isolation");
                require(session.render(C_EXPRESSIVE_CLEAN)==c,"Cached validated candidate");
                try(var f=Files.list(ePath.getParent())){require(f.count()==3,"No extraneous scratch");}
                require(hash.equals(Dsr01Cli.hash(src)),"Source preserved");
            }
            require(!Files.exists(ePath.getParent()),"Session deletion");
            try(var session=new Dsr01ResearchSession(src,48000,root)){
                var c=session.render(C_EXPRESSIVE_CLEAN);
                require(cHash.equals(c.sha256()),"C with temporary E vs cached E");
                try(var f=Files.list(c.rawFloat32().getParent())){require(f.count()==1,"C intermediate deleted");}
                Thread.currentThread().interrupt();
                try{session.render(D_DEHISS);throw new AssertionError("Cancellation not honored");}
                catch(InterruptedIOException expected){}finally{Thread.interrupted();}
                try(var f=Files.list(c.rawFloat32().getParent())){require(f.count()==1,"Cancel creates no output");}
            }
            // A separate intentionally modified synthetic snapshot: cache cannot conceal drift.
            try(var session=new Dsr01ResearchSession(src,48000,root)){
                try(RandomAccessFile writer=new RandomAccessFile(src.toFile(),"rw")){writer.seek(0);writer.write(1);}
                try{session.render(E_RECONSTRUCTION);throw new AssertionError("Changed source accepted");}catch(IOException expected){}
            }
            try(var f=Files.list(root)){require(f.count()==1,"All session directories deleted");}
            System.out.println("DSR01 session: E/C/D readback, source identity, cached/temporary E match, cancellation, changed source rejection, cleanup PASS");
        }finally{Files.deleteIfExists(src);Files.deleteIfExists(root);}
    }
}
