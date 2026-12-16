package com.sonicworks.studio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Separate descriptive evidence at frozen selected source locations. Not Adaptive gates. */
final class AstraBandEvidence {
    private static final int RATE=48000,N=2048,H=1024,B=N/2+1;
    private static final int LO=(int)Math.ceil(4000.0*N/RATE),HI=(int)Math.floor(12000.0*N/RATE)+1;
    private static final double[] W=new double[N];
    static{for(int i=0;i<N;i++)W[i]=.5-.5*Math.cos(2*Math.PI*i/N);}
    record Reading(AstraProfile.Region region,double sourceHighDb,double comparedHighDb,
                   double reductionDb,double lowChangeDb){}
    record Report(List<Reading> readings,int requested,int excluded,double medianDb,double minimumDb,
                  double maximumDb,double gainCompensationDb){
        Report{readings=List.copyOf(readings);}
        boolean available(){return !readings.isEmpty();}
        String describe(){
            if(!available())return "Selected-reference 4–12 kHz energy: not measured (no qualifying non-silent reference regions).";
            return String.format(Locale.US,"Selected-reference 4–12 kHz band energy: median reduction %.2f dB; range %.2f to %.2f dB (%d/%d measured; %d below source energy floor). Compared gain compensated by %.2f dB. Includes music and noise; descriptive, not proof of unwanted hiss removal.",
                    medianDb,minimumDb,maximumDb,readings.size(),requested,excluded,gainCompensationDb);
        }
    }
    private AstraBandEvidence(){}
    private static double db(double v){return 10*Math.log10(Math.max(1e-25,v));}
    static Report compare(AudioEngine.Audio source,AudioEngine.Audio compared,List<AstraProfile.Region> regions,
                          double comparedGainDb)throws IOException{
        if(source==null||compared==null||source.rate()!=RATE||compared.rate()!=RATE||
                source.channels()!=2||compared.channels()!=2||source.frames()!=compared.frames()||
                regions==null||regions.size()>32||!Double.isFinite(comparedGainDb)||Math.abs(comparedGainDb)>40)
            throw new IllegalArgumentException("Invalid reference evidence");
        regions=List.copyOf(regions);
        double[] re=new double[N],im=new double[N];
        ArrayList<Reading> readings=new ArrayList<>();int excluded=0;double previousEnd=0;
        for(var r:regions){
            AudioEngine.interrupt();
            if(!Double.isFinite(r.start())||!Double.isFinite(r.end())||r.start()<previousEnd||
                    r.end()<=r.start()||r.end()>source.frames()/(double)RATE||r.end()-r.start()>1.2+1e-9)
                throw new IllegalArgumentException("Invalid or overlapping reference region");
            previousEnd=r.end();int start=(int)(r.start()*RATE),end=(int)(r.end()*RATE);
            if(end-start<N)throw new IllegalArgumentException("Reference shorter than FFT");
            double[] a=band(source,start,end,re,im),b=band(compared,start,end,re,im);
            double high=db(a[1]);
            if(high<=-100){excluded++;continue;}
            double highCompared=db(b[1])-comparedGainDb,lowDelta=db(b[0])-comparedGainDb-db(a[0]);
            readings.add(new Reading(r,high,highCompared,high-highCompared,lowDelta));
        }
        if(readings.isEmpty())return new Report(readings,regions.size(),excluded,Double.NaN,Double.NaN,Double.NaN,comparedGainDb);
        double[] d=new double[readings.size()];for(int i=0;i<d.length;i++)d[i]=readings.get(i).reductionDb();Arrays.sort(d);
        double median=d.length%2==1?d[d.length/2]:(d[d.length/2-1]+d[d.length/2])/2;
        return new Report(readings,regions.size(),excluded,median,d[0],d[d.length-1],comparedGainDb);
    }
    private static double[] band(AudioEngine.Audio a,int start,int end,double[] re,double[] im)throws IOException{
        double low=0,high=0;int n=0;
        for(int at=start;at+N<=end;at+=H){
            AudioEngine.interrupt();n++;
            for(int c=0;c<2;c++){
                Arrays.fill(im,0);
                for(int i=0;i<N;i++){float v=a.pcm()[2*(at+i)+c];if(!Float.isFinite(v))throw new IOException("Nonfinite PCM");re[i]=v*W[i];}
                StudioDiagnostics.fft(re,im);
                for(int k=1;k<HI;k++){
                    double power=re[k]*re[k]+im[k]*im[k];
                    if(k<LO)low+=power;else high+=power;
                }
            }
        }
        double norm=1/(n*(double)N*N*.375);
        return new double[]{low*norm,high*norm};
    }
}
