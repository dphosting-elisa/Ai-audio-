package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import java.util.function.BiConsumer;
import static com.sonicworks.studio.AudioEngine.*;

/** Restoration only: original selected PCM, no automatic normalization or mastering EQ. */
final class RestorationLab {
    record NoiseEvidence(int[] quiet,int[] active,double[] rms,double gap,int window){}
    static NoiseEvidence noiseEvidence(Audio a)throws IOException{
        int n=Math.min(240,Math.max(1,(a.frames()-2048)/1024+1)),w=2048;
        double[] rms=new double[n];Integer[] order=new Integer[n];int[] starts=new int[n];
        for(int i=0;i<n;i++){interrupt();starts[i]=n==1?0:(int)((long)i*Math.max(0,a.frames()-w)/(n-1));rms[i]=windowRms(a,starts[i],w);order[i]=i;}
        Arrays.sort(order,Comparator.comparingDouble(i->rms[i]));
        int k=Math.min(8,n),j=n/2;int[] quiet=new int[k],active=new int[n-j];double[] fixed=new double[k+active.length];
        for(int i=0;i<k;i++){quiet[i]=starts[order[i]];fixed[i]=rms[order[i]];}
        for(int i=j;i<n;i++){active[i-j]=starts[order[i]];fixed[k+i-j]=rms[order[i]];}
        return new NoiseEvidence(quiet,active,fixed,rms[order[j]]-rms[order[k-1]],w);
    }
    static double windowRms(Audio a,int start,int len){double s=0;int end=Math.min(a.frames(),start+len);for(int i=start*a.channels();i<end*a.channels();i++){double x=a.pcm()[i];s+=x*x;}return db(Math.sqrt(s/Math.max(1,(end-start)*a.channels())));}
    static ExpansionEvidence.Check noiseCheck(NoiseEvidence p,Audio out){
        double quiet=0,active=0,worst=0;for(int i=0;i<p.quiet().length;i++)quiet+=p.rms()[i]-windowRms(out,p.quiet()[i],p.window());
        for(int i=0;i<p.active().length;i++){double d=Math.abs(p.rms()[p.quiet().length+i]-windowRms(out,p.active()[i],p.window()));active+=d;worst=Math.max(worst,d);}
        quiet/=Math.max(1,p.quiet().length);active/=Math.max(1,p.active().length);
        return new ExpansionEvidence.Check(p.quiet().length>=8&&p.gap()>=25&&quiet>=.10&&active<=.15&&worst<=.50&&quiet-active>=.08,String.format(Locale.US,"Frozen quiet-window RMS reduction %.3f dB; active mean absolute change %.3f dB; active worst %.3f dB. Quiet audio may be musical, not proven noise.",quiet,active,worst));
    }
    interface Repair {String apply(Audio a)throws IOException;}
    interface Check {ExpansionEvidence.Check check(Audio a)throws IOException;}
    private record GlobalBaseline(Metrics metrics,QualityIntelligence.Signature signature){}
    static Audio globalTrial(Audio dry,String name,Repair repair,Check check,StringBuilder report)throws IOException{
        return globalTrial(dry,name,repair,check,report,null);
    }
    private static Audio globalTrial(Audio dry,String name,Repair repair,Check check,StringBuilder report,GlobalBaseline cached)throws IOException{
        try{checkRender(dry.pcm().length);}catch(IOException e){report.append(name).append(": skipped — insufficient extra memory.\n");return dry;}
        Audio out;try{out=new Audio(dry.pcm().clone(),dry.rate(),dry.channels());}catch(OutOfMemoryError e){report.append(name).append(": skipped — allocation failed.\n");return dry;}
        String details=repair.apply(out);var evidence=check.check(out);
        var before=cached==null?analyse(dry,false):cached.metrics();var after=analyse(out,false);var source=cached==null?QualityIntelligence.signature(dry):cached.signature();var target=QualityIntelligence.signature(out);
        double drift=MasterExpansion.drift(source,target),attack=Math.max(0,source.transientIndex()-target.transientIndex());
        boolean pass=evidence.pass()&&MasterExpansion.finite(after)&&after.clips()<=before.clips()&&Math.abs(after.lufs()-before.lufs())<=.35&&drift<=.35&&attack<=.25&&after.correlation()>=before.correlation()-.015;
        report.append(String.format(Locale.US,"%s: %s\n%s\nRestoration guard: spectral drift %.3f dB, attack loss %.3f dB, loudness delta %+.3f LU; %s.\n",name,details,evidence.description(),drift,attack,after.lufs()-before.lufs(),pass?"accepted":"rejected"));
        return pass?out:dry;
    }
    interface StrengthRepair {String apply(Audio a,double fraction)throws IOException;}
    // Independent full-strength then reduced retries. First passing candidate wins.
    // Never stack retries; never relax the fixed-source evidence or preservation guards.
    static Audio boundedGlobal(Audio dry,String name,StrengthRepair repair,Check check,StringBuilder log)throws IOException{
        try{checkRender(dry.pcm().length);}catch(IOException e){log.append(name).append(": skipped — insufficient extra memory.\n");return dry;}
        // Dry PCM is immutable throughout retries; share only the baseline analysis.
        GlobalBaseline baseline=new GlobalBaseline(analyse(dry,false),QualityIntelligence.signature(dry));
        for(double fraction:new double[]{1,.75,.5,.25}){
            interrupt();if(fraction!=1)log.append(String.format(Locale.US,"Reduced global retry %.0f%% of requested correction; identical source and thresholds.\n",fraction*100));
            Audio out=globalTrial(dry,name+String.format(Locale.US," (%.0f%%)",fraction*100),a->repair.apply(a,fraction),check,log,baseline);
            if(out!=dry){log.append(String.format(Locale.US,"Global arbitration selected %.0f%% of requested correction.\n",fraction*100));return out;}
        }
        log.append("Global arbitration refused all candidates; dry PCM retained.\n");return dry;
    }
    static Result render(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known)throws IOException{
        return render(original,e,progress,known,null);
    }
    static Result render(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known,RestorationProof proof)throws IOException{
        return render(original,e,progress,known,proof,Set.of());
    }
    static Result render(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known,RestorationProof proof,Set<CorrectionTimeline.Region> exclusions)throws IOException{
        return render(original,e,progress,known,proof,exclusions,false);
    }
    // Only the integrated caller consumes an aliased no-op result as read-only.
    static Result render(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics known,RestorationProof proof,Set<CorrectionTimeline.Region> exclusions,boolean allowReadOnlySource)throws IOException{
        long started=System.nanoTime(),planNs=0,contextNs=0,localNs=0,globalNs=0,stage;
        if(e.start()<0||e.end()>original.frames()||e.start()>=e.end())throw new IOException("Invalid restoration selection.");
        if(!MasterExpansion.plain(e))throw new IOException("Restoration-only mode requires neutral manual EQ, gain and fades. Apply mastering separately.");
        checkRender((long)(e.end()-e.start())*original.channels());
        boolean borrowed=allowReadOnlySource&&e.start()==0&&e.end()==original.frames()&&!e.mode().equals("Verified Noise Repair");
        Audio current=borrowed?original:new Audio(Arrays.copyOfRange(original.pcm(),e.start()*original.channels(),e.end()*original.channels()),original.rate(),original.channels());
        Metrics before=e.start()==0&&e.end()==original.frames()&&known!=null?known:analyse(current);
        long setupNs=System.nanoTime()-started;
        double strength=clamp(e.strength(),0,1);boolean noise=e.mode().equals("Verified Noise Repair"),explicit=e.mode().equals("Impulse Repair Audition");int global=0;
        ArrayList<CorrectionTimeline.Region> timeline=new ArrayList<>();
        StringBuilder log=new StringBuilder(e.mode()+" • restoration only\nNo target loudness normalization, widening, coloration or mastering EQ. Selected original PCM is the repair foundation.\n");
        progress.accept(20,"Inspecting selected original samples");
        if(strength>0&&current.rate()>=16000&&current.frames()>=current.rate()){
            if(noise){
                var evidence=noiseEvidence(current);
                if(evidence.gap()<25||evidence.quiet().length<8)log.append("Noise repair skipped: insufficient quiet comparison material.\n");
                else{progress.accept(45,"Verifying explicit noise reduction");Audio dry=current;
                    final boolean[] applied={false};current=globalTrial(dry,"Experimental noise audition",a->{var result=NoiseRepair.process(a,strength);applied[0]=result.applied();return result.detail();},a->{var c=noiseCheck(evidence,a);return new ExpansionEvidence.Check(applied[0]&&c.pass(),c.description());},log);if(current!=dry)global++;
                }
            }else{
                stage=System.nanoTime();var local=LocalRestoration.plan(current,strength);planNs=System.nanoTime()-stage;
                stage=System.nanoTime();var context=ImpulseContext.assess(current,local);contextNs=System.nanoTime()-stage;log.append(ImpulseContext.describe(context));
                if(explicit){log.append("Explicit impulse audition: ambiguous candidates may be included; not automatic defect identification.\n");local=new LocalRestoration.Plan(local.events().stream().filter(x->!x.clip()).collect(java.util.stream.Collectors.toList()),0,local.clicks(),local.refused());}
                else local=ImpulseContext.conservative(local,context);
                if(!exclusions.isEmpty()){
                    var filtered=RestorationSelection.filter(local,exclusions);
                    log.append("User-excluded local repair channel events: ").append(local.events().size()-filtered.events().size()).append(". Matching event intervals only; not a protected region against subsequent mastering or uniform peak attenuation.\n");
                    local=filtered;
                }
                stage=System.nanoTime();
                if(current==original&&!local.events().isEmpty()){checkRender(current.pcm().length);current=new Audio(current.pcm().clone(),current.rate(),current.channels());}
                timeline.addAll(LocalRestoration.applyVerified(current,local,log,proof==null?null:proof.local));
                localNs=System.nanoTime()-stage;
                if(!explicit){
                stage=System.nanoTime();
                progress.accept(45,"Assessing persistent harmonic interference");
                var reading=Restoration.assess(current);
                log.append(reading.describe()).append('\n');
                Audio preGlobal=current;
                if(!timeline.isEmpty()||!exclusions.isEmpty())log.append("Global repairs deferred to a separate pass to preserve accepted local waveform reconstruction.\n");
                else if(reading.humHz()!=0){
                    int hz=reading.humHz();Audio dry=current;double line=humEnergy(dry,hz);
                    current=boundedGlobal(dry,"Verified hum",(a,fraction)->{StudioDiagnostics.hum(a,hz,strength*.45*fraction);return "Conservative harmonic notch blend at "+hz+" Hz.";},a->{double d=ExpansionEvidence.ratio(line,humEnergy(a,hz));return new ExpansionEvidence.Check(d>=.15,String.format(Locale.US,"Frozen harmonic line energy reduction %.3f dB.",d));},log);if(current!=dry){global++;if(proof!=null)proof.global.add(new RestorationProof.Global("hum",hz,line,.15));}
                }else log.append("Hum repair skipped: no persistent harmonic evidence.\n");
                // Freeze initial eligibility. A second global stage is allowed only for
                // originally eligible rumble after accepted hum; no automatic local/global stacking.
                if(timeline.isEmpty()&&exclusions.isEmpty()&&global==1&&reading.rumble()){
                    Audio hum=current;int hz=reading.humHz();
                    double originalLine=humEnergy(preGlobal,hz),humLine=humEnergy(hum,hz);
                    double marginalRumble=Restoration.rumbleShare(hum);
                    Metrics originalMetrics=analyse(preGlobal,false);
                    var originalSignature=QualityIntelligence.signature(preGlobal);
                    if(marginalRumble>.025){
                        current=boundedGlobal(hum,"Cumulative rumble",(a,fraction)->{QualityIntelligence.rumble(a,strength*.55*fraction);return "Complementary subsonic filter after verified hum.";},a->{
                            double share=Restoration.rumbleShare(a),line=humEnergy(a,hz);
                            double originalReduction=ExpansionEvidence.ratio(reading.rumbleShare(),share),marginalReduction=ExpansionEvidence.ratio(marginalRumble,share),humReduction=ExpansionEvidence.ratio(originalLine,line);
                            // Do not materially undo the first objective (0.05 dB maximum loss).
                            double priorLoss=ExpansionEvidence.ratio(line,humLine);
                            Metrics candidate=analyse(a,false);var signature=QualityIntelligence.signature(a);
                            double drift=MasterExpansion.drift(originalSignature,signature),attack=Math.max(0,originalSignature.transientIndex()-signature.transientIndex());
                            boolean guard=MasterExpansion.finite(candidate)&&candidate.clips()<=originalMetrics.clips()&&Math.abs(candidate.lufs()-originalMetrics.lufs())<=.35&&drift<=.35&&attack<=.25&&candidate.correlation()>=originalMetrics.correlation()-.015;
                            boolean pass=originalReduction>=.20&&marginalReduction>=.20&&humReduction>=.15&&priorLoss<=.05&&guard;
                            return new ExpansionEvidence.Check(pass,String.format(Locale.US,"Cumulative restoration proof: hum %.3f dB; prior hum loss %.3f dB; rumble original/marginal %.3f / %.3f dB; original-source drift %.3f dB, attack loss %.3f dB, loudness delta %+.3f LU; %s.",humReduction,priorLoss,originalReduction,marginalReduction,drift,attack,candidate.lufs()-originalMetrics.lufs(),pass?"passed":"failed"));
                        },log);
                        if(current!=hum){global++;if(proof!=null)proof.global.add(new RestorationProof.Global("rumble",0,reading.rumbleShare(),.20));log.append("Cumulative restoration accepted both global stages.\n");}
                        else log.append("Cumulative complement refused; verified hum candidate retained.\n");
                    }else log.append("Cumulative rumble skipped: marginal evidence no longer eligible.\n");
                }else if(timeline.isEmpty()&&exclusions.isEmpty()&&global==0&&reading.rumble()){
                    Audio dry=current;current=boundedGlobal(dry,"Verified rumble",(a,fraction)->{QualityIntelligence.rumble(a,strength*.55*fraction);return "Conservative subsonic filter blend.";},a->{double d=ExpansionEvidence.ratio(reading.rumbleShare(),Restoration.rumbleShare(a));return new ExpansionEvidence.Check(d>=.20,String.format(Locale.US,"Frozen sub-12 Hz energy-share reduction %.3f dB.",d));},log);if(current!=dry){global++;if(proof!=null)proof.global.add(new RestorationProof.Global("rumble",0,reading.rumbleShare(),.20));}
                }else log.append("Rumble repair skipped: no qualifying evidence or global repair budget used.\n");
                globalNs=System.nanoTime()-stage;
                log.append("Noise repair remains a separate explicit mode. Global hum/rumble stages are not mapped as local intervals.\n");
                }else log.append("Explicit impulse audition only; no plateau, hum or rumble repair.\n");
            }
        }else log.append("Restoration skipped: zero strength, unsupported rate or short selection.\n");
        progress.accept(85,"Checking restored output peak");
        stage=System.nanoTime();
        boolean reuseMetrics=proof!=null&&timeline.isEmpty()&&global==0;
        Metrics after=reuseMetrics?before:analyse(current);
        if(reuseMetrics)log.append("Unchanged restoration PCM: exact source metrics reused; independent peak scan still performed.\n");
        double independent=ExportGuard.peak(current),trim=Math.min(0,e.ceiling()-.02-Math.max(independent,after.estimatedPeak()));
        // No peak attenuation if already within ceiling; no gain increase in restoration.
        if(Math.max(independent,after.estimatedPeak())<=e.ceiling()+.001&&after.clips()==0)trim=0;
        if(trim<0){if(current==original){checkRender(current.pcm().length);current=new Audio(current.pcm().clone(),current.rate(),current.channels());}double g=amp(trim);for(int i=0;i<current.pcm().length;i++){if((i&65535)==0)interrupt();current.pcm()[i]*=(float)g;}after=analyse(current);independent=ExportGuard.peak(current);}
        if(!MasterExpansion.finite(after)||after.clips()!=0||Math.max(independent,after.estimatedPeak())>e.ceiling()+.01)throw new IOException("Restoration final safety verification failed.");
        log.append(String.format(Locale.US,"Local repairs accepted %d channel events; global repairs accepted %d.\nIndependent peak %.3f dBTP; final uniform safety attenuation %+.3f dB. Attenuation is not reconstruction.\n",timeline.size(),global,independent,trim));
        if(timeline.isEmpty()&&global==0&&trim==0)log.append("No verified repair: selected original PCM retained exactly.\n");
        log.append(CorrectionTimeline.describe(timeline,current.rate(),e.start())).append("\nAudition repair before export. Estimates are not proof of recovered original waveform.");
        log.append(String.format(Locale.US,"\nRestoration timing: setup %.3f s; local detection %.3f s; context %.3f s; local application %.3f s; global assessment/trials %.3f s; final metrics/peak %.3f s; total %.3f s.\n",setupNs/1e9,planNs/1e9,contextNs/1e9,localNs/1e9,globalNs/1e9,(System.nanoTime()-stage)/1e9,(System.nanoTime()-started)/1e9));
        if(borrowed)log.append(current==original?"Integrated copy-on-write: full source borrowed read-only; no restoration PCM copy required.\n":"Integrated copy-on-write: independent candidate allocated before mutation.\n");
        progress.accept(92,"Preparing restored preview");
        return new Result(current,before,after,log.toString(),null,null,null,timeline);
    }
    static String inspect(Audio original,int start,int end)throws IOException{
        if(start<0||end>original.frames()||start>=end)throw new IOException("Invalid inspection selection");
        Audio a=original;if(start!=0||end!=original.frames()){checkRender((long)(end-start)*original.channels());a=new Audio(Arrays.copyOfRange(original.pcm(),start*original.channels(),end*original.channels()),original.rate(),original.channels());}
        var plan=LocalRestoration.plan(a,.8);var ctx=ImpulseContext.assess(a,plan);var reading=Restoration.assess(a);
        StringBuilder b=new StringBuilder("Restoration inspection only — no PCM changed, no new render.\n");b.append(String.format(Locale.US,"Selected source frames %d–%d (end exclusive). %d proposed plateau channel events; %d initial impulse channel events; %d original detector refusals.\n",start,end,plan.clips(),plan.clicks(),plan.refused()));b.append(ImpulseContext.describe(ctx)).append(reading.describe()).append("\nEligible local candidate locations (first 40; not repairs):\n");
        for(int i=0;i<Math.min(40,ctx.strong().size());i++){var x=ctx.strong().get(i);b.append(String.format(Locale.US,"%s | channel %d | source frames %d–%d exclusive | %.6f s\n",x.clip()?"Plateau":"Impulse",x.channel()+1,start+x.start(),start+x.end(),(start+x.start())/(double)a.rate()));}return b.toString();
    }
    static double humEnergy(Audio a,int hz)throws IOException{return ExpansionEvidence.lineShare(a,hz)+ExpansionEvidence.lineShare(a,hz*2)+ExpansionEvidence.lineShare(a,hz*3);}
}
