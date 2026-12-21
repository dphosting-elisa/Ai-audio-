package com.sonicworks.studio;

import java.io.IOException;
import java.util.List;

/**
 * Isolated pre-master restoration session. All calls are serialized on the owner worker.
 * Borrowed Audio arrays are read-only by contract; fingerprint checks detect stale/mutated PCM.
 * No production caller, UI, mastering DSP modification or automatic approval.
 */
final class HissSession {
    enum Mode { OFF, LIGHT, MODERATE, STRONG, ADAPTIVE, CUSTOM }
    enum Method { SONICWORKS, ASTRA_EXACT, ASTRA_DISCOVERED, ASTRA_MANUAL, ASTRA_UNLOCKED_TRIAL, ASTRA_FLEXIBLE_TRIAL }
    record AstraInfo(Method method,List<AstraProfile.Region> references,AstraBandEvidence.Report band,String detail){
        AstraInfo{references=List.copyOf(references);}
    }
    record Preview(long revision,Mode mode,double depth,AudioEngine.Audio audio,String sourceHash,
                   String candidateHash,HissCandidateProof.Result proof,
                   List<HissResearchTrial.Attempt> attempts,boolean handoffEligible,String detail,AstraInfo astra) {
        Preview {attempts=List.copyOf(attempts);}
        Preview(long revision,Mode mode,double depth,AudioEngine.Audio audio,String sourceHash,
                String candidateHash,HissCandidateProof.Result proof,List<HissResearchTrial.Attempt> attempts,
                boolean handoffEligible,String detail){
            this(revision,mode,depth,audio,sourceHash,candidateHash,proof,attempts,handoffEligible,detail,null);
        }
        boolean needsReview(){return proof!=null&&(!proof.safe()||astra!=null);}
    }
    private static final long MIB=1024L*1024;
    private final AudioEngine.Audio original;
    private final String sourceHash;
    private HissProfileCandidate.Estimate estimate;
    private HissEvidence.Evidence evidence,legacyEvidence;
    private AstraInfo astra;
    private record AstraPlan(Method method,List<AstraProfile.Region> selection,
                             HissProfileCandidate.Frozen profile,List<AstraProfile.Region> references,
                             HissEvidence.Evidence strictEvidence,String detail){
        AstraPlan{selection=List.copyOf(selection);references=List.copyOf(references);}
    }
    private AstraPlan astraPlan;
    private Preview current;
    // Immutable metrics, produced only by AudioEngine.analyse on checked PCM.
    // Revision-local: never retain them across selection changes or reset.
    private AudioEngine.Metrics originalMetrics,candidateMetrics;
    private long revision;
    private long approved=-1;
    private boolean closed;
    HissSession(AudioEngine.Audio source)throws IOException{
        if(source==null||source.pcm()==null||source.rate()!=48000||
                (source.channels()!=1&&source.channels()!=2)||source.pcm().length==0||
                source.pcm().length%source.channels()!=0||source.pcm().length>AudioEngine.MAX_SAMPLES)
            throw new IllegalArgumentException("Research session requires 48 kHz mono or stereo PCM");
        for(int i=0;i<source.pcm().length;i++){
            if((i&65535)==0)AudioEngine.interrupt();
            if(!Float.isFinite(source.pcm()[i]))throw new IOException("Nonfinite source PCM");
        }
        original=source;sourceHash=PcmFingerprint.sha256(source);
    }
    private void checkOpen()throws IOException{
        AudioEngine.interrupt();
        if(closed)throw new IOException("Restoration session closed");
    }
    private void checkOriginal()throws IOException{
        checkOpen();
        if(!sourceHash.equals(PcmFingerprint.sha256(original))){
            invalidate();closed=true;throw new IOException("Original PCM changed; reopen the source");
        }
    }
    private void invalidate(){current=null;approved=-1;evidence=null;astra=null;originalMetrics=null;candidateMetrics=null;revision++;}
    synchronized void reset()throws IOException{invalidate();checkOpen();}
    synchronized void close(){invalidate();estimate=null;legacyEvidence=null;astraPlan=null;closed=true;}
    synchronized Preview current(){return current;}
    private static double depth(Mode mode,double custom){
        if(mode==null)throw new IllegalArgumentException("Missing restoration mode");
        return switch(mode){
            case OFF,ADAPTIVE -> 0;
            case LIGHT -> 4;
            case MODERATE -> 8;
            case STRONG -> 13;
            case CUSTOM -> {
                if(!Double.isFinite(custom)||custom<0||custom>13)throw new IllegalArgumentException("Custom range 0–13 dB");
                yield custom;
            }
        };
    }
    private void prepare()throws IOException{
        if(estimate!=null&&(!estimate.available()||legacyEvidence!=null)){evidence=legacyEvidence;return;}
        // Profile uses bounded ten-second matrices, plus existing PCM and app state.
        if(AudioEngine.availableHeap()<64*MIB)
            throw new AudioEngine.MemoryAdmissionException("Not enough heap for hiss profile analysis");
        HissProfileCandidate.Estimate next=HissProfileCandidate.estimate(original.pcm(),original.rate(),original.channels());
        HissEvidence.Evidence nextEvidence=next.available()?HissEvidence.inspect(original.pcm(),original.rate(),original.channels(),next.profile()):null;
        checkOriginal();estimate=next;legacyEvidence=nextEvidence;evidence=nextEvidence;
    }
    synchronized Preview render(Mode mode,double custom)throws IOException{
        return render(mode,custom,Method.SONICWORKS,List.of());
    }
    synchronized Preview render(Mode mode,double custom,Method method,List<AstraProfile.Region> selection)throws IOException{
        // Invalidate even when the next request is refused, cancelled or fails.
        invalidate();
        checkOpen();
        double requested=depth(mode,custom);
        if(method==null||selection==null)throw new IllegalArgumentException("Missing restoration method");
        selection=List.copyOf(selection);
        if(method!=Method.ASTRA_MANUAL&&!selection.isEmpty())throw new IllegalArgumentException("Reference regions require manual Astra method");
        checkOriginal();
        if(method==Method.ASTRA_FLEXIBLE_TRIAL&&(mode==Mode.OFF||(mode==Mode.CUSTOM&&requested==0))){
            astra=new AstraInfo(method,List.of(),null,"Flexible trial bypass: original PCM only.");
            return publish(mode,0,original,null,List.of(),false,"Flexible audition only. For mastering the original, select SonicWorks and Off.");
        }
        if(mode==Mode.OFF||(mode==Mode.CUSTOM&&requested==0))
            return publish(mode,0,original,null,List.of(),true,"Bypass: original PCM, no restoration");
        if(method!=Method.SONICWORKS){
            if(mode==Mode.ADAPTIVE)return publish(mode,0,original,null,List.of(),false,
                    "Astra is manual audition only; choose Light, Moderate, Strong or Custom. Existing SonicWorks Adaptive remains separate.");
            return renderAstra(mode,requested,method,selection);
        }
        prepare();
        if(!estimate.available())
            return publish(mode,0,original,null,List.of(),false,"No usable profile; select Off to master the original");
        if(mode==Mode.ADAPTIVE){
            var result=HissResearchTrial.adaptive(original.pcm(),original.rate(),original.channels(),estimate.profile(),evidence);
            checkOriginal();
            if(!result.changed())
                return publish(mode,0,original,null,result.attempts(),false,"Adaptive has no verified recommendation; select a manual trial or Off");
            var proof=result.attempts().get(result.attempts().size()-1).proof();
            var audio=new AudioEngine.Audio(result.pcm(),original.rate(),original.channels());
            return publish(mode,result.depth(),audio,proof,result.attempts(),proof.adaptiveEligible(),result.detail());
        }
        AudioEngine.checkRender(original.pcm().length);
        var result=HissSpectralCore.render(original.pcm(),original.rate(),original.channels(),requested,estimate.profile());
        var proof=HissCandidateProof.verify(original.pcm(),result.pcm(),original.rate(),original.channels(),evidence);
        checkOriginal();
        // Manual approval is distinct from automatic acceptance. Technical gates are
        // mandatory. Provisional musical limits require explicit review, not silent bypass.
        boolean eligible=proof.technicalSafe()&&proof.changedSamples()>0;
        var audio=new AudioEngine.Audio(result.pcm(),original.rate(),original.channels());
        String detail=!proof.technicalSafe()?"Technical safety gate refused handoff; audition only":
            proof.changedSamples()==0?"No sample change; select Off":
            !proof.safe()?"Musical preservation warning: listen to original, candidate and residual; explicit acknowledgement required":
            "Manual restoration candidate; audition and explicit approval required. No claim of isolated hiss removal.";
        return publish(mode,requested,audio,proof,List.of(),eligible,detail);
    }
    private AstraPlan prepareAstra(Method method,List<AstraProfile.Region> selection)throws IOException{
        if(original.channels()!=2)throw new IOException("Astra reference methods currently require 48 kHz stereo");
        if(astraPlan!=null&&astraPlan.method()==method&&astraPlan.selection().equals(selection))return astraPlan;
        if(AudioEngine.availableHeap()<64*MIB)throw new AudioEngine.MemoryAdmissionException("Not enough heap for Astra profile");
        HissProfileCandidate.Frozen profile;
        List<AstraProfile.Region> refs;
        String detail;
        if(method==Method.ASTRA_EXACT){
            try(var timing=RestorationTrace.span("Exact reference profile")){profile=AstraOriginalTrial.profile(original);}
            refs=AstraOriginalTrial.referenceRegions();
            detail="Exact original Astra reference recipe; fingerprint-verified source.";
        }else if(method==Method.ASTRA_UNLOCKED_TRIAL){
            try(var timing=RestorationTrace.span("Unlocked fixed-timestamp recipe")){profile=AstraOriginalTrial.unlockedProfile(original);}
            refs=AstraOriginalTrial.referenceRegions();
            detail="Experimental unlocked original Astra recipe: profile relearned from this recording at the original fixed timestamps and absolute spectral ceilings. Locations are not confirmed gaps or noise; they may contain music. Timestamps after 3:33.4 use the final profile anchor. Not the fingerprint-verified reference mode.";
        }else if(method==Method.ASTRA_FLEXIBLE_TRIAL){
            AstraBoundedUnlockedTrial.Plan result;
            try(var timing=RestorationTrace.span("Flexible bounded trial profile")){result=AstraBoundedUnlockedTrial.estimate(original);}
            profile=result.profile();refs=result.references();detail=result.detail();
        }else if(method==Method.ASTRA_DISCOVERED){
            AstraRelativeProfile.Estimate result;
            try(var timing=RestorationTrace.span("Discovered relative profile (inclusive)")){result=AstraRelativeProfile.estimate(original);}
            profile=result.profile();detail=result.detail();
            java.util.ArrayList<AstraProfile.Region> list=new java.util.ArrayList<>();
            for(var w:result.references())list.add(new AstraProfile.Region(w.start()/48000.0,
                    (w.start()+AstraGapDiscovery.WINDOW_FRAMES)/48000.0));
            refs=List.copyOf(list);
        }else if(method==Method.ASTRA_MANUAL){
            AstraRelativeProfile.ManualEstimate result;
            try(var timing=RestorationTrace.span("Manual relative profile (inclusive)")){result=AstraRelativeProfile.estimateManual(original,selection);}
            profile=result.profile();refs=result.references();detail=result.detail();
        }else throw new IllegalArgumentException("Unexpected Astra method");
        HissEvidence.Evidence strict;
        try(var timing=RestorationTrace.span("Strict source evidence")){strict=profile==null?null:HissEvidence.inspect(original.pcm(),original.rate(),original.channels(),profile);}
        checkOriginal();
        astraPlan=new AstraPlan(method,selection,profile,refs,strict,detail);
        return astraPlan;
    }
    private Preview renderAstra(Mode mode,double requested,Method method,List<AstraProfile.Region> selection)throws IOException{
        var plan=prepareAstra(method,selection);
        if(plan.profile()==null){
            astra=new AstraInfo(method,plan.references(),null,plan.detail());
            return publish(mode,0,original,null,List.of(),false,plan.detail()+" No recommendation; choose another method or Off.");
        }
        evidence=plan.strictEvidence();
        AudioEngine.checkRender(original.pcm().length);
        HissSpectralCore.Result result;
        try(var timing=RestorationTrace.span("Astra spectral render (inclusive)")){result=HissSpectralCore.renderAstra(original.pcm(),original.pcm(),original.rate(),original.channels(),requested,plan.profile());}
        var audio=new AudioEngine.Audio(result.pcm(),original.rate(),original.channels());
        HissCandidateProof.Result proof;
        try(var timing=RestorationTrace.span("Candidate preservation and technical proof")){proof=HissCandidateProof.verify(original.pcm(),result.pcm(),original.rate(),original.channels(),evidence);}
        AstraBandEvidence.Report band;
        try(var timing=RestorationTrace.span("Reference band comparison")){band=AstraBandEvidence.compare(original,audio,plan.references(),0);}
        checkOriginal();
        astra=new AstraInfo(method,plan.references(),band,plan.detail());
        if(method==Method.ASTRA_FLEXIBLE_TRIAL)
            return publish(mode,requested,audio,proof,List.of(),false,plan.detail()+" "+
                (!proof.technicalSafe()?"Technical check refused. ":
                !proof.safe()?"Musical preservation warning. ":"Provisional checks passed. ")+
                "Research audition only; mastering handoff deliberately disabled.");
        boolean eligible=proof.technicalSafe()&&proof.changedSamples()>0;
        return publish(mode,requested,audio,proof,List.of(),eligible,plan.detail()+" "+
                (!eligible?"Technical check or sample-change requirement refused handoff.":
                "Manual trial only: audition original, restored and removed signal; explicit acknowledgement required."));
    }
    private Preview publish(Mode mode,double depth,AudioEngine.Audio audio,HissCandidateProof.Result proof,
                            List<HissResearchTrial.Attempt> attempts,boolean eligible,String detail)throws IOException{
        checkOriginal();
        String hash=audio==original?sourceHash:PcmFingerprint.sha256(audio);
        current=new Preview(revision,mode,depth,audio,sourceHash,hash,proof,attempts,eligible,detail,astra);
        return current;
    }
    private void validatePreview(long token)throws IOException{
        checkOriginal();
        if(current==null||current.revision()!=token)throw new IOException("Stale restoration preview");
        if(!current.candidateHash().equals(PcmFingerprint.sha256(current.audio()))){
            invalidate();throw new IOException("Restoration candidate changed; rerender from original");
        }
    }
    /** One checked bundle for an exclusively owned, read-only operation.
     * Caller must hold the session monitor through consumption and final validation.
     * This is not a persistent cache or permission to mutate PCM.
     */
    record CheckedInputs(Preview preview,AudioEngine.Audio original,HissEvidence.Evidence evidence){}
    synchronized CheckedInputs checkedInputs(long token,boolean requireApproved)throws IOException{
        validatePreview(token);
        if(requireApproved&&(approved!=token||!current.handoffEligible()))
            throw new IOException("Explicit restoration approval required");
        return new CheckedInputs(current,original,evidence);
    }
    /** Only for a checked-input transaction holding the session monitor.
     * The caller must perform the existing final fingerprint validation.
     * Cached results are immutable and tied to the exact current preview.
     */
    AudioEngine.Metrics measureChecked(CheckedInputs inputs,boolean restored)throws IOException{
        if(!Thread.holdsLock(this))throw new IllegalStateException("Metrics require an exclusive checked transaction");
        checkOpen();
        if(inputs==null||current==null||inputs.preview()!=current||inputs.original()!=original||inputs.evidence()!=evidence)
            throw new IOException("Stale restoration measurement inputs");
        boolean source=!restored||current.audio()==original;
        AudioEngine.Metrics known=source?originalMetrics:candidateMetrics;
        if(known!=null){
            try(var timing=RestorationTrace.span("Revision-local render metrics reuse")){return known;}
        }
        try(var timing=RestorationTrace.span("Full render metrics measurement")){
            known=AudioEngine.analyse(source?original:current.audio());
        }
        if(source)originalMetrics=known;else candidateMetrics=known;
        return known;
    }
    synchronized Preview checkedPreview(long token)throws IOException{validatePreview(token);return current;}
    synchronized HissEvidence.Evidence checkedEvidence(long token)throws IOException{validatePreview(token);return evidence;}
    synchronized AudioEngine.Audio checkedOriginal(long token)throws IOException{validatePreview(token);return original;}
    synchronized void approve(long token)throws IOException{approve(token,false);}
    synchronized void approve(long token,boolean reviewedWarnings)throws IOException{
        approved=-1;validatePreview(token);
        requireApproval(current.handoffEligible(),current.proof(),reviewedWarnings);
        if(current.needsReview()&&!reviewedWarnings)throw new IOException("Explicit Astra audition acknowledgement required");
        approved=token;
    }
    static void requireApproval(boolean eligible,HissCandidateProof.Result proof,boolean reviewedWarnings)throws IOException{
        if(!eligible||(proof!=null&&!proof.technicalSafe()))throw new IOException("Candidate not eligible for mastering handoff");
        if(proof!=null&&!proof.safe()&&!reviewedWarnings)
            throw new IOException("Explicit acknowledgement of musical preservation warning required");
    }
    /** Read-only PCM reference, no intermediate quantization, no mastering side effects.
     * The future worker must consume it serially, before changing the session or source.
     */
    synchronized AudioEngine.Audio approvedForMaster(long token)throws IOException{
        validatePreview(token);
        if(approved!=token||!current.handoffEligible())throw new IOException("Explicit restoration approval required");
        return current.audio();
    }
    /** Bounded audition read into caller buffer; no full-length residual allocation.
     * Raw difference, no audition gain, may contain music as well as noise.
     */
    synchronized void readResidual(long token,int frame,int frames,float[] out)throws IOException{
        validatePreview(token);
        int ch=original.channels();
        if(frame<0||frames<0||(long)frame+frames>original.frames()||out==null||(long)frames*ch>out.length)
            throw new IllegalArgumentException("Invalid residual range");
        if(out==original.pcm()||out==current.audio().pcm())throw new IllegalArgumentException("Residual buffer aliases session PCM");
        int start=frame*ch;
        for(int i=0;i<frames*ch;i++){
            if((i&65535)==0)AudioEngine.interrupt();
            out[i]=original.pcm()[start+i]-current.audio().pcm()[start+i];
        }
    }
}
