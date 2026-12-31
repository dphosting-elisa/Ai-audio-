package com.sonicworks.studio;

import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Application policy is deliberately separate from the exact reference processor. */
final class RefinementSession {
    static final double CEILING_DB=-.10, MATCH_LU=.20;
    record Proposal(RefinementDsp.Recipe recipe,boolean anchor,RefinementAdvisor.Advice analysis,String sourcePcm,String sourceFileSha,
                    RefinementBroadAdvisor.Advice broad,String selection) {
        Proposal(RefinementDsp.Recipe recipe,boolean anchor,RefinementAdvisor.Advice analysis,String sourcePcm,String sourceFileSha){
            this(recipe,anchor,analysis,sourcePcm,sourceFileSha,null,anchor?"Exact source-bound reference":"Research proposal");
        }
        Proposal trial(RefinementDsp.Recipe plan,String reason){
            // Any edited/reference-seeded/creative trial loses anchor status and fixed gain.
            var fresh=new RefinementDsp.Recipe(plan.name(),plan.eq(),plan.side(),0,0);
            return new Proposal(fresh,false,analysis,sourcePcm,sourceFileSha,broad,reason);
        }
        String describe(){
            StringBuilder b=new StringBuilder("Adaptive Audio Refinement 0.2\nSource file SHA-256: "+sourceFileSha+"\nDecoded source PCM SHA-256: "+sourcePcm+"\n");
            b.append(anchor?"Known source fingerprint matched; historical reference recipe selected. Listen before approval. Not yet Android full-track parity.\n":"Not an exact reference route. Experimental plan, no automatic mastering decision.\n");
            b.append("Plan selected: ").append(selection).append("\nIndependent narrow-band diagnostic (does not override the selected plan): ").append(analysis.reason()).append("\nDistributed FFT windows: ").append(analysis.windows());
            b.append("\nProposed route: ").append(recipe.name()).append("\nOrdered stereo EQ:");
            for(var f:recipe.eq())b.append(String.format(Locale.US,"\n%s %.0f Hz, Q %.8f, %+.2f dB",f.kind(),f.hz(),f.q(),f.db()));
            b.append("\nOrdered side EQ:");
            for(var f:recipe.side())b.append(String.format(Locale.US,"\n%s %.0f Hz, Q %.8f, %+.2f dB",f.kind(),f.hz(),f.q(),f.db()));
            b.append(String.format(Locale.US,"\nReference gains: pre %+.3f dB, post %+.3f dB. Dynamic EQ OFF.\n",recipe.preDb(),recipe.postDb()));
            b.append("Band evidence (eligible / votes, adjacent contrast, side/mid); not instrument or vocal recognition:");
            for(int i=0;i<analysis.stereo().size();i++){
                var e=analysis.stereo().get(i);var s=analysis.spatial().get(i);
                b.append(String.format(Locale.US,"\n%.0f Hz: stereo %d/%d %+4.1f dB; side %d/%d %+4.1f dB, S/M %+4.1f dB",e.hz(),e.votes(),e.active(),e.contrastDb(),s.votes(),s.active(),s.contrastDb(),s.sideMidDb()));
            }
            if(broad!=null)b.append("\n\n").append(broad.describe());
            return b.toString();
        }
    }
    record Result(Audio audio,String sourcePcm,String outputPcm,double srcLufs,double outLufs,double srcPeak,double outPeak,
                  double originalAuditionGain,double refinedAuditionGain,boolean exportable,double ceilingDb,String report) {}
    static Proposal propose(Audio source,String rawHash)throws IOException{
        if(source.channels()!=2||source.frames()<1)throw new IOException("Refinement trial requires stereo audio.");
        String pcm=PcmFingerprint.sha256(source);
        var anchor=RefinementRecipes.find(rawHash,source.rate(),source.channels());
        var transfer=RefinementRecipes.findVerifiedTransfer(rawHash,pcm,source.rate(),source.channels());
        var advice=RefinementAdvisor.analyse(source.pcm(),source.rate());
        var broad=RefinementBroadAdvisor.analyse(source.pcm(),source.rate());
        if(!pcm.equals(PcmFingerprint.sha256(source)))throw new IOException("Source PCM changed during analysis.");
        if(anchor!=null)return new Proposal(anchor,true,advice,pcm,rawHash,broad,"Exact source-bound reference");
        if(transfer!=null)return new Proposal(transfer,true,advice,pcm,rawHash,broad,
            "Verified alternate One Step Closer source; transferred historical stereo and side EQ with fixed reference gains. Compare with the earlier preferred result.");
        var trial=RefinementTrialRecipes.find(rawHash,source.rate(),source.channels());
        if(trial!=null)return new Proposal(trial,false,advice,pcm,rawHash,broad,
            "Exact recording matched a provisional song-specific listening trial. Gain will be measured; compare against Original.");
        var clarity=RefinementCalibratedAdvisor.clarity(broad,source.rate());
        if(!clarity.recipe().bypass())return new Proposal(clarity.recipe(),false,advice,pcm,rawHash,broad,
            clarity.explanation()+" Optional side EQ remains a listening choice, not an automatic width correction.");
        var guidance=RefinementGuidance.choose(advice,broad);
        return new Proposal(guidance.recipe(),false,advice,pcm,rawHash,broad,guidance.reason());
    }
    /** Preview has no exportable Result and cannot enter verified delivery. */
    record Preview(Audio original,Audio refined,RefinementExcerpt.Range range,double originalGain,double refinedGain,
                   String sourcePcm,String report) {}
    static Preview preview(Audio source,Proposal p)throws IOException{
        if(!p.sourcePcm().equals(PcmFingerprint.sha256(source)))throw new IOException("Source PCM no longer matches proposal.");
        if(p.recipe().bypass())throw new IOException("Original retained without processing.");
        var range=RefinementExcerpt.select(source.pcm(),source.rate());
        checkRender(4L*range.frames());
        var samples=RefinementExcerpt.render(source.pcm(),source.rate(),p.recipe(),range);
        Audio original=new Audio(samples.original(),source.rate(),2),refined=new Audio(samples.refined(),source.rate(),2);
        var before=analyse(original,false);var after=analyse(refined,false);
        double delta=before.lufs()-after.lufs();
        if(!Double.isFinite(before.lufs())||!Double.isFinite(after.lufs())||before.lufs()<=-70||after.lufs()<=-70||
            !Double.isFinite(delta)||Math.abs(delta)>3)throw new IOException("Excerpt loudness not suitable for comparison.");
        double mono0=mono(original),mono1=mono(refined),balance0=balance(original),balance1=balance(refined);
        if(!Double.isFinite(mono0)||!Double.isFinite(mono1)||mono1<mono0-.50||
            Math.abs(balance1-balance0)>.35||after.correlation()<before.correlation()-.20)
            throw new IOException("Excerpt preservation check rejected the candidate.");
        double srcPeak=ExportGuard.peak(original),outPeak=ExportGuard.peak(refined);
        double target=Math.min(before.lufs(),after.lufs()),ag=target-before.lufs(),bg=target-after.lufs();
        double headroom=Math.min(0,-.25-Math.max(srcPeak+ag,outPeak+bg));
        if(!Double.isFinite(headroom))throw new IOException("Excerpt peak estimate unavailable.");
        if(!p.sourcePcm().equals(PcmFingerprint.sha256(source)))throw new IOException("Source PCM changed during preview.");
        String text=p.describe()+String.format(Locale.US,
            "\n\nQUICK AUDITION ONLY: %.2f–%.2f seconds; %d frames. Selected by sampled active energy, not song structure. Full-source filter state computed from frame zero.\nSource unchanged: PASS. Excerpt integrated loudness before match %.3f / %.3f LUFS; shared playback target %.3f LUFS after headroom. Gain only, no limiter.\nEstimated 4x peaks after playback gain %.3f / %.3f dBTP. Mono energy %.3f → %.3f dB; correlation %.4f → %.4f.\nNo excerpt export. Full-track analysis, loudness and delivery verification still required.",
            range.start()/(double)source.rate(),(range.start()+range.frames())/(double)source.rate(),range.frames(),
            before.lufs(),after.lufs(),target+headroom,srcPeak+ag+headroom,outPeak+bg+headroom,mono0,mono1,before.correlation(),after.correlation());
        return new Preview(original,refined,range,RefinementDsp.amp(ag+headroom),RefinementDsp.amp(bg+headroom),p.sourcePcm(),text);
    }
    static void verifyPreviewIdentity(Audio source,Preview preview)throws IOException{
        if(!preview.sourcePcm().equals(PcmFingerprint.sha256(source)))throw new IOException("Stale preview source.");
    }
    static Result render(Audio source,Proposal p)throws IOException{
        if(!p.sourcePcm().equals(PcmFingerprint.sha256(source)))throw new IOException("Source PCM no longer matches proposal.");
        if(p.recipe().bypass())throw new IOException("No justified correction. Original retained without processing.");
        if(source.frames()<(long)source.rate()*3)throw new IOException("Recording too short for reliable full-track loudness verification.");
        checkRender(source.pcm().length);
        float[] dst=new float[source.pcm().length];
        var before=analyse(source,false);
        if(!Double.isFinite(before.lufs())||before.lufs()<=-70)throw new IOException("Source below integrated loudness gate.");
        RefinementDsp.renderInto(source.pcm(),dst,source.rate(),p.recipe(),1);
        Audio out=new Audio(dst,source.rate(),source.channels());
        var after=analyse(out,false);
        double additionalDb=0;
        if(!p.anchor()){
            additionalDb=before.lufs()-after.lufs();
            if(!Double.isFinite(additionalDb)||Math.abs(additionalDb)>3)throw new IOException("Proposed correction requires excessive loudness compensation.");
            // Re-render from ORIGINAL so the computed gain is applied in Float64 before the one Float32 boundary.
            RefinementDsp.renderInto(source.pcm(),dst,source.rate(),p.recipe(),RefinementDsp.amp(additionalDb));
            after=analyse(out,false);
        }
        if(!p.sourcePcm().equals(PcmFingerprint.sha256(source)))throw new IOException("Source PCM changed during render.");
        double match=Math.abs(before.lufs()-after.lufs());
        if(!Double.isFinite(match)||match>MATCH_LU)throw new IOException("Loudness matching failed (reference gains are never silently altered).");
        double srcPeak=ExportGuard.peak(source),outPeak=ExportGuard.peak(out);
        var srcHistory=MeterHistory.measure(source);var outHistory=MeterHistory.measure(out);
        boolean lraKnown=srcHistory.shortWindows()>=4&&outHistory.shortWindows()>=4;
        double mono0=mono(source),mono1=mono(out);
        double balance0=balance(source),balance1=balance(out);
        if(!Double.isFinite(mono0)||!Double.isFinite(mono1)||mono1<mono0-.50||
            Math.abs(balance1-balance0)>.35||after.correlation()<before.correlation()-.20||
            (lraKnown&&Math.abs(outHistory.lra()-srcHistory.lra())>.60))
            throw new IOException("Refinement preservation gate rejected this candidate (mono, balance, correlation or dynamics). Original retained.");
        // Audition only: match precisely to the lower level and apply one common headroom factor.
        double target=Math.min(before.lufs(),after.lufs());
        double ag=target-before.lufs(),bg=target-after.lufs();
        double headroom=Math.min(0,-.25-Math.max(srcPeak+ag,outPeak+bg));
        boolean exportable=outPeak<=CEILING_DB&&after.clips()==0;
        String output=PcmFingerprint.sha256(out);
        String report=p.describe()+String.format(Locale.US,
            "\n\nFull-track render: %d frames / %d Hz / stereo. Float64 filter and gain → Float32 Studio boundary.\nSource unchanged: PASS. Output PCM SHA-256: %s\nAdditional measured gain %+.6f dB\nIntegrated loudness source %.3f, refined %.3f LUFS (delta %.3f LU)\nIndependent 4x peak estimate source %.3f, refined %.3f dBTP\nCorrelation %.4f → %.4f\nMono fold-down energy %.3f → %.3f dB\nL/R balance %+.3f → %+.3f dB\nLRA %s\nAudition only: original %+.3f dB, refined %+.3f dB (shared headroom %+.3f dB). No limiter.\nExport: %s\nTechnical gates are not a listening-quality assessment. No mastering/restoration/ACR/DSR handoff.",
            source.frames(),source.rate(),output,additionalDb,before.lufs(),after.lufs(),match,srcPeak,outPeak,before.correlation(),after.correlation(),
            mono0,mono1,balance0,balance1,lraKnown?String.format(Locale.US,"%.2f → %.2f LU (estimate)",srcHistory.lra(),outHistory.lra()):"insufficient windows",
            ag+headroom,bg+headroom,headroom,exportable?"eligible for existing verified 24-bit export":"blocked: peak/clip guard; audition only");
        return new Result(out,p.sourcePcm(),output,before.lufs(),after.lufs(),srcPeak,outPeak,RefinementDsp.amp(ag+headroom),RefinementDsp.amp(bg+headroom),exportable,CEILING_DB,report);
    }
    static void verifyIdentity(Audio source,Result result)throws IOException{
        if(!result.sourcePcm().equals(PcmFingerprint.sha256(source))||!result.outputPcm().equals(PcmFingerprint.sha256(result.audio())))throw new IOException("Stale or modified refinement PCM.");
    }
    private static double mono(Audio a)throws IOException{
        double mid=0,total=0;for(int i=0;i<a.pcm().length;i+=2){if((i&65535)==0)interrupt();double l=a.pcm()[i],r=a.pcm()[i+1],m=(l+r)*.5;mid+=m*m;total+=(l*l+r*r)*.5;}
        return total>0?10*Math.log10(Math.max(1e-30,mid/total)):0;
    }
    private static double balance(Audio a)throws IOException{
        double left=0,right=0;for(int i=0;i<a.pcm().length;i+=2){if((i&65535)==0)interrupt();double l=a.pcm()[i],r=a.pcm()[i+1];left+=l*l;right+=r*r;}
        return 10*Math.log10(Math.max(1e-30,left)/Math.max(1e-30,right));
    }
}

