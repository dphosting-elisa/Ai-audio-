package com.sonicworks.studio;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Random;
import org.junit.Test;

/** Exercises actual session rendering, audition files and non-overridable handoff gate. */
public class AstraFlexibleTrialTest {
    private static final int RATE=48000;
    private static final HissSession.Method FLEX=HissSession.Method.ASTRA_FLEXIBLE_TRIAL;
    private static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    @FunctionalInterface private interface Refused {void run() throws IOException;}
    private static void refused(Refused r)throws IOException{
        try{r.run();throw new AssertionError("Unexpected approval or handoff");}catch(IOException expected){}
    }
    @Test public void durationAndFormatBoundaries()throws Exception{
        check(!AstraBoundedUnlockedTrial.supports(RATE,2,4199999),"one sample short");
        check(AstraBoundedUnlockedTrial.supports(RATE,2,4200000),"exact minimum");
        check(!AstraBoundedUnlockedTrial.supports(44100,2,44100*120),"wrong rate");
        check(!AstraBoundedUnlockedTrial.supports(RATE,1,RATE*120),"mono");
        check(!AstraOriginalTrial.supportsUnlockedTrial(RATE,2,10243199),"old gate minus one");
        check(AstraOriginalTrial.supportsUnlockedTrial(RATE,2,10243200),"old gate");
        var a=new AudioEngine.Audio(new float[2*RATE],RATE,2);
        var s=new HissSession(a);
        try{
            var no=s.render(HissSession.Mode.LIGHT,0,FLEX,List.of());
            check(no.audio()==a&&!no.handoffEligible(),"short refusal");
            refused(()->s.approve(no.revision(),true));
            var off=s.render(HissSession.Mode.OFF,0,FLEX,List.of());
            check(!off.handoffEligible()&&off.audio()==a,"Flexible Off cannot master");
            refused(()->s.approve(off.revision(),true));
            var zero=s.render(HissSession.Mode.CUSTOM,0,FLEX,List.of());
            check(!zero.handoffEligible()&&zero.audio()==a,"Flexible zero cannot master");
            var adaptive=s.render(HissSession.Mode.ADAPTIVE,0,FLEX,List.of());
            check(!adaptive.handoffEligible(),"Adaptive remains unsupported");
            refused(()->s.approve(adaptive.revision(),true));
            refused(()->s.render(HissSession.Mode.LIGHT,0,HissSession.Method.ASTRA_UNLOCKED_TRIAL,List.of()));
            var original=s.render(HissSession.Mode.OFF,0);
            s.approve(original.revision());
            check(s.approvedForMaster(original.revision())==a,"standard Off still works");
        }finally{s.close();}
    }
    @Test public void renderAuditionAndRejectHandoffEvenWithAcknowledgement()throws Exception{
        int frames=4200000;float[] pcm=new float[frames*2];Random rng=new Random(782);
        for(int i=0;i<frames;i++){
            double t=i/(double)RATE;double g=t%4<2.6?.08:0;
            for(int c=0;c<2;c++)pcm[2*i+c]=(float)(g*Math.sin(2*Math.PI*375*t)+.0005*rng.nextGaussian());
        }
        var a=new AudioEngine.Audio(pcm,RATE,2);
        String hash=PcmFingerprint.sha256(a);
        var s=new HissSession(a);
        var dir=Files.createTempDirectory("astra-flex-test").toFile();
        try(var workers=GaussianWorkers.open(3,System::nanoTime)){
            var p=s.render(HissSession.Mode.LIGHT,0,FLEX,List.of());
            check(p.astra()!=null&&p.astra().method()==FLEX&&p.astra().references().size()==5,"retained references");
            check(p.audio().frames()==a.frames()&&p.audio().rate()==RATE&&p.audio().channels()==2,"layout preserved");
            check(p.proof()!=null&&p.proof().changedSamples()>0&&p.proof().technicalSafe(),"real restoration render");
            check(!p.handoffEligible(),"hard refusal even if technical check passes");
            check(p.detail().contains("handoff deliberately disabled"),"explicit notice");
            check(s.checkedInputs(p.revision(),false).preview()==p,"audition authorized");
            refused(()->s.approve(p.revision(),true));
            refused(()->s.approvedForMaster(p.revision()));
            refused(()->s.checkedInputs(p.revision(),true));
            var edit=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE);
            refused(()->HissMasterHandoff.run(s,p.revision(),edit,(n,m)->{}));
            try(var files=HissAuditionFiles.prepare(dir,s,p.revision(),24)){
                check(files.original.length()>44&&files.restored.length()>44&&files.residual.length()>44,"A/B/residual available");
            }
            check(hash.equals(PcmFingerprint.sha256(a)),"source unchanged");
            s.reset();
            refused(()->s.checkedInputs(p.revision(),false));
            var off=s.render(HissSession.Mode.OFF,0);
            s.approve(off.revision());check(s.approvedForMaster(off.revision())==a,"normal bypass still works");
        }finally{s.close();dir.delete();}
    }
    public static void main(String[] args)throws Exception{
        var t=new AstraFlexibleTrialTest();
        t.durationAndFormatBoundaries();System.out.println("PASS duration, format, old gate, Off, Custom, Adaptive");
        t.renderAuditionAndRejectHandoffEvenWithAcknowledgement();System.out.println("PASS actual render, A/B/residual, refused authorization and mastering, original hash, stale revision, normal bypass");
    }
}
