package com.sonicworks.studio;
import com.sonicworks.studio.dsr.Dsr01ResearchSession;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
/** Private owner-authorized exact-anchor research. No processing in Studio production chain. */
public final class Research11DsrOrder {
    static final int RATE=48000, FRAMES=11756160, BLOCK=8192;
    static final String RAW_SHA="a87015e1c8ebf764b9b3dc19cc1a7fba637dc78744bfe90d087ad86cabee8eb6";
    static final String WAV_SHA="731ac9578db87e8f9fda648ef36188a6d10a96e4c459e78b7db877674dec23e5";
    static String sha(Path path)throws Exception{
        var digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=Files.newInputStream(path)){byte[] b=new byte[65536];for(int n;(n=in.read(b))>=0;)digest.update(b,0,n);}
        return HexFormat.of().formatHex(digest.digest());
    }
    static void refine(Path in,Path out,RefinementDsp.Recipe recipe)throws Exception{
        var state=new RefinementDsp.State(recipe,RATE);
        byte[] buf=new byte[BLOCK*8],output=new byte[BLOCK*8];
        var src=ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);var dst=ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN);
        try(var data=new DataInputStream(new BufferedInputStream(Files.newInputStream(in)));var target=new BufferedOutputStream(Files.newOutputStream(out,StandardOpenOption.CREATE_NEW))){
            for(int offset=0;offset<FRAMES;){int count=Math.min(BLOCK,FRAMES-offset);data.readFully(buf,0,count*8);src.clear();dst.clear();
                for(int i=0;i<count;i++){state.tick(src.getFloat(),src.getFloat());dst.putFloat((float)state.l).putFloat((float)state.r);}
                target.write(output,0,count*8);offset+=count;
            }
            if(data.read()!=-1)throw new IOException("Extra source bytes");
        }
    }
    public static void main(String[] args)throws Exception{
        Path wav=Path.of(args[0]),raw=Path.of(args[1]),folder=Path.of(args[2]);
        if(!WAV_SHA.equals(sha(wav))||Files.size(raw)!=FRAMES*8L)throw new IOException("Exact anchor not found.");
        String original=sha(raw);if(!RAW_SHA.equals(original))throw new IOException("Raw source does not match exact decoded anchor.");var recipe=RefinementRecipes.find(WAV_SHA,RATE,2);
        Path r=folder.resolve("R.raw"),c=folder.resolve("C.raw"),rc=folder.resolve("RC.raw"),cr=folder.resolve("CR.raw");
        refine(raw,r,recipe);String rh=sha(r);System.out.println("R "+rh);
        try(var src=new Dsr01ResearchSession(raw,RATE,folder);var rsrc=new Dsr01ResearchSession(r,RATE,folder)){
            System.out.println("Render C on original");var c1=src.render(Dsr01ResearchSession.Mode.C_EXPRESSIVE_CLEAN);
            Files.copy(c1.rawFloat32(),c);if(!c1.sha256().equals(sha(c)))throw new IOException("C copy changed");
            System.out.println("C "+c1.sha256());
            System.out.println("Render C after R");var c2=rsrc.render(Dsr01ResearchSession.Mode.C_EXPRESSIVE_CLEAN);
            Files.copy(c2.rawFloat32(),rc);if(!c2.sha256().equals(sha(rc)))throw new IOException("RC copy changed");
            System.out.println("RC "+c2.sha256());
            refine(c,cr,recipe);if(!c1.sha256().equals(sha(c)))throw new IOException("C changed during R");
            System.out.println("CR "+sha(cr));
        }
        if(!rh.equals(sha(r))||!WAV_SHA.equals(sha(wav))||!original.equals(sha(raw)))throw new IOException("Source changed.");
        System.out.println("O "+original+"; input preservation PASS");
        try(var files=Files.list(folder)){if(files.anyMatch(Files::isDirectory))throw new IOException("DSR scratch remains");}
        System.out.println("Session scratch cleanup PASS; matched monitoring readback pending.");
    }
}
