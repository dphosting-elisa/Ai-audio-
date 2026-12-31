package com.sonicworks.studio;

import com.sonicworks.studio.acr.OrderAcrBridge;
import com.sonicworks.studio.dsr.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Explicit two-stage order comparison, not production mastering or a recommendation. */
final class ProcessingOrderAudition {
    record Choice(UnifiedAuditionSession.AAR aar,UnifiedAuditionSession.DSR dsr,OrderAcrBridge.Profile profile){
        boolean valid(){return aar!=null&&dsr!=null&&profile!=null&&((aar!=UnifiedAuditionSession.AAR.NONE)^(dsr!=UnifiedAuditionSession.DSR.NONE));}
        boolean refinement(){return aar!=UnifiedAuditionSession.AAR.NONE;}
    }
    record Candidates(List<UnifiedAuditionMatch.Candidate> clips,String notes){}
    private record Stage(DsrGhResearchSession.Input raw,AutoCloseable owner)implements AutoCloseable{
        public void close()throws Exception{owner.close();}
    }
    private ProcessingOrderAudition(){}
    private static void require(boolean value,String message)throws IOException{DsrWorkbenchSession.require(value,message);}
    private static DsrGhResearchSession.Input identity(Path path,int frames,String sha)throws IOException{
        var actual=DsrGhResearchSession.inspect(path,48000);
        require(actual.frames()==frames&&(sha==null||sha.equals(actual.sha256())),"Order stage identity/frame mismatch");return actual;
    }
    private static void unchanged(DsrGhResearchSession.Input input)throws IOException{
        require(input.equals(identity(input.file(),input.frames(),input.sha256())),"Order stage input changed");
    }
    /** Analyze only the original. The two orders must use exactly the same fixed settings. */
    private static RefinementSession.Proposal plan(DsrGhResearchSession.Input original,String wavSha,UnifiedAuditionSession.AAR mode)throws IOException{
        Audio audio=new Audio(UnifiedAuditionSession.read(original,0,original.frames()),48000,2);
        var p=RefinementSession.propose(audio,wavSha);
        if(mode==UnifiedAuditionSession.AAR.CLARITY){
            var trial=RefinementCalibratedAdvisor.clarity(p.broad(),48000);p=p.trial(trial.recipe(),trial.explanation());
        }
        require(!p.recipe().bypass(),"No supported EQ proposal on this source; use independent audition or choose DSR.");
        require(p.sourcePcm().equals(PcmFingerprint.sha256(audio)),"Original PCM fingerprint changed during EQ planning");
        unchanged(original);return p;
    }
    private static Stage refine(DsrGhResearchSession.Input input,RefinementDsp.Recipe recipe,Path scratch)throws IOException{
        unchanged(input);
        Path out=Files.createTempFile(scratch,"order-refinement-",".f32");boolean keep=false;
        try{
            var state=new RefinementDsp.State(recipe,48000);
            byte[] ib=new byte[8192*8],ob=new byte[8192*8];
            ByteBuffer b=ByteBuffer.wrap(ib).order(ByteOrder.LITTLE_ENDIAN),o=ByteBuffer.wrap(ob).order(ByteOrder.LITTLE_ENDIAN);
            try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(input.file())));
                var target=new BufferedOutputStream(Files.newOutputStream(out,StandardOpenOption.TRUNCATE_EXISTING,StandardOpenOption.WRITE))){
                for(int at=0;at<input.frames();){DsrWorkbenchSession.check();int n=Math.min(8192,input.frames()-at);in.readFully(ib,0,n*8);b.clear();o.clear();
                    for(int j=0;j<n;j++){
                        float l=b.getFloat(),r=b.getFloat();require(Float.isFinite(l)&&Float.isFinite(r),"Nonfinite EQ input");
                        state.tick(l,r);float x=(float)state.l,y=(float)state.r;require(Float.isFinite(x)&&Float.isFinite(y),"Nonfinite EQ output");
                        o.putFloat(x).putFloat(y);
                    }target.write(ob,0,8*n);at+=n;
                }require(in.read()==-1,"Trailing EQ input bytes");
            }
            unchanged(input);var result=identity(out,input.frames(),null);keep=true;return new Stage(result,()->Files.deleteIfExists(out));
        }finally{if(!keep)Files.deleteIfExists(out);}
    }
    private static Dsr01ResearchSession.Mode digitalMode(UnifiedAuditionSession.DSR dsr){
        return switch(dsr){case RECONSTRUCTION->Dsr01ResearchSession.Mode.E_RECONSTRUCTION;
            case DEHISS->Dsr01ResearchSession.Mode.D_DEHISS;case EXPRESSIVE_CLEAN->Dsr01ResearchSession.Mode.C_EXPRESSIVE_CLEAN;
            default->throw new IllegalArgumentException("Select one DSR route");};
    }
    private static Stage digital(DsrGhResearchSession.Input input,UnifiedAuditionSession.DSR mode,Path scratch)throws Exception{
        unchanged(input);
        var session=new Dsr01ResearchSession(input.file(),48000,scratch);boolean keep=false;
        try{
            require(input.sha256().equals(session.sourceSha256()),"DSR input identity mismatch");
            var capture=session.render(digitalMode(mode));
            var raw=identity(capture.rawFloat32(),input.frames(),capture.sha256());
            unchanged(input);keep=true;return new Stage(raw,session);
        }finally{if(!keep)session.close();}
    }
    private static Stage stage(Choice choice,DsrGhResearchSession.Input input,RefinementSession.Proposal plan,Path scratch)throws Exception{
        return choice.refinement()?refine(input,plan.recipe(),scratch):digital(input,choice.dsr(),scratch);
    }
    /** Re-render an independently auditioned AAR or DSR route without invoking ACR. */
    static DsrGhResearchSession.Input renderIndependent(DsrGhResearchSession.Input original,String wavSha,
            UnifiedAuditionSession.AAR aar,UnifiedAuditionSession.DSR dsr,Path work,DsrWorkbenchSession.Progress progress)throws Exception{
        require(aar!=null&&dsr!=null&&((aar!=UnifiedAuditionSession.AAR.NONE)^(dsr!=UnifiedAuditionSession.DSR.NONE)),
            "Select one independently auditioned AAR or DSR route");
        unchanged(original);
        require(work.toFile().getUsableSpace()>=32L*original.frames()+128L*1024*1024,
            "Insufficient private delivery scratch; Original unchanged");
        Path finalRaw=work.resolve("selected-full-track.f32");
        require(!Files.exists(finalRaw),"Delivery scratch already occupied");
        if(aar!=UnifiedAuditionSession.AAR.NONE){
            progress.update("Rechecking Original-derived AAR plan");
            var plan=plan(original,wavSha,aar);
            try(var stage=refine(original,plan.recipe(),work)){
                Files.copy(stage.raw().file(),finalRaw);unchanged(stage.raw());
            }
        }else{
            progress.update("Rendering selected full-recording DSR route");
            try(var stage=digital(original,dsr,work)){
                Files.copy(stage.raw().file(),finalRaw);unchanged(stage.raw());
            }
        }
        unchanged(original);
        return identity(finalRaw,original.frames(),null);
    }
    private static String stageName(Choice choice,RefinementSession.Proposal p){
        if(choice.refinement())return p.anchor()?"AAR exact reference":choice.aar()==UnifiedAuditionSession.AAR.CLARITY?"AAR clarity trial":"AAR guided trial";
        return switch(choice.dsr()){case RECONSTRUCTION->"DSR E";case DEHISS->"DSR D";case EXPRESSIVE_CLEAN->"DSR C";default->throw new IllegalArgumentException("DSR route");};
    }
    private static void refinementGate(float[] before,float[] after)throws IOException{
        var a=analyse(new Audio(before,48000,2),false);var b=analyse(new Audio(after,48000,2),false);
        double m0=UnifiedAuditionSession.mono(before),m1=UnifiedAuditionSession.mono(after),b0=UnifiedAuditionSession.balance(before),b1=UnifiedAuditionSession.balance(after);
        require(Double.isFinite(a.lufs())&&Double.isFinite(b.lufs())&&a.lufs()>-70&&b.lufs()>-70&&Math.abs(a.lufs()-b.lufs())<=3
            &&Double.isFinite(m0)&&Double.isFinite(m1)&&m1>=m0-.5&&Double.isFinite(b0)&&Double.isFinite(b1)&&Math.abs(b1-b0)<=.35
            &&Double.isFinite(a.correlation())&&Double.isFinite(b.correlation())&&b.correlation()>=a.correlation()-.2,"Order EQ excerpt preservation gate rejected the candidate");
    }
    private static String acrDetail(OrderAcrBridge.Capture c){
        return "Protected full-track paired ACR admission PASS; source F64 "+c.inputF64Sha()+"; Valve F64 "+c.valveF64Sha()+"; Tape F64 "+c.tapeF64Sha()+
            "; selected F64 "+c.selectedF64Sha()+"; protected common gain "+c.commonGainDb()+" dB.";
    }
    static Candidates render(DsrGhResearchSession.Input original,String sourceWavSha,Choice choice,RefinementExcerpt.Range range,
                             Path scratch,DsrWorkbenchSession.Progress progress)throws Exception{
        require(choice!=null&&choice.valid(),"Order comparison needs exactly one EQ or DSR route and one analogue profile.");
        require(original.rate()==48000&&original.frames()>=3*48000,"Order source format mismatch");unchanged(original);
        // Conservative free-space admission for one stage output, one complete F64
        // input/pair, optional F32 downstream capture and reserves. Never keep two pairs.
        require(scratch.toFile().getUsableSpace()>=72L*original.frames()+128L*1024*1024,"Order comparison needs more free private storage; no source changed.");
        RefinementSession.Proposal p=null;
        if(choice.refinement()){progress.update("Analysing Original once; fixing the same EQ plan for both orders");p=plan(original,sourceWavSha,choice.aar());}
        String selected=stageName(choice,p),analogue=choice.profile().label;
        String shortStage=choice.refinement()?"AAR":selected;
        int start=range.start(),count=range.frames();var clips=new ArrayList<UnifiedAuditionMatch.Candidate>();
        float[] originalExcerpt=UnifiedAuditionSession.read(original,start,count);
        clips.add(new UnifiedAuditionMatch.Candidate("Original",originalExcerpt,"Exact source PCM SHA-256 "+original.sha256()));
        String firstSha;OrderAcrBridge.Capture forward;
        progress.update("Rendering "+selected+" on Original (full recording)");
        try(var first=stage(choice,original,p,scratch)){
            firstSha=first.raw().sha256();
            float[] firstExcerpt=UnifiedAuditionSession.read(first.raw(),start,count);
            if(choice.refinement())refinementGate(originalExcerpt,firstExcerpt);
            clips.add(new UnifiedAuditionMatch.Candidate(selected,firstExcerpt,"Full original-derived "+selected+" Float32 SHA-256 "+firstSha));
            progress.update("Preparing "+shortStage+" → "+analogue);
            forward=OrderAcrBridge.render(first.raw().file(),firstSha,original.frames(),choice.profile(),scratch,start,count,null,
                s->progress.update(shortStage+" → "+analogue+": "+s));
            unchanged(first.raw());
        }
        // ACR on Original is performed once and reused for the reverse route.
        Path downstream=scratch.resolve("selected-analogue.f32");
        OrderAcrBridge.Capture alone;
        try{
            progress.update("Preparing analogue-only reference and its reverse-order input");
            alone=OrderAcrBridge.render(original.file(),original.sha256(),original.frames(),choice.profile(),scratch,start,count,downstream,
                s->progress.update("Original → "+analogue+": "+s));
            var downstreamInput=identity(downstream,original.frames(),alone.downstreamF32Sha());
            clips.add(new UnifiedAuditionMatch.Candidate(analogue,alone.excerpt(),acrDetail(alone)+" Downstream Float32 SHA-256 "+downstreamInput.sha256()));
            clips.add(new UnifiedAuditionMatch.Candidate(shortStage+" → "+analogue,forward.excerpt(),"First-stage Float32 SHA-256 "+firstSha+"; "+acrDetail(forward)));
            progress.update("Rendering "+analogue+" → "+shortStage+" (full recording)");
            try(var reverse=stage(choice,downstreamInput,p,scratch)){
                float[] excerpt=UnifiedAuditionSession.read(reverse.raw(),start,count);
                if(choice.refinement())refinementGate(alone.excerpt(),excerpt);
                unchanged(downstreamInput);unchanged(reverse.raw());
                clips.add(new UnifiedAuditionMatch.Candidate(analogue+" → "+shortStage,excerpt,"Selected protected F64 SHA-256 "+alone.selectedF64Sha()+
                    "; exact Float64-to-Float32 boundary SHA-256 "+downstreamInput.sha256()+"; final Float32 SHA-256 "+reverse.raw().sha256()+
                    (choice.refinement()?"; fixed Original-derived EQ on derivative, NOT an identity-matched reference.":"; protected DSR route on analogue derivative.")));
            }
        }finally{Files.deleteIfExists(downstream);}
        unchanged(original);
        String notes="Explicit two-stage processing order: "+selected+" and "+analogue+".\nSingle-stage routes and both order routes derive from one immutable Original. "+
            "Full-track processing, only then excerpt; no intermediate PCM quantization or new gain. Protected ACR prescribed internal matching retained. "+
            "No automatic stacking, master or export admission.\n"+
            (choice.refinement()?"Fixed EQ settings for both directions; re-analysis of derivatives forbidden.\n"+p.describe()+"\n":"Protected DSR route "+digitalMode(choice.dsr())+" in both directions.\n");
        return new Candidates(List.copyOf(clips),notes);
    }
    /** Recompute one user-chosen full route. Audition admission is checked by the caller. */
    static DsrGhResearchSession.Input renderSelected(DsrGhResearchSession.Input original,String wavSha,Choice choice,int slot,
                                                     Path work,DsrWorkbenchSession.Progress progress)throws Exception{
        require(choice!=null&&choice.valid()&&slot>=0&&slot<5,"Select a previously auditioned order route");
        unchanged(original);
        require(work.toFile().getUsableSpace()>=72L*original.frames()+128L*1024*1024,"Insufficient private delivery scratch");
        Path finalRaw=work.resolve("selected-full-track.f32");require(!Files.exists(finalRaw),"Delivery scratch already occupied");
        RefinementSession.Proposal p=choice.refinement()?plan(original,wavSha,choice.aar()):null;
        if(slot==0){progress.update("Verifying Original for full-length delivery");Files.copy(original.file(),finalRaw);}
        else if(slot==1){progress.update("Rendering selected EQ or DSR route");try(var first=stage(choice,original,p,work)){Files.copy(first.raw().file(),finalRaw);unchanged(first.raw());}}
        else if(slot==2){progress.update("Rendering protected analogue-only route");
            var capture=OrderAcrBridge.render(original.file(),original.sha256(),original.frames(),choice.profile(),work,0,1,finalRaw,progress::update);
            require(capture.downstreamF32Sha()!=null,"Protected analogue capture missing");}
        else if(slot==3){progress.update("Rendering EQ or DSR before analogue");try(var first=stage(choice,original,p,work)){
            OrderAcrBridge.render(first.raw().file(),first.raw().sha256(),original.frames(),choice.profile(),work,0,1,finalRaw,progress::update);
            unchanged(first.raw());}}
        else {progress.update("Rendering analogue before EQ or DSR");Path intermediate=work.resolve("analogue-intermediate.f32");
            try{var capture=OrderAcrBridge.render(original.file(),original.sha256(),original.frames(),choice.profile(),work,0,1,intermediate,progress::update);
                var input=identity(intermediate,original.frames(),capture.downstreamF32Sha());
                try(var second=stage(choice,input,p,work)){Files.copy(second.raw().file(),finalRaw);unchanged(second.raw());}unchanged(input);
            }finally{Files.deleteIfExists(intermediate);}}
        unchanged(original);return identity(finalRaw,original.frames(),null);
    }
    /** Ensure a regenerated full route reproduces the audition's exact source samples. */
    static void verifyAgainstAudition(DsrGhResearchSession.Input raw,RefinementExcerpt.Range range,UnifiedAuditionMatch.Clip clip)throws IOException{
        var section=UnifiedAuditionSession.read(raw,range.start(),range.frames());
        var wav=AudioEngine.readWav(clip.path().toFile()).pcm();
        require(wav.length==section.length&&DsrWorkbenchSession.hash(clip.path()).equals(clip.sha()),"Audition playback identity changed");
        double gain=Math.pow(10,clip.gainDb()/20);
        for(int j=0;j<section.length;j++){
            if((j&65535)==0)DsrWorkbenchSession.check();
            double q=Math.rint(section[j]*gain*8388608.0);
            require(Double.isFinite(q)&&q>=-8388608&&q<=8388607&&wav[j]==(float)(q/8388608.0),"Full route differs from admitted audition at sample "+j);
        }
    }
    /** Actual PCM24 matched playback readback residual; not an audibility/quality score. */
    static String orderResidual(UnifiedAuditionMatch.Plan matched)throws IOException{
        require(matched.clips().size()==5,"Incomplete order audition");
        var a=readWav(matched.clips().get(3).path().toFile());var b=readWav(matched.clips().get(4).path().toFile());
        require(a.rate()==b.rate()&&a.channels()==b.channels()&&a.pcm().length==b.pcm().length,"Matched order alignment failed");
        double energy=0,residual=0;
        for(int j=0;j<a.pcm().length;j++){if((j&65535)==0)DsrWorkbenchSession.check();double x=a.pcm()[j],y=b.pcm()[j];energy+=x*x;residual+=(x-y)*(x-y);}
        require(Double.isFinite(energy)&&energy>0&&Double.isFinite(residual),"Invalid order residual");
        return String.format(Locale.US,"Matched playback order residual: %.6f%% relative RMS (difference, not a sound-quality score).",100*Math.sqrt(residual/energy));
    }
}
