package com.sonicworks.studio.acr;
import java.nio.file.*;
/** Desktop research adapter only. The reference render and audition admission are unaltered. */
public final class Research13AcrCapture {
    public static void main(String[] args)throws Exception{
        if(args.length!=3)throw new IllegalArgumentException("rawF64 runDirectory inputSha");
        int frames=11756160;
        Path source=Path.of(args[0]),run=Path.of(args[1]);
        AcrArtHarness.render(source,run,48000,2,frames,args[2],false);
        String valve=AcrArtHarness.scan(run.resolve("valve.f64"),frames,null);
        String tape=AcrArtHarness.scan(run.resolve("tape.f64"),frames,null);
        try(var session=AcrAuditionSession.open(source,run,frames,args[2],valve,tape)){
            System.out.println("Protected capture admission PASS: source="+args[2]+" valve="+valve+" tape="+tape+" shared gain="+session.commonGainDb()+" dB, "+session.measurements());
        }
    }
}
