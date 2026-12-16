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
    record ManualEstimate(HissProfileCandidate.Frozen profile,List<AstraProfile.Region> references,
                          int anchors,double baselineDb,double spreadDb,String detail){
        ManualEstimate{references=List.copyOf(references);}
        boolean available(){return profile!=null;}
    }
    private record Anchor(double time,float[] db,boolean reference){}
    private record Build(HissProfileCandidate.Frozen profile,int anchors,double baselineDb,double spreadDb,String detail){}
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
        AstraGapDiscovery.Proposal proposal;
        try(var timing=RestorationTrace.span("Automatic gap discovery")){proposal=AstraGapDiscovery.scan(source);}
        if(!proposal.distributed())return new Estimate(null,proposal.selected(),0,-250,0,proposal.detail());
        List<AstraGapDiscovery.Window> refs=proposal.selected();
        ArrayList<AstraProfile.Region> regions=new ArrayList<>();
        for(var w:refs)regions.add(new AstraProfile.Region(w.start()/(double)RATE,
                (w.start()+AstraGapDiscovery.WINDOW_FRAMES)/(double)RATE));
        var build=build(source,regions);
        return new Estimate(build.profile(),refs,build.anchors(),build.baselineDb(),build.spreadDb(),build.detail());
    }
    /** Explicit user-selected exposed gaps. No automatic noise claim.
     * Refuse incomplete, overlapping, too short, silent or inconsistent reference sets.
     */
    static ManualEstimate estimateManual(AudioEngine.Audio source,List<AstraProfile.Region> selected)throws IOException{
        if(source==null||source.rate()!=RATE||source.channels()!=2||source.frames()<1)
            throw new IllegalArgumentException("48 kHz stereo source required");
        if(selected==null||selected.size()<4||selected.size()>7)
            throw new IllegalArgumentException("Select four to seven independent reference regions");
        ArrayList<AstraProfile.Region> regions=new ArrayList<>(selected);
        boolean[] thirds=new boolean[3];double duration=source.frames()/(double)RATE;
        for(var r:regions){
            if(r==null||!Double.isFinite(r.start())||!Double.isFinite(r.end())||
                    r.start()<0||r.end()>duration||r.end()-r.start()<.25-1e-9||r.end()-r.start()>1.2+1e-9)
                throw new IllegalArgumentException("Each reference must be 0.25–1.20 seconds inside the recording");
        }
        regions.sort(Comparator.comparingDouble(AstraProfile.Region::start));
        for(int i=0;i<regions.size();i++){
            AudioEngine.interrupt();var r=regions.get(i);
            if(i>0&&r.start()<regions.get(i-1).end())throw new IllegalArgumentException("Reference regions must not overlap");
            thirds[Math.min(2,(int)(3*(r.start()+r.end())/(2*duration)))]=true;
        }
        for(var r:regions){
            AudioEngine.interrupt();
            int a=(int)(r.start()*RATE),z=(int)(r.end()*RATE);
            double energy=0;
            for(int k=2*a;k<2*z;k++){float v=source.pcm()[k];if(!Float.isFinite(v))throw new IOException("Nonfinite PCM");energy+=(double)v*v;}
            if(energy/(2.0*(z-a))<=1e-9)
                return new ManualEstimate(null,regions,0,-250,0,"Reference region is silent or too quiet; select an exposed gap.");
        }
        int occupied=0;for(boolean b:thirds)if(b)occupied++;
        if(occupied<2)return new ManualEstimate(null,regions,0,-250,0,"Select references across at least two thirds of the recording.");
        var build=build(source,regions);
        return new ManualEstimate(build.profile(),regions,build.anchors(),build.baselineDb(),build.spreadDb(),
                "User-selected references. "+build.detail());
    }
    private static Build build(AudioEngine.Audio source,List<AstraProfile.Region> regions)throws IOException{
        ArrayList<Anchor> anchors=new ArrayList<>();
        float[][] shortCurves=new float[regions.size()][B];
        for(int i=0;i<regions.size();i++){
            AudioEngine.interrupt();var r=regions.get(i);
            try(var timing=RestorationTrace.span("Short reference spectra")){shortCurves[i]=AstraProfile.measure(source,r);}
            anchors.add(new Anchor((r.start()+r.end())/2,shortCurves[i],true));
        }
        var ceiling=ceiling(shortCurves);
        if(!ceiling.supported())return new Build(null,anchors.size(),ceiling.baselineDb(),ceiling.spreadDb(),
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
            try(var timing=RestorationTrace.span("Long context spectra (inclusive)")){anchors.add(new Anchor(center,AstraProfile.measure(source,r),false));}
        }
        anchors.sort(Comparator.comparingDouble(Anchor::time));
        double[] times=new double[anchors.size()];float[][] curves=new float[anchors.size()][];
        int[] indices=new int[regions.size()];int k=0;
        for(int i=0;i<anchors.size();i++){
            Anchor a=anchors.get(i);times[i]=a.time;curves[i]=a.db;if(a.reference)indices[k++]=i;
        }
        var profile=AstraProfile.fit(times,curves,indices,ceiling.db());
        return new Build(profile,anchors.size(),ceiling.baselineDb(),ceiling.spreadDb(),
                "Experimental relative Astra profile. Distributed gap spectra are candidates, not confirmed hiss. Audition required; no automatic approval.");
    }
}
