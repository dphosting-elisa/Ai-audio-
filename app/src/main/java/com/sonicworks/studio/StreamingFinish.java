package com.sonicworks.studio;

import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Optional level and peak finish after an explicitly selected song-specific EQ result. */
final class StreamingFinish {
    static final double DEFAULT_TARGET=-14, DEFAULT_CEILING=-1;

    static RefinementSession.Result render(Audio original,RefinementSession.Result eq,
                                           double target,double ceiling)throws IOException{
        if(!Double.isFinite(target)||target< -24||target> -9||!Double.isFinite(ceiling)||ceiling< -3||ceiling> -.1)
            throw new IOException("Invalid streaming loudness or peak goal.");
        RefinementSession.verifyIdentity(original,eq);
        if(eq.audio().frames()!=original.frames()||eq.audio().rate()!=original.rate()||eq.audio().channels()!=original.channels())
            throw new IOException("EQ result format no longer matches the original.");
        Metrics eqMetrics=analyse(eq.audio(),false);
        Edit neutral=new Edit(0,eq.audio().frames(),0,0,0,0,0,1,target,ceiling,"Natural Master");
        AudioEngine.Result mastered=AdaptiveMaster.render(eq.audio(),neutral,(p,s)->{},eqMetrics,false);
        RefinementSession.verifyIdentity(original,eq);
        Audio finalAudio=mastered.audio();
        if(finalAudio.frames()!=original.frames()||finalAudio.rate()!=original.rate()||finalAudio.channels()!=original.channels())
            throw new IOException("Streaming finish changed the recording format.");
        Metrics after=analyse(finalAudio,false);
        double peak=ExportGuard.verify(finalAudio,ceiling);
        if(!Double.isFinite(after.lufs())||after.lufs()<=-70||after.clips()!=0)
            throw new IOException("Streaming finish loudness or sample integrity failed.");
        // The comparison uses matched playback gain only. Export retains the actual final level.
        double common=Math.min(eq.srcLufs(),after.lufs());
        double originalGain=common-eq.srcLufs(),finishedGain=common-after.lufs();
        double headroom=Math.min(0,-.25-Math.max(eq.srcPeak()+originalGain,peak+finishedGain));
        String report=eq.report()+String.format(Locale.US,
            "\n\nORDERED STREAMING FINISH: song-specific EQ → neutral level/peak stage → independent final measurement. " +
            "No second tonal EQ, dehiss, reconstruction or automatic dynamics.\n"+
            "Loudness goal %.1f LUFS; delivered %.3f LUFS (%+.3f LU from goal). " +
            "True-peak ceiling %.1f dBTP; independent final estimate %.3f dBTP. " +
            "The goal is not forced when peak headroom is insufficient.\n"+
            "EQ-to-finish report:\n%s",
            target,after.lufs(),after.lufs()-target,ceiling,peak,mastered.report());
        return new RefinementSession.Result(finalAudio,eq.sourcePcm(),PcmFingerprint.sha256(finalAudio),
            eq.srcLufs(),after.lufs(),eq.srcPeak(),peak,
            RefinementDsp.amp(originalGain+headroom),RefinementDsp.amp(finishedGain+headroom),
            true,ceiling,report);
    }
}
