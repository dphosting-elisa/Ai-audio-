package com.sonicworks.studio;
import com.sonicworks.studio.dsr.Dsr01ResearchSession;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;
/** Offline research wrapper. Existing DSP is called unmodified. No application or export integration. */
public final class Research13Stage {
    static final int RATE=48000, FRAMES=11756160, BLOCK=8192;
    static final String WAV_SHA="731ac9578db87e8f9fda648ef36188a6d10a96e4c459e78b7db877674dec23e5";
    static String sha(Path p)throws Exception{
        var d=MessageDigest.getInstance("SHA-256");
        try(var i=Files.newInputStream(p)){byte[] b=new byte[65536];for(int n;(n=i.read(b))>=0;)d.update(b,0,n);}
        return HexFormat.of().formatHex(d.digest());
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=5)throw new IllegalArgumentException("R|C source.wav rawF32 outputF32 privateScratch");
        Path wav=Path.of(args[1]),in=Path.of(args[2]),out=Path.of(args[3]),scratch=Path.of(args[4]);
        if(!WAV_SHA.equals(sha(wav))||Files.size(in)!=FRAMES*8L||Files.exists(out))throw new IOException("Anchor/format/output mismatch");
        String original=sha(in);
        if(args[0].equals("R")){
            // Applying the exact fixed reference settings to a derivative is an explicit
            // order experiment, NOT a new exact source-bound reference.
            var recipe=RefinementRecipes.find(WAV_SHA,RATE,2);
            var state=new RefinementDsp.State(recipe,RATE);
            byte[] b=new byte[BLOCK*8],o=new byte[BLOCK*8];
            var src=ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);var dst=ByteBuffer.wrap(o).order(ByteOrder.LITTLE_ENDIAN);
            try(var data=new DataInputStream(new BufferedInputStream(Files.newInputStream(in)));
                var target=new BufferedOutputStream(Files.newOutputStream(out,StandardOpenOption.CREATE_NEW))){
                for(int at=0;at<FRAMES;){int n=Math.min(BLOCK,FRAMES-at);data.readFully(b,0,n*8);src.clear();dst.clear();
                    for(int j=0;j<n;j++){float l=src.getFloat(),r=src.getFloat();if(!Float.isFinite(l)||!Float.isFinite(r))throw new IOException("Nonfinite input");state.tick(l,r);float x=(float)state.l,y=(float)state.r;if(!Float.isFinite(x)||!Float.isFinite(y))throw new IOException("Nonfinite output");dst.putFloat(x).putFloat(y);}
                    target.write(o,0,n*8);at+=n;}
                if(data.read()!=-1)throw new IOException("Trailing audio bytes");
            }
        }else if(args[0].equals("C")){
            try(var session=new Dsr01ResearchSession(in,RATE,scratch)){
                var candidate=session.render(Dsr01ResearchSession.Mode.C_EXPRESSIVE_CLEAN);
                Files.copy(candidate.rawFloat32(),out);
                if(!candidate.sha256().equals(sha(out)))throw new IOException("DSR candidate changed");
            }
        }else throw new IllegalArgumentException("Select R or C");
        if(!original.equals(sha(in))||!WAV_SHA.equals(sha(wav))||Files.size(out)!=FRAMES*8L)throw new IOException("Source changed or frame mismatch");
        System.out.println(args[0]+" inputSha="+original+" outputSha="+sha(out)+" PASS");
    }
}
