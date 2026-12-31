package com.sonicworks.studio;

import com.sonicworks.studio.acr.UnifiedAcrBridge;
import com.sonicworks.studio.dsr.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** One immutable, app-private source; independent selected routes. No production or derivative handoff. */
final class UnifiedAuditionSession implements AutoCloseable {
    enum AAR { NONE, APPROVED_OR_GUIDED, CLARITY }
    enum DSR { NONE, RECONSTRUCTION, DEHISS, EXPRESSIVE_CLEAN }
    record Choices(AAR aar,DSR dsr,boolean analogue) {
        boolean any(){return aar!=AAR.NONE||dsr!=DSR.NONE||analogue;}
    }
    record Prepared(UnifiedAuditionMatch.Plan plan,RefinementExcerpt.Range range,String report){}
    final DsrWorkbenchSession source;
    private final Path root;
    private Path output;
    private boolean closed;
    private UnifiedAuditionSession(DsrWorkbenchSession source,Path root){this.source=source;this.root=root;}
    static UnifiedAuditionSession open(InputStream in,Path cache,DsrWorkbenchSession.Progress progress)throws IOException{
        Path root=Files.createTempDirectory(cache,"unified-audition-private-");DsrWorkbenchSession source=null;
        try{
            source=DsrWorkbenchSession.open(in,root,progress);
            if(!UnifiedAcrBridge.supported(source.wav.rate(),source.wav.channels(),source.wav.bits(),source.wav.frames()))
                throw new IOException("Unified research uses 48 kHz stereo PCM16/PCM24 WAV, 3–274.96 s. Other formats remain in the individual tools.");
            return new UnifiedAuditionSession(source,root);
        }catch(IOException|RuntimeException|Error e){try{if(source!=null)source.close();}finally{DsrWorkbenchSession.remove(root);}throw e;}
    }
    private void verify()throws IOException{if(closed)throw new IOException("Research session closed");source.verifySource();}
    String sha(){return source.wavSha;}
    int frames(){return source.wav.frames();}
    static float[] read(DsrGhResearchSession.Input input,int start,int frames)throws IOException{
        DsrWorkbenchSession.require(start>=0&&frames>0&&(long)start+frames<=input.frames(),"Invalid excerpt range");
        checkRender(2L*frames);float[] out=new float[2*frames];byte[] bytes=new byte[8192*8];
        ByteBuffer buffer=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        try(RandomAccessFile f=new RandomAccessFile(input.file().toFile(),"r")){
            DsrWorkbenchSession.require(f.length()==8L*input.frames(),"Source or candidate length changed");
            f.seek(8L*start);
            for(int at=0;at<frames;){DsrWorkbenchSession.check();int n=Math.min(8192,frames-at);f.readFully(bytes,0,n*8);buffer.clear();
                for(int j=0;j<2*n;j++){float x=buffer.getFloat();DsrWorkbenchSession.require(Float.isFinite(x),"Nonfinite PCM");out[2*at+j]=x;}at+=n;}
        }
        return out;
    }
    /** Same sampled-active-energy policy as Research 11, but reads one section at a time. */
    static RefinementExcerpt.Range range(DsrGhResearchSession.Input input)throws IOException{
        int total=input.frames(),count=Math.min(total,RefinementExcerpt.SECONDS*input.rate());double max=0;
        List<RefinementExcerpt.Section> sections=new ArrayList<>();
        for(int at=0;;){float[] pcm=read(input,at,count);double sum=0;int used=0;
            for(int j=0;j<count;j+=16){if((j&65535)==0)DsrWorkbenchSession.check();double l=pcm[2*j],r=pcm[2*j+1];sum+=(l*l+r*r)*.5;used++;}
            double power=sum/used;sections.add(new RefinementExcerpt.Section(at,power));max=Math.max(max,power);
            if(at==total-count)break;at=(int)Math.min((long)total-count,(long)at+count);
        }
        if(max<=1e-8)throw new IOException("No active audition passage");
        final double gate=Math.max(1e-8,max*.001);
        var active=sections.stream().filter(s->s.power()>=gate).sorted(Comparator.comparingDouble(RefinementExcerpt.Section::power).thenComparingInt(RefinementExcerpt.Section::start)).collect(java.util.stream.Collectors.toList());
        return new RefinementExcerpt.Range(active.get((int)Math.round(.66*(active.size()-1))).start(),count);
    }
    private UnifiedAuditionMatch.Candidate refinement(AAR selected,RefinementExcerpt.Range section,StringBuilder notes)throws IOException{
        Audio audio=new Audio(read(source.original,0,frames()),48000,2);
        var p=RefinementSession.propose(audio,source.wavSha);
        if(selected==AAR.CLARITY){
            var trial=RefinementCalibratedAdvisor.clarity(p.broad(),source.wav.rate());
            p=p.trial(trial.recipe(),trial.explanation());
        }
        if(p.recipe().bypass()){notes.append("AAR: no supported proposal; original retained (no identical candidate).\n");return null;}
        var excerpt=RefinementExcerpt.render(audio.pcm(),48000,p.recipe(),section);
        DsrWorkbenchSession.require(p.sourcePcm().equals(PcmFingerprint.sha256(audio)),"AAR source PCM changed");
        Audio a=new Audio(excerpt.original(),48000,2),b=new Audio(excerpt.refined(),48000,2);
        var ma=analyse(a,false);var mb=analyse(b,false);
        double monoA=mono(a.pcm()),monoB=mono(b.pcm()),balanceA=balance(a.pcm()),balanceB=balance(b.pcm());
        DsrWorkbenchSession.require(Double.isFinite(ma.lufs())&&Double.isFinite(mb.lufs())&&Math.abs(ma.lufs()-mb.lufs())<=3&&
            monoB>=monoA-.5&&Math.abs(balanceB-balanceA)<=.35&&mb.correlation()>=ma.correlation()-.2,"AAR excerpt preservation gate rejected this candidate");
        return new UnifiedAuditionMatch.Candidate(p.anchor()?"AAR exact reference":selected==AAR.CLARITY?"AAR clarity trial":"AAR guided trial",excerpt.refined(),
            p.describe()+"\nContinuous AAR filter state from source start; audition only.");
    }
    static double mono(float[] a){double m=0,t=0;for(int j=0;j<a.length;j+=2){double l=a[j],r=a[j+1],mid=(l+r)*.5;m+=mid*mid;t+=(l*l+r*r)*.5;}return 10*Math.log10(Math.max(1e-30,m)/Math.max(1e-30,t));}
    static double balance(float[] a){double l=0,r=0;for(int j=0;j<a.length;j+=2){l+=(double)a[j]*a[j];r+=(double)a[j+1]*a[j+1];}return 10*Math.log10(Math.max(1e-30,l)/Math.max(1e-30,r));}
    private UnifiedAuditionMatch.Candidate digital(DSR mode,RefinementExcerpt.Range section)throws IOException{
        var selected=switch(mode){case RECONSTRUCTION->Dsr01ResearchSession.Mode.E_RECONSTRUCTION;case DEHISS->Dsr01ResearchSession.Mode.D_DEHISS;case EXPRESSIVE_CLEAN->Dsr01ResearchSession.Mode.C_EXPRESSIVE_CLEAN;default->throw new IllegalArgumentException("DSR selection");};
        try(var session=new Dsr01ResearchSession(source.original.file(),48000,root)){
            var rendered=session.render(selected);
            var input=DsrGhResearchSession.inspect(rendered.rawFloat32(),rendered.rate());
            DsrWorkbenchSession.require(input.sha256().equals(rendered.sha256())&&input.frames()==frames(),"DSR capture verification failed");
            float[] excerpt=read(input,section.start(),section.frames());
            DsrWorkbenchSession.require(input.equals(DsrGhResearchSession.inspect(input.file(),input.rate())),"DSR candidate changed");
            return new UnifiedAuditionMatch.Candidate(switch(mode){case RECONSTRUCTION->"DSR E — Reconstruction";case DEHISS->"DSR D — Dehiss";case EXPRESSIVE_CLEAN->"DSR C — Expressive Clean";default->throw new IllegalArgumentException("DSR selection");},excerpt,"Unchanged full-source DSR "+selected+"; raw SHA-256 "+rendered.sha256());
        }
    }
    void clear()throws IOException{if(output!=null){DsrWorkbenchSession.remove(output);output=null;}}
    Prepared prepare(Choices choices,DsrWorkbenchSession.Progress progress)throws Exception{
        if(choices==null||!choices.any())throw new IOException("Select at least one research option.");
        verify();clear();progress.update("Selecting a common active passage");
        var section=range(source.original);
        var candidates=new ArrayList<UnifiedAuditionMatch.Candidate>();
        candidates.add(new UnifiedAuditionMatch.Candidate("Original",read(source.original,section.start(),section.frames()),"Read-only exact source PCM, raw "+source.original.sha256()));
        StringBuilder notes=new StringBuilder();
        if(choices.aar()!=AAR.NONE){progress.update("Analysing and preparing recording-specific refinement");var r=refinement(choices.aar(),section,notes);if(r!=null)candidates.add(r);}
        if(choices.dsr()!=DSR.NONE){progress.update("Rendering protected full-recording digital reconstruction");candidates.add(digital(choices.dsr(),section));}
        if(choices.analogue()){
            var pair=UnifiedAcrBridge.render(source.originalWav,source.wavSha,root,section.start(),section.frames(),progress::update);
            String detail="Protected ACR synthetic gate and full-track audition admission PASS; source F64 "+pair.sourceF64Sha()+", protected common gain "+pair.protectedCommonGainDb()+" dB.";
            candidates.add(new UnifiedAuditionMatch.Candidate("ACR Valve I",pair.valve(),detail+" Valve F64 "+pair.valveSha()));
            candidates.add(new UnifiedAuditionMatch.Candidate("ACR Hybrid Tape K",pair.tape(),detail+" Tape F64 "+pair.tapeSha()));
        }
        if(candidates.size()<2)throw new IOException("No supported candidate; choose another research option. Original unchanged.");
        verify();
        output=Files.createTempDirectory(root,"matched-excerpt-");boolean ok=false;
        try{
            progress.update("Matching all excerpts and verifying actual playback WAVs");
            var plan=UnifiedAuditionMatch.prepare(candidates,48000,output);
            verify();DsrWorkbenchSession.check();
            var result=new Prepared(plan,section,String.format(Locale.US,"Source WAV SHA-256: %s\nSource frames %d, 48 kHz stereo PCM%d\nCommon passage %.2f–%.2f s; active-energy selection (not song-structure recognition).\nAll alternatives derived from Original, not stacked.\n%s%s\nSource snapshot unchanged: PASS.",source.wavSha,frames(),source.wav.bits(),section.start()/48000.,(section.start()+section.frames())/48000.,notes,plan.report()));
            ok=true;return result;
        }finally{if(!ok)clear();}
    }
    /** Explicit order experiment, separately admitted from the independent route comparison. */
    Prepared prepareOrder(ProcessingOrderAudition.Choice choice,DsrWorkbenchSession.Progress progress)throws Exception{
        if(choice==null||!choice.valid())throw new IOException("Select exactly one EQ or DSR route and one analogue profile.");
        verify();clear();progress.update("Selecting a common active passage for order comparison");
        var section=range(source.original);ProcessingOrderAudition.Candidates candidates;
        Path work=Files.createTempDirectory(root,"processing-order-private-");
        try{candidates=ProcessingOrderAudition.render(source.original,source.wavSha,choice,section,work,progress);}
        finally{DsrWorkbenchSession.remove(work);}
        verify();output=Files.createTempDirectory(root,"matched-order-excerpt-");boolean ok=false;
        try{
            progress.update("Matching five order excerpts and verifying actual playback WAVs");
            var matched=UnifiedAuditionMatch.prepare(candidates.clips(),48000,output);
            String residual=ProcessingOrderAudition.orderResidual(matched);
            verify();DsrWorkbenchSession.check();
            var result=new Prepared(matched,section,String.format(Locale.US,"Source WAV SHA-256: %s\nSource frames %d, 48 kHz stereo PCM%d\nCommon passage %.2f–%.2f s; active-energy selection.\n%s%s\n%s\nSource snapshot unchanged: PASS. Order scratch cleanup: PASS.",source.wavSha,frames(),source.wav.bits(),section.start()/48000.,(section.start()+section.frames())/48000.,candidates.notes(),matched.report(),residual));
            ok=true;return result;
        }finally{if(!ok)clear();}
    }
    OrderDelivery.Verified exportOrder(ProcessingOrderAudition.Choice choice,Prepared admitted,int slot,DsrWorkbenchSession.Progress progress)throws Exception{
        if(choice==null||!choice.valid()||admitted==null||slot<0||slot>=5||admitted.plan().clips().size()!=5)
            throw new IOException("Prepare the current order audition before exporting");
        verify();
        Path scratch=Files.createTempDirectory(root,"order-export-private-");
        try{
            var raw=ProcessingOrderAudition.renderSelected(source.original,source.wavSha,choice,slot,scratch,progress);
            ProcessingOrderAudition.verifyAgainstAudition(raw,admitted.range(),admitted.plan().clips().get(slot));
            var result=OrderDelivery.verify(source.original,raw,source.originalWav,source.wavSha,scratch);
            // Keep only the verified local WAV until destination readback. The caller
            // deletes it, and closing this research session also clears everything.
            Path saved=root.resolve("verified-order-export-"+java.util.UUID.randomUUID()+".wav");
            try{Files.move(result.path(),saved,StandardCopyOption.ATOMIC_MOVE);}catch(IOException e){Files.deleteIfExists(result.path());throw e;}
            verify();return new OrderDelivery.Verified(saved,result.sha(),result.pcmSha(),result.bytes(),result.frames(),result.lufs(),result.peakDb(),result.maxError(),result.sourceSha(),result.candidateSha());
        }finally{DsrWorkbenchSession.remove(scratch);}
    }
    OrderDelivery.Verified exportIndependent(Choices choice,Prepared admitted,int slot,DsrWorkbenchSession.Progress progress)throws Exception{
        if(choice==null||admitted==null||slot<1||slot>=admitted.plan().clips().size())
            throw new IOException("Select a processed route from the current audition");
        String name=admitted.plan().clips().get(slot).name();
        AAR aar=name.startsWith("AAR ")?choice.aar():AAR.NONE;
        DSR dsr=name.startsWith("DSR ")?choice.dsr():DSR.NONE;
        if((aar==AAR.NONE)==(dsr==DSR.NONE))throw new IOException("This route cannot be exported from the independent audition");
        verify();
        Path scratch=Files.createTempDirectory(root,"independent-export-private-");
        try{
            var raw=ProcessingOrderAudition.renderIndependent(source.original,source.wavSha,aar,dsr,scratch,progress);
            ProcessingOrderAudition.verifyAgainstAudition(raw,admitted.range(),admitted.plan().clips().get(slot));
            var result=OrderDelivery.verify(source.original,raw,source.originalWav,source.wavSha,scratch);
            Path saved=root.resolve("verified-independent-export-"+java.util.UUID.randomUUID()+".wav");
            try{Files.move(result.path(),saved,StandardCopyOption.ATOMIC_MOVE);}
            catch(IOException e){Files.deleteIfExists(result.path());throw e;}
            verify();
            return new OrderDelivery.Verified(saved,result.sha(),result.pcmSha(),result.bytes(),result.frames(),result.lufs(),result.peakDb(),result.maxError(),result.sourceSha(),result.candidateSha());
        }finally{DsrWorkbenchSession.remove(scratch);}
    }
    @Override public void close()throws IOException{if(closed)return;closed=true;try{source.close();}finally{DsrWorkbenchSession.remove(root);}}
}
