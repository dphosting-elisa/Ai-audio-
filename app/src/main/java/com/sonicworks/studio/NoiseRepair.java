package com.sonicworks.studio;

import java.io.IOException;
import java.util.Arrays;
import static com.sonicworks.studio.AudioEngine.*;

/** Explicit conservative spectral noise audition. Quiet audio is not necessarily noise. */
final class NoiseRepair {
    static final int N=2048,H=1024;
    record Outcome(boolean applied,double quietGap,double maxCut,String detail){}
    static Outcome process(Audio a,double strength)throws IOException{
        int frames=a.frames(),ch=a.channels();strength=clamp(strength,0,1);
        if(strength==0||frames<a.rate()*2L)return new Outcome(false,0,0,"Strength zero or recording too short.");
        int count=Math.min(240,Math.max(1,(frames-N)/H+1));
        double[] rms=new double[count];Integer[] order=new Integer[count];int[] starts=new int[count];
        for(int k=0;k<count;k++){interrupt();int start=count==1?0:(int)((long)k*(frames-N)/(count-1));starts[k]=start;order[k]=k;double p=0;for(int i=start*ch;i<(start+N)*ch;i++){double x=a.pcm()[i];p+=x*x;}rms[k]=p/(N*ch);}
        Arrays.sort(order,(i,j)->Double.compare(rms[i],rms[j]));
        double typical=rms[order[count/2]],quiet=rms[order[Math.min(7,count-1)]];
        double gap=10*Math.log10(Math.max(1e-25,typical)/Math.max(1e-25,quiet));
        if(count<12||quiet<1e-12||gap<25)return new Outcome(false,gap,0,"No usable quiet-window noise estimate; audio left unchanged.");
        double[] window=new double[N],noise=new double[N/2+1],power=new double[N/2+1],gain=new double[N/2+1],smooth=new double[N/2+1];
        double[][] re=new double[ch][N],im=new double[ch][N],acc=new double[ch][N];double[] norm=new double[N];
        Arrays.fill(gain,1);
        for(int i=0;i<N;i++)window[i]=Math.sin(Math.PI*(i+.5)/N);
        // Lower spectral estimate across eight quiet windows; avoid removing intermittent musical content.
        Arrays.fill(noise,Double.POSITIVE_INFINITY);
        for(int k=0;k<8;k++){
            spectrum(a,starts[order[k]],window,re,im,power);
            for(int b=0;b<noise.length;b++)noise[b]=Math.min(noise[b],power[b]);
        }
        double minGain=amp(-4*strength),maxCut=0;
        // Overlap-add ring. Finalize exactly the samples the next input window no longer needs.
        for(int start=-H;start<frames;start+=H){
            interrupt();spectrum(a,start,window,re,im,power);
            for(int b=0;b<gain.length;b++){
                double g=Math.sqrt(Math.max(minGain*minGain,1-strength*.85*noise[b]/Math.max(1e-20,power[b])));
                smooth[b]=clamp(g,minGain,1);
            }
            for(int b=0;b<gain.length;b++){
                double g=(smooth[Math.max(0,b-1)]+2*smooth[b]+smooth[Math.min(gain.length-1,b+1)])*.25;
                gain[b]=.65*gain[b]+.35*g;maxCut=Math.max(maxCut,-db(gain[b]));
            }
            for(int c=0;c<ch;c++){
                for(int b=0;b<N;b++){double g=gain[Math.min(b,N-b)];re[c][b]*=g;im[c][b]*=-g;}
                StudioDiagnostics.fft(re[c],im[c]);
                for(int i=0;i<N;i++){int pos=start+i;if(pos>=0&&pos<frames)acc[c][pos&(N-1)]+=re[c][i]/N*window[i];}
            }
            for(int i=0;i<N;i++){int pos=start+i;if(pos>=0&&pos<frames)norm[pos&(N-1)]+=window[i]*window[i];}
            for(int pos=Math.max(0,start);pos<Math.min(frames,start+H);pos++){
                int slot=pos&(N-1);for(int c=0;c<ch;c++){a.pcm()[pos*ch+c]=(float)(acc[c][slot]/Math.max(1e-12,norm[slot]));acc[c][slot]=0;}norm[slot]=0;
            }
        }
        return new Outcome(true,gap,maxCut,"Quiet-window spectral estimate used; linked gain, original phase and overlap-add. Confirm by listening; quiet music may be affected.");
    }
    private static void spectrum(Audio a,int start,double[] window,double[][] re,double[][] im,double[] power){
        Arrays.fill(power,0);int ch=a.channels(),frames=a.frames();
        for(int c=0;c<ch;c++){Arrays.fill(im[c],0);for(int i=0;i<N;i++){int pos=start+i;re[c][i]=pos>=0&&pos<frames?a.pcm()[pos*ch+c]*window[i]:0;}
            StudioDiagnostics.fft(re[c],im[c]);for(int b=0;b<power.length;b++)power[b]+=re[c][b]*re[c][b]+im[c][b]*im[c][b];
        }
    }
}
