package com.sonicworks.studio.acr;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/** Desktop-only exact original WAV replay, independent expected identities from Phase 2M. */
public final class FullSongBoundary {
 public static void main(String[] args)throws Exception{
  Path src=Path.of(args[0]),w=Files.createDirectory(Path.of(args[1]));
  final String wav="476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7",
    original="18c1ce46044d63b0f473d51b032761d75e34326de08b365be30a34b6d1e622b7",
    valve="16e60bf0238c300ae0c7442ad7562cff2b2aae4a1ebd21377f914f3bc47e3f31",
    tape="10034eaa623bea49d54cedbb802d7adb3a76fa7f677e7e5c2e24bb71a1636f83";
  long started=System.nanoTime();
  try{
   WorkbenchIo.Imported m;try(InputStream in=Files.newInputStream(src)){m=WorkbenchIo.importWav(in,w);}
   if(!m.wavSha().equals(wav)||!m.f64Sha().equals(original)||m.frames()!=13198080)throw new IOException("Exact original not matched");
   System.out.println("Exact WAV and decoded Float64 identity PASS; frames="+m.frames()+"; heap limit="+Runtime.getRuntime().maxMemory());
   Path source=w.resolve("source.f64"),run=w.resolve("run");
   AcrArtHarness.render(source,run,48000,2,m.frames(),original,false);
   AcrArtHarness.scan(run.resolve("valve.f64"),m.frames(),valve);
   AcrArtHarness.scan(run.resolve("tape.f64"),m.frames(),tape);
   System.out.println("Previously validated full-song Valve and Tape hashes PASS");System.out.println(Files.readString(run.resolve("COMPLETE.properties")));
   try(AcrAuditionSession s=AcrAuditionSession.open(source,run,m.frames(),original,valve,tape)){
    var meters=s.measurements();System.out.println(meters);
    for(boolean v:new boolean[]{true,false}){
     Path dst=w.resolve("delivery.wav");
     var p=WorkbenchIo.export24(run.resolve(v?"valve.f64":"tape.f64"),v?valve:tape,m.frames(),dst,v?meters.valveLufs():meters.tapeLufs(),v?meters.valvePeakDb():meters.tapePeakDb());
     if(!WorkbenchIo.hash(dst).equals(p.sha()))throw new IOException("WAV hash changed");
     System.out.println("profile="+(v?"Valve I":"Hybrid Tape K"));System.out.print(p.report());Files.delete(dst);
    }
   }
   AcrArtHarness.scan(source,m.frames(),original);
   if(!WorkbenchIo.hash(src).equals(wav))throw new IOException("Original changed");
   System.out.println("Source preservation PASS; full desktop boundary elapsed seconds="+(System.nanoTime()-started)/1e9);
  }finally{WorkbenchIo.remove(w);}
  if(Files.exists(w))throw new IOException("Scratch remains");
  System.out.println("SCRATCH_CLEANUP=PASS");
 }
}
