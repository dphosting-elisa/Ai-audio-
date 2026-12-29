package com.sonicworks.studio;
import com.sonicworks.studio.dsr.DsrGhResearchSession;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
/** Desktop test uses the existing independent Studio delivery meter. */
public final class DsrAuditionMatchSmoke {
    static void require(boolean yes,String msg){if(!yes)throw new AssertionError(msg);}
    public static void main(String[] args)throws Exception{
        if(args.length>0){
            int rate=Integer.parseInt(args[0]);List<DsrAuditionMatch.Named> items=new ArrayList<>();
            for(int i=1;i<args.length;i++)items.add(new DsrAuditionMatch.Named("reference-"+i,DsrGhResearchSession.inspect(Path.of(args[i]),rate)));
            var p=DsrAuditionMatch.prepare(items);System.out.println(p);return;
        }
        Path root=Files.createTempDirectory("dsr-audition-smoke-"),a=root.resolve("a.f32"),b=root.resolve("b.f32"),c=root.resolve("c.f32");
        try{
            int n=144017;ByteBuffer aa=ByteBuffer.allocate(n*8).order(ByteOrder.LITTLE_ENDIAN),bb=ByteBuffer.allocate(n*8).order(ByteOrder.LITTLE_ENDIAN),cc=ByteBuffer.allocate(n*8).order(ByteOrder.LITTLE_ENDIAN);
            for(int i=0;i<n;i++){float x=(float)(.36*Math.sin(i*.035)+.15*Math.sin(i*.103)),y=(float)(.30*Math.sin(i*.031)+.12*Math.cos(i*.085));
                if(i==12345)x=.98f;aa.putFloat(x).putFloat(y);bb.putFloat(x*.5f).putFloat(y*.5f);cc.putFloat(x*.75f).putFloat(y*.75f);}
            Files.write(a,aa.array());Files.write(b,bb.array());Files.write(c,cc.array());
            var x=DsrGhResearchSession.inspect(a,48000);var y=DsrGhResearchSession.inspect(b,48000);var z=DsrGhResearchSession.inspect(c,48000);
            var list=List.of(new DsrAuditionMatch.Named("Original",x),new DsrAuditionMatch.Named("B",y),new DsrAuditionMatch.Named("C",z));
            var p=DsrAuditionMatch.prepare(list);
            require(p.commonGainDb()<0,"Peak-safe common cut needed");require(Math.abs(p.entries().get(1).gainDb()-p.entries().get(0).gainDb()-20*Math.log10(2))<.0001,"Gain difference");
            for(var entry:p.entries()){require(Math.abs(entry.after().lufs()-p.matchedTargetLufs())<=.05,"Matched target");require(entry.after().peakDbtpEstimate()<=-1.049,"Peak ceiling");}
            require(x.equals(DsrGhResearchSession.inspect(a,48000))&&y.equals(DsrGhResearchSession.inspect(b,48000))&&z.equals(DsrGhResearchSession.inspect(c,48000)),"Unchanged inputs");
            Files.write(b,new byte[]{1},StandardOpenOption.WRITE);
            try{DsrAuditionMatch.prepare(list);throw new AssertionError("Mutated candidate accepted");}catch(java.io.IOException expected){}
            System.out.println("DSR audition plan: original target, common peak cut, verified gain/matched loudness/peak, input preservation and mutation rejection PASS");
        }finally{Files.deleteIfExists(c);Files.deleteIfExists(b);Files.deleteIfExists(a);Files.deleteIfExists(root);}
    }
}
