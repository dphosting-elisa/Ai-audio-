package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
public class AudioEngineTest {
    private AudioEngine.Audio tone(double amp){float[] x=new float[48000*2];for(int i=0;i<48000;i++)x[2*i]=x[2*i+1]=(float)(amp*Math.sin(2*Math.PI*1000*i/48000));return new AudioEngine.Audio(x,48000,2);}
    @Test public void wavRoundTrip24() throws Exception {var a=tone(.3);File f=File.createTempFile("studio","wav");try{try(var o=new FileOutputStream(f)){AudioEngine.writeWav(o,a,24,1,false);}var b=AudioEngine.readWav(f);assertEquals(a.rate(),b.rate());assertEquals(a.channels(),b.channels());assertArrayEquals(a.pcm(),b.pcm(),1.3e-7f);}finally{f.delete();}}
    @Test public void loudnessStereoTone() throws Exception {var m=AudioEngine.analyse(tone(.1));assertEquals(-20.0,m.lufs(),.25);assertEquals(-20,m.samplePeak(),.001);assertEquals(1,m.correlation(),.001);}
    @Test public void ceilingAndOriginalIntegrity() throws Exception {var a=tone(.95);float[] copy=a.pcm().clone();var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,12,1,-14,-1,"Auto Master");var r=AudioEngine.render(a,e);assertTrue(r.after().estimatedPeak()<=-1);assertArrayEquals(copy,a.pcm(),0);assertEquals(0,r.after().clips());}
    @Test public void trimAndFade() throws Exception {var a=tone(.2);var e=new AudioEngine.Edit(100,10000,.01,.01,0,0,0,0,-14,-1,"Manual");var r=AudioEngine.render(a,e);assertEquals(9900,r.audio().frames());assertEquals(0,r.audio().pcm()[0],0);assertEquals(0,r.audio().pcm()[r.audio().pcm().length-1],0);}
    @Test public void silenceStable() throws Exception {var a=new AudioEngine.Audio(new float[48000],48000,1);var r=AudioEngine.render(a,AudioEngine.Edit.initial(a));assertEquals(-300,r.after().lufs(),0);assertEquals(0,r.after().clips());}
    @Test public void oddMonoDataPadding() throws Exception {var a=new AudioEngine.Audio(new float[]{.2f},44100,1);File f=File.createTempFile("odd","wav");try{try(var o=new FileOutputStream(f)){AudioEngine.writeWav(o,a,24,1,false);}assertEquals(48,f.length());assertEquals(.2f,AudioEngine.readWav(f).pcm()[0],1.3e-7f);}finally{f.delete();}}
    @Test public void adaptiveMasterPreservesSourceAndCeiling() throws Exception {
        int rate=44100,n=rate*3;float[] x=new float[n*2];
        for(int i=0;i<n;i++){double t=i/(double)rate;float v=(float)(.035*Math.sin(t*2*Math.PI*1000)+.024*Math.sin(t*2*Math.PI*270)+.02*Math.sin(t*2*Math.PI*80));if(i%11025<5)v+=.85f;x[2*i]=x[2*i+1]=v;}
        var a=new AudioEngine.Audio(x,rate,2);var original=x.clone();
        var e=new AudioEngine.Edit(0,n,0,0,0,0,0,.8,-14,-1,"Auto Studio");
        java.util.ArrayList<Integer> progress=new java.util.ArrayList<>();
        var r=AudioEngine.render(a,e,(p,s)->progress.add(p));
        assertArrayEquals(original,a.pcm(),0);assertTrue(r.after().estimatedPeak()<=-1);assertEquals(0,r.after().clips());
        assertTrue(r.after().correlation()>.99);assertEquals(n,r.audio().frames());assertTrue(progress.size()>=5);
    }
    @Test public void zeroStrengthDoesNotColourQuietSource() throws Exception {
        var a=tone(.1);var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,0,-14,-1,"Auto Studio");
        var r=AudioEngine.render(a,e);assertArrayEquals(a.pcm(),r.audio().pcm(),0);assertTrue(r.report().contains("Preservation"));
    }
    @Test public void nearTargetPreservesTone() throws Exception {
        var a=tone(.2);var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,1,-14,-1,"Auto Master");
        var r=AudioEngine.render(a,e);assertTrue(r.report().contains("Preservation"));assertEquals(a.frames(),r.audio().frames());
    }
    @Test public void flacFixture() throws Exception {
        var a=tone(.3);
        File folder=new File(System.getProperty("user.dir"),"build/codec-fixtures");folder.mkdirs();
        File f=new File(folder,"studio-24.flac"),w=new File(folder,"studio-24.wav");
        try(var o=new FileOutputStream(f)){FlacWriter.write(o,a);}
        try(var o=new FileOutputStream(w)){AudioEngine.writeWav(o,a,24,1,true);}
        assertTrue(f.length()>42);
        try(var in=new RandomAccessFile(f,"r")){assertEquals(0x664c6143,in.readInt());in.seek(18);long p=in.readLong();assertEquals(48000,(int)(p>>>44));assertEquals(23,(p>>>36)&31);assertEquals(48000,p&0xfffffffffL);}
    }
    @Test public void dynamicEqZeroStrengthIsBitExact() throws Exception {
        var a=tone(.1);float[] old=a.pcm().clone();
        AdaptiveMaster.dynamicEq(a,new double[5],0);
        assertArrayEquals(old,a.pcm(),0);
    }
    @Test public void adaptiveAuditionRemainsPeakSafe() throws Exception {
        var a=tone(.2);var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Adaptive Preview");
        var r=AudioEngine.render(a,e);assertTrue(r.after().estimatedPeak()<=-1);assertTrue(r.report().contains("Adaptive trial:"));
    }
    @Test public void diagnosticsTracksKnownFrequencyAndReferenceIdentity() throws Exception {
        var a=tone(.3);var s=StudioDiagnostics.scan(a);
        assertTrue(s.bands()[4]+s.bands()[5]>.95);assertEquals(0,s.balance(),.001);
        assertArrayEquals(new double[2],StudioDiagnostics.referenceShelves(s,s),.000001);
    }
    @Test public void humRepairAttenuatesKnownTone() throws Exception {
        int rate=48000;float[] x=new float[rate*3];for(int i=0;i<x.length;i++)x[i]=(float)(.2*Math.sin(2*Math.PI*50*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);double before=AudioEngine.analyse(a).rms();StudioDiagnostics.hum(a,50,1);
        assertTrue(AudioEngine.analyse(a).rms()<before-5);
    }
    @Test public void diagnosticsSilenceIsFinite() throws Exception {
        var s=StudioDiagnostics.scan(new AudioEngine.Audio(new float[48000],48000,1));assertEquals(0,s.crest(),0);assertEquals(0,s.bandLimitedShare(),0);assertTrue(Double.isFinite(s.balance()));
    }
    @Test public void rmsSpreadIsInvariantToGain() {
        double[] source={-15,-23.4,-66.4,-300};
        double[] boosted={-13.27,-21.67,-64.67,-300};
        assertEquals(8.4,StudioDiagnostics.spread(source),.000001);
        assertEquals(StudioDiagnostics.spread(source),StudioDiagnostics.spread(boosted),.000001);
        assertEquals(0,StudioDiagnostics.spread(new double[]{-300,-300}),0);
    }
    @Test public void rmsSpreadMatchesActualGainScaledAudio() throws Exception {
        int rate=8000;float[] x=new float[rate*9];
        for(int i=0;i<x.length;i++){double level=i<rate*3?.1:i<rate*6?.04:.0005;x[i]=(float)(level*Math.sin(2*Math.PI*1000*i/rate));}
        var a=new AudioEngine.Audio(x,rate,1);var s=StudioDiagnostics.scan(a);
        for(int i=0;i<x.length;i++)x[i]*=1.22f;
        var boosted=StudioDiagnostics.scan(a);
        assertEquals(StudioDiagnostics.spread(s.sections()),StudioDiagnostics.spread(boosted.sections()),.0001);
    }
    @Test public void qualitySignatureRejectsIsolatedTone() throws Exception {
        var a=tone(.3);var s=QualityIntelligence.signature(a);assertEquals(0,QualityIntelligence.plan(s,1).bands().length);
    }
    @Test public void qualityPlanTargetsPersistentExcessOnly(){
        int n=QualityIntelligence.CENTERS.length;double[] a=new double[n],e=new double[n],p=new double[n];e[7]=10;p[7]=.75;e[9]=12;p[9]=.20;
        var s=new QualityIntelligence.Signature(a,e,p,0,0,12,40,true);var plan=QualityIntelligence.plan(s,1);
        assertArrayEquals(new int[]{7},plan.bands());assertTrue(plan.cuts()[0]<0);assertTrue(plan.cuts()[0]>=-1.5);
        double baseline=QualityIntelligence.residual(plan,s);e=e.clone();e[7]=6;
        assertTrue(QualityIntelligence.residual(plan,new QualityIntelligence.Signature(a,e,p,0,0,12,40,true))<baseline);
    }
    @Test public void translationDetectsAntiphaseAndGainInvariance() throws Exception {
        int rate=48000;float[] x=new float[rate*2];for(int i=0;i<rate;i++){float v=(float)(.1*Math.sin(2*Math.PI*1000*i/rate));x[2*i]=v;x[2*i+1]=-v;}
        var a=new AudioEngine.Audio(x,rate,2);var s=QualityIntelligence.translation(a);
        assertTrue(s.monoLoss()<-60);assertTrue(s.phoneShare()>.7);
        for(int i=0;i<x.length;i++)x[i]*=1.5f;
        var b=QualityIntelligence.translation(a);assertEquals(s.phoneShare(),b.phoneShare(),.00001);assertEquals(s.transientIndex(),b.transientIndex(),.00001);
    }
    @Test public void rumbleFilterAttenuatesSubsonicTone() throws Exception {
        int rate=48000;float[] x=new float[rate*2];for(int i=0;i<x.length;i++)x[i]=(float)(.1*Math.sin(2*Math.PI*10*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);double before=AudioEngine.analyse(a).rms();QualityIntelligence.rumble(a,1);
        assertTrue(AudioEngine.analyse(a).rms()<before-10);
    }
    @Test public void clarityPreviewIsPeakSafe() throws Exception {
        var a=tone(.2);var old=a.pcm().clone();var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Clarity Preview");
        var r=AudioEngine.render(a,e);assertTrue(r.after().estimatedPeak()<=-1);assertArrayEquals(old,a.pcm(),0);
    }
    @Test public void naturalMasterSkipsAdaptiveTrial() throws Exception {
        var a=tone(.2);var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Natural Master");
        var r=AudioEngine.render(a,e);assertTrue(r.report().contains("Preservation"));assertFalse(r.report().contains("Adaptive trial:"));
    }
    @Test public void studioAlternateRetainsBothSafeCandidates() throws Exception {
        var a=tone(.2);var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Adaptive Preview");
        var r=AudioEngine.renderForStudio(a,e,(p,s)->{},AudioEngine.analyse(a));
        assertTrue(r.after().estimatedPeak()<=-1);assertNotNull(r.alternate());assertTrue(r.alternateMetrics().estimatedPeak()<=-1);
        assertNotSame(r.audio().pcm(),r.alternate().pcm());
    }
    @Test public void noiseRepairSkipsConstantTone() throws Exception {
        var a=tone(.2);float[] old=a.pcm().clone();assertFalse(NoiseRepair.process(a,1).applied());assertArrayEquals(old,a.pcm(),0);
    }
    @Test public void noiseRepairBoundedAndFinite() throws Exception {
        int rate=16000;float[] x=new float[rate*8];java.util.Random random=new java.util.Random(18);
        for(int i=0;i<x.length;i++)x[i]=(float)(.001*random.nextGaussian()+(i>rate*2&&i<rate*6?.2*Math.sin(2*Math.PI*700*i/rate):0));
        var a=new AudioEngine.Audio(x,rate,1);var result=NoiseRepair.process(a,1);assertTrue(result.applied());assertTrue(result.maxCut()<=4.00001);
        for(float v:x)assertTrue(Float.isFinite(v));assertEquals(rate*8,a.frames());
    }
    @Test public void monoMonitorCancelsAntiphase() throws Exception {
        var a=tone(.2);for(int i=1;i<a.pcm().length;i+=2)a.pcm()[i]=-a.pcm()[i];MonitorAudio.apply(a,"Mono");for(float v:a.pcm())assertEquals(0,v,0);
    }
    @Test public void creativeZeroStrengthExact() throws Exception {
        var a=tone(.2);var original=a.pcm().clone();CreativeTone.apply(a,"Creative Depth",0,1);assertArrayEquals(original,a.pcm(),0);
    }
    @Test public void creativeDepthIsBoundedAndSafe() throws Exception {
        var a=tone(.2);var copy=a.pcm().clone();var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,1,-14,-1,"Creative Depth");var r=AudioEngine.render(a,e);
        assertTrue(r.after().estimatedPeak()<=-1);assertArrayEquals(copy,a.pcm(),0);assertTrue(r.report().contains("Creative/section processing"));
    }
    @Test public void manualBellAttenuatesTarget() throws Exception {
        var a=tone(.2);var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,0,-14,-1,"Manual",1000,-4,1);var r=AudioEngine.render(a,e);
        assertEquals(-4,r.after().rms()-r.before().rms(),.15);
    }
    @Test public void sectionAdaptationIsBounded() throws Exception {
        int rate=16000;float[] x=new float[rate*6];for(int i=0;i<x.length;i++)x[i]=(float)(.08*Math.sin(2*Math.PI*1800*i/rate)+(i>=rate*2&&i<rate*3?.12:.004)*Math.sin(2*Math.PI*300*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);var o=CreativeTone.apply(a,"Section Master",1,1);assertTrue(o.localCut()>=0&&o.localCut()<=1.80001);assertTrue(o.activeBlocks()>0);for(float v:x)assertTrue(Float.isFinite(v));
    }
    @Test public void manualBellInvalidRejected() throws Exception {
        var a=tone(.2);var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,0,-14,-1,"Manual",1000,9,1);
        try{AudioEngine.render(a,e);fail("Invalid EQ accepted");}catch(IOException expected){}
    }
    @Test public void producerDoesNotInferProfileFromSingleTone() throws Exception {
        var a=tone(.2);var s=QualityIntelligence.signature(a);assertEquals("None",ProducerTone.choose(s,1,2).mode());
    }
    @Test public void producerChoosesClarityFromBroadbandEvidence(){
        double[] a=new double[19];a[2]=.06;a[3]=.10;a[4]=.10;a[5]=.06;a[6]=.03;a[11]=.04;a[12]=.04;a[13]=.03;a[15]=.02;a[16]=.02;
        var s=new QualityIntelligence.Signature(a,new double[19],new double[19],0,0,10,50,true);
        assertEquals("Creative Clarity",ProducerTone.choose(s,.7,2).mode());
    }
    @Test public void producerRenderIsPeakSafe() throws Exception {
        var a=tone(.3);float[] original=a.pcm().clone();var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Auto Producer");var r=AudioEngine.render(a,e);
        assertTrue(r.after().estimatedPeak()<=-1);assertTrue(r.report().contains("Producer suggestion"));assertArrayEquals(original,a.pcm(),0);
    }
    @Test public void presenceFocusPreservesCenterAndBoundsSideCut() throws Exception {
        int rate=16000;float[] x=new float[rate*4*2];
        for(int i=0;i<rate*4;i++){double m=.12*Math.sin(2*Math.PI*2200*i/rate),s=.12*Math.sin(2*Math.PI*2100*i/rate);x[2*i]=(float)(m+s);x[2*i+1]=(float)(m-s);}
        var a=new AudioEngine.Audio(x,rate,2);float[] old=x.clone();var f=ProducerTone.focus(a,1,.6);
        assertTrue(f.blocks()>0);assertTrue(f.maximum()>0&&f.maximum()<=1.50001);
        for(int i=0;i<x.length;i+=2)assertEquals(old[i]+old[i+1],x[i]+x[i+1],1e-7);
    }
    @Test public void threeBellsCascadeAndPreserveOriginal() throws Exception {
        var a=tone(.2);var old=a.pcm().clone();var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,0,-14,-1,"Manual",1000,-2,1,1000,-2,1,1000,-2,1);var r=AudioEngine.render(a,e);
        assertEquals(-6,r.after().rms()-r.before().rms(),.2);assertArrayEquals(old,a.pcm(),0);
    }
    @Test public void independentPeakDetectsIntersampleOvershoot() throws Exception {
        int rate=48000;float[] x=new float[rate];for(int i=0;i<x.length;i++)x[i]=(float)(.8*Math.sin(Math.PI*i/2+Math.PI/4));
        var a=new AudioEngine.Audio(x,rate,1);double p=ExportGuard.peak(a);
        assertTrue(p>AudioEngine.analyse(a,false).samplePeak()+2);assertTrue(p<0);
    }
    @Test public void exportGuardRejectsUnsafePeak() throws Exception {
        try{ExportGuard.verify(tone(.99),-1);fail("Unsafe peak accepted");}catch(IOException expected){}
        assertTrue(ExportGuard.verify(tone(.2),-1)<-1);
    }
    @Test public void isolatedClickRepairPreservesSmoothAudio() throws Exception {
        int rate=48000;float[] x=new float[rate];for(int i=0;i<x.length;i++)x[i]=(float)(.02*Math.sin(2*Math.PI*300*i/rate));float[] expected=x.clone();x[2000]=.8f;
        var a=new AudioEngine.Audio(x,rate,1);assertEquals(1,ClickRepair.apply(a,1));assertArrayEquals(expected,x,1e-4f);
    }
    @Test public void compressedFlacSmallerForTone() throws Exception {
        var a=tone(.3);ByteArrayOutputStream out=new ByteArrayOutputStream();FlacWriter.write(out,a);
        assertTrue(out.size()<a.pcm().length*3*.9);
    }
    @Test public void variedFlacFixtures() throws Exception {
        File folder=new File(System.getProperty("user.dir"),"build/codec-fixtures");folder.mkdirs();
        for(int rate:new int[]{44100,48000,96000})for(int ch:new int[]{1,2}){
            int frames=rate==44100&&ch==2?4096*130+37:rate+73;
            float[] x=new float[frames*ch];java.util.Random random=new java.util.Random(rate+ch);
            for(int i=0;i<frames;i++)for(int c=0;c<ch;c++){double v=i<frames/3?.25*Math.sin(i*2*Math.PI*(330+c*120)/rate):i<frames*2/3?.8*(random.nextDouble()*2-1):.0001*random.nextGaussian();x[i*ch+c]=(float)v;}
            var a=new AudioEngine.Audio(x,rate,ch);String name="varied-"+rate+"-"+ch;
            try(var o=new FileOutputStream(new File(folder,name+".flac"))){FlacWriter.write(o,a);}
            try(var o=new FileOutputStream(new File(folder,name+".wav"))){AudioEngine.writeWav(o,a,24,1,true);}
        }
    }
    @Test public void flacFrameHeaderUsesExplicitRateAndStandardBlockCode() throws Exception {
        var a=tone(.3);ByteArrayOutputStream out=new ByteArrayOutputStream();FlacWriter.write(out,a);byte[] b=out.toByteArray();
        assertEquals(0xff,b[42]&255);assertEquals(0xf8,b[43]&255);
        assertEquals(0xca,b[44]&255);assertEquals(0x1c,b[45]&255);
        assertEquals(9,FlacWriter.rateCode(44100));assertEquals(11,FlacWriter.rateCode(96000));assertEquals(12,FlacWriter.rateCode(64000));assertEquals(13,FlacWriter.rateCode(12345));assertEquals(14,FlacWriter.rateCode(123450));
        assertEquals(6,FlacWriter.blockCode(37));assertEquals(7,FlacWriter.blockCode(1000));
    }
    @Test public void fileFlacMetadataAndCompatibilityFixtures() throws Exception {
        File folder=new File(System.getProperty("user.dir"),"build/codec-fixtures");folder.mkdirs();
        int rate=48000,frames=1024*150+5;float[] x=new float[frames*2];java.util.Random rng=new java.util.Random(100);
        for(int i=0;i<x.length;i++)x[i]=(float)(.2*Math.sin(i*Math.PI*2*800/(rate*2))+.03*rng.nextGaussian());
        var a=new AudioEngine.Audio(x,rate,2);
        for(boolean compatible:new boolean[]{false,true}){
            String name=compatible?"compatible-file":"compressed-file";
            File flac=new File(folder,name+".flac");FlacWriter.writeFile(flac,a,compatible);
            try(var o=new FileOutputStream(new File(folder,name+".wav"))){AudioEngine.writeWav(o,a,24,1,true);}
            try(var in=new RandomAccessFile(flac,"r")){in.seek(8);assertEquals(compatible?1024:4096,in.readUnsignedShort());assertEquals(compatible?1024:4096,in.readUnsignedShort());
                int min=(in.readUnsignedByte()<<16)|(in.readUnsignedByte()<<8)|in.readUnsignedByte(),max=(in.readUnsignedByte()<<16)|(in.readUnsignedByte()<<8)|in.readUnsignedByte();
                assertTrue(min>0);assertTrue(max>=min);assertTrue(max<25000);}
        }
    }
    @Test public void restorationSkipsOrdinaryTone() throws Exception {
        int rate=16000;float[] x=new float[rate*8];for(int i=0;i<x.length;i++)x[i]=(float)(.2*Math.sin(2*Math.PI*700*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);assertFalse(Restoration.assess(a).active());
    }
    @Test public void restorationFindsPersistentHumAndRumble() throws Exception {
        int rate=16000;float[] x=new float[rate*8];
        for(int i=0;i<x.length;i++){double t=i/(double)rate;x[i]=(float)(.15*Math.sin(2*Math.PI*700*t)+.055*Math.sin(2*Math.PI*50*t)+.025*Math.sin(2*Math.PI*100*t)+.06*Math.sin(2*Math.PI*7*t));}
        var a=new AudioEngine.Audio(x,rate,1);var p=Restoration.assess(a);assertEquals(50,p.humHz());assertTrue(p.rumble());
        double old=p.rumbleShare();Restoration.apply(a,p,1);assertTrue(Restoration.assess(a).rumbleShare()<old);
    }
    @Test public void restorationRenderPreservesCleanSource() throws Exception {
        var a=tone(.2);var copy=a.pcm().clone();var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,1,-14,-1,"Smart Restore");
        var r=AudioEngine.render(a,e);assertArrayEquals(copy,a.pcm(),0);assertArrayEquals(copy,r.audio().pcm(),0);assertTrue(r.report().contains("No restoration applied"));
    }
    @Test public void productionProfilesBoundedAndDistinct() throws Exception {
        var a=tone(.2);var b=new AudioEngine.Audio(a.pcm().clone(),a.rate(),a.channels());var c=new AudioEngine.Audio(a.pcm().clone(),a.rate(),a.channels());
        ProductionProfiles.apply(b,"Profile Rock",1,.8);ProductionProfiles.apply(c,"Profile Vintage",1,.8);
        assertFalse(java.util.Arrays.equals(b.pcm(),c.pcm()));assertEquals(0,ProductionProfiles.settings("Profile Pop",1,2,.2).sideDb(),0);
        var old=a.pcm().clone();ProductionProfiles.apply(a,"Profile Pop",0,.8);assertArrayEquals(old,a.pcm(),0);
    }
    @Test public void productionProfileRenderPeakSafe() throws Exception {
        var a=tone(.2);var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Profile Acoustic");
        var r=AudioEngine.render(a,e);assertTrue(r.after().estimatedPeak()<=-1);assertTrue(r.report().contains("Production profile"));
    }
    @Test public void polishZeroStrengthIsExact() throws Exception {
        var a=tone(.2);var original=a.pcm().clone();MixPolish.apply(a,"Studio Polish",0,1);assertArrayEquals(original,a.pcm(),0);
    }
    @Test public void bassFocusReducesLowSideWithoutChangingCenter() throws Exception {
        int rate=16000;float[] x=new float[rate*3*2];
        for(int i=0;i<rate*3;i++){double m=.1*Math.sin(2*Math.PI*60*i/rate),s=.1*Math.sin(2*Math.PI*65*i/rate);x[2*i]=(float)(m+s);x[2*i+1]=(float)(m-s);}
        var a=new AudioEngine.Audio(x,rate,2);float[] old=x.clone();var r=MixPolish.apply(a,"Bass Focus",1,.5);assertTrue(r.bassCut()>.2&&r.bassCut()<=2.00001);
        double source=0,out=0;for(int i=0;i<x.length;i+=2){assertEquals(old[i]+old[i+1],x[i]+x[i+1],1e-7);source+=Math.pow(old[i]-old[i+1],2);out+=Math.pow(x[i]-x[i+1],2);}assertTrue(out<source);
    }
    @Test public void harshnessControlAttenuatesStrongHighBand() throws Exception {
        int rate=48000;float[] x=new float[rate*2];for(int i=0;i<x.length;i++)x[i]=(float)(.12*Math.sin(2*Math.PI*5600*i/rate)+.025*Math.sin(2*Math.PI*1000*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);double before=AudioEngine.analyse(a).rms();var r=MixPolish.apply(a,"Harshness Control",1,1);assertTrue(r.harshCut()>.3&&r.harshCut()<=2.00001);assertTrue(AudioEngine.analyse(a).rms()<before);
    }
    @Test public void polishModesRenderSafely() throws Exception {
        var a=tone(.2);float[] old=a.pcm().clone();
        for(String mode:new String[]{"Studio Polish","Stereo Precision","Transient Detail","Dynamic Presence","Harshness Control","Bass Focus"}){
            var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,mode);var r=AudioEngine.render(a,e);
            assertTrue(r.after().estimatedPeak()<=-1);assertTrue(r.report().contains("Mix Polish"));assertArrayEquals(old,a.pcm(),0);
        }
    }
    @Test public void stereoPrecisionSkipsUpperLiftOnLowCorrelation() throws Exception {
        var a=tone(.2);var r=MixPolish.apply(a,"Stereo Precision",1,.3);assertEquals(0,r.sideChange(),0);
    }
    @Test public void deltaCancelsConstantGain() throws Exception {
        var a=tone(.2);float[] b=a.pcm().clone();for(int i=0;i<b.length;i++)b[i]*=1.5f;
        var d=DeltaMonitor.create(a,new AudioEngine.Audio(b,a.rate(),a.channels()),0);assertEquals(1.5,d.sourceGain(),1e-6);assertTrue(d.residualRms()<-120);
    }
    @Test public void deltaHonorsTrimAlignment() throws Exception {
        var a=tone(.2);float[] b=java.util.Arrays.copyOfRange(a.pcm(),200,2000);
        var d=DeltaMonitor.create(a,new AudioEngine.Audio(b,a.rate(),a.channels()),100);assertTrue(d.residualRms()<-140);
    }
    @Test public void detailModesZeroStrengthExact() throws Exception {
        var a=tone(.2);float[] old=a.pcm().clone();
        for(String mode:new String[]{"Intelligent De-Esser","Dynamic Bass","Multiband Control","Harmonic Detail"}){DetailDynamics.apply(a,mode,0);assertArrayEquals(old,a.pcm(),0);}
    }
    @Test public void detailModesRenderSafely() throws Exception {
        var a=tone(.2);float[] old=a.pcm().clone();
        for(String mode:new String[]{"Intelligent De-Esser","Dynamic Bass","Multiband Control","Harmonic Detail"}){var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,mode));assertTrue(r.after().estimatedPeak()<=-1);assertTrue(r.report().contains("Detail dynamics"));assertArrayEquals(old,a.pcm(),0);}
    }
    @Test public void deEssDetectsBriefHighBandEvents() throws Exception {
        int rate=48000;float[] x=new float[rate*3];for(int i=0;i<x.length;i++){double t=i/(double)rate;x[i]=(float)(.1*Math.sin(t*2*Math.PI*1000)+(t>1&&t<1.10?.3:0)*Math.sin(t*2*Math.PI*6800));}
        var a=new AudioEngine.Audio(x,rate,1);var r=DetailDynamics.apply(a,"Intelligent De-Esser",1);assertTrue(r.deEss()>.2&&r.deEss()<=2.20001);
    }
    @Test public void producerProSkipsNonBroadband() throws Exception {
        var a=tone(.2);var s=QualityIntelligence.signature(a);var m=AudioEngine.analyse(a);
        assertFalse(ProducerPro.choose(s,ProducerTone.choose(s,m.correlation(),a.channels()),m,a.channels()).active());
    }
    @Test public void referenceMatchIdenticalIsNeutral(){
        double[] s={.05,.1,.15,.15,.15,.15,.1,.1,.05};var a=new StudioDiagnostics.Scan(s,new double[0],0,0,0,0,0,0,0,1);
        var p=ReferenceMatch.fit(a,a,48000,48000,1);assertTrue(p.eligible());assertEquals(0,p.low(),0);assertEquals(0,p.bell2(),0);assertEquals(0,p.high(),0);
    }
    @Test public void referenceMatchBoundedAndSparseRejected(){
        double[] s={.05,.1,.15,.15,.15,.15,.1,.1,.05},r={.01,.02,.04,.08,.13,.15,.17,.2,.2};var a=new StudioDiagnostics.Scan(s,new double[0],0,0,0,0,0,0,0,1);var b=new StudioDiagnostics.Scan(r,new double[0],0,0,0,0,0,0,0,1);
        var p=ReferenceMatch.fit(a,b,48000,48000,1);assertTrue(p.eligible());assertTrue(p.high()>p.low());for(double v:new double[]{p.low(),p.bell1(),p.bell2(),p.bell3(),p.high()})assertTrue(Math.abs(v)<=1.5);
        assertFalse(ReferenceMatch.fit(a,b,8000,8000,1).eligible()&&ReferenceMatch.fit(a,b,8000,8000,0).eligible());
    }
    @Test public void sectionsSkipConstantTone() throws Exception {
        int rate=16000;float[] x=new float[rate*10];for(int i=0;i<x.length;i++)x[i]=(float)(.1*Math.sin(2*Math.PI*900*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);float[] old=x.clone();var out=SectionIntelligence.apply(a,1);assertEquals(0,out.active());assertArrayEquals(old,x,0);
    }
    @Test public void sectionsDetectSustainedLowMidExcess() throws Exception {
        int rate=16000;float[] x=new float[rate*20];for(int i=0;i<x.length;i++){double t=i/(double)rate;x[i]=(float)(.15*Math.sin(2*Math.PI*1000*t)+(t>=8&&t<14?.3:.015)*Math.sin(2*Math.PI*300*t));}
        var a=new AudioEngine.Audio(x,rate,1);var out=SectionIntelligence.apply(a,1);assertTrue(out.active()>=2);assertTrue(out.maxLow()>0&&out.maxLow()<=1.4);
    }
    @Test public void creativeEvaluationRejectsNoBenefit(){
        double[] bands=new double[19];java.util.Arrays.fill(bands,.04);var s=new QualityIntelligence.Signature(bands,new double[19],new double[19],3,3,10,80,true);var c=new ProducerTone.Choice("Creative Clarity","test",1,1);
        var m=new AudioEngine.Metrics(-14,-2,-2,-17,0,.9,0);var p=new ProducerPro.Plan("Dynamic Presence","","test");
        assertFalse(CreativeEvaluation.assess(s,s,p,c,m,m,0,0).eligible());
    }
    @Test public void v2PreservesSourceAndCeiling() throws Exception {
        var a=tone(.2);float[] old=a.pcm().clone();var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Auto Producer Pro v2"));assertTrue(r.after().estimatedPeak()<=-1);assertArrayEquals(old,a.pcm(),0);
    }
    @Test public void processorTrialsRejectUnchangedEvents(){
        double[] power={1,1,1,1,1,1,1,1},ratio={.3,.3,.3,.02,.02,.02,.02,.02};
        var s=new ProcessorTrials.Stats(1,1,1,1,1,ratio,power);boolean[] events={true,true,true,false,false,false,false,false},valid={true,true,true,true,true,true,true,true};
        var c=ProcessorTrials.compare(s,s,"Dynamic Presence",events,valid);assertFalse(c.mixUseful());assertFalse(c.deEssUseful());
    }
    @Test public void processorTrialsDistinguishTargetedFromGlobalHighCut(){
        double[] power={1,1,1,1,1,1,1,1},ratio={.3,.3,.3,.02,.02,.02,.02,.02};
        boolean[] events={true,true,true,false,false,false,false,false},valid={true,true,true,true,true,true,true,true};
        var s=new ProcessorTrials.Stats(1,1,1,1,1,ratio,power);
        var targeted=new ProcessorTrials.Stats(1,1,1,1,1,new double[]{.25,.25,.25,.02,.02,.02,.02,.02},power);
        var broad=new ProcessorTrials.Stats(1,1,1,1,1,new double[]{.25,.25,.25,.016,.016,.016,.016,.016},power);
        assertTrue(ProcessorTrials.compare(s,targeted,"",events,valid).deEssUseful());assertFalse(ProcessorTrials.compare(s,broad,"",events,valid).deEssUseful());
    }
    @Test public void processorScreeningUsesFixedExcerpts() throws Exception {
        int rate=16000;float[] x=new float[rate*12];for(int i=0;i<x.length;i++){double t=i/(double)rate;x[i]=(float)(.16*Math.sin(2*Math.PI*330*t)+.06*Math.sin(2*Math.PI*2400*t));}
        var a=new AudioEngine.Audio(x,rate,1);float[] old=x.clone();
        var s=ProcessorTrials.screen(a,new ProducerPro.Plan("Dynamic Presence","","test"),.8,1);
        assertEquals(3,s.starts().length);assertEquals(rate*4,s.length());assertEquals("Dynamic Presence",s.selected().mix());assertArrayEquals(old,x,0);
        assertFalse(ProcessorTrials.verify(s,a).mixUseful());
    }
    @Test public void producerV3SkipsNarrowband() throws Exception {
        var a=tone(.2);var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Auto Producer Pro v3"));
        assertTrue(r.report().contains("no sampled processor"));assertTrue(r.after().estimatedPeak()<=-1);
    }
    @Test public void whistleRepairRejectsPureTone() throws Exception {
        int rate=16000;float[] x=new float[rate*6];for(int i=0;i<x.length;i++)x[i]=(float)(.2*Math.sin(2*Math.PI*1800*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);float[] old=x.clone();assertFalse(WhistleRepair.apply(a,1).applied());assertArrayEquals(old,x,0);
    }
    @Test public void whistleRepairFindsStationaryLineInBroadband() throws Exception {
        int rate=16000;float[] x=new float[rate*12];java.util.Random rng=new java.util.Random(51);for(int i=0;i<x.length;i++)x[i]=(float)(.1*rng.nextGaussian()+.022*Math.sin(2*Math.PI*2100*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);double before=whistleAmplitude(x,rate,2100);var out=WhistleRepair.apply(a,1);assertTrue(out.applied());assertEquals(2100,out.frequency(),5);assertTrue(out.persistence()>=.85);assertTrue(out.maximum()<=3.4);assertTrue(whistleAmplitude(x,rate,2100)<before*.8);
    }
    private static double whistleAmplitude(float[] x,int rate,int hz){
        double re=0,im=0;for(int i=rate;i<x.length;i++){double w=2*Math.PI*hz*i/rate;re+=x[i]*Math.cos(w);im+=x[i]*Math.sin(w);}return Math.hypot(re,im);
    }
    @Test public void whistleRepairRejectsBroadbandNoise() throws Exception {
        int rate=16000;float[] x=new float[rate*12];java.util.Random rng=new java.util.Random(52);for(int i=0;i<x.length;i++)x[i]=(float)(.1*rng.nextGaussian());
        float[] old=x.clone();var a=new AudioEngine.Audio(x,rate,1);assertFalse(WhistleRepair.apply(a,1).applied());assertArrayEquals(old,x,0);
    }
    @Test public void v4RejectsUnchangedAndAcceptsTargetedBass(){
        int n=12;double[] b=new double[n],l=new double[n],h=new double[n],p=new double[n],r=new double[n],z=new double[n];boolean[] valid=new boolean[n],weak=new boolean[n],events=new boolean[n];
        for(int i=0;i<n;i++){b[i]=i<6?.04:.2;l[i]=.1;h[i]=.05;p[i]=.1;r[i]=.03;valid[i]=true;weak[i]=i<6;}
        var s=new ProducerV4.Stats(b,l,h,p,r,z,z,z);var c=new ProducerV4.Context(new int[]{0},0,s,valid,events,events,weak);
        assertFalse(ProducerV4.evaluate(c,s,"Dynamic Bass").eligible());
        double[] boost=b.clone();for(int i=0;i<6;i++)boost[i]*=1.10;
        assertTrue(ProducerV4.evaluate(c,new ProducerV4.Stats(boost,l,h,p,r,z,z,z),"Dynamic Bass").eligible());
        for(int i=6;i<n;i++)boost[i]*=1.10;
        assertFalse(ProducerV4.evaluate(c,new ProducerV4.Stats(boost,l,h,p,r,z,z,z),"Dynamic Bass").eligible());
    }
    @Test public void v4NarrowbandPreservation() throws Exception {
        var a=tone(.2);float[] old=a.pcm().clone();var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Auto Producer Pro v4"));assertTrue(r.report().contains("Preservation"));assertTrue(r.after().estimatedPeak()<=-1);assertArrayEquals(old,a.pcm(),0);
    }
    @Test public void v4TrialsKeepSourceAndBoundStrength() throws Exception {
        int rate=16000;float[] x=new float[rate*8];for(int i=0;i<x.length;i++){double t=i/(double)rate;x[i]=(float)(.16*Math.sin(2*Math.PI*330*t)+.06*Math.sin(2*Math.PI*2400*t));}
        var a=new AudioEngine.Audio(x,rate,1);float[] old=x.clone();var c=ProducerV4.context(a);
        var out=ProducerV4.trial(a,c,"Dynamic Presence",.65*.8,1);assertTrue(ProducerV4.evaluate(c,out,"Dynamic Presence").eligible());assertArrayEquals(old,x,0);
    }
    @Test public void externalMeterFixtures() throws Exception {
        File folder=new File(System.getProperty("user.dir"),"build/meter-fixtures");folder.mkdirs();
        for(int rate:new int[]{44100,48000,96000})for(int ch:new int[]{1,2}){
            float[] x=new float[rate*8*ch];
            for(int i=0;i<rate*8;i++){double t=i/(double)rate,env=t<1?0:t<3?.035:t<6?.18:.08;for(int c=0;c<ch;c++)x[i*ch+c]=(float)(env*(Math.sin(2*Math.PI*1000*t)+.3*Math.sin(2*Math.PI*311*t+c*.3)));}
            var a=new AudioEngine.Audio(x,rate,ch);String name="gated-"+rate+"-"+ch;
            File wav=new File(folder,name+".wav");try(var o=new FileOutputStream(wav)){AudioEngine.writeWav(o,a,24,1,false);}
            var m=AudioEngine.analyse(AudioEngine.readWav(wav));try(var o=new java.io.PrintWriter(new File(folder,name+".txt"))){o.printf(java.util.Locale.US,"%.6f %.6f%n",m.lufs(),m.estimatedPeak());}
        }
    }
    private ProducerV4.Stats pairStats(double presence,double side){
        int n=12;double[] b=new double[n],l=new double[n],h=new double[n],p=new double[n],r=new double[n],s=new double[n],ls=new double[n],m=new double[n];
        for(int i=0;i<n;i++){b[i]=.08;l[i]=.12;h[i]=.05;p[i]=presence;r[i]=.03;s[i]=side;ls[i]=.001;m[i]=.12;}
        return new ProducerV4.Stats(b,l,h,p,r,s,ls,m);
    }
    @Test public void v5PairRequiresMarginalBenefitForBoth(){
        boolean[] valid=new boolean[12],events=new boolean[12];java.util.Arrays.fill(valid,true);
        var base=pairStats(.06,.01);
        var c=new ProducerV4.Context(new int[]{0},0,base,valid,events,events,events);
        var a=new ProducerV4.Qualified(new ProducerV4.Choice("Dynamic Presence",.7,1,"test"),pairStats(.064,.01));
        var b=new ProducerV4.Qualified(new ProducerV4.Choice("Stereo Precision",.7,1,"test"),pairStats(.06,.011));
        assertTrue(ProducerV5.pairCheck(c,a,b,pairStats(.064,.011)).eligible());
        assertFalse(ProducerV5.pairCheck(c,a,b,pairStats(.064,.01)).eligible());
    }
    @Test public void v5RejectsRedundantProcessor(){
        boolean[] valid=new boolean[12],events=new boolean[12];java.util.Arrays.fill(valid,true);
        var base=pairStats(.06,.01);
        var c=new ProducerV4.Context(new int[]{0},0,base,valid,events,events,events);
        var a=new ProducerV4.Qualified(new ProducerV4.Choice("Dynamic Presence",.7,1,"test"),pairStats(.064,.011));
        var b=new ProducerV4.Qualified(new ProducerV4.Choice("Stereo Precision",.7,1,"test"),pairStats(.064,.011));
        var result=ProducerV5.pairCheck(c,a,b,pairStats(.064,.011));
        assertTrue(result.totalFirst().eligible());assertTrue(result.totalSecond().eligible());assertFalse(result.eligible());
    }
    @Test public void v5CompatibilityLimits(){
        assertTrue(ProducerV5.compatible("Dynamic Presence","Stereo Precision"));
        assertFalse(ProducerV5.compatible("Dynamic Bass","Stereo Precision"));
        assertFalse(ProducerV5.compatible("Harshness Control","Intelligent De-Esser"));
        assertFalse(ProducerV5.compatible("Dynamic Presence","Dynamic Presence"));
    }
    @Test public void v5NarrowbandPreservation() throws Exception {
        var a=tone(.2);float[] old=a.pcm().clone();var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Auto Producer Pro v5"));assertTrue(r.report().contains("Preservation"));assertTrue(r.after().estimatedPeak()<=-1);assertArrayEquals(old,a.pcm(),0);
    }
    @Test public void v6SearchIncludesOrderAndStrengthAlternatives(){
        var variants=ProducerV6.variants(.7,.7);
        assertEquals(new ProducerV6.Variant(.7,.7,false),variants.get(0));
        assertTrue(variants.contains(new ProducerV6.Variant(.7,.7,true)));
        assertTrue(variants.contains(new ProducerV6.Variant(.7,1,false)));
        assertTrue(variants.contains(new ProducerV6.Variant(.4,.7,false)));
        assertTrue(variants.contains(new ProducerV6.Variant(.4,1,false)));
        for(var v:variants){assertTrue(v.first()>=.4&&v.first()<=1);assertTrue(v.second()>=.4&&v.second()<=1);}
    }
    @Test public void v6DoesNotRewardFailedPair(){
        boolean[] valid=new boolean[12],events=new boolean[12];java.util.Arrays.fill(valid,true);
        var base=pairStats(.06,.01);var c=new ProducerV4.Context(new int[]{0},0,base,valid,events,events,events);
        var a=new ProducerV4.Qualified(new ProducerV4.Choice("Dynamic Presence",.7,1,"test"),pairStats(.064,.01));
        var b=new ProducerV4.Qualified(new ProducerV4.Choice("Stereo Precision",.7,1,"test"),pairStats(.06,.011));
        var ok=ProducerV5.pairCheckFixed(c,a,b,pairStats(.064,.011));
        var fail=ProducerV5.pairCheckFixed(c,a,b,pairStats(.064,.01));
        assertTrue(ok.eligible());assertFalse(fail.eligible());
        assertTrue(Double.isFinite(ProducerV6.pairMerit(ok,.7,.7,a.choice().mode(),b.choice().mode())));
        assertEquals(Double.NEGATIVE_INFINITY,ProducerV6.pairMerit(fail,.7,.7,a.choice().mode(),b.choice().mode()),0);
        assertTrue(ProducerV6.pairMerit(ok,.7,.7,a.choice().mode(),b.choice().mode())>ProducerV6.pairMerit(ok,1,1,a.choice().mode(),b.choice().mode()));
    }
    @Test public void v6SourceMasksRemainFixedForMarginalEvaluation(){
        boolean[] valid=new boolean[12],events=new boolean[12];java.util.Arrays.fill(valid,true);
        var anchor=pairStats(.06,.01);var changed=pairStats(.06,.0004);var out=pairStats(.06,.00044);
        var c=new ProducerV4.Context(new int[]{0},0,changed,valid,events,events,events);
        assertFalse(ProducerV4.evaluate(c,out,"Stereo Precision").eligible());
        assertTrue(ProducerV4.evaluateAnchored(c,out,"Stereo Precision",anchor).eligible());
    }
    @Test public void v6NarrowbandPreservation() throws Exception {
        var a=tone(.2);float[] old=a.pcm().clone();var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Auto Producer Pro v6"));assertTrue(r.report().contains("Preservation"));assertTrue(r.after().estimatedPeak()<=-1);assertArrayEquals(old,a.pcm(),0);
    }
    @Test public void verifiedRegionsRequireTargetedImprovement(){
        double[] l={.40,.42,.10,.10,.10,.10},h={.08,.08,.08,.08,.08,.08},level={-20,-20,-20,-20,-20,-20};
        boolean[] valid={true,true,true,true,true,true},targets={true,true,false,false,false,false},none=new boolean[6];
        var src=new ExpansionEvidence.Regions(l,h,level,valid,targets,none);
        assertFalse(ExpansionEvidence.sections(src,src).pass());
        var good=new ExpansionEvidence.Regions(new double[]{.36,.38,.10,.10,.10,.10},h,level,valid,none,none);
        assertTrue(ExpansionEvidence.sections(src,good).pass());
        var bad=new ExpansionEvidence.Regions(new double[]{.36,.38,.09,.09,.09,.09},new double[]{.072,.072,.072,.072,.072,.072},level,valid,none,none);
        assertFalse(ExpansionEvidence.sections(src,bad).pass());
    }
    @Test public void verifiedResonanceRejectsNoBenefit(){
        double[] average=new double[19],excess=new double[19],persist=new double[19];java.util.Arrays.fill(average,.03);excess[8]=8;persist[8]=.7;
        var src=new QualityIntelligence.Signature(average,excess,persist,3,3,10,80,true);
        var plan=QualityIntelligence.plan(src,.8);assertEquals(1,plan.bands().length);
        assertFalse(ExpansionEvidence.resonance(plan,src).pass());
        double[] better=excess.clone();better[8]=7.6;
        assertTrue(ExpansionEvidence.resonance(plan,new QualityIntelligence.Signature(average,better,persist,3,3,10,80,true)).pass());
    }
    @Test public void referenceDistanceIsGainInvariantAndFixed(){
        double[] target={.08,.08,.08,.08,.08,.08,.08,.08,.08,.08},w={1,1,1,1,1,1,1,1,1,1};
        var ref=new ExpansionEvidence.ReferenceTarget(target,w,10);double[] source=target.clone();source[2]*=2;double before=ExpansionEvidence.distance(ref,source);
        assertTrue(before>.4);for(int i=0;i<source.length;i++)source[i]*=2;
        assertEquals(before,ExpansionEvidence.distance(ref,source),1e-8);
        source[2]*=.5;assertEquals(0,ExpansionEvidence.distance(ref,source),1e-8);
    }
    @Test public void referenceMasterRequiresLoadedReference() throws Exception {
        var a=tone(.2);try{AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Reference Master"));fail("Missing reference accepted");}catch(IOException expected){assertTrue(expected.getMessage().contains("reference"));}
    }
    @Test public void spectralStereoProtectsUpperBandsAndSource() throws Exception {
        int rate=16000;float[] x=new float[rate*5*2];
        for(int i=0;i<rate*5;i++){double t=i/(double)rate,m=.15*Math.sin(2*Math.PI*1000*t)+.07*Math.sin(2*Math.PI*3000*t)+.04*Math.sin(2*Math.PI*90*t),side=.06*Math.sin(2*Math.PI*90*t)+.02*Math.sin(2*Math.PI*2600*t);x[2*i]=(float)(m+side);x[2*i+1]=(float)(m-side);}
        var a=new AudioEngine.Audio(x,rate,2);float[] old=x.clone();var base=ExpansionEvidence.stereo(a);assertTrue(ExpansionEvidence.stereoEligible(base));
        var out=new AudioEngine.Audio(x.clone(),rate,2);assertTrue(ExpansionEvidence.stereoApply(out,.8));
        var check=ExpansionEvidence.stereoCheck(base,ExpansionEvidence.stereo(out));assertTrue(check.description(),check.pass());assertArrayEquals(old,x,0);
        for(int i=0;i<x.length;i+=2)assertEquals(x[i]+x[i+1],out.pcm()[i]+out.pcm()[i+1],3e-7);
    }
    @Test public void verifiedModesPreserveZeroStrength() throws Exception {
        var a=tone(.1);for(String mode:new String[]{"Auto Producer Pro v7","Verified Sections","Verified Resonance","Verified Restore","Spectral Stereo"}){
            var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,0,-14,-1,mode));assertArrayEquals(a.pcm(),r.audio().pcm(),0);assertTrue(r.report().contains("Expansion skipped"));
        }
    }
    @Test public void verifiedSectionsFlatRecordingRetainsFoundation() throws Exception {
        int rate=16000;float[] x=new float[rate*8];for(int i=0;i<x.length;i++)x[i]=(float)(.15*Math.sin(2*Math.PI*1000*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);float[] old=x.clone();var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Verified Sections"));
        assertTrue(r.report().contains("accepted 0 of 0"));assertTrue(r.after().estimatedPeak()<=-1);assertArrayEquals(old,x,0);
    }
    @Test public void meterPhaseAndGateFixtures() throws Exception {
        File folder=new File(System.getProperty("user.dir"),"build/meter-fixtures");folder.mkdirs();
        for(int rate:new int[]{44100,48000})for(int kind=0;kind<2;kind++){
            int frames=rate*6;float[] x=new float[frames*2];
            for(int i=0;i<frames;i++){double t=i/(double)rate;double y=kind==0?.85*Math.sin(Math.PI*.5*i+Math.PI/4):((t<1||t>=2&&t<4)?.001:.14)*Math.sin(2*Math.PI*1000*t);x[i*2]=(float)y;x[i*2+1]=(float)(kind==0?y:.7*y);}
            var a=new AudioEngine.Audio(x,rate,2);String name=(kind==0?"phase-":"quiet-gaps-")+rate;
            File wav=new File(folder,name+".wav");try(var o=new FileOutputStream(wav)){AudioEngine.writeWav(o,a,24,1,false);}
            var m=AudioEngine.analyse(AudioEngine.readWav(wav));try(var o=new java.io.PrintWriter(new File(folder,name+".txt"))){o.printf(java.util.Locale.US,"%.6f %.6f%n",m.lufs(),m.estimatedPeak());}
        }
    }
    @Test public void complementarySplitReconstructsUnity(){
        var split=new ProDynamics.Split(48000);double[] parts=new double[3];java.util.Random rng=new java.util.Random(42);
        for(int i=0;i<4000;i++){double x=rng.nextDouble()-.5;split.tick(x,parts);assertEquals(x,parts[0]+parts[1]+parts[2],1e-12);}
    }
    @Test public void complementaryBandEvidenceRejectsUnchanged(){
        int n=20;double[][] share=new double[3][n];double[] rms=new double[n];boolean[] valid=new boolean[n];boolean[][] events=new boolean[3][n];
        for(int i=0;i<n;i++){rms[i]=.05;valid[i]=true;for(int k=0;k<3;k++)share[k][i]=.2;events[0][i]=i<6;}
        var base=new ProDynamics.Bands(share,rms,valid,events,6);assertFalse(ProDynamics.verify(base,base).pass());
        double[][] changed={share[0].clone(),share[1].clone(),share[2].clone()};for(int i=0;i<6;i++)changed[0][i]*=.9;
        assertTrue(ProDynamics.verify(base,new ProDynamics.Bands(changed,rms,valid,events,6)).pass());
        for(int k=0;k<3;k++)for(int i=0;i<n;i++)changed[k][i]=share[k][i]*.9;
        assertFalse(ProDynamics.verify(base,new ProDynamics.Bands(changed,rms,valid,events,6)).pass());
    }
    @Test public void oversampledResidualBoundedAndZeroStrength() throws Exception {
        var a=tone(.4);float[] old=a.pcm().clone();
        assertFalse(OversampledHarmonics.apply(a,0).applied());assertArrayEquals(old,a.pcm(),0);
        var result=OversampledHarmonics.apply(a,.8);assertTrue(result.applied());assertTrue(result.residualDb()<-32);assertTrue(result.maxChange()<.035);
        for(int i=0;i<a.pcm().length;i+=2){assertTrue(Float.isFinite(a.pcm()[i]));assertEquals(a.pcm()[i],a.pcm()[i+1],0);}
    }
    @Test public void microImpulseRepairReducesIsolatedCandidates() throws Exception {
        float[] x=new float[16000*5];x[1000]=.4f;x[10000]=-.3f;x[30000]=.35f;x[30001]=.35f;
        var a=new AudioEngine.Audio(x,16000,1);int before=MicroRepair.count(a);assertEquals(3,before);
        var out=MicroRepair.apply(a,1);assertEquals(3,out.repaired());assertEquals(0,MicroRepair.count(a));
    }
    @Test public void microImpulseDensityGuard(){
        float[] x=new float[16000*5];for(int i=100;i<x.length-10;i+=100)x[i]=.4f;var a=new AudioEngine.Audio(x,16000,1);float[] original=x.clone();
        try{assertTrue(MicroRepair.apply(a,1).refused());assertArrayEquals(original,x,0);}catch(IOException e){throw new AssertionError(e);}
    }
    @Test public void professionalMeterHistoryStableTone() throws Exception {
        int rate=48000;float[] x=new float[rate*8*2];for(int i=0;i<x.length/2;i++)x[2*i]=x[2*i+1]=(float)(.1*Math.sin(2*Math.PI*1000*i/rate));
        var a=new AudioEngine.Audio(x,rate,2);var m=MeterHistory.measure(a);assertEquals(-20,m.maxMomentary(),.25);assertEquals(-20,m.maxShort(),.25);assertTrue(m.shortWindows()>=4);assertTrue(m.lra()<.1);
    }
    @Test public void professionalMeterShortAudioUnavailable() throws Exception {
        var a=new AudioEngine.Audio(new float[100],48000,1);var m=MeterHistory.measure(a);assertEquals(-300,m.maxMomentary(),0);assertEquals(0,m.shortWindows());
    }
    @Test public void v8DenseSourcePreservation() throws Exception {
        int rate=16000;float[] x=new float[rate*5];for(int i=0;i<x.length;i++)x[i]=(float)(.28*Math.sin(2*Math.PI*1000*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);var measured=AudioEngine.analyse(a);float[] original=x.clone();
        var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,measured.lufs(),-1,"Auto Producer Pro v8"));
        assertTrue(r.report().contains("near-target low crest"));assertTrue(r.report().contains("Independent 32-tap"));assertArrayEquals(original,x,0);assertTrue(ExportGuard.peak(r.audio())<=-1);
    }
    @Test public void importBudgetAdaptsToHeapAndDecoderCopies()throws Exception{
        long mib=1024L*1024;
        assertEquals(57_600_000,AudioEngine.sampleBudget(1024*mib,800*mib,false));
        int nativeBudget=AudioEngine.sampleBudget(512*mib,240*mib,false);
        int decoderBudget=AudioEngine.sampleBudget(512*mib,240*mib,true);
        assertTrue(nativeBudget>26_500_000);assertTrue(decoderBudget<nativeBudget);
        assertEquals(0,AudioEngine.sampleBudget(128*mib,32*mib,false));
        AudioEngine.checkImport(28_800_000,48000,2,nativeBudget);
        try{AudioEngine.checkImport(57_600_001,48000,2,57_600_000);fail("Absolute sample limit bypassed");}catch(IOException expected){assertTrue(expected.getMessage().contains("10:00"));}
        try{AudioEngine.checkImport(30_000_000,48000,2,20_000_000);fail("Memory limit bypassed");}catch(IOException expected){assertTrue(expected.getMessage().contains("memory"));}
        assertEquals("10:00 at 48000 Hz stereo",AudioEngine.durationLimit(57_600_000,48000,2));
    }
    @Test public void diskReferenceMatchesFullSpectrum()throws Exception{
        for(int rate:new int[]{44100,48000})for(int ch:new int[]{1,2}){
            float[] x=new float[rate*3*ch];
            for(int i=0;i<x.length/ch;i++){double t=i/(double)rate;for(int c=0;c<ch;c++)x[i*ch+c]=(float)((.12+.04*Math.sin(2*Math.PI*t))*(Math.sin(2*Math.PI*330*t)+.3*Math.sin(2*Math.PI*3100*t+c*.4)));}
            var a=new AudioEngine.Audio(x,rate,ch);File f=File.createTempFile("reference-spectrum",".wav");
            try{
                try(FileOutputStream out=new FileOutputStream(f)){AudioEngine.writeWav(out,a,24,1,false);}
                var full=StudioDiagnostics.scan(AudioEngine.readWav(f));var disk=ReferenceReader.wav(f);
                assertEquals(rate,disk.rate());assertEquals(a.frames(),disk.frames());assertEquals(full.fftWindows(),disk.scan().fftWindows());
                assertArrayEquals(full.bands(),disk.scan().bands(),1e-12);assertEquals(full.bandLimitedShare(),disk.scan().bandLimitedShare(),1e-12);
            }finally{f.delete();}
        }
    }
    @Test public void diskReferenceReadsBeyondOldSampleLimit()throws Exception{
        File f=File.createTempFile("reference-long",".wav");int rate=48000,ch=2,frames=rate*360;int bytes=frames*ch*2;
        try{
            try(DataOutputStream o=new DataOutputStream(new FileOutputStream(f))){o.writeBytes("RIFF");AudioEngine.le32(o,36+bytes);o.writeBytes("WAVEfmt ");AudioEngine.le32(o,16);AudioEngine.le16(o,1);AudioEngine.le16(o,ch);AudioEngine.le32(o,rate);AudioEngine.le32(o,rate*ch*2);AudioEngine.le16(o,ch*2);AudioEngine.le16(o,16);o.writeBytes("data");AudioEngine.le32(o,bytes);}
            try(RandomAccessFile out=new RandomAccessFile(f,"rw")){out.setLength(44L+bytes);}
            var result=ReferenceReader.wav(f);assertEquals(frames,result.frames());assertEquals(96,result.scan().fftWindows());assertEquals(0,result.scan().bands()[3],0);
        }finally{f.delete();}
    }
    @Test public void correctionProtectionDoesNotRequireLowCrest(){
        var e=new AudioEngine.Edit(0,100,0,0,0,0,0,.8,-14,-1,"Intelligent Correction");
        assertTrue(MasterExpansion.nearClean(new AudioEngine.Metrics(-14,-1.1,-1.05,-16.2,.0001,.85,0),e));
        assertTrue(MasterExpansion.nearClean(new AudioEngine.Metrics(-14,-3,-2.9,-10,.0001,.85,0),e));
        assertFalse(MasterExpansion.nearClean(new AudioEngine.Metrics(-15,-1.1,-1.05,-16.2,.0001,.85,0),e));
        assertFalse(MasterExpansion.nearClean(new AudioEngine.Metrics(-14,-.9,-.8,-16.2,.0001,.85,0),e));
        assertFalse(MasterExpansion.nearClean(new AudioEngine.Metrics(-14,-2,-1.8,-16.2,.002,.85,0),e));
        assertFalse(MasterExpansion.nearClean(new AudioEngine.Metrics(-14,-2,-1.8,-16.2,.0001,-.1,0),e));
    }
    @Test public void correctionProtectsDynamicNearTargetOriginal()throws Exception{
        int rate=16000;float[] x=new float[rate*8];
        for(int i=0;i<x.length;i++){double t=i/(double)rate,env=t%1<.025?.60:.08;x[i]=(float)(env*Math.sin(2*Math.PI*1000*t));}
        var a=new AudioEngine.Audio(x,rate,1);var src=AudioEngine.analyse(a);assertTrue(src.samplePeak()-src.rms()>9);
        float[] old=x.clone();var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,src.lufs(),-1,"Intelligent Correction");
        var r=AudioEngine.render(a,e);assertTrue(r.report().contains("Protected original"));assertArrayEquals(old,r.audio().pcm(),0);assertArrayEquals(old,x,0);
    }
    @Test public void preservationMasterDoesNotAddDiscretionaryCorrection()throws Exception{
        int rate=16000;float[] x=new float[rate*5];for(int i=0;i<x.length;i++)x[i]=(float)(.12*Math.sin(2*Math.PI*1000*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);float[] old=x.clone();var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Preservation Master"));
        assertTrue(r.report().contains("Explicit preservation"));assertTrue(r.report().contains("accepted 0 of 0"));assertArrayEquals(old,x,0);assertTrue(ExportGuard.peak(r.audio())<=-1);
    }
    @Test public void correctionFlatToneDoesNotInventDefect()throws Exception{
        int rate=16000;float[] x=new float[rate*8];for(int i=0;i<x.length;i++)x[i]=(float)(.10*Math.sin(2*Math.PI*1000*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);float[] old=x.clone();var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Intelligent Correction"));
        assertTrue(r.report().contains("accepted 0 of 0"));assertTrue(ExportGuard.peak(r.audio())<=-1);assertArrayEquals(old,x,0);
    }
    @Test public void nearTargetStereoIsAssessedInsteadOfBypassed()throws Exception{
        int rate=16000;float[] x=new float[rate*8*2];
        for(int i=0;i<x.length/2;i++){double t=i/(double)rate;double mid=.12*Math.sin(2*Math.PI*80*t)+.09*Math.sin(2*Math.PI*1000*t)+.06*Math.sin(2*Math.PI*2700*t);double side=.09*Math.sin(2*Math.PI*105*t);x[2*i]=(float)(mid+side);x[2*i+1]=(float)(mid-side);}
        var a=new AudioEngine.Audio(x,rate,2);var src=AudioEngine.analyse(a);float[] old=x.clone();
        assertTrue(ExpansionEvidence.stereoEligible(ExpansionEvidence.stereo(a)));
        var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,src.lufs(),-1,"Intelligent Correction");
        var r=AudioEngine.render(a,e);
        assertTrue(r.report().contains("Near-target level preserved"));assertTrue(r.report().contains("Spectral stereo trial"));
        assertTrue(Math.abs(r.after().lufs()-src.lufs())<=.15);assertArrayEquals(old,x,0);assertTrue(ExportGuard.peak(r.audio())<=-1);
        var preserve=AudioEngine.render(a,MasterExpansion.withMode(e,"Preservation Master"));assertArrayEquals(old,preserve.audio().pcm(),0);
        assertFalse(preserve.report().contains("Spectral stereo trial"));
    }
    @Test public void nearTargetStereoRequiresStrongerEvidence(){
        var a=new ExpansionEvidence.Stereo(new double[]{.2,.1,.1},new double[]{.6,.9,.9},new double[]{.2,.3,.3});
        var marginal=new ExpansionEvidence.Stereo(new double[]{.191,.1,.1},new double[]{.605,.9,.9},new double[]{.2,.3,.3});
        var stronger=new ExpansionEvidence.Stereo(new double[]{.18,.1,.1},new double[]{.64,.9,.9},new double[]{.2,.3,.3});
        assertTrue(ExpansionEvidence.stereoCheck(a,marginal).pass());assertFalse(ExpansionEvidence.stereoCheck(a,marginal,true).pass());assertTrue(ExpansionEvidence.stereoCheck(a,stronger,true).pass());
    }
    @Test public void fixedTonalMaskCannotBeEvadedByReducingPresence(){
        int n=20;double[] low=new double[n],presence=new double[n],other=new double[n],outPresence=new double[n];boolean[] valid=new boolean[n];
        java.util.Arrays.fill(low,.2);java.util.Arrays.fill(presence,.04);java.util.Arrays.fill(outPresence,.02);java.util.Arrays.fill(valid,true);
        var before=new ProducerV4.Stats(other,low,other,presence,other,other,other,other);
        var c=new ProducerV4.Context(new int[]{0},1,before,valid,valid,valid,valid);
        var anchor=new CorrectionAssessment.Tonal(c,valid,valid,n,n,7,7);
        var bad=new ProducerV4.Stats(other,low,other,outPresence,other,other,other,other);
        assertFalse(CorrectionAssessment.compare(anchor,bad).pass());assertTrue(CorrectionAssessment.compare(anchor,before).pass());
    }
    @Test public void nearTargetTrimPreservesSelectedPcmWhenNoCorrectionNeeded()throws Exception{
        int rate=16000;float[] x=new float[rate*8];
        for(int i=0;i<x.length;i++)x[i]=(float)(.13*Math.sin(2*Math.PI*1000*i/rate));
        var a=new AudioEngine.Audio(x,rate,1);int start=rate,end=rate*7;
        float[] clip=java.util.Arrays.copyOfRange(x,start,end);var metrics=AudioEngine.analyse(new AudioEngine.Audio(clip,rate,1));
        var e=new AudioEngine.Edit(start,end,0,0,0,0,0,.8,metrics.lufs(),-1,"Intelligent Correction");
        var r=AudioEngine.render(a,e);assertTrue(r.report().contains("Protected original"));assertArrayEquals(clip,r.audio().pcm(),0);
    }
    @Test public void tonalCorrectionDoesNotTreatPersistentWarmthAsDefect(){
        int n=40;double[] low=new double[n],presence=new double[n],shoulder=new double[n],energy=new double[n];
        java.util.Arrays.fill(low,.35);java.util.Arrays.fill(presence,.015);java.util.Arrays.fill(shoulder,.04);java.util.Arrays.fill(energy,.03);
        var p=TonalCorrection.plan(new TonalCorrection.Measure(low,presence,shoulder,shoulder,energy),.52,true);
        assertFalse(p.active());assertEquals(0,p.hits());
    }
    @Test public void tonalContrastRequiresSustainedExcessAndFixedControls(){
        int n=40;double[] low=new double[n],presence=new double[n],shoulder=new double[n],energy=new double[n];
        java.util.Arrays.fill(low,.12);java.util.Arrays.fill(presence,.02);java.util.Arrays.fill(shoulder,.04);java.util.Arrays.fill(energy,.03);
        for(int i=8;i<16;i++)low[i]=.38;low[30]=.38;
        var p=TonalCorrection.plan(new TonalCorrection.Measure(low,presence,shoulder,shoulder,energy),.52,true);
        assertTrue(p.active());assertEquals(8,p.hits());assertFalse(p.target()[30]);
        double[] improved=low.clone();for(int i=8;i<16;i++)improved[i]*=.9;
        assertTrue(TonalCorrection.verify(p,new TonalCorrection.Measure(improved,presence,shoulder,shoulder,energy),true).pass());
        double[] harmed=presence.clone();for(int i=8;i<16;i++)harmed[i]*=.8;
        assertFalse(TonalCorrection.verify(p,new TonalCorrection.Measure(improved,harmed,shoulder,shoulder,energy),true).pass());
        double[] leaked=improved.clone();for(int i=0;i<n;i++)if(!p.target()[i])leaked[i]*=.8;
        assertFalse(TonalCorrection.verify(p,new TonalCorrection.Measure(leaked,presence,shoulder,shoulder,energy),true).pass());
    }
    @Test public void fastTonalMeasurementsMatchOriginal()throws Exception{
        int rate=16000;float[] x=new float[rate*6*2];for(int i=0;i<x.length/2;i++){double t=i/(double)rate;x[i*2]=(float)(.12*Math.sin(2*Math.PI*330*t)+.08*Math.sin(2*Math.PI*2400*t));x[i*2+1]=(float)(.1*Math.sin(2*Math.PI*370*t)+.06*Math.sin(2*Math.PI*2200*t));}
        var a=new AudioEngine.Audio(x,rate,2);int[] starts={0,rate*2};int len=rate*4;
        var original=ProducerV4.measure(a,starts,len);var fast=ProducerV4.measureTonal(a,starts,len);
        assertArrayEquals(original.low(),fast.low(),1e-12);assertArrayEquals(original.presence(),fast.presence(),1e-12);
    }
    @Test public void diagnosticIdentityIncludesSourceAndAppliedSettings(){
        var a=new AudioEngine.Audio(new float[32000],16000,2);var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Intelligent Correction");
        String header=ReportIdentity.header("Recording 3.wav","0123456789abcdef",a,e);
        assertEquals("1.3.0-astra-performance2-trial1",ReportIdentity.VERSION);assertTrue(header.startsWith("SONICWORKS STUDIO "+ReportIdentity.VERSION+"\n"));assertTrue(header.contains("Recording 3.wav"));assertTrue(header.contains("0123456789ab"));assertTrue(header.contains("16000 Hz"));assertTrue(header.contains("strength 80%"));assertTrue(header.contains("Intelligent Correction"));
    }
    @Test public void priorObjectiveRechecksFrozenTargets()throws Exception{
        int n=40;double[] low=new double[n],presence=new double[n],shoulder=new double[n],energy=new double[n];
        java.util.Arrays.fill(low,.12);java.util.Arrays.fill(presence,.02);java.util.Arrays.fill(shoulder,.04);java.util.Arrays.fill(energy,.03);
        for(int i=8;i<16;i++)low[i]=.38;
        var plan=TonalCorrection.plan(new TonalCorrection.Measure(low,presence,shoulder,shoulder,energy),.52,true);
        assertTrue(plan.active());
        double[] corrected=low.clone();for(int i=8;i<16;i++)corrected[i]*=.90;
        var good=new TonalCorrection.Measure(corrected,presence,shoulder,shoulder,energy);
        var undone=new TonalCorrection.Measure(low,presence,shoulder,shoulder,energy);
        var prior=new MasterExpansion.PriorObjective("Tonal correction",(a,sig)->TonalCorrection.verify(plan,a.pcm()[0]>0?good:undone,true));
        var pass=MasterExpansion.recheck(prior,new AudioEngine.Audio(new float[]{1},16000,1),null);
        var fail=MasterExpansion.recheck(prior,new AudioEngine.Audio(new float[]{0},16000,1),null);
        assertTrue(pass.pass());assertFalse(fail.pass());assertTrue(fail.description().contains("Cumulative re-verification"));
    }
    @Test public void restorationAdvisoryFindsPersistentSyntheticHarmonicLine()throws Exception{
        int rate=16000;float[] pcm=new float[rate*8];
        for(int i=0;i<pcm.length;i++){double t=i/(double)rate;pcm[i]=(float)(.12*Math.sin(2*Math.PI*50*t)+.05*Math.sin(2*Math.PI*100*t)+.12*Math.sin(2*Math.PI*1373*t));}
        var a=new AudioEngine.Audio(pcm,rate,1);float[] copy=pcm.clone();
        var r=RestorationAudit.measure(a,0,a.frames(),AudioEngine.analyse(a));assertEquals(50,r.humHz());assertTrue(r.support()>=.83);assertArrayEquals(copy,pcm,0);
        for(int i=0;i<pcm.length;i++)pcm[i]=(float)(.12*Math.sin(2*Math.PI*1373*i/rate));
        var clean=RestorationAudit.measure(a,0,a.frames(),AudioEngine.analyse(a));assertEquals(0,clean.humHz());
    }
    @Test public void restorationAuditDetectsSampledFlattenedPeak()throws Exception{
        int rate=16000;float[] pcm=new float[rate*6];for(int i=0;i<pcm.length;i++){double x=.8*Math.sin(2*Math.PI*1000*i/rate);pcm[i]=(float)Math.max(-.4,Math.min(.4,x));}
        var a=new AudioEngine.Audio(pcm,rate,1);var metrics=AudioEngine.analyse(a);assertEquals(0,metrics.clips());
        assertTrue(RestorationAudit.measure(a,0,a.frames(),metrics).plateauRuns()>0);
    }
    @Test public void tonalVerificationFastPathMatchesFullMeasurement()throws Exception{
        int rate=16000;float[] x=new float[rate*5*2];for(int i=0;i<x.length/2;i++){double t=i/(double)rate;x[i*2]=(float)(.12*Math.sin(2*Math.PI*330*t)+.08*Math.sin(2*Math.PI*2400*t));x[i*2+1]=(float)(.10*Math.sin(2*Math.PI*370*t)+.06*Math.sin(2*Math.PI*2200*t));}
        var a=new AudioEngine.Audio(x,rate,2);var full=TonalCorrection.measure(a);var fast=TonalCorrection.measureForVerification(a);
        assertArrayEquals(full.low(),fast.low(),0);assertArrayEquals(full.presence(),fast.presence(),0);assertArrayEquals(full.energy(),fast.energy(),0);
    }
    @Test public void multibandOptimisedEnvelopeMatchesPreviousPcm()throws Exception{
        int rate=16000,ch=2,frames=rate*4,block=rate/20,n=frames/block;float[] x=new float[frames*ch];for(int i=0;i<x.length;i++)x[i]=(float)(.15*Math.sin(2*Math.PI*87*i/rate)+.04*Math.sin(2*Math.PI*1600*i/rate));
        boolean[] valid=new boolean[n];java.util.Arrays.fill(valid,true);boolean[][] events=new boolean[3][n];for(int i=5;i<18;i++)events[0][i]=true;for(int i=23;i<34;i++)events[2][i]=true;
        var bands=new ProDynamics.Bands(new double[3][n],new double[n],valid,events,24);
        var a=new AudioEngine.Audio(x.clone(),rate,ch);var b=new AudioEngine.Audio(x.clone(),rate,ch);
        double strength=.52;var result=ProDynamics.apply(a,bands,strength);double[] goal=new double[3],g=new double[3],max=new double[3],part=new double[3];double attack=1-Math.exp(-1.0/(rate*.018)),release=1-Math.exp(-1.0/(rate*.085));
        ProDynamics.Split[] f={new ProDynamics.Split(rate),new ProDynamics.Split(rate)};
        for(int i=0;i<frames;i++){int idx=i/block;if(i%block==0)for(int k=0;k<3;k++)goal[k]=events[k][idx]?AudioEngine.amp(-1.2*strength)-1:0;
            for(int k=0;k<3;k++){g[k]+=(Math.abs(goal[k])>Math.abs(g[k])?attack:release)*(goal[k]-g[k]);max[k]=Math.max(max[k],-AudioEngine.db(1+g[k]));}
            for(int c=0;c<ch;c++){int j=i*ch+c;double v=b.pcm()[j];f[c].tick(v,part);b.pcm()[j]=(float)(v+part[0]*g[0]+part[1]*g[1]+part[2]*g[2]);}}
        assertArrayEquals(b.pcm(),a.pcm(),0);assertArrayEquals(max,result.maxCut(),1e-12);
    }
    private static double exhaustivePeak(AudioEngine.Audio a,int taps){
        int left=taps/2-1;double[][] k=new double[3][taps];double peak=0;
        for(float x:a.pcm())peak=Math.max(peak,Math.abs(x));
        for(int p=0;p<3;p++){double norm=0;for(int t=0;t<taps;t++){double x=t-left-(p+1)*.25,w=taps==16?.5+.5*Math.cos(Math.PI*x/8):.42+.5*Math.cos(Math.PI*x/16)+.08*Math.cos(2*Math.PI*x/16);k[p][t]=Math.sin(Math.PI*x)/(Math.PI*x)*w;norm+=k[p][t];}for(int t=0;t<taps;t++)k[p][t]/=norm;}
        for(int i=0;i<a.frames();i++)for(int c=0;c<a.channels();c++)for(int p=0;p<3;p++){
            double v=0;for(int t=0;t<taps;t++){int j=i+t-left;if(j>=0&&j<a.frames())v+=a.pcm()[j*a.channels()+c]*k[p][t];}
            peak=Math.max(peak,Math.abs(v));
        }return peak;
    }
    @Test public void boundedPeakSearchMatchesExhaustiveIndependentKernels()throws Exception{
        var rand=new java.util.Random(251);
        for(int ch:new int[]{1,2})for(int n:new int[]{1,2,15,31,32,33,65,257,4097})for(int type=0;type<4;type++){
            float[] x=new float[n*ch];for(int i=0;i<n;i++)for(int c=0;c<ch;c++){double v=switch(type){case 0->rand.nextDouble()*1.5-.75;case 1->.83*Math.sin(Math.PI*i/2+.785+c*.4);case 2->i%32==31?.95:i%32==0?-.79:0;default->.12*Math.sin(.15*i+c);};x[i*ch+c]=(float)v;}
            var a=new AudioEngine.Audio(x,48000,ch);double sample=PeakSearch.samplePeak(a);
            assertEquals(exhaustivePeak(a,16),AudioEngine.estimatedPeak(a,sample),1e-12);
            double p32=AudioEngine.db(exhaustivePeak(a,32));assertEquals(p32,ExportGuard.peak(a),1e-10);
            assertTrue(ExportGuard.within(a,p32+.001));if(p32>-299)assertFalse(ExportGuard.within(a,p32-.001));
        }
    }
    @Test public void peakCeilingProofRejectsNonfinitePcm()throws Exception{
        var a=new AudioEngine.Audio(new float[]{.1f,Float.NaN},16000,1);
        try{ExportGuard.within(a,-1);fail("Expected nonfinite PCM rejection");}catch(java.io.IOException expected){}
    }
    @Test public void auditoryCompetitionIsAdvisoryAndFrequencyDependent(){
        double[] energy=new double[QualityIntelligence.CENTERS.length];energy[5]=.2;
        var solo=AuditoryProfile.assess(energy);assertEquals(1,solo.count());
        energy[6]=.2;var neighbor=AuditoryProfile.assess(energy);assertEquals(2,neighbor.count());assertTrue(neighbor.p90()>solo.p90());
        assertTrue(neighbor.describe().contains("no calibrated masking threshold"));
    }
    @Test public void lowerTonalTrialUsesIdenticalFrozenTargets(){
        int n=40;double[] low=new double[n],presence=new double[n],shoulder=new double[n],energy=new double[n];
        java.util.Arrays.fill(low,.12);java.util.Arrays.fill(presence,.02);java.util.Arrays.fill(shoulder,.04);java.util.Arrays.fill(energy,.03);for(int i=8;i<16;i++)low[i]=.38;
        var p=TonalCorrection.plan(new TonalCorrection.Measure(low,presence,shoulder,shoulder,energy),.52,true);assertTrue(p.active());
        var lower=TonalCorrection.lower(p,.65);assertSame(p.target(),lower.target());assertSame(p.source(),lower.source());assertEquals(p.maxCut()*.65,lower.maxCut(),0);
    }
    private static AdaptiveSpectral.Measure spectralFixture(int band,boolean localized,boolean transientOnly,boolean isolated){
        int n=40,bands=AdaptiveSpectral.F.length;double[][][] s=new double[n][3][bands];double[][] e=new double[n][3],c=new double[n][3],line=new double[n][3];
        for(int r=0;r<n;r++)for(int w=0;w<3;w++){
            java.util.Arrays.fill(s[r][w],.02);s[r][w][band]=.05;s[r][w][9]=.06;s[r][w][12]=.06;e[r][w]=.025;c[r][w]=10;line[r][w]=.15;
            if((!localized||r>=8&&r<16)&&(!transientOnly||w==1)){s[r][w][band]=.22;if(isolated)line[r][w]=.8;}
        }
        return new AdaptiveSpectral.Measure(s,e,c,line);
    }
    @Test public void adaptiveSpectralSelectsFrequencyAndSustainedRegions(){
        for(int band:new int[]{6,15}){
            var p=AdaptiveSpectral.plan(spectralFixture(band,true,false,false),.52,true);
            assertTrue(p.active());assertEquals(band,p.band());assertEquals(8,p.hits());assertEquals(32,p.controls());assertTrue(p.targets()[8]);assertFalse(p.targets()[7]);
        }
    }
    @Test public void adaptiveSpectralRejectsGlobalWarmthTransientAndIsolatedLine(){
        assertFalse(AdaptiveSpectral.plan(spectralFixture(6,false,false,false),.52,false).active());
        assertFalse(AdaptiveSpectral.plan(spectralFixture(6,true,true,false),.52,false).active());
        assertFalse(AdaptiveSpectral.plan(spectralFixture(6,true,false,true),.52,false).active());
    }
    @Test public void adaptiveSpectralFrozenVerificationRejectsDetailDamage(){
        var src=spectralFixture(6,true,false,false);var p=AdaptiveSpectral.plan(src,.52,true);assertTrue(p.active());
        var good=spectralFixture(6,true,false,false);
        for(int r=8;r<16;r++)for(int w=0;w<3;w++)good.share()[r][w][6]*=.9;
        assertTrue(AdaptiveSpectral.verify(p,good,true).pass());
        for(int r=8;r<16;r++)for(int w=0;w<3;w++){good.share()[r][w][9]*=.5;good.share()[r][w][12]*=.5;}
        assertFalse(AdaptiveSpectral.verify(p,good,true).pass());
    }
    @Test public void adaptiveSpectralAppliesOnlyTargetedLinkedCut()throws Exception{
        int rate=16000,frames=rate*20;float[] x=new float[frames*2];
        for(int i=0;i<frames;i++){double t=i/(double)rate;float v=(float)(.12*Math.sin(2*Math.PI*500*t)+.06*Math.sin(2*Math.PI*1000*t)+.05*Math.sin(2*Math.PI*2400*t));x[i*2]=x[i*2+1]=v;}
        var a=new AudioEngine.Audio(x.clone(),rate,2);var p=AdaptiveSpectral.plan(spectralFixture(6,true,false,false),.52,false);
        assertTrue(p.active());AdaptiveSpectral.apply(a,p);
        for(int i=0;i<rate*3*2;i++)assertEquals(x[i],a.pcm()[i],0);
        double before=0,after=0;for(int i=rate*5*2;i<rate*7*2;i++){before+=x[i]*x[i];after+=a.pcm()[i]*a.pcm()[i];}
        assertTrue(after<before);for(int i=0;i<frames;i++)assertEquals(a.pcm()[2*i],a.pcm()[2*i+1],0);
        var measured=AdaptiveSpectral.measure(a);assertEquals(40,measured.share().length);assertEquals(3,measured.share()[0].length);
    }
    @Test public void correctionTimelineMergesContiguousTargetsAndClampsEnd(){
        var r=CorrectionTimeline.regions("Spectral 630 Hz",new boolean[]{false,true,true,false,true,true},8000,44000);
        assertEquals(2,r.size());assertEquals(8000,r.get(0).startFrame());assertEquals(24000,r.get(0).endFrame());assertEquals(44000,r.get(1).endFrame());
        assertTrue(r.get(0).label(16000,16000).contains("00:01.50–00:02.50"));
        assertArrayEquals(new boolean[]{true,true,false},CorrectionTimeline.union(new boolean[][]{{true,false,false},{false,true,false}}));
    }
    @Test public void resultTimelineIsImmutableAndLegacyConstructorsRemain(){
        var a=new AudioEngine.Audio(new float[16000],16000,1);
        var regions=new java.util.ArrayList<CorrectionTimeline.Region>();regions.add(new CorrectionTimeline.Region("Test",0,8000));
        var r=new AudioEngine.Result(a,null,null,"report",null,null,null,regions);regions.clear();assertEquals(1,r.timeline().size());
        assertTrue(new AudioEngine.Result(a,null,null,"legacy").timeline().isEmpty());
        try{r.timeline().clear();fail("Expected immutable timeline");}catch(UnsupportedOperationException expected){}
    }
    @Test public void rankedSpectralKeepsOriginalWinnerAndFrozenMasks(){
        var m=spectralFixture(6,true,false,false);
        var rank=AdaptiveSpectral.ranked(m,.52,true);
        assertFalse(rank.isEmpty());assertEquals(AdaptiveSpectral.plan(m,.52,true).band(),rank.get(0).band());
        assertSame(m,rank.get(0).source());assertEquals(8,rank.get(0).hits());
        assertTrue(AdaptiveSpectral.ranked(spectralFixture(6,false,false,false),.52,true).isEmpty());
    }
    private static HighFrequencyCorrection.Measure highFixture(boolean events,boolean transients){
        int n=200;double[][] share=new double[4][n];double[] energy=new double[n],crest=new double[n],rise=new double[n],edge=new double[n];
        for(int i=0;i<n;i++){energy[i]=.04;crest[i]=9;for(int b=0;b<4;b++)share[b][i]=.04;if(events&&i>=40&&i<50){share[2][i]=.25;if(transients)crest[i]=19;}}
        return new HighFrequencyCorrection.Measure(share,energy,crest,rise,edge);
    }
    @Test public void highFrequencySelectionRequiresSustainedEventsAndRejectsTransients(){
        var p=HighFrequencyCorrection.plan(highFixture(true,false),48000,.52,true);
        assertTrue(p.active());assertEquals(2,p.band());assertEquals(10,p.hits());
        assertFalse(HighFrequencyCorrection.plan(highFixture(false,false),48000,.52,true).active());
        assertFalse(HighFrequencyCorrection.plan(highFixture(true,true),48000,.52,true).active());
        assertFalse(HighFrequencyCorrection.plan(highFixture(true,false),16000,.52,true).active());
    }
    @Test public void highFrequencyFrozenVerificationRequiresBenefitAndProtectsTransients(){
        var src=highFixture(true,false);src.crest()[60]=20;var p=HighFrequencyCorrection.plan(src,48000,.52,true);
        var out=highFixture(true,false);out.crest()[60]=20;for(int i=40;i<50;i++)out.share()[2][i]*=.9;
        assertTrue(HighFrequencyCorrection.verify(p,out).pass());
        out.share()[2][60]*=.5;assertFalse(HighFrequencyCorrection.verify(p,out).pass());
        assertFalse(HighFrequencyCorrection.verify(p,src).pass());
    }
    @Test public void deltaAmplificationIsBoundedAndDoesNotChangeResidual()throws Exception{
        int n=16000;float[] x=new float[n],y=new float[n];for(int i=0;i<n;i++){x[i]=(float)(.2*Math.sin(i*.2));y[i]=x[i]+(float)(.01*Math.sin(i*.5));}
        var a=new AudioEngine.Audio(x,16000,1);var b=new AudioEngine.Audio(y,16000,1);
        var normal=DeltaMonitor.create(a,b,0,0);var boost=DeltaMonitor.create(a,b,0,24);
        assertArrayEquals(normal.audio().pcm(),boost.audio().pcm(),0);assertEquals(normal.residualRms(),boost.residualRms(),0);assertTrue(boost.previewGain()>1);assertTrue(boost.previewGain()<=AudioEngine.amp(24));
        assertTrue(ExportGuard.peak(boost.audio())+AudioEngine.db(boost.previewGain())<=-1.2+1e-9);
    }
    @Test public void arbitrationRanksVerifiedCoverageThenDrift(){
        var a=new CorrectionArbitration.Ranking(0,1,.005,0,0);
        var b=new CorrectionArbitration.Ranking(1,2,.08,.02,.01);
        var c=new CorrectionArbitration.Ranking(2,2,.02,.01,0);
        var order=new java.util.ArrayList<>(java.util.List.of(a,b,c));order.sort(CorrectionArbitration.order());
        assertEquals(c,order.get(0));assertEquals(b,order.get(1));assertEquals(a,order.get(2));
    }
    @Test public void arbitrationRejectsOverlappingOrCloseControlWindows(){
        var a=java.util.List.of(new CorrectionTimeline.Region("A",1000,2000),new CorrectionTimeline.Region("A",5000,6000));
        assertTrue(CorrectionArbitration.overlap(a,java.util.List.of(new CorrectionTimeline.Region("B",1500,1700)),250));
        assertTrue(CorrectionArbitration.overlap(a,java.util.List.of(new CorrectionTimeline.Region("B",2100,2300)),250));
        assertFalse(CorrectionArbitration.overlap(a,java.util.List.of(new CorrectionTimeline.Region("B",2500,3500)),250));
        assertFalse(CorrectionArbitration.overlap(a,java.util.List.of(),250));
    }
    @Test public void arbitrationTransientGuardRejectsIsolatedLargeDamage(){
        var a=highFixture(true,false);var b=highFixture(true,false);a.crest()[60]=20;b.crest()[60]=20;
        assertTrue(CorrectionArbitration.transientGuard(a,b).pass());
        b.share()[2][60]*=.5;assertFalse(CorrectionArbitration.transientGuard(a,b).pass());
    }
    @Test public void arbitrationCenterAdvisoryDoesNotClaimVocalDetection()throws Exception{
        int rate=16000;float[] x=new float[rate*2];for(int i=0;i<rate;i++){x[2*i]=x[2*i+1]=(float)(.2*Math.sin(2*Math.PI*1800*i/rate));}
        String s=CorrectionArbitration.centerAdvisory(new AudioEngine.Audio(x,rate,2));assertTrue(s.contains("mid share 100.0%"));assertTrue(s.contains("no vocal detection"));
    }
    @Test public void highFrequencyAuditAllowsEveryBandToWinOnFrozenFixtures(){
        for(int band=0;band<4;band++){
            var m=highFixture(false,false);
            for(int i=40;i<50;i++)m.share()[band][i]=.25;
            StringBuilder audit=new StringBuilder();
            var plan=HighFrequencyCorrection.plan(m,48000,.52,true,audit);
            assertTrue(plan.active());assertEquals(band,plan.band());
            assertEquals(HighFrequencyCorrection.plan(m,48000,.52,true).band(),plan.band());
            for(double f:HighFrequencyCorrection.F)assertTrue(audit.toString().contains(String.format(java.util.Locale.US,"%.0f Hz:",f)));
        }
    }
    @Test public void measuredHighFrequencyFiltersPreferTheirOwnCenter()throws Exception{
        int rate=48000;for(int b=0;b<4;b++){
            float[] x=new float[rate];double hz=HighFrequencyCorrection.F[b];
            for(int i=0;i<x.length;i++)x[i]=(float)(.2*Math.sin(2*Math.PI*hz*i/rate));
            var m=HighFrequencyCorrection.measure(new AudioEngine.Audio(x,rate,1));
            for(int k=0;k<4;k++)if(k!=b)assertTrue(m.share()[b][10]>m.share()[k][10]);
        }
    }
    @Test public void arbitrationFrequencyCompatibilityIsConservative(){
        assertTrue(CorrectionArbitration.compatible(330,10000));
        assertTrue(CorrectionArbitration.compatible(630,10000));
        assertFalse(CorrectionArbitration.compatible(2520,10000));
        assertFalse(CorrectionArbitration.compatible(0,10000));
        assertFalse(CorrectionArbitration.compatible(330,630));
        assertEquals(.8,CorrectionArbitration.retryFraction(0),0);
        assertEquals(.5,CorrectionArbitration.retryFraction(2),0);
        assertEquals(0,CorrectionArbitration.retryFraction(1),0);
    }
    @Test public void arbitrationMeasureCacheReusesOnlyItsOwnTrial()throws Exception{
        int rate=48000;float[] x=new float[rate];for(int i=0;i<x.length;i++)x[i]=(float)(.1*Math.sin(i*.3));
        var a=new AudioEngine.Audio(x,rate,1);var first=new CorrectionArbitration.Measures(a);
        assertSame(first.high(),first.high());assertSame(first.multi(),first.multi());
        assertSame(first.spectral(),first.spectral());assertSame(first.tonal(),first.tonal());
        var next=new CorrectionArbitration.Measures(a);assertNotSame(first.high(),next.high());
    }
    @Test public void normalizedBandwidthMatchesImpulseEnergy() {
        int rate=48000;
        for(double f:HighFrequencyCorrection.F){
            var filter=SectionIntelligence.band(rate,f,1);double energy=0;
            for(int i=0;i<4096;i++){double y=filter.tick(i==0?1:0);energy+=y*y;}
            assertEquals(energy*rate/2,NormalizedHighBand.bandwidth(rate,f),.01);
        }
    }
    @Test public void normalizedDetectorChoosesEachSyntheticEventBand(){
        for(int b=0;b<4;b++){
            var m=highFixture(false,false);
            for(int i=40;i<50;i++)m.share()[b][i]=.25;
            StringBuilder audit=new StringBuilder();
            var plan=NormalizedHighBand.plan(m,48000,.52,true,audit);
            assertTrue(plan.active());assertEquals(b,plan.band());
            assertEquals(10,plan.hits());assertTrue(audit.toString().contains("ENBW"));
            var out=highFixture(false,false);for(int i=40;i<50;i++)out.share()[b][i]=.225;
            assertTrue(HighFrequencyCorrection.verify(plan,out).pass());
        }
    }
    @Test public void normalizedDetectorRejectsStationaryAndTransientOnlyMaterial(){
        assertFalse(NormalizedHighBand.plan(highFixture(false,false),48000,.52,true,new StringBuilder()).active());
        assertFalse(NormalizedHighBand.plan(highFixture(true,true),48000,.52,true,new StringBuilder()).active());
        assertFalse(NormalizedHighBand.plan(highFixture(true,false),16000,.52,true,new StringBuilder()).active());
        assertTrue(MasterExpansion.enabled("Normalized Arbitration"));
    }
    @Test public void normalizedRankedCandidatesRetainWinnerAndOrder(){
        var m=highFixture(false,false);
        for(int i=40;i<50;i++)m.share()[2][i]=.25;
        for(int i=90;i<100;i++)m.share()[3][i]=.25;
        var ranked=NormalizedHighBand.ranked(m,48000,.52,true,new StringBuilder());
        assertTrue(ranked.size()>=2);assertTrue(ranked.get(0).score()>=ranked.get(1).score());
        assertEquals(ranked.get(0).plan().band(),NormalizedHighBand.plan(m,48000,.52,true,new StringBuilder()).band());
    }
    @Test public void highBandFallbackDoesNotCountDuplicateMasks(){
        var m=highFixture(true,false);
        var normalized=NormalizedHighBand.ranked(m,48000,.52,true,new StringBuilder());
        var legacy=HighFrequencyCorrection.plan(m,48000,.52,true);
        assertEquals(1,normalized.size());
        assertTrue(HighBandFallback.same(normalized.get(0).plan(),legacy));
        assertEquals(1,HighBandFallback.options(normalized,legacy).size());
        assertEquals(1,HighBandFallback.options(java.util.List.of(),legacy).size());
        assertFalse(HighBandFallback.robust(.009));assertTrue(HighBandFallback.robust(.011));
        assertTrue(HighBandFallback.prefer(.005,.001));assertFalse(HighBandFallback.prefer(.001,.005));
    }
    @Test public void highBandVerificationMarginAgreesWithPass(){
        var src=highFixture(true,false);src.crest()[60]=20;
        var plan=HighFrequencyCorrection.plan(src,48000,.52,true);
        var out=highFixture(true,false);out.crest()[60]=20;
        for(int i=40;i<50;i++)out.share()[2][i]*=.9;
        var good=HighFrequencyCorrection.verification(plan,out);
        assertTrue(good.check().pass());assertTrue(good.margin()>=0);
        out.share()[2][60]*=.5;
        var bad=HighFrequencyCorrection.verification(plan,out);
        assertFalse(bad.check().pass());assertTrue(bad.margin()<0);
        assertTrue(MasterExpansion.enabled("Adaptive Arbitration"));
    }
    @Test public void localPlateauRepairReducesKnownClippingErrorAndPreservesOutsideTargets()throws Exception{
        int rate=48000;float[] clean=new float[rate],damaged;
        for(int center:new int[]{1000,2000,3000,4000})for(int j=-7;j<=7;j++)clean[center+j]=(float)(.6-.01*j*j);
        damaged=clean.clone();for(int i=0;i<damaged.length;i++)damaged[i]=Math.min(.55f,damaged[i]);
        var a=new AudioEngine.Audio(damaged.clone(),rate,1);
        var plan=LocalRestoration.plan(a,.8);assertEquals(4,plan.clips());
        var regions=LocalRestoration.applyVerified(a,plan,new StringBuilder());assertEquals(4,regions.size());
        boolean[] changed=new boolean[rate];for(var r:regions)for(int i=r.startFrame();i<r.endFrame();i++)changed[i]=true;
        double before=0,after=0;for(int i=0;i<rate;i++){before+=Math.pow(damaged[i]-clean[i],2);after+=Math.pow(a.pcm()[i]-clean[i],2);if(!changed[i])assertEquals(damaged[i],a.pcm()[i],0);}
        assertTrue(after<before);
    }
    @Test public void localImpulseRepairHandlesOneAndTwoSampleSpikes()throws Exception{
        int rate=48000;float[] x=new float[rate];x[1000]=.2f;x[2000]=x[2001]=-.2f;
        var a=new AudioEngine.Audio(x.clone(),rate,1);var plan=LocalRestoration.plan(a,.8);
        assertEquals(2,plan.clicks());var regions=LocalRestoration.applyVerified(a,plan,new StringBuilder());
        assertEquals(2,regions.size());assertEquals(.04,a.pcm()[1000],.00001);assertEquals(-.04,a.pcm()[2000],.00001);assertEquals(-.04,a.pcm()[2001],.00001);
        for(int i=0;i<rate;i++)if(i!=1000&&i!=2000&&i!=2001)assertEquals(x[i],a.pcm()[i],0);
    }
    @Test public void restorationLabPreservesCleanRecordingExactly()throws Exception{
        int rate=16000;float[] x=new float[rate*2];for(int i=0;i<x.length;i++)x[i]=(float)(.12*Math.sin(2*Math.PI*437*i/rate));
        var a=new AudioEngine.Audio(x.clone(),rate,1);var e=MasterExpansion.withMode(AudioEngine.Edit.initial(a),"Restoration Lab");
        var r=RestorationLab.render(a,e,(n,s)->{},null);
        assertArrayEquals(x,a.pcm(),0);assertArrayEquals(x,r.audio().pcm(),0);assertTrue(r.timeline().isEmpty());assertTrue(r.report().contains("retained exactly"));
        assertTrue(MasterExpansion.enabled("Restoration Lab"));assertTrue(MasterExpansion.enabled("Verified Noise Repair"));
    }
    @Test public void verifiedNoiseEvidenceRejectsDamageToActiveMaterial(){
        float[] x=new float[2048*16];for(int i=0;i<x.length;i++)x[i]=i<2048*8?.001f:.1f;
        var a=new AudioEngine.Audio(x.clone(),16000,1);
        int[] quiet=new int[8],active=new int[8];double[] rms=new double[16];
        for(int i=0;i<8;i++){quiet[i]=i*2048;active[i]=(i+8)*2048;rms[i]=-60;rms[i+8]=-20;}
        var evidence=new RestorationLab.NoiseEvidence(quiet,active,rms,40,2048);
        for(int i=0;i<2048*8;i++)a.pcm()[i]*=.9f;
        assertTrue(RestorationLab.noiseCheck(evidence,a).pass());
        for(int i=2048*8;i<x.length;i++)a.pcm()[i]*=.8f;
        assertFalse(RestorationLab.noiseCheck(evidence,a).pass());
    }
    @Test public void impulseContextKeepsIsolatedQuietDefectAndVetoesCluster()throws Exception{
        int rate=48000;float[] x=new float[rate];x[1000]=.2f;x[2000]=.2f;x[2100]=-.2f;
        var a=new AudioEngine.Audio(x,rate,1);var p=LocalRestoration.plan(a,.8);var ctx=ImpulseContext.assess(a,p);
        assertEquals(3,p.clicks());assertEquals(2,ctx.clustered());assertEquals(1,ctx.strong().size());assertEquals(1000,ctx.strong().get(0).start());
        assertEquals(1,ImpulseContext.conservative(p,ctx).clicks());
    }
    @Test public void impulseContextProtectsCoincidentStereoActivity()throws Exception{
        int rate=48000;float[] x=new float[rate*2];x[2000]=.2f;x[2001]=.1f;
        var a=new AudioEngine.Audio(x,rate,2);var p=LocalRestoration.plan(a,.8);var ctx=ImpulseContext.assess(a,p);
        assertEquals(2,p.clicks());assertTrue(ctx.strong().isEmpty());assertEquals(2,ctx.clustered());
    }
    @Test public void impulseContextVetoesBrightBackground(){
        int rate=48000;float[] x=new float[rate];for(int i=0;i<x.length;i++)x[i]=(float)(.03*Math.sin(i*1.2));
        x[1000]=.3f;var a=new AudioEngine.Audio(x,rate,1);
        var event=new LocalRestoration.Event(0,1000,1001,false,new float[]{0});
        var p=new LocalRestoration.Plan(java.util.List.of(event),0,1,0);
        try{var ctx=ImpulseContext.assess(a,p);assertEquals(1,ctx.bright());assertTrue(ctx.strong().isEmpty());}catch(java.io.IOException ex){throw new AssertionError(ex);}
    }
    @Test public void microRepairTimelineKeepsExactExclusiveFrames(){
        var r=new CorrectionTimeline.Region("Impulse repair",1000,1001);
        assertTrue(r.label(48000,100).contains("frames 1100–1101"));assertTrue(r.label(48000,100).contains("0.022917–0.022938"));
    }
    @Test public void visualAnalysisTracksMonoCompatibleStereoAndTone()throws Exception{
        int rate=16000;float[] x=new float[rate*2];for(int i=0;i<rate;i++)x[i*2]=x[i*2+1]=(float)(.2*Math.sin(2*Math.PI*1000*i/rate));
        var a=new AudioEngine.Audio(x,rate,2);var v=VisualAnalysis.measure(a,0,rate);
        assertEquals(rate,v.points());assertEquals(VisualAnalysis.WIDTH*VisualAnalysis.ROWS,v.spectrum().length);
        int total=0;for(int y=0;y<VisualAnalysis.SCOPE;y++)for(int j=0;j<VisualAnalysis.SCOPE;j++){int n=v.density()[y*VisualAnalysis.SCOPE+j];total+=n;if(j!=VisualAnalysis.SCOPE/2)assertEquals(0,n);}
        assertEquals(rate,total);int best=0;for(int y=1;y<VisualAnalysis.ROWS;y++)if(v.spectrum()[y*VisualAnalysis.WIDTH+240]>v.spectrum()[best*VisualAnalysis.WIDTH+240])best=y;
        double f=v.lowHz()*Math.pow(v.highHz()/v.lowHz(),(VisualAnalysis.ROWS-1-best+.5)/VisualAnalysis.ROWS);
        assertTrue(f>850&&f<1150);
    }
}
