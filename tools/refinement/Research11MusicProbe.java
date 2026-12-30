package com.sonicworks.studio;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import static com.sonicworks.studio.RefinementDsp.*;
public final class Research11MusicProbe {
    static void write(Path p,float[] pcm)throws IOException{
        try(OutputStream o=new BufferedOutputStream(Files.newOutputStream(p))){
            ByteBuffer b=ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN);
            for(float x:pcm){b.putFloat(x);if(!b.hasRemaining()){o.write(b.array());b.clear();}}o.write(b.array(),0,b.position());
        }
    }
    static void stats(float[] x){
        double l=0,r=0,lr=0,m=0;
        for(int j=0;j<x.length;j+=2){double a=x[j],b=x[j+1];l+=a*a;r+=b*b;lr+=a*b;m+=(a+b)*(a+b)/4;}
        System.out.printf(Locale.US,"Correlation %.6f, mono fold-down %.4f dB, L/R balance %.4f dB%n",lr/Math.sqrt(l*r),10*Math.log10(m/((l+r)/2)),10*Math.log10(l/r));
    }
    public static void main(String[] args)throws Exception{
        byte[] bytes=Files.readAllBytes(Path.of(args[1]));
        float[] pcm=new float[bytes.length/4];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(pcm);bytes=null;
        int hash=Arrays.hashCode(pcm);
        var anchor=RefinementRecipes.find(args[0],48000,2);
        if(anchor==null)throw new AssertionError("wrong source");
        var broad=RefinementBroadAdvisor.analyse(pcm,48000);
        var calibrated=RefinementCalibratedAdvisor.clarity(broad,48000);
        System.out.println("Exact anchor: "+anchor.name()+" "+args[0]+" "+pcm.length/2+" frames");
        System.out.println(calibrated.explanation());
        var range=RefinementExcerpt.select(pcm,48000);
        System.out.println("Excerpt "+range.start()/48000.0+" - "+(range.start()+range.frames())/48000.0+" seconds");
        System.out.print("Original: ");stats(pcm);
        for(var plan:List.of(anchor,calibrated.recipe())){
            long start=System.nanoTime();
            float[] full=RefinementDsp.render(pcm,48000,plan);
            var excerpt=RefinementExcerpt.render(pcm,48000,plan,range);
            if(!Arrays.equals(excerpt.refined(),Arrays.copyOfRange(full,range.start()*2,(range.start()+range.frames())*2)))throw new AssertionError("excerpt mismatch");
            System.out.printf(Locale.US,"%s: exact continuous crop PASS; full + preview desktop %.3f s. ",plan.name(),(System.nanoTime()-start)*1e-9);stats(full);
            String tag=plan==anchor?"anchor":"clarity";write(Path.of(args[2],tag+".raw"),full);write(Path.of(args[2],tag+"-excerpt.raw"),excerpt.refined());
            if(plan==anchor)write(Path.of(args[2],"original-excerpt.raw"),excerpt.original());
        }
        if(hash!=Arrays.hashCode(pcm))throw new AssertionError("source changed");System.out.println("Float32 source unchanged PASS");
    }
}
