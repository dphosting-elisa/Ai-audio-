package com.sonicworks.studio;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;

/** Gain-normalized band-energy comparison at frozen original targets. Not noise classification. */
final class HissFinalEvidence {
    private static final int N=2048,LO=(int)Math.ceil(4000.0*N/48000),HI=(int)Math.floor(12000.0*N/48000);
    private static final double[] WINDOW=new double[N];
    static{for(int i=0;i<N;i++)WINDOW[i]=.5-.5*Math.cos(2*Math.PI*i/N);}
    private HissFinalEvidence(){}
    static String compare(AudioEngine.Audio original,AudioEngine.Audio restored,AudioEngine.Audio master,
                          HissEvidence.Evidence evidence,double restoredLufs,double finalLufs)throws IOException{
        if(evidence==null||evidence.targets()<4||restoredLufs< -70||finalLufs< -70)
            return "Final hiss evidence: insufficient frozen targets or gated loudness; not measured. Listen to final master.";
        if(original.rate()!=48000||restored.rate()!=48000||master.rate()!=48000||
                original.channels()!=restored.channels()||original.channels()!=master.channels()||
                original.frames()!=restored.frames()||original.frames()!=master.frames())
            throw new IOException("Final hiss evidence layout mismatch");
        double gain=finalLufs-restoredLufs;
        double[] initial=new double[evidence.targets()],retained=new double[evidence.targets()];
        double[] re=new double[N],im=new double[N];int count=0;
        for(var region:evidence.regions())if(region.kind()==HissEvidence.Kind.QUIET_BROADBAND){
            AudioEngine.interrupt();int start=region.start();
            if(start<0||(long)start+HissEvidence.FRAMES>original.frames()||count>=initial.length)throw new IOException("Invalid frozen target");
            double a=band(original,start,re,im),b=band(restored,start,re,im),c=band(master,start,re,im);
            initial[count]=db(a)-db(b);retained[count]=db(a)-db(c)+gain;count++;
        }
        if(count<4)return "Final hiss evidence: insufficient frozen targets; not measured.";
        Arrays.sort(initial,0,count);Arrays.sort(retained,0,count);
        return String.format(Locale.US,"Final frozen-target 4–12 kHz median reduction: restored %.2f dB; final %.2f dB after %.2f LU whole-track gain compensation (%d windows). Band energy includes musical content; not proof of isolated hiss removal or retention.",median(initial,count),median(retained,count),gain,count);
    }
    private static double median(double[] a,int n){return n%2==0?(a[n/2-1]+a[n/2])/2:a[n/2];}
    private static double db(double v){return 10*Math.log10(Math.max(1e-25,v));}
    private static double band(AudioEngine.Audio a,int start,double[] re,double[] im)throws IOException{
        double sum=0;
        for(int t=0;t<8;t++)for(int ch=0;ch<a.channels();ch++){
            AudioEngine.interrupt();Arrays.fill(im,0);
            for(int i=0;i<N;i++)re[i]=a.pcm()[(start+t*N+i)*a.channels()+ch]*WINDOW[i];
            StudioDiagnostics.fft(re,im);
            for(int b=LO;b<HI;b++)sum+=re[b]*re[b]+im[b]*im[b];
        }
        return sum;
    }
}
