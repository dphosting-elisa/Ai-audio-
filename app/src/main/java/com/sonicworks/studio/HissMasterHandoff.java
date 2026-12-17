package com.sonicworks.studio;

import java.io.IOException;
import java.util.function.BiConsumer;

/** Isolated worker adapter to the unchanged Integrated Auto Studio engine.
 * No automatic invocation. Caller must own the session exclusively until completion.
 */
final class HissMasterHandoff {
    record Receipt(AudioEngine.Result result,String originalHash,String restoredHash,String finalHash,
                   HissSession.Mode mode,double restorationDepth,double independentPeakDb,double independentLufs){}
    private HissMasterHandoff(){}
    static Receipt run(HissSession session,long token,AudioEngine.Edit edit,
                       BiConsumer<Integer,String> progress)throws IOException{
        if(session==null||edit==null||progress==null)throw new IllegalArgumentException("Missing handoff arguments");
        // Serialize this operation with session reset, close and other consumers.
        synchronized(session){return runChecked(session,token,edit,progress);}
    }
    private static Receipt runChecked(HissSession session,long token,AudioEngine.Edit edit,
                       BiConsumer<Integer,String> progress)throws IOException{
        var inputs=session.checkedInputs(token,true);
        HissSession.Preview p=inputs.preview();
        AudioEngine.Audio a=p.audio();
        if(!IntegratedStudio.MODE.equals(edit.mode())||edit.start()!=0||edit.end()!=a.frames()||
                !Double.isFinite(edit.target())||!Double.isFinite(edit.ceiling())||edit.ceiling()>0)
            throw new IOException("Research handoff supports full-track Integrated Auto Studio only");
        AudioEngine.checkRender(a.pcm().length);
        // Same full render meter as audition preparation, never substitute the
        // independent DeliveryMeter or skip the final delivery scan.
        AudioEngine.Metrics measured=session.measureChecked(inputs,true);
        AudioEngine.Result r=AudioEngine.renderForStudio(a,edit,progress,measured);
        // Verify the restored source was not changed by the mastering engine.
        session.approvedForMaster(token);
        AudioEngine.Audio out=r.audio();
        if(out.rate()!=a.rate()||out.channels()!=a.channels()||out.frames()!=a.frames())throw new IOException("Master changed PCM layout");
        DeliveryMeter meter=new DeliveryMeter(out.rate(),out.channels());
        for(int i=0;i<out.pcm().length;i++){
            if((i&65535)==0)AudioEngine.interrupt();
            float v=out.pcm()[i];if(!Float.isFinite(v)||Math.abs(v)>1)throw new IOException("Invalid final master sample");
            meter.putSample(v);
        }
        var m=meter.finish();
        if(m.truePeakDb()>edit.ceiling()+.01)throw new IOException("Final independent ceiling check failed");
        String finalHash=PcmFingerprint.sha256(out);
        String finalEvidence=HissFinalEvidence.compare(inputs.original(),a,out,inputs.evidence(),measured.lufs(),m.lufs());
        if(p.astra()!=null){
            var info=p.astra();
            String initial=info.band()==null?"Selected-reference energy: not measured.":info.band().describe();
            double gain=m.lufs()-measured.lufs();
            String retained=Double.isFinite(gain)&&Math.abs(gain)<=40&&measured.lufs()>=-70&&m.lufs()>=-70?
                    AstraBandEvidence.compare(inputs.original(),out,info.references(),gain).describe():
                    "Selected-reference final energy: not measured (gain compensation unavailable).";
            finalEvidence+="\nRestoration method: "+info.method()+"\n"+info.detail()+
                    "\nBefore mastering: "+initial+"\nFinal master: "+retained+
                    "\nFrozen reference regions: "+info.references();
        }
        String note="SONICWORKS STUDIO "+ReportIdentity.VERSION+"\nPRE-MASTER HISS RESTORATION (explicit approval)\nOriginal PCM SHA-256: "+p.sourceHash()+
                "\nApproved restored PCM SHA-256: "+p.candidateHash()+"\nMode: "+p.mode()+"; maximum depth "+p.depth()+" dB"+
                "\n"+p.detail()+"\nMastering input: approved float PCM, no intermediate export.\nFinal PCM SHA-256: "+finalHash+
                "\nIndependent final peak: "+m.truePeakDb()+" dBTP (estimate); loudness: "+m.lufs()+" LUFS."+
                "\n"+finalEvidence+"\n\n";
        // The modal workflow does not expose an alternate; do not retain its PCM.
        var result=new AudioEngine.Result(out,r.before(),r.after(),note+r.report(),null,null,null,r.timeline());
        // Keep the post-render check above; also revalidate after the last evidence read.
        // A stale/revoked/mutated source or candidate never produces a receipt.
        session.approvedForMaster(token);
        return new Receipt(result,p.sourceHash(),p.candidateHash(),finalHash,p.mode(),p.depth(),m.truePeakDb(),m.lufs());
    }
}
