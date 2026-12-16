package com.sonicworks.studio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Experimental recording-relative Astra profile. No production callers or automatic approval. */
final class AstraRelativeProfile {
    private static final int RATE=48000,B=1025,LO=(int)Math.ceil(4000.0*2048/RATE),
            MID=(int)Math.floor(6000.0*2048/RATE)+1,HI=(int)Math.floor(12000.0*2048/RATE)+1;
    private static final double[] HZ={0,1000,2000,3000,4000,6000,24000};
    // Provisional relative shape, not the recording-specific absolute FFT ceilings.
    private static final double[] OFFSET={-1,1,2,2,1,0,0};
    record Ceiling(double[] db,double baselineDb,double spreadDb,boolean supported){
        Ceiling{db=db.clone();}
        @Override public double[] db(){return db.clone();}
    }
    record Estimate(HissProfileCandidate.Frozen profile,List<AstraGapDiscovery.Window> references,
                    int anchors,double baselineDb,double spreadDb,String detail){
        Estimate{references=List.copyOf(references);}
        boolean available(){return profile!=null;}
    }
    private record Anchor(double time,float[] db,boolean reference){}
    private AstraRelativeProfile(){}
    private static double median(double[] x){
        Arrays.sort(x);int n=x.length;return n%2==1?x[n/2]:(x[n/2-1]+x[n/2])/2;
    }
    private static double percentile(double[] sorted,double f){
        double q=f*(sorted.length-1);int i=(int)Math.floor(q);
        return sorted[i]+(q-i)*(sorted[Math.min(i+1,sorted.length-1)]-sorted[i]);
    }
    static Ceiling ceiling(float[][] references)throws IOException{
        if(references==null||references.length<4||references.length>7)
            throw new IllegalArgumentException("Require four to seven independent short reference regions");
        for(float[] row:references){
            if(row==null||row.length!=B)throw new IllegalArgumentException("Invalid reference spectrum");
            for(float v:row)if(!Float.isFinite(v)||v< -200||v>100)throw new IllegalArgumentException("Invalid FFT-power dB");
        }
        double[] med=new double[B],spread=new double[HI-LO],values=new double[references.length];
        for(int b=0;b<B;b++){
            AudioEngine.interrupt();for(int j=0;j<values.length;j++)values[j]=references[j][b];Arrays.sort(values);
            med[b]=percentile(values,.5);if(b>=LO&&b<HI)spread[b-LO]=percentile(values,.9)-percentile(values,.1);
        }
        double baseline=median(Arrays.copyOfRange(med,LO,MID)),dispersion=median(spread);
        double[] cap=new double[B];
        for(int b=0;b<B;b++){
            double f=b*RATE/2048.0;int i=1;while(i<HZ.length-1&&f>HZ[i])i++;
            double relative=OFFSET[i-1]+(OFFSET[i]-OFFSET[i-1])*(f-HZ[i-1])/(HZ[i]-HZ[i-1]);
            // Never raise the measured per-bin median. Suppress low-band harmonic contamination.
            cap[b]=Math.min(med[b],baseline+relative);
        }
        return new Ceiling(cap,baseline,dispersion,dispersion<=8&&baseline> -120);
    }
    static Estimate estimate(AudioEngine.Audio source)throws IOException{
        if(source==null||source.rate()!=RATE||source.channels()!=2||source.frames()<1)
            throw new IllegalArgumentException("48 kHz stereo source required");
        var proposal=AstraGapDiscovery.scan(source);
        if(!proposal.distributed())return new Estimate(null,proposal.selected(),0,-250,0,proposal.detail());
        List<AstraGapDiscovery.Window> refs=proposal.selected();
        ArrayList<Anchor> anchors=new ArrayList<>();
        float[][] shortCurves=new float[refs.size()][B];
        for(int i=0;i<refs.size();i++){
            AudioEngine.interrupt();
            int a=refs.get(i).start(),z=a+AstraGapDiscovery.WINDOW_FRAMES;
            var r=new AstraProfile.Region(a/(double)RATE,z/(double)RATE);
            shortCurves[i]=AstraProfile.measure(source,r);
            anchors.add(new Anchor((a+(double)z)/(2*RATE),shortCurves[i],true));
        }
        var ceiling=ceiling(shortCurves);
        if(!ceiling.supported())return new Estimate(null,refs,anchors.size(),ceiling.baselineDb(),ceiling.spreadDb(),
                "Reference spectra inconsistent or near floor; no Astra relative profile.");
        // Distributed context anchors use Astra's long-region percentile path.
        // They influence temporal interpolation but never determine the reference ceiling.
        for(long a=0;a<source.frames();a+=10L*RATE){
            AudioEngine.interrupt();long z=Math.min(source.frames(),a+10L*RATE);
            if(z-a<=1.2*RATE)continue;
            double center=(a+(double)z)/(2*RATE);
            boolean coincident=false;
            for(var anchor:anchors)if(Math.abs(anchor.time-center)<.25){coincident=true;break;}
            if(coincident)continue;
            var r=new AstraProfile.Region(a/(double)RATE,z/(double)RATE);
            anchors.add(new Anchor(center,AstraProfile.measure(source,r),false));
        }
        anchors.sort(Comparator.comparingDouble(Anchor::time));
        double[] times=new double[anchors.size()];float[][] curves=new float[anchors.size()][];
        int[] indices=new int[refs.size()];int k=0;
        for(int i=0;i<anchors.size();i++){
            Anchor a=anchors.get(i);times[i]=a.time;curves[i]=a.db;if(a.reference)indices[k++]=i;
        }
        var profile=AstraProfile.fit(times,curves,indices,ceiling.db());
        return new Estimate(profile,refs,anchors.size(),ceiling.baselineDb(),ceiling.spreadDb(),
                "Experimental relative Astra profile. Distributed gap spectra are candidates, not confirmed hiss. Audition required; no automatic approval.");
    }
}
