package com.sonicworks.studio;

import com.sonicworks.studio.dsr.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Desktop research only: exact source-bound static recipe, continuous recovered
 * DSR C, both orders compared with no intermediate delivery normalization.
 * Original WAV supplied locally by owner; never commits audio.
 */
public final class DsrRefinementOrderTrial {
    private static final int BLOCK=8192;
    private static final String EXPECTED_SOURCE="476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7";
    private static final String EXPECTED_C="b70ee3046282541866397d314e9aacf921c2bf63083eb1043f3049c199c76f48";
    private static void require(boolean a,String m)throws IOException{if(!a)throw new IOException(m);}
    private static DsrGhResearchSession.Input refine(DsrGhResearchSession.Input x,Path out,RefinementDsp.Recipe recipe)throws IOException{
        var state=new RefinementDsp.State(recipe,x.rate());byte[] ib=new byte[BLOCK*8],ob=new byte[BLOCK*8];
        ByteBuffer in=ByteBuffer.wrap(ib).order(ByteOrder.LITTLE_ENDIAN),dst=ByteBuffer.wrap(ob).order(ByteOrder.LITTLE_ENDIAN);
        try(DataInputStream f=new DataInputStream(new BufferedInputStream(Files.newInputStream(x.file())));OutputStream o=new BufferedOutputStream(Files.newOutputStream(out,StandardOpenOption.CREATE_NEW))){
            for(int at=0;at<x.frames();){int n=Math.min(BLOCK,x.frames()-at);f.readFully(ib,0,n*8);in.clear();dst.clear();
                for(int j=0;j<n;j++){state.tick(in.getFloat(),in.getFloat());dst.putFloat((float)state.l).putFloat((float)state.r);}
                o.write(ob,0,n*8);at+=n;
            }
            require(f.read()==-1,"Unexpected source length");
        }
        require(x.equals(DsrGhResearchSession.inspect(x.file(),x.rate())),"Refinement source changed");
        return DsrGhResearchSession.inspect(out,x.rate());
    }
    private static DsrGhResearchSession.Input clean(Dsr01ResearchSession session,int rate)throws IOException{
        var candidate=session.render(Dsr01ResearchSession.Mode.C_EXPRESSIVE_CLEAN);
        var raw=DsrGhResearchSession.inspect(candidate.rawFloat32(),rate);
        require(candidate.sha256().equals(raw.sha256()),"C readback");
        return raw;
    }
    private static final class Reader implements Closeable{
        final DataInputStream f;final byte[] buf=new byte[BLOCK*8];final ByteBuffer b=ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
        final double gain;
        Reader(DsrAuditionMatch.Entry e)throws IOException{f=new DataInputStream(new BufferedInputStream(Files.newInputStream(e.candidate().input().file())));gain=Math.pow(10,e.gainDb()/20);}
        void next(int n)throws IOException{f.readFully(buf,0,n*8);b.clear();}
        double read(){return (float)(b.getFloat()*gain);}
        public void close()throws IOException{f.close();}
    }
    private static void metrics(DsrAuditionMatch.Entry e)throws IOException{
        double ll=0,rr=0,lr=0,peak=0;int frames=e.candidate().input().frames();
        try(Reader r=new Reader(e)){for(int at=0;at<frames;){int n=Math.min(BLOCK,frames-at);r.next(n);
            for(int i=0;i<n;i++){double a=r.read(),b=r.read();ll+=a*a;rr+=b*b;lr+=a*b;peak=Math.max(peak,Math.max(Math.abs(a),Math.abs(b)));}at+=n;}}
        double mean=(ll+rr)/2,mid=(ll+rr+2*lr)/4,side=(ll+rr-2*lr)/4;
        System.out.printf(Locale.US,"route=%s rawSha=%s beforeLufs=%.9f gainDb=%.9f matchedLufs=%.9f peakEstimateDb=%.9f correlation=%.9f monoLossDb=%.9f sideMidDb=%.9f crestDb=%.9f%n",e.candidate().label(),e.candidate().input().sha256(),e.before().lufs(),e.gainDb(),e.after().lufs(),e.after().peakDbtpEstimate(),lr/Math.sqrt(ll*rr),10*Math.log10(mid/mean),10*Math.log10(side/mid),20*Math.log10(peak/Math.sqrt(mean/frames)));
    }
    private static void difference(DsrAuditionMatch.Entry a,DsrAuditionMatch.Entry b)throws IOException{
        double diff=0,power=0,peak=0,other=0,dot=0;int frames=a.candidate().input().frames();
        try(Reader x=new Reader(a);Reader y=new Reader(b)){for(int at=0;at<frames;){int n=Math.min(BLOCK,frames-at);x.next(n);y.next(n);
            for(int i=0;i<2*n;i++){double p=x.read(),q=y.read(),d=p-q;diff+=d*d;power+=p*p;other+=q*q;dot+=p*q;peak=Math.max(peak,Math.abs(d));}at+=n;}}
        System.out.printf(Locale.US,"relativeTo=%s compared=%s residualDb=%.9f rmsRelativePercent=%.9f maxAbsFS=%.9f waveformSimilarity=%.12f%n",a.candidate().label(),b.candidate().label(),10*Math.log10(diff/power),100*Math.sqrt(diff/power),peak,dot/Math.sqrt(power*other));
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=1)throw new IllegalArgumentException("Supply exact locally authorized source WAV");
        Path source=Path.of(args[0]);require(EXPECTED_SOURCE.equals(DsrWorkbenchSession.hash(source)),"Not the previously validated exact One Step Closer original");
        Path cache=Files.createTempDirectory("dsr-refinement-order-");
        try{
            try(InputStream in=Files.newInputStream(source);var s=DsrWorkbenchSession.open(in,cache,x->System.out.println("progress="+x))){
                var o=s.original;var recipe=RefinementRecipes.find(s.wavSha,o.rate(),2);require(recipe!=null,"Recipe not identity-bound");
                System.out.println("sourceWavSha256="+s.wavSha+"\nsourceRawSha256="+o.sha256()+"\nframes="+o.frames()+"\nrate="+o.rate()+"\nrecipe="+recipe.name());
                System.out.println("progress=R on exact original");
                var r=refine(o,cache.resolve("R.f32"),recipe);
                try(var sc=new Dsr01ResearchSession(o.file(),o.rate(),cache);var scr=new Dsr01ResearchSession(r.file(),r.rate(),cache)){
                    System.out.println("progress=C on exact original");var c=clean(sc,o.rate());require(c.sha256().equals(EXPECTED_C),"Historical validated C raw output changed");
                    System.out.println("progress=C after R");var rc=clean(scr,o.rate());
                    System.out.println("progress=R after C; fixed same recipe, research only");var cr=refine(c,cache.resolve("CR.f32"),recipe);
                    System.out.println("progress=Common gain-only matched plan for O/R/C/RC/CR");
                    var plan=DsrAuditionMatch.prepare(List.of(new DsrAuditionMatch.Named("O",o),new DsrAuditionMatch.Named("R",r),new DsrAuditionMatch.Named("C",c),new DsrAuditionMatch.Named("R-C",rc),new DsrAuditionMatch.Named("C-R",cr)));
                    System.out.println("referenceLufs="+plan.referenceLufs()+"\ncommonGainDb="+plan.commonGainDb());
                    for(var entry:plan.entries())metrics(entry);
                    difference(plan.entries().get(3),plan.entries().get(4));
                    difference(plan.entries().get(0),plan.entries().get(1));
                    difference(plan.entries().get(0),plan.entries().get(2));
                    difference(plan.entries().get(1),plan.entries().get(3));
                    difference(plan.entries().get(2),plan.entries().get(4));
                    for(var e:plan.entries()){var x=e.candidate().input();require(x.equals(DsrGhResearchSession.inspect(x.file(),x.rate())),"Candidate integrity");}
                    s.verifySource();
                }
            }
            require(EXPECTED_SOURCE.equals(DsrWorkbenchSession.hash(source)),"Provider source changed");
            System.out.println("sourcePreservation=PASS\nmatchedPlan=PASS\nsubjectiveApproval=false\nproductionApproved=false");
        }finally{DsrWorkbenchSession.remove(cache);}
        require(!Files.exists(cache),"Scratch remains");System.out.println("scratchCleanup=PASS");
    }
}
