package com.sonicworks.studio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;

/** Streaming advisory metrics; no modification, normalization or perceptual quality score. */
final class CodecMetrics {
    record Result(DeliveryMeter.Result meter,long frames,double samplePeak,long rails,long overs,
                  double correlation,double highShare,double attack,long peakFrame,long firstRailFrame,long firstOverFrame,double truePeakFrame,long interpolatedOvers,double firstInterpolatedOver) {}
    private final int ch,block;
    private final DeliveryMeter meter;
    private final AudioEngine.Biquad[] hp;
    private final ArrayList<Double> rms=new ArrayList<>(),crest=new ArrayList<>();
    private int channel,blockFrames;private long frames,rails,overs,peakFrame,firstRailFrame=-1,firstOverFrame=-1;
    private double peak,power,highPower,l,r,l2,r2,lr,blockPower,blockPeak,maxRms;
    CodecMetrics(int rate,int ch){
        this.ch=ch;block=Math.max(1,rate/50);meter=new DeliveryMeter(rate,ch,true);
        hp=new AudioEngine.Biquad[ch];
        for(int c=0;c<ch;c++)hp[c]=QualityIntelligence.highpass(rate,Math.min(8000,rate*.4));
    }
    void put(double x)throws IOException{
        meter.putSample(x);
        double abs=Math.abs(x);if(abs>peak){peak=abs;peakFrame=frames;}
        if(abs>=32767/32768.0){if(rails++==0)firstRailFrame=frames;}if(abs>1){if(overs++==0)firstOverFrame=frames;}
        power+=x*x;blockPower+=x*x;blockPeak=Math.max(blockPeak,abs);
        double h=hp[channel].tick(x);highPower+=h*h;
        if(channel==0)l=x;else r=x;
        if(++channel==ch){
            channel=0;frames++;
            if(ch==2){l2+=l*l;r2+=r*r;lr+=l*r;}
            if(++blockFrames==block)endBlock();
        }
    }
    private void endBlock(){
        double a=Math.sqrt(blockPower/(blockFrames*(double)ch));
        rms.add(a);crest.add(a>1e-12?AudioEngine.db(blockPeak/a):0);maxRms=Math.max(maxRms,a);
        blockPower=blockPeak=0;blockFrames=0;
    }
    Result finish()throws IOException{
        if(channel!=0||frames==0)throw new IOException("Incomplete codec PCM");
        if(blockFrames>0)endBlock();double[] active=new double[rms.size()];int n=0;
        for(int i=0;i<rms.size();i++)if(rms.get(i)>Math.max(1e-12,maxRms*.0316228))active[n++]=crest.get(i);
        return new Result(meter.finish(),frames,AudioEngine.db(peak),rails,overs,
            ch==1?1:l2*r2>0?lr/Math.sqrt(l2*r2):0,power>1e-20?highPower/power:0,
            QualityIntelligence.percentile(active,n,.9),peakFrame,firstRailFrame,firstOverFrame,meter.peakFrame(),meter.interpolatedOvers(),meter.firstInterpolatedOver());
    }
    static Result measure(AudioEngine.Audio a)throws IOException{
        CodecMetrics m=new CodecMetrics(a.rate(),a.channels());
        for(int i=0;i<a.pcm().length;i++){if((i&65535)==0)AudioEngine.interrupt();m.put(a.pcm()[i]);}
        return m.finish();
    }
    static Result measure(AudioEngine.Audio a,StreamingCodecCheck.Control control)throws IOException{
        CodecMetrics m=new CodecMetrics(a.rate(),a.channels());
        for(int i=0;i<a.pcm().length;i++){if((i&65535)==0)control.check();m.put(a.pcm()[i]);}
        return m.finish();
    }
    static String describe(Result base,Result decoded,double ceiling,boolean floatOutput,int rate){
        double tp=decoded.meter().truePeakDb(),delta=tp-base.meter().truePeakDb();
        boolean gated=base.meter().lufs()<=-299||decoded.meter().lufs()<=-299||base.meter().shortTrack()||decoded.meter().shortTrack();
        String loud=gated?"not comparable (below gate or short clip)":String.format(Locale.US,"%+.3f LU",decoded.meter().lufs()-base.meter().lufs());
        String risk=decoded.overs()>0||tp>=0?"WARNING — decoded full-scale exceedance or estimated intersample overload":
            decoded.rails()>0?"WARNING — decoded near-rail samples; clipping cannot be ruled out":
            tp>ceiling?"ADVISORY — exceeds selected delivery ceiling":"No observed overload or ceiling exceedance in this decode";
        if(!floatOutput)risk+="; integer decoder may conceal overs/clipping, not a clean float proof";
        return String.format(Locale.US,
            "Decoded: %,d frames (delta %+d; includes codec delay/padding), %.3f LUFS, sample peak %.3f dBFS, estimated TP %.3f dBTP (%+.3f dB)\nLoudness change: %s; near-rail samples %,d; observed >1 samples %,d\nStereo correlation %.4f → %.4f; high-pass %.0f Hz energy share %.3f%% → %.3f%%; active 20 ms attack crest p90 %.2f → %.2f dB\n%s",
            decoded.frames(),decoded.frames()-base.frames(),decoded.meter().lufs(),decoded.samplePeak(),tp,delta,loud,decoded.rails(),decoded.overs(),
            base.correlation(),decoded.correlation(),Math.min(8000,rate*.4),base.highShare()*100,decoded.highShare()*100,base.attack(),decoded.attack(),risk)+String.format(Locale.US,"\nDecoded sample maximum at %.3f s; first near rail %s; first >1 %s.",decoded.peakFrame()/(double)rate,time(decoded.firstRailFrame(),rate),time(decoded.firstOverFrame(),rate))+String.format(Locale.US,"\nEstimated maximum true peak at %s; interpolated >1 positions %,d (channel/phase counts); first at %s.",fractionalTime(decoded.truePeakFrame(),rate),decoded.interpolatedOvers(),fractionalTime(decoded.firstInterpolatedOver(),rate));
    }
    private static String fractionalTime(double frame,int rate){return frame<0?"none":String.format(Locale.US,"%.6f s",frame/rate);}
    private static String time(long frame,int rate){return frame<0?"none":String.format(Locale.US,"%.3f s",frame/(double)rate);}
}
