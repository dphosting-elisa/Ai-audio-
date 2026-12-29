package com.sonicworks.studio.dsr;
import java.nio.file.*;
import java.util.Arrays;

/** Direct reference driver using the app-library private candidate session. */
public final class DsrGhCli {
    public static void main(String[] args)throws Exception{
        Path x=Path.of(args[0]),out=Path.of(args[1]).toAbsolutePath();int rate=Integer.parseInt(args[2]);String mode=args[3];
        if(Files.exists(out)||(!mode.equals("G")&&!mode.equals("H")))throw new IllegalArgumentException("Output must be new and mode G or H");
        var base=DsrGhResearchSession.inspect(x,rate);var aligned=mode.equals("H")?DsrGhResearchSession.inspect(Path.of(args[4]),rate):null;
        long t=System.nanoTime();DsrGhResearchSession.Candidate result;Path scratch;
        try(var session=new DsrGhResearchSession(base,out.getParent())){
            result=aligned==null?session.fingerprint():session.protect(aligned);scratch=result.raw().file().getParent();
            if(result.report() instanceof Dsr02Fingerprint.Report r){
                System.out.println("frames="+r.frames()+" stftFrames="+r.stftFrames()+" sampledFrames="+r.sampledFrames()+" profiles="+r.profileCount()+" quiet_frames="+r.quietFrames()+" maxBlockFrames="+r.maxBlockFrames()+" sampledProfileBytes="+r.sampledProfileBytes());
                System.out.println("quiet_band_reductions_db="+Arrays.toString(r.quietBandReductionDb()));
            }else System.out.println(result.report());
            Files.copy(result.raw().file(),out);
            if(!DsrGhResearchSession.inspect(out,rate).sha256().equals(result.raw().sha256()))throw new AssertionError("Destination readback mismatch");
        }
        if(Files.exists(scratch)||!base.equals(DsrGhResearchSession.inspect(x,rate))||(aligned!=null&&!aligned.equals(DsrGhResearchSession.inspect(aligned.file(),rate))))throw new AssertionError("Scratch/source integrity");
        System.out.println("mode="+mode+"\nbase_sha256="+base.sha256()+"\naligned_g_sha256="+(aligned==null?"n/a":aligned.sha256())+"\noutput_sha256="+result.raw().sha256()+"\nsource_unchanged=PASS\nprivate_scratch_cleanup=PASS\nheap_limit_bytes="+Runtime.getRuntime().maxMemory()+"\nelapsed_seconds="+(System.nanoTime()-t)/1e9);
    }
}
