package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import java.util.function.BiConsumer;
import static com.sonicworks.studio.AudioEngine.*;

/** Composition only: existing conservative restoration and unchanged Adaptive Arbitration. */
final class IntegratedStudio {
    static final String MODE="Integrated Auto Studio";
    record RestorationStage(Audio changed,Metrics before,Metrics after,String report,List<CorrectionTimeline.Region> regions,RestorationProof proof){}
    static Edit rebase(Edit e,int start,int end,String mode){
        return new Edit(start,end,e.fadeIn(),e.fadeOut(),e.bass(),e.treble(),e.gain(),e.strength(),e.target(),e.ceiling(),mode,e.bellHz(),e.bellDb(),e.bellQ(),e.bell2Hz(),e.bell2Db(),e.bell2Q(),e.bell3Hz(),e.bell3Db(),e.bell3Q());
    }
    static boolean sameSelection(Audio source,int start,Audio selected)throws IOException{
        if(source.rate()!=selected.rate()||source.channels()!=selected.channels()||start<0||(long)start+selected.frames()>source.frames())return false;
        int offset=start*source.channels();
        for(int i=0;i<selected.pcm().length;i++){
            if((i&65535)==0)interrupt();
            if(Float.floatToRawIntBits(source.pcm()[offset+i])!=Float.floatToRawIntBits(selected.pcm()[i]))return false;
        }return true;
    }
    // No-op restoration copy becomes unreachable before the mastering stage begins.
    private static RestorationStage restore(Audio source,Edit e,Metrics known,BiConsumer<Integer,String> progress,Set<CorrectionTimeline.Region> exclusions)throws IOException{
        Edit neutral=new Edit(e.start(),e.end(),0,0,0,0,0,e.strength(),e.target(),e.ceiling(),"Restoration Lab");
        RestorationProof proof=new RestorationProof();
        Result r=RestorationLab.render(source,neutral,(p,s)->progress.accept(Math.min(34,p*34/100),"Restore: "+s),known,proof,exclusions,true);
        boolean same=r.audio()==source||sameSelection(source,e.start(),r.audio());
        return new RestorationStage(same?null:r.audio(),r.before(),r.after(),r.report(),r.timeline(),proof);
    }
    static Result render(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known,boolean keepAlternate,MasterExpansion.Reference ref)throws IOException{
        return render(original,e,progress,known,keepAlternate,ref,Set.of());
    }
    static Result render(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known,boolean keepAlternate,MasterExpansion.Reference ref,Set<CorrectionTimeline.Region> exclusions)throws IOException{
        if(e.start()<0||e.end()>original.frames()||e.start()>=e.end())throw new IOException("Invalid integrated studio selection.");
        progress.accept(1,"Assessing original");
        long restoreStart=System.nanoTime();var restore=restore(original,e,known,progress,exclusions);long restoreEnd=System.nanoTime();
        boolean changed=restore.changed()!=null;
        progress.accept(35,changed?"Mastering verified restoration":"Mastering unchanged original");
        // Manual edits are applied exactly once in mastering. Restoration is always neutral.
        // No-op path uses the original selection and original source metrics, not a copied substitute.
        Audio foundation=changed?restore.changed():original;
        Edit master=rebase(e,changed?0:e.start(),changed?foundation.frames():e.end(),"Adaptive Arbitration");
        MasterExpansion.FinalPeakReceipt receipt=new MasterExpansion.FinalPeakReceipt();
        long masterStart=System.nanoTime();Result out=MasterExpansion.correctionRender(foundation,master,(p,s)->progress.accept(35+Math.min(60,p*60/100),"Master: "+s),changed?restore.after():known,keepAlternate&&!changed,ref,receipt);
        long masterEnd=System.nanoTime();progress.accept(96,"Checking integrated delivery");
        // No DSP or PCM writes occur between final correction and receipt consumption.
        boolean reusedPeak=receipt.matches(out.audio());double peak=receipt.consume(out.audio(),e.ceiling());
        if(out.audio().frames()!=e.end()-e.start()||out.audio().channels()!=original.channels()||out.audio().rate()!=original.rate()||!MasterExpansion.finite(out.after())||out.after().clips()!=0||out.after().estimatedPeak()>e.ceiling()+.01)
            throw new IOException("Integrated final format, level or integrity verification failed.");
        var audit=restore.proof().verify(out.audio(),restore.before(),out.after());
        if(!audit.pass())throw new IOException("Integrated restoration objective failed after mastering. Previous result retained; use Restoration Lab separately or revise manual settings. "+audit.detail());
        ArrayList<CorrectionTimeline.Region> regions=new ArrayList<>();
        for(var x:restore.regions())regions.add(new CorrectionTimeline.Region("Restore: "+x.stage(),x.startFrame(),x.endFrame()));
        for(var x:out.timeline())regions.add(new CorrectionTimeline.Region("Master: "+x.stage(),x.startFrame(),x.endFrame()));
        regions.sort(Comparator.comparingInt(CorrectionTimeline.Region::startFrame).thenComparingInt(CorrectionTimeline.Region::endFrame));
        String state=changed?"Restoration output changed (verified repair and/or safety attenuation).":"Restoration retained selected source PCM exactly.";
        Audio alt=changed?(keepAlternate?restore.changed():null):out.alternate();
        Metrics altMetrics=changed?(keepAlternate?restore.after():null):out.alternateMetrics();
        String altName=changed?(keepAlternate?"Restored pre-master (not mastered)":null):out.alternateName();
        String report=MODE+" • verified sequential workflow\nIntegrated restoration: "+state+
            String.format(Locale.US,"\nIntegrated timing: restoration %.3f s; mastering %.3f s; final independent peak and proof %.3f s.",(restoreEnd-restoreStart)/1e9,(masterEnd-masterStart)/1e9,(System.nanoTime()-masterEnd)/1e9)+
            "\nIntegrated final peak: "+(reusedPeak?"unrounded independent result reused from final mastering verification; no intervening PCM mutation.":"fresh independent scan; no final correction receipt.")+
            "\nIntegrated mastering: Adaptive Arbitration; manual edits applied only here."+
            String.format(Locale.US,"\nIntegrated final verification: %.3f dBTP; %d frames; %d Hz; %d channels.\n",peak,out.audio().frames(),out.audio().rate(),out.audio().channels())+
            "Integrated source-to-final comparison: "+String.format(Locale.US,"%.2f → %.2f LUFS.\n",restore.before().lufs(),out.after().lufs())+
            "Integrated restoration re-verification: "+(restore.proof().empty()?"not applicable — no accepted repair": "passed")+"\n"+audit.detail()+"\n"+
            "Repair objectives rechecked on final PCM using gain-normalized local boundaries or frozen relative-energy measurements. This is not proof of recovered original sound. Explicit noise and ambiguous impulse modes remain separate.\n"+
            (changed?"Mastering detail times are relative to restored selection. Combined timeline below uses original source offset.\n":"")+
            "\nRESTORATION STAGE\n"+restore.report()+"\n\nMASTERING STAGE\n"+out.report()+"\n\nCOMBINED TARGET TIMELINE\n"+CorrectionTimeline.describe(regions,original.rate(),e.start());
        return new Result(out.audio(),restore.before(),out.after(),report,alt,altMetrics,altName,regions);
    }
}
