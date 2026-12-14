package com.sonicworks.studio;
import java.io.IOException;
import java.util.Arrays;
import static com.sonicworks.studio.AudioEngine.*;

/** Bounded sampled analysis, fixed absolute scales, no modification of source PCM. */
final class VisualAnalysis {
    static final int WIDTH=480,ROWS=112,SCOPE=129,FFT=2048;
    record Reading(float[] spectrum,int[] density,double lowHz,double highHz,int frames,int rate,int channels,int points){}
    static Reading measure(Audio a,int start,int end)throws IOException{
        if(start<0||end>a.frames()||end<=start)throw new IOException("Invalid visual analysis range");
        int frames=end-start,rate=a.rate(),ch=a.channels();
        double low=Math.max(30,rate/(double)FFT),high=Math.min(20000,rate*.5);
        float[] values=new float[WIDTH*ROWS];Arrays.fill(values,-120);
        double[] re=new double[FFT],im=new double[FFT],win=new double[FFT],power=new double[FFT/2+1];
        double norm=0;for(int i=0;i<FFT;i++){win[i]=.5-.5*Math.cos(2*Math.PI*i/(FFT-1));norm+=win[i]*win[i];}
        int[] binsLo=new int[ROWS],binsHi=new int[ROWS];
        for(int y=0;y<ROWS;y++){double f0=low*Math.pow(high/low,y/(double)ROWS),f1=low*Math.pow(high/low,(y+1.0)/ROWS);binsLo[y]=Math.max(1,Math.min(FFT/2,(int)Math.floor(f0*FFT/rate)));binsHi[y]=Math.max(binsLo[y],Math.min(FFT/2,(int)Math.ceil(f1*FFT/rate)-1));}
        // Three distributed windows in each column, channel power combined (not mono sum).
        for(int col=0;col<WIDTH;col++){
            interrupt();
            for(int k=0;k<3;k++){
                int center=start+(int)((long)(col*3+k)*frames/(WIDTH*3));Arrays.fill(power,0);
                for(int c=0;c<ch;c++){Arrays.fill(im,0);for(int i=0;i<FFT;i++){int pos=center+i-FFT/2;re[i]=pos>=start&&pos<end?a.pcm()[pos*ch+c]*win[i]:0;}
                    StudioDiagnostics.fft(re,im);for(int b=1;b<power.length;b++)power[b]+=(re[b]*re[b]+im[b]*im[b])*(b==FFT/2?1:2)/(FFT*norm*ch);
                }
                for(int y=0;y<ROWS;y++){double max=0;for(int b=binsLo[y];b<=binsHi[y];b++)max=Math.max(max,power[b]);int idx=(ROWS-1-y)*WIDTH+col;values[idx]=Math.max(values[idx],(float)(10*Math.log10(Math.max(1e-12,max))));}
            }
        }
        int[] density=new int[SCOPE*SCOPE];int n=ch==2?Math.min(65536,frames):0;
        for(int k=0;k<n;k++){if((k&4095)==0)interrupt();int i=start+(int)((long)k*frames/n);double l=a.pcm()[2*i],r=a.pcm()[2*i+1],mid=(l+r)*.5,side=(l-r)*.5;
            int x=(int)Math.round(clamp(side,-1,1)*(SCOPE-1)/2+(SCOPE-1)/2.0),y=(int)Math.round(-clamp(mid,-1,1)*(SCOPE-1)/2+(SCOPE-1)/2.0);density[y*SCOPE+x]++;
        }
        return new Reading(values,density,low,high,frames,rate,ch,n);
    }
    static int spectrumColor(double d){
        double v=clamp((d+90)/90,0,1);int r=(int)(15+240*Math.pow(v,2.4)),g=(int)(19+205*v),b=(int)(30+120*Math.sin(v*Math.PI*.85));return 0xff000000|(r<<16)|(g<<8)|b;
    }
}
