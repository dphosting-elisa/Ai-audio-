package com.sonicworks.studio;

import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Sampled spectral and full-track time-domain proxies. Not a perceptual or vocal model. */
final class QualityIntelligence {
    static final double[] CENTERS={125,157.5,198.4,250,315,396.9,500,630,793.7,1000,1260,1587.4,2000,2520,3174.8,4000,5040,6349.6,8000};
    static final double EDGE=Math.pow(2,1.0/6);
    record Signature(double[] average,double[] excess,double[] persistence,double highEvent,double lowEvent,double transientIndex,int windows,boolean broadband) {}
    record Plan(int[] bands,double[] cuts,double strength,Signature source) {}
    record Translation(double monoLoss,double smallSpeakerShare,double phoneShare,double transientIndex) {
        String describe(){return String.format(Locale.US,"Mono fold-down energy change %+.2f dB (vs channel-average energy)\nSmall-speaker proxy (150 Hz–8 kHz) %.1f%% • phone proxy (300 Hz–3.5 kHz) %.1f%% of stereo RMS energy\nAttack crest proxy %.2f dB (90th percentile of active 20 ms blocks)\nBandpass proxies only; not physical speaker predictions.",monoLoss,smallSpeakerShare*100,phoneShare*100,transientIndex);}
    }
    static double percentile(double[] a,int used,double p){
        if(used==0)return 0;double[] b=Arrays.copyOf(a,used);Arrays.sort(b);double i=p*(used-1);int l=(int)i;return b[l]+(b[Math.min(l+1,used-1)]-b[l])*(i-l);
    }
    static Signature signature(Audio a)throws IOException{
        int rate=a.rate(),ch=a.channels(),frames=a.frames(),n=4096;
        while(n<rate/12&&n<16384)n<<=1;
        int max=Math.min(80,Math.max(1,(frames+n-1)/n));
        double[] re=new double[n],im=new double[n],window=new double[n],power=new double[n/2+1];
        double[] average=new double[CENTERS.length],counts=new double[CENTERS.length],local=new double[CENTERS.length],hiEvents=new double[max],loEvents=new double[max];
        int[] assignment=new int[power.length],bins=new int[CENTERS.length];Arrays.fill(assignment,-1);
        for(int i=0;i<n;i++)window[i]=.5-.5*Math.cos(2*Math.PI*i/(n-1));
        for(int k=1;k<power.length;k++){
            double hz=k*(double)rate/n;
            for(int b=0;b<CENTERS.length;b++)if(hz>=CENTERS[b]/EDGE&&hz<CENTERS[b]*EDGE&&CENTERS[b]*EDGE<rate*.48){assignment[k]=b;bins[b]++;break;}
        }
        int used=0;double wholeRms=0;
        for(int i=0;i<a.pcm().length;i++){if((i&65535)==0)interrupt();double x=a.pcm()[i];wholeRms+=x*x;}
        wholeRms/=Math.max(1,a.pcm().length);
        for(int w=0;w<max;w++){
            interrupt();int start=max==1?0:(int)((long)w*Math.max(0,frames-n)/(max-1));
            double rms=0;int length=Math.min(n,frames-start);
            for(int i=0;i<length;i++)for(int c=0;c<ch;c++){double x=a.pcm()[(start+i)*ch+c];rms+=x*x;}
            if(rms/Math.max(1,length*ch)<Math.max(1e-16,wholeRms*.008))continue;
            Arrays.fill(power,0);Arrays.fill(local,0);
            for(int c=0;c<ch;c++){
                Arrays.fill(im,0);for(int i=0;i<n;i++)re[i]=i<length?a.pcm()[(i+start)*ch+c]*window[i]:0;
                StudioDiagnostics.fft(re,im);for(int k=1;k<power.length;k++)power[k]+=re[k]*re[k]+im[k]*im[k];
            }
            double total=0,hi=0,lo=0;
            for(int k=1;k<power.length;k++){double hz=k*(double)rate/n;if(hz<60||hz>Math.min(16000,rate*.48))continue;total+=power[k];if(hz>=4000&&hz<9000)hi+=power[k];if(hz>=180&&hz<450)lo+=power[k];if(assignment[k]>=0)local[assignment[k]]+=power[k];}
            if(total<1e-20)continue;
            hiEvents[used]=hi/total;loEvents[used]=lo/total;used++;
            for(int b=0;b<local.length;b++){local[b]/=total;average[b]+=local[b];}
            for(int b=1;b<local.length-1;b++){
                if(bins[b-1]<2||bins[b]<2||bins[b+1]<2)continue;
                double bg=Math.sqrt(local[b-1]*local[b+1]);
                // Require energy on both sides, so isolated tones are not interpreted as mix defects.
                if(local[b-1]>.003&&local[b+1]>.003&&local[b]>.025&&local[b]>bg*3.16)counts[b]++;
            }
        }
        double[] excess=new double[average.length];int populated=0;
        for(int b=0;b<average.length;b++){average[b]/=Math.max(1,used);counts[b]/=Math.max(1,used);if(average[b]>.008)populated++;}
        for(int b=1;b<average.length-1;b++){
            double l=average[b-1],r=average[b+1];
            if(bins[b-1]>=2&&bins[b]>=2&&bins[b+1]>=2&&l>.003&&r>.003)
                excess[b]=Math.max(0,10*Math.log10(Math.max(1e-20,average[b])/Math.sqrt(l*r)));
        }
        double he=Math.max(0,10*Math.log10(Math.max(1e-9,percentile(hiEvents,used,.9))/Math.max(.015,percentile(hiEvents,used,.5))));
        double le=Math.max(0,10*Math.log10(Math.max(1e-9,percentile(loEvents,used,.9))/Math.max(.04,percentile(loEvents,used,.5))));
        return new Signature(average,excess,counts,he,le,attackCrest(a),used,populated>=6&&used>=12);
    }
    static double attackCrest(Audio a)throws IOException{
        int ch=a.channels(),block=Math.max(1,a.rate()/50),n=(a.frames()+block-1)/block;
        double[] crest=new double[n],rms=new double[n];double max=0;int used=0;
        for(int b=0;b<n;b++){if((b&127)==0)interrupt();int start=b*block,end=Math.min(a.frames(),start+block);double p=0,peak=0;
            for(int i=start*ch;i<end*ch;i++){double v=a.pcm()[i];p+=v*v;peak=Math.max(peak,Math.abs(v));}
            double r=Math.sqrt(p/Math.max(1,(end-start)*ch));rms[b]=r;max=Math.max(max,r);crest[b]=r>1e-12?db(peak/r):0;
        }
        for(int b=0;b<n;b++)if(rms[b]>max*.0316228&&rms[b]>1e-12)crest[used++]=crest[b];
        return percentile(crest,used,.9);
    }
    static Plan plan(Signature s,double strength){
        ArrayList<Integer> picks=new ArrayList<>();
        if(s.broadband&&strength>0)for(int b=1;b<CENTERS.length-1;b++)if(s.persistence[b]>=.45&&s.excess[b]>5.5)picks.add(b);
        picks.sort((i,j)->Double.compare(s.excess[j]*s.persistence[j],s.excess[i]*s.persistence[i]));
        int size=Math.min(2,picks.size());int[] bands=new int[size];double[] cuts=new double[size];
        for(int i=0;i<size;i++){bands[i]=picks.get(i);cuts[i]=-clamp((s.excess[bands[i]]-5)*.22,.25,1.5)*strength;}
        return new Plan(bands,cuts,strength,s);
    }
    static Biquad bell(int rate,double hz,double gain,double q){
        double A=Math.pow(10,gain/40),w=2*Math.PI*hz/rate,al=Math.sin(w)/(2*q),c=Math.cos(w);
        return new Biquad(1+al*A,-2*c,1-al*A,1+al/A,-2*c,1-al/A);
    }
    static void resonance(Audio a,Plan plan)throws IOException{
        if(plan.bands.length==0)return;int ch=a.channels();Biquad[][] f=new Biquad[ch][plan.bands.length];
        for(int c=0;c<ch;c++)for(int b=0;b<plan.bands.length;b++)f[c][b]=bell(a.rate(),CENTERS[plan.bands[b]],plan.cuts[b],3.5);
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();for(int c=0;c<ch;c++){int j=i*ch+c;double v=a.pcm()[j];for(Biquad bi:f[c])v=bi.tick(v);a.pcm()[j]=(float)v;}}
    }
    static String describe(Plan p){
        if(p.bands.length==0)return "No persistent broadband resonance met the conservative threshold.";
        StringBuilder b=new StringBuilder();for(int i=0;i<p.bands.length;i++){int k=p.bands[i];if(i>0)b.append("; ");b.append(String.format(Locale.US,"%.0f Hz %+.2f dB (%.0f%% of sampled active windows)",CENTERS[k],p.cuts[i],p.source.persistence[k]*100));}return b.toString();
    }
    // Same fixed source targets for both candidates. Reward measured reduction, never the number of filters.
    static double residual(Plan p,Signature s){
        double value=0;
        for(int k:p.bands)value+=clamp(s.excess[k]-5,0,10)*.45;
        if(p.source.broadband){
            if(p.source.highEvent>4)value+=clamp(s.highEvent-4,0,8)*.25;
            if(p.source.lowEvent>5)value+=clamp(s.lowEvent-5,0,8)*.20;
        }return value;
    }
    static void clarity(Audio a,double strength)throws IOException{
        if(strength<=0||a.rate()<10000)return;int ch=a.channels();
        Biquad midLow=bell(a.rate(),290,-.8*strength,.9),midPresence=bell(a.rate(),2300,.6*strength,.85);
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();int j=i*ch;double l=a.pcm()[j],r=ch==2?a.pcm()[j+1]:l,m=(l+r)*.5,s=(l-r)*.5;
            m=midPresence.tick(midLow.tick(m));a.pcm()[j]=(float)(m+s);if(ch==2)a.pcm()[j+1]=(float)(m-s);}
    }
    static Biquad highpass(int rate,double hz){
        double w=2*Math.PI*hz/rate,c=Math.cos(w),al=Math.sin(w)/Math.sqrt(2);
        return new Biquad((1+c)*.5,-(1+c),(1+c)*.5,1+al,-2*c,1-al);
    }
    static Biquad lowpass(int rate,double hz){
        double w=2*Math.PI*Math.min(hz,rate*.45)/rate,c=Math.cos(w),al=Math.sin(w)/Math.sqrt(2);
        return new Biquad((1-c)*.5,1-c,(1-c)*.5,1+al,-2*c,1-al);
    }
    static void rumble(Audio a,double strength)throws IOException{
        if(strength<=0)return;int ch=a.channels();Biquad[] f=new Biquad[ch];for(int c=0;c<ch;c++)f[c]=highpass(a.rate(),25);
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();for(int c=0;c<ch;c++){int j=i*ch+c;double x=a.pcm()[j];a.pcm()[j]=(float)(x+(f[c].tick(x)-x)*strength);}}
    }
    static Translation translation(Audio a)throws IOException{
        int rate=a.rate(),ch=a.channels();Biquad[] hp1=new Biquad[ch],lp1=new Biquad[ch],hp2=new Biquad[ch],lp2=new Biquad[ch];
        for(int c=0;c<ch;c++){hp1[c]=highpass(rate,150);lp1[c]=lowpass(rate,8000);hp2[c]=highpass(rate,300);lp2[c]=lowpass(rate,3500);}
        double energy=0,mono=0,small=0,phone=0;
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();double sum=0;
            for(int c=0;c<ch;c++){double x=a.pcm()[i*ch+c],s=lp1[c].tick(hp1[c].tick(x)),p=lp2[c].tick(hp2[c].tick(x));energy+=x*x;small+=s*s;phone+=p*p;sum+=x;}
            mono+=sum*sum/ch;
        }
        return new Translation(energy>1e-20?10*Math.log10(Math.max(1e-20,mono)/energy):0,energy>1e-20?small/energy:0,energy>1e-20?phone/energy:0,attackCrest(a));
    }
}
