package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import java.util.function.BiConsumer;
import static com.sonicworks.studio.AudioEngine.*;

/** Full-length, bounded stage trials. Existing Producer modes stay on their original path. */
final class MasterExpansion {
    static boolean enabled(String mode){return switch(mode){case "Integrated Auto Studio","Restoration Lab","Verified Noise Repair","Impulse Repair Audition","Intelligent Correction","Correction Arbitration","Normalized Arbitration","Adaptive Arbitration","Adaptive Spectral Correction","Verified High-Frequency Correction","Preservation Master","Auto Producer Pro v8","Verified Multiband","Oversampled Harmonics","Micro-Impulse Repair","Auto Producer Pro v7","Reference Master","Verified Sections","Verified Resonance","Verified Restore","Spectral Stereo"->true;default->false;};}
    record Reference(StudioDiagnostics.Scan scan,int rate){}
    static Edit withMode(Edit e,String mode){return new Edit(e.start(),e.end(),e.fadeIn(),e.fadeOut(),e.bass(),e.treble(),e.gain(),e.strength(),e.target(),e.ceiling(),mode,e.bellHz(),e.bellDb(),e.bellQ(),e.bell2Hz(),e.bell2Db(),e.bell2Q(),e.bell3Hz(),e.bell3Db(),e.bell3Q());}
    static double drift(QualityIntelligence.Signature s,QualityIntelligence.Signature t){
        double sum=0,w=0;for(int i=0;i<s.average().length;i++)if(s.average()[i]>.004){double d=ExpansionEvidence.ratio(s.average()[i],t.average()[i]);sum+=s.average()[i]*d*d;w+=s.average()[i];}return Math.sqrt(sum/Math.max(1e-12,w));
    }
    static boolean finite(Metrics m){return Double.isFinite(m.lufs())&&Double.isFinite(m.estimatedPeak())&&Double.isFinite(m.rms())&&Double.isFinite(m.correlation());}
    interface Effect {String apply(Audio a)throws IOException;}
    interface Evidence {ExpansionEvidence.Check check(Audio a,QualityIntelligence.Signature s)throws IOException;}
    record PriorObjective(String name,Evidence evidence){}
    static ExpansionEvidence.Check recheck(PriorObjective prior,Audio a,QualityIntelligence.Signature sig)throws IOException{
        var check=prior.evidence().check(a,sig);return new ExpansionEvidence.Check(check.pass(),"Cumulative re-verification — "+prior.name()+": "+check.description()+"; "+(check.pass()?"passed":"failed"));
    }
    // One-shot snapshot, valid only while its PCM remains in the session scratch buffer.
    record PreparedTrial(long generation,Audio foundation,Metrics foundationMetrics,Audio audio,Metrics metrics,
                         QualityIntelligence.Signature signature,ExpansionEvidence.Stereo stereo,
                         CorrectionArbitration.Measures measures,String details,double gain){}
    static final class Session {
        PreparedTrial lastPrepared;long scratchGeneration;
        Audio current,scratch,alternate;Metrics metrics,alternateMetrics;final Metrics initial;final QualityIntelligence.Signature anchor;QualityIntelligence.Signature signature;final ExpansionEvidence.Stereo stereoAnchor;ExpansionEvidence.Stereo currentStereo,trialStereo;final Edit edit;final boolean correction,nearTarget;final CorrectionAssessment.Tonal tonalAnchor;final StringBuilder report=new StringBuilder();final boolean keepAlternate;PriorObjective prior;CorrectionArbitration.Measures arbMeasures;final ArrayList<CorrectionTimeline.Region> timeline=new ArrayList<>();boolean lastQualityRejected;int accepted=0,tried=0;
        Session(Result base,Edit edit,boolean keepAlternate)throws IOException{
            current=base.audio();initial=metrics=base.after();this.edit=edit;this.keepAlternate=keepAlternate;anchor=signature=QualityIntelligence.signature(current);correction=edit.mode().equals("Intelligent Correction")||edit.mode().equals("Adaptive Spectral Correction")||edit.mode().equals("Verified High-Frequency Correction")||edit.mode().equals("Correction Arbitration")||edit.mode().equals("Normalized Arbitration")||edit.mode().equals("Adaptive Arbitration");stereoAnchor=current.channels()==2?ExpansionEvidence.stereo(current):null;currentStereo=stereoAnchor;nearTarget=correction&&nearLevel(base.before(),edit);tonalAnchor=correction?CorrectionAssessment.tonal(current):null;
        }
        void map(String stage,boolean[] mask,int block){timeline.addAll(CorrectionTimeline.regions(stage,mask,block,current.frames()));}
        void skip(String name,String reason){report.append(name).append(": skipped — ").append(reason).append('\n');}
        boolean allocate(){
            if(scratch!=null)return true;
            Runtime r=Runtime.getRuntime();long free=r.maxMemory()-(r.totalMemory()-r.freeMemory());
            if(free<current.pcm().length*4L+48L*1024*1024)return false;
            try{scratch=new Audio(new float[current.pcm().length],current.rate(),current.channels());return true;}catch(OutOfMemoryError ignored){return false;}
        }
        CorrectionArbitration.Measures measures(Audio a){if(arbMeasures==null||arbMeasures.audio!=a)arbMeasures=new CorrectionArbitration.Measures(a);return arbMeasures;}
        boolean trial(String name,Effect effect,Evidence evidence)throws IOException{
            return trial(name,effect,evidence,null);
        }
        boolean trial(String name,Effect effect,Evidence evidence,PreparedTrial prepared)throws IOException{
            lastPrepared=null;
            arbMeasures=null;
            lastQualityRejected=false;
            if(!allocate()){skip(name,"insufficient extra PCM memory; previous candidate retained");return false;}
            // Scratch may contain a previous alternate; don't expose an overwritten candidate.
            alternate=null;alternateMetrics=null;
            interrupt();tried++;
            boolean reused=prepared!=null&&prepared.generation()==scratchGeneration&&correction&&prior==null&&prepared.foundation()==current&&prepared.foundationMetrics()==metrics&&prepared.audio()==scratch;
            long began=System.nanoTime();String details;long dspDone,initialLevelDone;
            Metrics m;double gain;
            if(reused){
                details=prepared.details();m=prepared.metrics();gain=prepared.gain();
                dspDone=initialLevelDone=System.nanoTime();
                arbMeasures=prepared.measures();
                report.append("Qualified high-band PCM reused; complete comparison objectives and preservation guards still evaluated.\n");
            }else{
            scratchGeneration++;
            System.arraycopy(current.pcm(),0,scratch.pcm(),0,current.pcm().length);
            details=effect.apply(scratch);dspDone=System.nanoTime();
            m=analyse(scratch);initialLevelDone=System.nanoTime();gain=0;
            if(m.lufs()>-70&&metrics.lufs()>-70){
                gain=clamp(metrics.lufs()-m.lufs(),-1,1);
                gain=Math.min(gain,edit.ceiling()-(correction&&nearTarget?0.02:.20)-m.estimatedPeak());
                if(Math.abs(gain)>.00001){double g=amp(gain);for(int i=0;i<scratch.pcm().length;i++){if((i&65535)==0)interrupt();scratch.pcm()[i]*=(float)g;}if(correction){double scaledPeak=m.estimatedPeak()+gain;Metrics scaled=analyse(scratch,false);m=new Metrics(scaled.lufs(),scaled.samplePeak(),Math.max(scaled.samplePeak(),scaledPeak),scaled.rms(),scaled.dc(),scaled.correlation(),scaled.clips());}else m=analyse(scratch);}
            }
            }
            long levelDone=System.nanoTime();var sig=reused?prepared.signature():QualityIntelligence.signature(scratch);if(correction)trialStereo=reused?prepared.stereo():stereoAnchor==null?null:ExpansionEvidence.stereo(scratch);var check=evidence.check(scratch,sig);
            double spectral=drift(anchor,sig),attack=Math.max(0,anchor.transientIndex()-sig.transientIndex()),crestLoss=Math.max(0,(initial.samplePeak()-initial.rms())-(m.samplePeak()-m.rms()));
            double lfDrop=0,midDrop=0,highDrop=0;if(stereoAnchor!=null){var bands=correction?trialStereo:ExpansionEvidence.stereo(scratch);lfDrop=Math.max(0,stereoAnchor.corr()[0]-bands.corr()[0]);midDrop=Math.max(0,stereoAnchor.corr()[1]-bands.corr()[1]);highDrop=Math.max(0,stereoAnchor.corr()[2]-bands.corr()[2]);}
            boolean guard=lfDrop<=.03&&midDrop<=.08&&highDrop<=.08&&finite(m)&&m.clips()==0&&m.estimatedPeak()<=edit.ceiling()+.01&&Math.abs(m.lufs()-initial.lufs())<=.30&&spectral<=1.25&&attack<=1&&crestLoss<=1.5&&m.correlation()>=initial.correlation()-.06;
            if(correction){var tone=CorrectionAssessment.compare(tonalAnchor,scratch);guard=guard&&tone.pass();if(nearTarget)guard=guard&&Math.abs(m.lufs()-initial.lufs())<=.15&&spectral<=.65&&attack<=.35&&crestLoss<=.5&&lfDrop<=.015&&midDrop<=.04&&highDrop<=.04;report.append(tone.description()).append('\n');}
            if(correction&&guard&&check.pass()&&prior!=null){var retained=recheck(prior,scratch,sig);guard=retained.pass();report.append(retained.description()).append('\n');}
            report.append(String.format(Locale.US,"%s trial: %s\n%s\nGuard: level delta %+.3f LU; cumulative spectral drift %.3f dB; attack loss %.3f dB; crest loss %.3f dB; peak %.2f dBTP; gain compensation %+.3f dB. %s.\n",name,details,check.description(),m.lufs()-initial.lufs(),spectral,attack,crestLoss,m.estimatedPeak(),gain,check.pass()&&guard?(name.startsWith("Comparison ")?"comparison passed (not selected)":"accepted"):"rejected"));
            report.append(String.format(Locale.US,"Frequency-band correlation drops (low/mid/high): %.4f / %.4f / %.4f.\n",lfDrop,midDrop,highDrop));
            if(correction){long done=System.nanoTime();report.append(String.format(Locale.US,"Stage processing and verification time %.2f s (DSP %.2f; level/peak %.2f; evidence and guards %.2f).\n",(done-began)/1e9,(dspDone-began)/1e9,(levelDone-dspDone)/1e9,(done-levelDone)/1e9));}
            if(correction)report.append(String.format(Locale.US,"Level/peak breakdown: initial measurement %.2f s; compensation and remeasurement %.2f s.\n",(initialLevelDone-dspDone)/1e9,(levelDone-initialLevelDone)/1e9));
            lastQualityRejected=check.pass()&&!guard;
            if(!check.pass()||!guard)return false;
            if(correction&&prior==null&&name.startsWith("Comparison high-band qualification "))lastPrepared=new PreparedTrial(scratchGeneration,current,metrics,scratch,m,sig,trialStereo,arbMeasures,details,gain);
            Audio prev=current;Metrics prevMetrics=metrics;current=scratch;metrics=m;signature=sig;scratch=prev;accepted++;if(correction){currentStereo=trialStereo;if(prior==null)prior=new PriorObjective(name,evidence);}
            if(keepAlternate){alternate=prev;alternateMetrics=prevMetrics;}
            return true;
        }
    }
    static boolean plain(Edit e){return e.fadeIn()==0&&e.fadeOut()==0&&e.bass()==0&&e.treble()==0&&e.gain()==0&&e.bellDb()==0&&e.bell2Db()==0&&e.bell3Db()==0;}
    static boolean nearLevel(Metrics m,Edit e){return m!=null&&finite(m)&&m.lufs()>-70&&Math.abs(m.lufs()-e.target())<=.5;}
    static boolean nearClean(Metrics m,Edit e){
        return m!=null&&finite(m)&&m.lufs()>-70&&Math.abs(m.lufs()-e.target())<=.5&&m.estimatedPeak()<=e.ceiling()+.001&&m.clips()==0&&m.dc()<=.001&&m.correlation()>=0;
    }
    // Preserve a clean near-target source regardless of crest factor. Does not infer mastering history.
    static Result correctionRender(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known,boolean keepAlternate)throws IOException{return correctionRender(original,e,progress,known,keepAlternate,null);}
    static Result correctionRender(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known,boolean keepAlternate,Reference ref)throws IOException{
        return correctionRender(original,e,progress,known,keepAlternate,ref,null);
    }
    // Only populated after successful final dual-peak verification; not a mutable-PCM cache.
    static final class FinalPeakReceipt {
        private Audio audio;private double peak=Double.NaN;
        private void publish(Audio a,double p){audio=a;peak=p;}
        double consume(Audio a,double ceiling)throws IOException{
            double p=audio==a?peak:Double.NaN;audio=null;peak=Double.NaN;
            if(!Double.isFinite(p))return ExportGuard.verify(a,ceiling);
            if(p>ceiling+.01)throw new IOException("Final correction peak receipt exceeds delivery ceiling");
            return p;
        }
        boolean matches(Audio a){return audio==a&&Double.isFinite(peak);}
    }
    static Result correctionRender(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known,boolean keepAlternate,Reference ref,FinalPeakReceipt receipt)throws IOException{
        long started=System.nanoTime();boolean preserve=e.mode().equals("Preservation Master"),spectralOnly=e.mode().equals("Adaptive Spectral Correction"),highOnly=e.mode().equals("Verified High-Frequency Correction"),adaptive=e.mode().equals("Adaptive Arbitration"),normalized=e.mode().equals("Normalized Arbitration")||adaptive,arbitration=e.mode().equals("Correction Arbitration")||normalized;
        if(e.start()<0||e.end()>original.frames()||e.start()>=e.end())throw new IOException("Invalid trim region");
        boolean full=e.start()==0&&e.end()==original.frames(),unchanged=plain(e);
        Audio selected=null;
        if(!full){long samples=(long)(e.end()-e.start())*original.channels();checkRender(samples);selected=new Audio(Arrays.copyOfRange(original.pcm(),e.start()*original.channels(),e.end()*original.channels()),original.rate(),original.channels());}
        Metrics src=full?(known!=null?known:analyse(original)):analyse(selected);
        Result base=null;double originalIndependent=Double.NaN;boolean exactBase=false;
        // Near target protects level, not against evidence-based assessment.
        if(unchanged&&nearClean(src,e)){
            progress.accept(20,"Checking original peak and integrity");
            originalIndependent=ExportGuard.peak(full?original:selected);
            if(originalIndependent<=e.ceiling()+.001){
                Audio copy=selected;if(full){checkRender(original.pcm().length);copy=new Audio(original.pcm().clone(),original.rate(),original.channels());}
                base=new Result(copy,src,src,"Original PCM foundation retained exactly; no gain, EQ or dynamics applied.");
                exactBase=true;
                if(preserve||e.strength()<=0)return exactCorrection(base,e,originalIndependent,preserve?"Explicit preservation; no discretionary correction.":"Zero strength; no discretionary correction.",started);
            }
        }
        selected=null;
        if(base==null){
            Edit foundation=withMode(e,"Natural Master");
            // A near-target selected source needing safety/DC treatment should not be normalized again.
            if(nearLevel(src,e))foundation=new Edit(e.start(),e.end(),e.fadeIn(),e.fadeOut(),e.bass(),e.treble(),e.gain(),e.strength(),src.lufs(),e.ceiling(),"Natural Master",e.bellHz(),e.bellDb(),e.bellQ(),e.bell2Hz(),e.bell2Db(),e.bell2Q(),e.bell3Hz(),e.bell3Db(),e.bell3Q());
            base=AdaptiveMaster.render(original,foundation,(p,s)->progress.accept(Math.min(42,p/2),"Foundation: "+s),known,false);
        }
        boolean eligible=!preserve&&e.strength()>0&&base.after().lufs()>-55&&base.audio().rate()>=16000&&base.audio().frames()>=base.audio().rate()*4L;
        if(!eligible){
            String reason=preserve?"Explicit preservation: no discretionary correction.":"Correction skipped: zero strength, quiet/short recording or unsupported rate.";
            if(exactBase)return exactCorrection(base,e,originalIndependent,reason,started);
            return finishCorrection(base,base.audio(),base.after(),null,null,e,0,0,reason,started,receipt);
        }
        long assessmentStart=System.nanoTime();Session s=new Session(base,e,keepAlternate);
        double amount=clamp(e.strength(),0,1)*.65;
        s.report.append("Correction-first policy: no widening, harmonic coloration, generic presence boost or loudness-driven compression. Maximum two accepted stages.\n");
        s.report.append(s.nearTarget?"Near-target level preserved; stronger stage evidence and cumulative guard thresholds.\n":"Standard correction thresholds.\n");
        s.report.append(s.tonalAnchor.describe()).append('\n');
        s.report.append(RestorationAudit.tonalProfile(s.tonalAnchor,s.signature)).append('\n');
        s.report.append(AuditoryProfile.assess(s.signature).describe()).append('\n');
        progress.accept(44,"Checking source restoration indicators");
        long auditStart=System.nanoTime();s.report.append(RestorationAudit.inspect(original,e.start(),e.end(),src)).append('\n');
        s.report.append(String.format(Locale.US,"Foundation assessment %.2f s; sampled restoration advisory %.2f s.\n",(auditStart-assessmentStart)/1e9,(System.nanoTime()-auditStart)/1e9));
        s.report.append(String.format(Locale.US,"Integrity assessment: DC %.6f, near-full-scale samples %d, correlation %.3f. Hum, noise and clipping reconstruction require explicit assessment/repair; attenuation cannot reconstruct clipping.\n",base.before().dc(),base.before().clips(),base.before().correlation()));
        boolean multi=false,tonal=false,sections=false;
        if(!spectralOnly&&!highOnly&&!arbitration){
        progress.accept(48,"Checking persistent spectral excess");
        var plan=QualityIntelligence.plan(s.signature,amount);
        if(plan.bands().length==0)s.skip("Resonance","no persistent broadband excess");
        else s.trial("Resonance",a->{QualityIntelligence.resonance(a,plan);return QualityIntelligence.describe(plan);},(a,sig)->ExpansionEvidence.resonance(plan,sig,s.nearTarget));
        progress.accept(58,"Checking low-frequency stereo integrity");
        var stereo=s.currentStereo;
        if(stereo!=null&&ExpansionEvidence.stereoEligible(stereo)&&s.accepted<2){
            s.trial("Spectral stereo",a->{if(!ExpansionEvidence.stereoApply(a,amount))return "Skipped: temporary buffer unavailable.";return "Phase-aligned low-side correction";},(a,sig)->ExpansionEvidence.stereoCheck(stereo,s.trialStereo,s.nearTarget));
        }else s.skip("Spectral stereo","no qualifying low-frequency side excess or stage budget reached");
        progress.accept(70,"Checking local tonal events");
        if(s.accepted<2){
            var bands=ProDynamics.measure(s.current);
            if(bands.count()==0)s.skip("Verified multiband","no qualifying source band events");
            else{multi=s.trial("Verified multiband",a->ProDynamics.apply(a,bands,amount).describe(),(a,sig)->ProDynamics.verify(bands,ProDynamics.measure(a),s.nearTarget));if(multi)s.map("Multiband",CorrectionTimeline.union(bands.events()),Math.max(1,s.current.rate()/20));}
        }
        if(s.accepted<2){
            progress.accept(76,"Checking sustained low-mid contrast");
            // Require source-relative broadband contrast, not a global ratio alone.
            if(s.tonalAnchor.count()<20||s.tonalAnchor.hits()<10)s.skip("Intelligent tonal correction","insufficient excerpt evidence");
            else{
                var t=TonalCorrection.plan(TonalCorrection.measure(s.current),amount,s.nearTarget);
                if(!t.active())s.skip("Intelligent tonal correction",t.describe());
                else{
                    tonal=s.trial("Intelligent tonal correction",a->TonalCorrection.apply(a,t),(a,sig)->TonalCorrection.verify(t,TonalCorrection.measureForVerification(a),s.nearTarget));
                    if(!tonal&&s.lastQualityRejected){
                        var lower=TonalCorrection.lower(t,.65);
                        s.report.append("One bounded lower-strength retry: primary objective passed but cumulative/general guard rejected the first candidate.\n");
                        tonal=s.trial("Intelligent tonal correction (lower strength)",a->TonalCorrection.apply(a,lower),(a,sig)->TonalCorrection.verify(lower,TonalCorrection.measureForVerification(a),s.nearTarget));
                    }
                    if(tonal)s.map("Tonal 330 Hz",t.target(),Math.max(1,s.current.rate()/2));
                }
            }
        }else s.skip("Intelligent tonal correction","stage budget reached");
        if(!multi&&!tonal&&s.accepted<2){
            progress.accept(80,"Checking sustained tonal regions");
            var regions=ExpansionEvidence.regions(s.current);
            if(ExpansionEvidence.targets(regions)<2)s.skip("Adaptive sections","insufficient sustained source targets");
            else sections=s.trial("Adaptive sections",a->SectionIntelligence.apply(a,amount).describe(),(a,sig)->ExpansionEvidence.sections(regions,ExpansionEvidence.regions(a),s.nearTarget));
        }else s.skip("Adaptive sections","avoid stacking overlapping tonal/dynamic control or stage budget reached");
        }
        if(!highOnly&&!arbitration&&s.accepted<2&&!tonal&&!sections){
            progress.accept(83,"Assessing sustained time-frequency contrast");
            long spectralStart=System.nanoTime();
            var ranked=AdaptiveSpectral.ranked(AdaptiveSpectral.measure(s.current),amount,s.nearTarget);
            var spectralPlan=ranked.isEmpty()?null:ranked.get(0);
            s.report.append(String.format(Locale.US,"Time-frequency assessment %.2f s.\n",(System.nanoTime()-spectralStart)/1e9));
            if(spectralPlan==null)s.skip("Adaptive spectral correction","No sustained qualifying spectral contrast.");
            else{
                s.report.append("Ranked spectral candidates: ").append(AdaptiveSpectral.describeRanking(ranked)).append('\n');
                boolean ok=s.trial("Adaptive spectral correction",a->AdaptiveSpectral.apply(a,spectralPlan),(a,sig)->AdaptiveSpectral.verify(spectralPlan,AdaptiveSpectral.measure(a),s.nearTarget));
                if(ok)s.map(String.format(Locale.US,"Spectral %.0f Hz",spectralPlan.hz()),spectralPlan.targets(),s.current.rate()/2);
                else if(ranked.size()>1){
                    var second=ranked.get(1);
                    s.report.append("One alternate frequency trial on unchanged candidate after first rejection.\n");
                    if(s.trial("Adaptive spectral correction (rank 2)",a->AdaptiveSpectral.apply(a,second),(a,sig)->AdaptiveSpectral.verify(second,AdaptiveSpectral.measure(a),s.nearTarget)))s.map(String.format(Locale.US,"Spectral %.0f Hz",second.hz()),second.targets(),s.current.rate()/2);
                }
            }
        }else if(!highOnly&&!arbitration)s.skip("Adaptive spectral correction","existing tonal/section correction or stage budget reached");
        // Explicit audition mode initially; existing automatic correction decisions remain unchanged.
        if(highOnly){
            progress.accept(85,"Checking sustained upper-frequency events");
            var high=HighFrequencyCorrection.plan(HighFrequencyCorrection.measure(s.current),s.current.rate(),amount,s.nearTarget);
            if(!high.active())s.skip("Verified high-frequency correction",high.describe());
            else if(s.trial("Verified high-frequency correction",a->HighFrequencyCorrection.apply(a,high),(a,sig)->HighFrequencyCorrection.verify(high,HighFrequencyCorrection.measure(a))))
                s.map(String.format(Locale.US,"High-frequency %.0f Hz",HighFrequencyCorrection.F[high.band()]),high.target(),Math.max(1,s.current.rate()/25));
        }
        if(arbitration)arbitrate(s,amount,progress,normalized,normalized?ref:null);
        progress.accept(88,"Checking final peak and signal integrity");
        if(s.accepted>0)s.report.append("Final candidate ").append(AuditoryProfile.assess(s.signature).describe()).append('\n');
        if(s.accepted==2)s.report.append("Both accepted objectives passed on the combined candidate before final uniform peak safety trim.\n");
        if(exactBase&&s.accepted==0)return exactCorrection(base,e,originalIndependent,s.report+"Corrective stages accepted 0 of "+s.tried+". Original retained; no candidate accepted (see skip/rejection reasons).\n",started);
        s.timeline.sort(Comparator.comparingInt(CorrectionTimeline.Region::startFrame));
        s.report.append(CorrectionTimeline.describe(s.timeline,s.current.rate(),e.start())).append('\n');
        Result finalResult=finishCorrection(base,s.current,s.metrics,s.alternate,s.alternateMetrics,e,s.accepted,s.tried,s.report.toString(),started,receipt);
        return new Result(finalResult.audio(),finalResult.before(),finalResult.after(),finalResult.report(),finalResult.alternate(),finalResult.alternateMetrics(),finalResult.alternateName(),s.timeline);
    }
    record ArbCandidate(String name,Effect effect,Effect lower,Evidence objective,List<CorrectionTimeline.Region> regions,int type,double center){
        ArbCandidate reduced(){return new ArbCandidate(name+" (reduced)",lower,null,objective,regions,type,center);}
    }
    record ArbPass(ArbCandidate candidate,CorrectionArbitration.Ranking ranking,boolean[] passed){}
    // Undo a comparison's pointer swap without overwriting the immutable foundation buffer.
    static void resetComparison(Session s,Audio foundation){
        if(s.current!=foundation){Audio trial=s.current;s.current=foundation;s.scratch=trial;}
        s.metrics=s.initial;s.signature=s.anchor;s.currentStereo=s.stereoAnchor;s.trialStereo=null;
        s.accepted=0;s.prior=null;s.alternate=null;s.alternateMetrics=null;s.arbMeasures=null;s.lastPrepared=null;
    }
    record SavedWinner(ArbPass pass,Audio audio,Metrics metrics,QualityIntelligence.Signature signature,ExpansionEvidence.Stereo stereo){}
    private static void arbitrate(Session s,double amount,BiConsumer<Integer,String> progress,boolean normalized,Reference ref)throws IOException{
        Audio foundation=s.current;int rate=foundation.rate(),frames=foundation.frames();
        s.report.append("Arbitration: independent candidates compared against same foundation; choose most verified frozen objectives, then smallest measured spectral drift. Not a listening score. Comparison passes are not final selections.\n");
        progress.accept(48,"Planning independent correction candidates");
        s.report.append(CorrectionArbitration.centerAdvisory(foundation)).append('\n');
        long planningStart=System.nanoTime();
        long scanStart=System.nanoTime();var bands=ProDynamics.measure(foundation);long multiEnd=System.nanoTime();
        var highSource=HighFrequencyCorrection.measure(foundation);long highEnd=System.nanoTime();
        StringBuilder audit=new StringBuilder();var high=HighFrequencyCorrection.plan(highSource,rate,amount,s.nearTarget,audit);
        s.report.append("High-frequency selection audit (existing unequal share floors and overlapping filter bands; scores not perceptual): ").append(audit).append('\n');
        boolean adaptive=s.edit.mode().equals("Adaptive Arbitration");
        var highPlan=high;List<NormalizedHighBand.Ranked> normRanked=List.of();
        if(normalized){StringBuilder normAudit=new StringBuilder();normRanked=NormalizedHighBand.ranked(highSource,rate,amount,s.nearTarget,normAudit);highPlan=normRanked.isEmpty()?new HighFrequencyCorrection.Plan(highSource,-1,new boolean[highSource.energy().length],new boolean[highSource.energy().length],0,0,0,0,0,s.nearTarget):normRanked.get(0).plan();s.report.append("Normalized high-band selection (equivalent noise bandwidth and median absolute deviation): ").append(normAudit).append('\n');s.report.append("Legacy selection: ").append(high.describe()).append("\nNormalized selection: ").append(highPlan.describe()).append('\n');}
        StudioDiagnostics.Scan refSource=ref==null||ref.scan()==null?null:StudioDiagnostics.scan(foundation);
        ExpansionEvidence.ReferenceTarget refTarget=refSource==null?null:ExpansionEvidence.referenceTarget(refSource,ref.scan(),rate,ref.rate());
        final double refDistance=refTarget==null?0:ExpansionEvidence.distance(refTarget,refSource.bands());
        final boolean refActive=refTarget!=null&&refTarget.count()>=5&&Double.isFinite(refDistance);
        if(normalized)s.report.append(refActive?String.format(Locale.US,"Reference-assisted preservation: %.3f dB relative spectral distance across %d frozen bands. Veto worsening above max(0.05 dB, 5%% of baseline); not a reference-matching EQ target.\n",refDistance,refTarget.count()):"Reference assistance inactive: no comparable loaded reference. No inferred ideal spectrum.\n");
        Evidence referenceGuard=(a,sig)->{
            if(!refActive)return new ExpansionEvidence.Check(true,"");
            double d=ExpansionEvidence.distance(refTarget,StudioDiagnostics.spectralBands(a));
            boolean pass=Double.isFinite(d)&&d-refDistance<=Math.max(.05,refDistance*.05);
            return new ExpansionEvidence.Check(pass,String.format(Locale.US,"Reference preservation: %.3f → %.3f dB relative distance; %s. Different arrangements may not be comparable.",refDistance,d,pass?"passed":"failed"));
        };
        s.report.append(String.format(Locale.US,"Arbitration initial planning %.2f s.\nPlanning breakdown: multiband scan %.3f s; shared high-frequency scan %.3f s; remaining ranking/reference %.3f s.\n",(System.nanoTime()-planningStart)/1e9,(multiEnd-scanStart)/1e9,(highEnd-multiEnd)/1e9,(System.nanoTime()-highEnd)/1e9));
        long qualificationStart=System.nanoTime();
        PreparedTrial qualifiedPcm=null;
        if(adaptive){
            // Qualify at most two normalized plans and one distinct legacy plan before
            // freezing the common family objectives. A rejected plan cannot count as coverage.
            var options=HighBandFallback.options(normRanked,high);
            HighFrequencyCorrection.Plan qualified=null;double bestMargin=Double.NEGATIVE_INFINITY;
            for(var option:options){
                // Every new qualification may overwrite the scratch buffer. Never retain stale PCM.
                qualifiedPcm=null;
                var plan=option.plan();double[] margin={Double.NEGATIVE_INFINITY};
                progress.accept(51,"Qualifying "+option.label());
                boolean ok=s.trial("Comparison high-band qualification "+option.label(),a->HighFrequencyCorrection.apply(a,plan),(a,sig)->{
                    var measured=HighFrequencyCorrection.verification(plan,s.measures(a).high());margin[0]=measured.margin();
                    var trans=CorrectionArbitration.transientGuard(highSource,s.measures(a).high());
                    var reference=referenceGuard.check(a,sig);
                    return new ExpansionEvidence.Check(measured.check().pass()&&trans.pass()&&reference.pass(),measured.check().description()+String.format(Locale.US,"\nMinimum high-band objective margin %+.6f dB; ",margin[0])+trans.description()+"\n"+reference.description());
                });
                boolean safe=ok&&ExportGuard.within(s.current,s.edit.ceiling()+.001);
                if(safe&&HighBandFallback.prefer(margin[0],bestMargin)){qualified=plan;qualifiedPcm=s.lastPrepared;bestMargin=margin[0];s.report.append(String.format(Locale.US,"High-band provisional choice: %s, %.0f Hz, minimum margin %+.6f dB.\n",option.label(),HighFrequencyCorrection.F[plan.band()],bestMargin));}
                resetComparison(s,foundation);
                if(safe&&HighBandFallback.robust(margin[0]))break;
            }
            highPlan=qualified==null?new HighFrequencyCorrection.Plan(highSource,-1,new boolean[highSource.energy().length],new boolean[highSource.energy().length],0,0,0,0,0,s.nearTarget):qualified;
            s.report.append(highPlan.active()?String.format(Locale.US,"Final high-band family plan: %.0f Hz, %d target blocks, qualification margin %+.6f dB. Alternative plans not counted separately.\n",HighFrequencyCorrection.F[highPlan.band()],highPlan.hits(),bestMargin):"High-band family omitted: no independently qualified plan.\n");
        }
        if(adaptive)s.report.append(String.format(Locale.US,"High-band qualification total %.2f s (includes independent ceiling proofs).\n",(System.nanoTime()-qualificationStart)/1e9));
        long otherPlanningStart=System.nanoTime();
        final var chosenHigh=highPlan;
        var spectral=AdaptiveSpectral.plan(AdaptiveSpectral.measure(foundation),amount,s.nearTarget);
        var tonal=TonalCorrection.plan(TonalCorrection.measure(foundation),amount,s.nearTarget);
        ArrayList<ArbCandidate> candidates=new ArrayList<>();
        if(bands.count()>0)candidates.add(new ArbCandidate("Multiband",a->ProDynamics.apply(a,bands,amount).describe(),a->ProDynamics.apply(a,bands,amount*CorrectionArbitration.retryFraction(0)).describe(),(a,sig)->ProDynamics.verify(bands,s.measures(a).multi(),s.nearTarget),CorrectionTimeline.regions("Multiband",CorrectionTimeline.union(bands.events()),Math.max(1,rate/20),frames),0,0));
        if(chosenHigh.active()){String name=String.format(Locale.US,"High-frequency %.0f Hz",HighFrequencyCorrection.F[chosenHigh.band()]);candidates.add(new ArbCandidate(name,a->HighFrequencyCorrection.apply(a,chosenHigh),null,(a,sig)->HighFrequencyCorrection.verify(chosenHigh,s.measures(a).high()),CorrectionTimeline.regions(name,chosenHigh.target(),Math.max(1,rate/25),frames),1,HighFrequencyCorrection.F[chosenHigh.band()]));}
        if(spectral.active()){
            String name=String.format(Locale.US,"Spectral %.0f Hz",spectral.hz());
            var reduced=new AdaptiveSpectral.Plan(spectral.source(),spectral.band(),spectral.hz(),spectral.q(),spectral.eligible(),spectral.targets(),spectral.hits(),spectral.controls(),spectral.median(),spectral.threshold(),spectral.cut()*CorrectionArbitration.retryFraction(2),spectral.score());
            Effect lower=spectral.hz()>=1000&&spectral.hz()<=3500?a->AdaptiveSpectral.apply(a,reduced):null;
            candidates.add(new ArbCandidate(name,a->AdaptiveSpectral.apply(a,spectral),lower,(a,sig)->AdaptiveSpectral.verify(spectral,s.measures(a).spectral(),s.nearTarget),CorrectionTimeline.regions(name,spectral.targets(),Math.max(1,rate/2),frames),2,spectral.hz()));
        }
        if(s.tonalAnchor.count()>=20&&s.tonalAnchor.hits()>=10&&tonal.active())candidates.add(new ArbCandidate("Fixed tonal 330 Hz",a->TonalCorrection.apply(a,tonal),null,(a,sig)->TonalCorrection.verify(tonal,s.measures(a).tonal(),s.nearTarget),CorrectionTimeline.regions("Fixed tonal 330 Hz",tonal.target(),Math.max(1,rate/2),frames),3,330));
        if(candidates.isEmpty()){s.skip("Arbitration","no qualifying independent plans");return;}
        s.report.append(String.format(Locale.US,"Remaining candidate planning %.2f s.\n",(System.nanoTime()-otherPlanningStart)/1e9));
        long comparisonStart=System.nanoTime();
        ArrayList<ArbPass> ranked=new ArrayList<>();SavedWinner saved=null;boolean saveDisabled=!normalized;
        // The last qualified winner is already in scratch. Compare it before scratch is
        // overwritten, retaining the original candidate index as the ranking tie-breaker.
        ArrayList<Integer> comparisonOrder=new ArrayList<>();
        if(qualifiedPcm!=null&&qualifiedPcm.audio()==s.scratch){
            for(int i=0;i<candidates.size();i++)if(candidates.get(i).type()==1)comparisonOrder.add(i);
        }else qualifiedPcm=null;
        for(int i=0;i<candidates.size();i++)if(!comparisonOrder.contains(i))comparisonOrder.add(i);
        for(int ordinal=0;ordinal<comparisonOrder.size();ordinal++){
            int i=comparisonOrder.get(ordinal);
            final int index=i;ArbCandidate c=candidates.get(i);boolean[] covered=new boolean[candidates.size()];boolean[] transientPass={false};
            progress.accept(55+ordinal*5,"Comparing "+c.name()+" against foundation");
            Evidence comparison=(a,sig)->{
                StringBuilder log=new StringBuilder();
                for(int j=0;j<candidates.size();j++){var check=candidates.get(j).objective().check(a,sig);covered[j]=check.pass();
                    log.append(candidates.get(j).name()).append(": ").append(check.pass()?"passed":"failed").append(" — ").append(check.description()).append('\n');}
                var transientCheck=CorrectionArbitration.transientGuard(highSource,s.measures(a).high());transientPass[0]=transientCheck.pass();
                log.append(transientCheck.description());
                var refCheck=referenceGuard.check(a,sig);if(refActive)log.append("\n").append(refCheck.description());
                return new ExpansionEvidence.Check(covered[index]&&transientCheck.pass()&&refCheck.pass(),log.toString());
            };
            boolean ok=s.trial("Comparison "+c.name(),c.effect(),comparison,c.type()==1?qualifiedPcm:null);
            qualifiedPcm=null;
            // Retry only from original foundation, preserving every original mask and threshold.
            if(!ok&&c.lower()!=null&&((c.type()==0&&covered[index]&&!transientPass[0])||(c.type()==2&&!covered[index]&&transientPass[0]))){
                c=c.reduced();Arrays.fill(covered,false);transientPass[0]=false;
                s.report.append("Bounded reduced-strength retry: ").append(c.name()).append("; identical evidence masks and acceptance thresholds.\n");
                ok=s.trial("Comparison "+c.name(),c.effect(),comparison);
            }
            if(ok&&ExportGuard.within(s.current,s.edit.ceiling()+.001)){
                int coverage=0;for(boolean v:covered)if(v)coverage++;
                var score=new CorrectionArbitration.Ranking(i,coverage,drift(s.anchor,s.signature),Math.max(0,s.anchor.transientIndex()-s.signature.transientIndex()),Math.max(0,(s.initial.samplePeak()-s.initial.rms())-(s.metrics.samplePeak()-s.metrics.rms())));
                ArbPass passed=new ArbPass(c,score,covered.clone());ranked.add(passed);
                if(!saveDisabled&&(saved==null||CorrectionArbitration.order().compare(score,saved.pass().ranking())<0)){
                    // One optional third PCM buffer, only with 96 MiB heap headroom.
                    Audio cache=saved==null?null:saved.audio();
                    if(cache==null){Runtime runtime=Runtime.getRuntime();long free=runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory());
                        if(free>=4L*s.current.pcm().length+96L*1024*1024){try{cache=new Audio(new float[s.current.pcm().length],rate,foundation.channels());}catch(OutOfMemoryError ignored){saveDisabled=true;}}
                        else saveDisabled=true;
                    }
                    if(cache!=null){System.arraycopy(s.current.pcm(),0,cache.pcm(),0,cache.pcm().length);saved=new SavedWinner(passed,cache,s.metrics,s.signature,s.currentStereo);}
                }
                s.report.append(String.format(Locale.US,"Comparison qualified: %s, %d/%d objectives, drift %.9f dB, attack %.9f dB, crest %.9f dB.\n",c.name(),coverage,candidates.size(),score.drift(),score.attack(),score.crest()));
            }else if(ok)s.report.append("Comparison excluded: independent peak ceiling failed.\n");
            resetComparison(s,foundation);
        }
        s.report.append(String.format(Locale.US,"Independent comparison total %.2f s (includes ceiling proofs and buffer copies).\n",(System.nanoTime()-comparisonStart)/1e9));
        ranked.sort(Comparator.comparing(ArbPass::ranking,CorrectionArbitration.order()));
        if(ranked.isEmpty()){s.skip("Arbitration","no independently verified candidate; foundation retained");return;}
        ArbPass winner=ranked.get(0);
        boolean reuse=saved!=null&&saved.pass()==winner;
        s.report.append("Arbitration selected "+winner.candidate().name()+(reuse?" from verified retained PCM; no repeat render.\n":" for fresh verification on unchanged foundation.\n"));
        Evidence retain=(a,sig)->{
            StringBuilder log=new StringBuilder();boolean pass=true;
            for(int j=0;j<candidates.size();j++)if(winner.passed()[j]){var check=candidates.get(j).objective().check(a,sig);pass&=check.pass();log.append(candidates.get(j).name()).append(": ").append(check.description()).append("; ").append(check.pass()?"passed":"failed").append('\n');}
            var t=CorrectionArbitration.transientGuard(highSource,s.measures(a).high());pass&=t.pass();log.append(t.description());
            boolean peak=ExportGuard.within(a,s.edit.ceiling()+.001);log.append("\nIndependent ceiling proof: ").append(peak?"passed":"failed");
            var refCheck=referenceGuard.check(a,sig);if(refActive)log.append("\n").append(refCheck.description());
            return new ExpansionEvidence.Check(pass&&peak&&refCheck.pass(),log.toString());
        };
        long winnerStart=System.nanoTime();
        progress.accept(78,"Verifying selected correction");
        if(reuse){
            // Saved samples are byte-identical to independently qualified candidate.
            // Recheck selected frozen objectives and exact peak on retained samples.
            var retained=retain.check(saved.audio(),saved.signature());
            if(retained.pass()){
                s.current=saved.audio();s.metrics=saved.metrics();s.signature=saved.signature();s.currentStereo=saved.stereo();s.accepted=1;s.prior=new PriorObjective("Selected "+winner.candidate().name(),retain);
                if(s.keepAlternate){s.alternate=foundation;s.alternateMetrics=s.initial;}
                s.report.append("Verified retained winner: ").append(retained.description()).append('\n');
            }else{reuse=false;s.arbMeasures=null;s.report.append("Retained winner verification failed; attempting standard repeat render.\n");}
        }
        saved=null;
        if(!reuse&&!s.trial("Selected "+winner.candidate().name(),winner.candidate().effect(),retain)){s.skip("Arbitration","winner failed repeat verification; foundation retained");return;}
        s.report.append(String.format(Locale.US,"Selected winner verification total %.2f s.\n",(System.nanoTime()-winnerStart)/1e9));
        s.timeline.addAll(winner.candidate().regions());
        long complementStart=System.nanoTime();
        // Adaptive mode may try one additional compatible complement on unchanged winner after rejection.
        int complementTrials=0;
        for(ArbPass choice:ranked){
            ArbCandidate c=choice.candidate();if(winner.passed()[choice.ranking().index()])continue;
            boolean overlap=CorrectionArbitration.overlap(winner.candidate().regions(),c.regions(),rate/4);
            if(overlap&&!CorrectionArbitration.compatible(winner.candidate().center(),c.center())){s.skip("Complement "+c.name(),"target windows overlap; frequency separation insufficient or broad multiband");continue;}
            if(overlap)s.report.append("Frequency-separated complement: overlapping windows allowed for trial only; cumulative guards still mandatory.\n");
            // Rebase only the measurement values, never change original eligibility/target masks.
            Evidence marginal;
            if(c.type()==0){var x=ProDynamics.measure(s.current);var fixed=new ProDynamics.Bands(x.share(),x.rms(),bands.valid(),bands.events(),bands.count());marginal=(a,sig)->ProDynamics.verify(fixed,s.measures(a).multi(),s.nearTarget);}
            else if(c.type()==1){var x=HighFrequencyCorrection.measure(s.current);var fixed=new HighFrequencyCorrection.Plan(x,chosenHigh.band(),chosenHigh.eligible(),chosenHigh.target(),chosenHigh.hits(),chosenHigh.controls(),chosenHigh.median(),chosenHigh.threshold(),chosenHigh.cut(),chosenHigh.strict());marginal=(a,sig)->HighFrequencyCorrection.verify(fixed,s.measures(a).high());}
            else if(c.type()==2){var x=AdaptiveSpectral.measure(s.current);var fixed=new AdaptiveSpectral.Plan(x,spectral.band(),spectral.hz(),spectral.q(),spectral.eligible(),spectral.targets(),spectral.hits(),spectral.controls(),spectral.median(),spectral.threshold(),spectral.cut(),spectral.score());marginal=(a,sig)->AdaptiveSpectral.verify(fixed,s.measures(a).spectral(),s.nearTarget);}
            else{var x=TonalCorrection.measureForVerification(s.current);var fixed=new TonalCorrection.Plan(x,tonal.eligible(),tonal.target(),tonal.hits(),tonal.controls(),tonal.median(),tonal.threshold(),tonal.maxCut(),tonal.reason());marginal=(a,sig)->TonalCorrection.verify(fixed,s.measures(a).tonal(),s.nearTarget);}
            progress.accept(84,"Checking complementary correction");
            complementTrials++;
            boolean ok=s.trial("Complement "+c.name(),c.effect(),(a,sig)->{var x=c.objective().check(a,sig);var y=marginal.check(a,sig);return new ExpansionEvidence.Check(x.pass()&&y.pass(),"Foundation objective: "+x.description()+"\nMarginal objective: "+y.description());});
            if(ok){s.timeline.addAll(c.regions());break;}
            if(!adaptive||complementTrials>=2)break;
            s.report.append("Complement failed; one alternative compatible candidate may be tested on unchanged primary.\n");
        }
        s.arbMeasures=null;
        s.report.append(String.format(Locale.US,"Complement assessment and verification total %.2f s.\n",(System.nanoTime()-complementStart)/1e9));
        if(adaptive)s.report.append("Adaptive arbitration: "+complementTrials+" complementary trial(s); maximum two accepted stages.\n");
        s.report.append("Arbitration final selections "+s.accepted+"; comparison trials included in trial count. Existing Intelligent Correction remains independent.\n");
    }
    private static Result exactCorrection(Result base,Edit e,double independent,String detail,long started){
        return new Result(base.audio(),base.before(),base.after(),String.format(Locale.US,"%s • Protected original\nSource samples retained exactly. Integrated loudness %.2f LUFS; independent peak %.3f dBTP.\n%s\nCorrection engine time %.2f s.",e.mode(),base.before().lufs(),independent,detail,(System.nanoTime()-started)/1e9));
    }
    private static Result finishCorrection(Result base,Audio current,Metrics measured,Audio alt,Metrics altMetrics,Edit e,int accepted,int tried,String detail,long started,FinalPeakReceipt receipt)throws IOException{
        long finalStart=System.nanoTime();double peak=ExportGuard.peak(current),trim=Math.min(0,e.ceiling()-.2-peak);
        // Do not attenuate an already legal peak just to impose an extra margin.
        if(peak<=e.ceiling()+.001)trim=0;
        if(trim<0){double g=amp(trim);for(int i=0;i<current.pcm().length;i++){if((i&65535)==0)interrupt();current.pcm()[i]*=(float)g;}}
        // Non-peak fields were measured on the actual selected PCM after compensation.
        // Recalculate the 16-tap peak exactly, never reuse a gain-scaled estimate as final.
        Metrics after=trim<0?analyse(current):new Metrics(measured.lufs(),measured.samplePeak(),db(estimatedPeak(current,PeakSearch.samplePeak(current))),measured.rms(),measured.dc(),measured.correlation(),measured.clips());
        double independent=trim<0?ExportGuard.verify(current,e.ceiling()):peak;
        if(!finite(after)||after.clips()!=0||after.estimatedPeak()>e.ceiling()+.01||independent>e.ceiling()+.01)throw new IOException("Correction final peak or integrity guard failed");
        if(alt!=null&&!ExportGuard.within(alt,e.ceiling()+.01)){alt=null;altMetrics=null;}
        detail+=String.format(Locale.US,"\nFinal peak and metrics verification %.2f s (exact dual peak estimates; unchanged non-peak metrics reused; alternate ceiling-only proof if present).",(System.nanoTime()-finalStart)/1e9);
        String report=String.format(Locale.US,"%s • %s\nIntegrated loudness %.2f → %.2f LUFS (target %.1f)\nEstimated peak %.2f → %.2f dBTP; independent peak %.3f dBTP; final safety trim %+.3f dB\nCorrective stages accepted %d of %d. No claim of objectively ideal sound.\n%s\nFoundation report:\n%s\nCorrection engine time %.2f s.",e.mode(),accepted>0?"Verified correction":"Preservation",base.before().lufs(),after.lufs(),e.target(),base.before().estimatedPeak(),after.estimatedPeak(),independent,trim,accepted,tried,detail,base.report(),(System.nanoTime()-started)/1e9);
        if(receipt!=null)receipt.publish(current,independent);
        return new Result(current,base.before(),after,report,alt,altMetrics,alt==null?null:"Previous verified stage");
    }
    static Result render(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known,boolean keepAlternate,Reference ref)throws IOException{
        if(e.mode().equals("Integrated Auto Studio"))return IntegratedStudio.render(original,e,progress,known,keepAlternate,ref);
        if(e.mode().equals("Restoration Lab")||e.mode().equals("Verified Noise Repair")||e.mode().equals("Impulse Repair Audition"))return RestorationLab.render(original,e,progress,known);
        if(e.mode().equals("Intelligent Correction")||e.mode().equals("Adaptive Spectral Correction")||e.mode().equals("Verified High-Frequency Correction")||e.mode().equals("Correction Arbitration")||e.mode().equals("Normalized Arbitration")||e.mode().equals("Adaptive Arbitration")||e.mode().equals("Preservation Master"))return correctionRender(original,e,progress,known,keepAlternate,ref);
        long started=System.nanoTime();String mode=e.mode();boolean v8=mode.equals("Auto Producer Pro v8"),auto=mode.equals("Auto Producer Pro v7")||v8,restore=mode.equals("Verified Restore");
        if(mode.equals("Reference Master")&&(ref==null||ref.scan()==null))throw new IOException("Load a comparable reference recording in Analysis before using Reference Master.");
        // v7 uses the faster independently selected v4 candidate, not the expensive v6 pair search.
        Metrics input=known!=null&&e.start()==0&&e.end()==original.frames()?known:null;
        if(v8&&input==null&&e.start()==0&&e.end()==original.frames())input=analyse(original,false);
        boolean dense=v8&&input!=null&&input.lufs()>-70&&Math.abs(input.lufs()-e.target())<=1.5&&input.samplePeak()-input.rms()<9;
        String baseMode=auto&&!dense?"Auto Producer Pro v4":"Natural Master";
        Result base=AdaptiveMaster.render(original,withMode(e,baseMode),(p,s)->progress.accept(Math.min(48,p/2),"Foundation: "+s),known,false);
        if(e.strength()<=0||base.after().lufs()<=-70||base.audio().rate()<16000||base.audio().frames()<base.audio().rate()*4L)
            return new Result(base.audio(),base.before(),base.after(),mode+" • Foundation only\nExpansion skipped: zero strength, quiet/short source or unsupported sample rate.\nFoundation report:\n"+base.report());
        Session s=new Session(base,e,keepAlternate);double strength=clamp(e.strength(),0,1)*.65;
        if(v8){s.report.append("Already-dense guard: ").append(dense?"near-target low crest; preservation foundation, automatic enhancement stages skipped.":"not triggered.").append("\n");s.report.append(ProDynamics.masking(s.current).describe()).append("\n");}
        if(dense)auto=false;
        if((v8&&!dense)||mode.equals("Verified Multiband")){
            progress.accept(51,"Checking complementary band dynamics");var bands=ProDynamics.measure(s.current);
            if(bands.count()==0)s.skip("Verified multiband","no qualifying source band events");
            else s.trial("Verified multiband",a->ProDynamics.apply(a,bands,strength).describe(),(a,sig)->ProDynamics.verify(bands,ProDynamics.measure(a)));
        }
        if(mode.equals("Oversampled Harmonics")){
            progress.accept(55,"Auditioning oversampled harmonic residual");final OversampledHarmonics.Outcome[] result=new OversampledHarmonics.Outcome[1];
            s.trial("Oversampled harmonics (explicit audition)",a->{result[0]=OversampledHarmonics.apply(a,e.strength());return result[0].describe();},(a,sig)->{var o=result[0];return new ExpansionEvidence.Check(o.applied()&&o.residualDb()<=-32&&o.maxChange()<=.035,"Residual budget only; no measured perceptual benefit asserted.");});
        }
        if(mode.equals("Micro-Impulse Repair")){
            progress.accept(55,"Checking isolated short impulses");int before=MicroRepair.count(s.current);
            if(before==0)s.skip("Micro-impulse repair","no isolated candidates");
            else s.trial("Micro-impulse repair",a->MicroRepair.apply(a,e.strength()).describe(),(a,sig)->{int after=MicroRepair.count(a);return new ExpansionEvidence.Check(after<before&&after<=before*.8,"Fixed detector candidate count "+before+" → "+after+"; not proof of unwanted clicks.");});
        }
        if(auto||mode.equals("Verified Resonance")){
            progress.accept(55,"Verifying persistent resonance");var plan=QualityIntelligence.plan(s.signature,strength);
            if(plan.bands().length==0)s.skip("Resonance","no persistent broadband excess");
            else s.trial("Resonance",a->{QualityIntelligence.resonance(a,plan);return QualityIntelligence.describe(plan);},(a,sig)->ExpansionEvidence.resonance(plan,sig));
        }
        if(auto||mode.equals("Verified Sections")){
            progress.accept(66,"Verifying adaptive tonal regions");var regions=ExpansionEvidence.regions(s.current);
            if(ExpansionEvidence.targets(regions)<2)s.skip("Adaptive sections","fewer than two sustained source target regions");
            else s.trial("Adaptive sections",a->SectionIntelligence.apply(a,strength).describe(),(a,sig)->ExpansionEvidence.sections(regions,ExpansionEvidence.regions(a)));
        }
        if(auto||mode.equals("Spectral Stereo")){
            progress.accept(75,"Verifying low-band stereo");var stereo=ExpansionEvidence.stereo(s.current);
            if(s.current.channels()!=2||!ExpansionEvidence.stereoEligible(stereo))s.skip("Spectral stereo","no qualifying low-frequency side excess");
            else if(auto&&base.report().contains("v4 selected processor: Stereo Precision"))s.skip("Spectral stereo","foundation already selected Stereo Precision");
            else s.trial("Spectral stereo",a->{if(!ExpansionEvidence.stereoApply(a,strength))return "Skipped: mono temporary buffer unavailable or zero strength.";return String.format(Locale.US,"Forward/backward low-side filter at 130 Hz, maximum component cut %.2f dB",1.5*strength);},(a,sig)->ExpansionEvidence.stereoCheck(stereo,ExpansionEvidence.stereo(a)));
        }
        if(mode.equals("Reference Master")){
            progress.accept(64,"Fitting and verifying reference tone");var src=StudioDiagnostics.scan(s.current);var target=ExpansionEvidence.referenceTarget(src,ref.scan(),s.current.rate(),ref.rate());
            var plan=ReferenceMatch.fit(src,ref.scan(),s.current.rate(),ref.rate(),e.strength());
            if(!plan.eligible()||target.count()<5||ExpansionEvidence.distance(target,src.bands())<.4)s.skip("Reference EQ","insufficient comparable bands or already similar relative spectrum");
            else s.trial("Reference EQ",a->{ExpansionEvidence.referenceEq(a,plan);return String.format(Locale.US,"160 Hz shelf %+.2f; 250 / 1000 / 3200 Hz bells %+.2f / %+.2f / %+.2f; 4500 Hz shelf %+.2f dB",plan.low(),plan.bell1(),plan.bell2(),plan.bell3(),plan.high());},(a,sig)->ExpansionEvidence.reference(target,src,StudioDiagnostics.scan(a)));
        }
        if(restore){
            progress.accept(55,"Verifying stationary interference");var plan=Restoration.assess(s.current);
            if(plan.humHz()!=0){
                int hz=plan.humHz();double before=ExpansionEvidence.lineShare(s.current,hz)+ExpansionEvidence.lineShare(s.current,hz*2)+ExpansionEvidence.lineShare(s.current,hz*3);
                s.trial("Hum repair",a->{StudioDiagnostics.hum(a,hz,strength*.45);return plan.describe();},(a,sig)->{double after=ExpansionEvidence.lineShare(a,hz)+ExpansionEvidence.lineShare(a,hz*2)+ExpansionEvidence.lineShare(a,hz*3),d=ExpansionEvidence.ratio(before,after);return new ExpansionEvidence.Check(d>=.15,String.format(Locale.US,"Fixed harmonic line-energy reduction %.3f dB",d));});
            }else s.skip("Hum repair","no persistent harmonic line evidence");
            progress.accept(65,"Verifying subsonic correction");var rumble=Restoration.assess(s.current);
            if(rumble.rumble())s.trial("Rumble repair",a->{QualityIntelligence.rumble(a,strength*.55);return rumble.describe();},(a,sig)->{double after=Restoration.assess(a).rumbleShare(),d=ExpansionEvidence.ratio(rumble.rumbleShare(),after);return new ExpansionEvidence.Check(d>=.20,String.format(Locale.US,"Sub-12 Hz energy-share reduction %.3f dB",d));});
            else s.skip("Rumble repair","no qualifying subsonic excess");
            progress.accept(75,"Verifying narrow-band whistle correction");final WhistleRepair.Outcome[] outcome=new WhistleRepair.Outcome[1];Audio dry=s.current;
            s.trial("Whistle repair",a->{outcome[0]=WhistleRepair.apply(a,strength);return outcome[0].describe();},(a,sig)->{if(!outcome[0].applied())return new ExpansionEvidence.Check(false,"No persistent qualifying line; unchanged.");double hz=outcome[0].frequency(),d=ExpansionEvidence.ratio(ExpansionEvidence.lineShare(dry,hz),ExpansionEvidence.lineShare(a,hz));return new ExpansionEvidence.Check(d>=.15,String.format(Locale.US,"Fixed-frequency line-energy reduction %.3f dB",d));});
        }
        progress.accept(88,"Checking expansion master");Metrics after=s.metrics;
        boolean newPath=v8||mode.equals("Verified Multiband")||mode.equals("Oversampled Harmonics")||mode.equals("Micro-Impulse Repair");
        if(newPath){double independent=ExportGuard.peak(s.current);double trim=Math.min(0,e.ceiling()-.20-independent);if(trim<0){double g=amp(trim);for(int i=0;i<s.current.pcm().length;i++){if((i&65535)==0)interrupt();s.current.pcm()[i]*=(float)g;}after=analyse(s.current);independent=ExportGuard.verify(s.current,e.ceiling());}s.report.append(String.format(Locale.US,"Independent 32-tap peak estimate %.3f dBTP; final independent safety trim %+.3f dB. Not certified.\n",independent,trim));if(s.alternate!=null&&ExportGuard.peak(s.alternate)>e.ceiling()+.01){s.alternate=null;s.alternateMetrics=null;}}
        if(!finite(after)||after.clips()!=0||after.estimatedPeak()>e.ceiling()+.01)throw new IOException("Expansion output safety guard failed");
        String summary=String.format(Locale.US,"%s • %s\nIntegrated loudness: %.2f → %.2f LUFS (target %.1f)\nEstimated peak: %.2f → %.2f dBTP\nFinal crest factor %.2f dB; stereo correlation %.3f; clipping proxy %d\nExpansion stages accepted %d of %d trials. Measurements are signal proxies, not listening scores.\n%s\nFoundation report (before expansion stages):\n%s\nExpansion engine time %.2f s.",mode,s.accepted>0?"Verified expansion candidate":"Foundation retained",base.before().lufs(),after.lufs(),e.target(),base.before().estimatedPeak(),after.estimatedPeak(),after.samplePeak()-after.rms(),after.correlation(),after.clips(),s.accepted,s.tried,s.report,base.report(),(System.nanoTime()-started)/1e9);
        progress.accept(92,"Preparing preview");
        return new Result(s.current,base.before(),after,summary,s.alternate,s.alternateMetrics,s.alternate==null?null:"Previous verified stage");
    }
}
