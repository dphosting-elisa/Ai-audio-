package com.sonicworks.studio;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/** Direct workflow test, real session, existing independent Studio meter. */
public final class DsrWorkbenchSessionSmoke {
    static void require(boolean x,String m){if(!x)throw new AssertionError(m);}
    public static void main(String[] args)throws Exception{
        Path cache=Files.createTempDirectory("dsr-workbench-smoke-"),fixture=null,source;
        try{
            if(args.length>0)source=Path.of(args[0]);else{fixture=cache.resolve("fixture.wav");DsrWorkbenchSession.synthetic(fixture);source=fixture;}
            String sha=DsrWorkbenchSession.hash(source);Path privateDir;
            try(InputStream in=Files.newInputStream(source);var s=DsrWorkbenchSession.open(in,cache,System.out::println)){
                privateDir=s.root;require(s.wavSha.equals(sha),"Import identity");
                DsrWorkbenchSession.Profile[] profiles=args.length>1?new DsrWorkbenchSession.Profile[]{DsrWorkbenchSession.Profile.valueOf(args[1])}:DsrWorkbenchSession.Profile.values();
                for(var p:profiles){
                    var pair=s.prepare(p,System.out::println);var a=pair.plan().entries().get(0);var b=pair.plan().entries().get(1);
                    require(Math.abs(a.after().lufs()-b.after().lufs())<=.05,"A/B loudness");require(a.after().peakDbtpEstimate()<=-1.049&&b.after().peakDbtpEstimate()<=-1.049,"A/B peak");
                    var export=s.export24(pair);
                    require(export.frames()==s.wav.frames()&&export.wavSha().equals(DsrWorkbenchSession.hash(export.path())),"Export readback");
                    System.out.printf(Locale.US,"profile=%s route=%s input=%s candidate=%s frames=%d matchedLufs=%.9f peak=%.9f gain=%.9f elapsedMs=%d wav=%s maxQuantisationError=%.12g%n",p,p.route,s.original.sha256(),b.candidate().input().sha256(),export.frames(),export.lufs(),export.peakDb(),b.gainDb(),pair.elapsedMs(),export.wavSha(),export.maxError());
                    if(args.length==0&&p==DsrWorkbenchSession.Profile.C){
                        try(InputStream w=Files.newInputStream(export.path());var again=DsrWorkbenchSession.open(w,cache,x->{})){
                            require(again.wav.bits()==24&&again.wav.frames()==s.wav.frames()&&again.wav.rate()==s.wav.rate(),"PCM24 reimport");again.verifySource();
                        }
                    }
                    Files.delete(export.path());s.verifySource();
                }
            }
            require(!Files.exists(privateDir)&&DsrWorkbenchSession.hash(source).equals(sha),"Source/scratch integrity");
            try(var files=Files.list(cache)){require(files.count()==(fixture==null?0:1),"Private scratch leak");}
            System.out.println("DSR Workbench workflow: selected profile, exact WAV import, matched comparison, verified PCM24, source preservation and cleanup PASS");
        }finally{if(fixture!=null)Files.deleteIfExists(fixture);DsrWorkbenchSession.remove(cache);}
    }
}
