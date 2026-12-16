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
    record Preview(long revision,Mode mode,double depth,AudioEngine.Audio audio,String sourceHash,
                   String candidateHash,HissCandidateProof.Result proof,
                   List<HissResearchTrial.Attempt> attempts,boolean handoffEligible,String detail) {
        Preview {attempts=List.copyOf(attempts);}
    }
    private static final long MIB=1024L*1024;
    private final AudioEngine.Audio original;
    private final String sourceHash;
    private HissProfileCandidate.Estimate estimate;
    private HissEvidence.Evidence evidence;
    private Preview current;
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
    private void invalidate(){current=null;approved=-1;revision++;}
    synchronized void reset()throws IOException{invalidate();checkOpen();}
    synchronized void close(){invalidate();estimate=null;evidence=null;closed=true;}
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
        if(estimate!=null&&(!estimate.available()||evidence!=null))return;
        // Profile uses bounded ten-second matrices, plus existing PCM and app state.
        if(AudioEngine.availableHeap()<64*MIB)
            throw new AudioEngine.MemoryAdmissionException("Not enough heap for hiss profile analysis");
        HissProfileCandidate.Estimate next=HissProfileCandidate.estimate(original.pcm(),original.rate(),original.channels());
        HissEvidence.Evidence nextEvidence=next.available()?HissEvidence.inspect(original.pcm(),original.rate(),original.channels(),next.profile()):null;
        checkOriginal();estimate=next;evidence=nextEvidence;
    }
    synchronized Preview render(Mode mode,double custom)throws IOException{
        // Invalidate even when the next request is refused, cancelled or fails.
        invalidate();
        checkOpen();
        double requested=depth(mode,custom);
        checkOriginal();
        if(mode==Mode.OFF||(mode==Mode.CUSTOM&&requested==0))
            return publish(mode,0,original,null,List.of(),true,"Bypass: original PCM, no restoration");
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
    private Preview publish(Mode mode,double depth,AudioEngine.Audio audio,HissCandidateProof.Result proof,
                            List<HissResearchTrial.Attempt> attempts,boolean eligible,String detail)throws IOException{
        checkOriginal();
        String hash=audio==original?sourceHash:PcmFingerprint.sha256(audio);
        current=new Preview(revision,mode,depth,audio,sourceHash,hash,proof,attempts,eligible,detail);
        return current;
    }
    private void validatePreview(long token)throws IOException{
        checkOriginal();
        if(current==null||current.revision()!=token)throw new IOException("Stale restoration preview");
        if(!current.candidateHash().equals(PcmFingerprint.sha256(current.audio()))){
            invalidate();throw new IOException("Restoration candidate changed; rerender from original");
        }
    }
    synchronized Preview checkedPreview(long token)throws IOException{validatePreview(token);return current;}
    synchronized HissEvidence.Evidence checkedEvidence(long token)throws IOException{validatePreview(token);return evidence;}
    synchronized AudioEngine.Audio checkedOriginal(long token)throws IOException{validatePreview(token);return original;}
    synchronized void approve(long token)throws IOException{approve(token,false);}
    synchronized void approve(long token,boolean reviewedWarnings)throws IOException{
        approved=-1;validatePreview(token);
        requireApproval(current.handoffEligible(),current.proof(),reviewedWarnings);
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
