package com.sonicworks.studio;

import java.io.IOException;
import java.util.Arrays;

/** Literal Astra profile recipe with explicit caller-supplied regions and reference ceiling.
 * No automatic region selection. Absolute FFT-power ceilings are not transferable defaults.
 */
final class AstraProfile {
    private static final int N=2048,H=256,B=1025,RATE=48000;
    private static final double[] WINDOW=new double[N];
    static{for(int i=0;i<N;i++)WINDOW[i]=.5-.5*Math.cos(2*Math.PI*i/N);}
    record Region(double start,double end){}
    private AstraProfile(){}
    static HissProfileCandidate.Frozen learn(AudioEngine.Audio a,Region[] regions,int[] referenceIndices,double[] ceiling)throws IOException{
        if(a==null||a.rate()!=RATE||a.channels()!=2||a.frames()<N||regions==null||regions.length<1||
                referenceIndices==null||referenceIndices.length<1||ceiling==null||ceiling.length!=B)
            throw new IllegalArgumentException("Explicit 48 kHz stereo profile required");
        regions=regions.clone();referenceIndices=referenceIndices.clone();ceiling=ceiling.clone();
        boolean[] seen=new boolean[regions.length];
        for(int i:referenceIndices){if(i<0||i>=regions.length||seen[i])throw new IllegalArgumentException("Invalid reference index");seen[i]=true;}
        for(double c:ceiling)if(!Double.isFinite(c)||c< -200||c>100)throw new IllegalArgumentException("Invalid FFT ceiling");
        double[] times=new double[regions.length];float[][] anchors=new float[regions.length][B];
        double[] re=new double[N],im=new double[N];
        for(int i=0;i<regions.length;i++){
            AudioEngine.interrupt();Region r=regions[i];
            if(r==null||!Double.isFinite(r.start)||!Double.isFinite(r.end)||r.start<0||r.end<=r.start||
                    r.end>a.frames()/(double)RATE||r.end-r.start>30)
                throw new IllegalArgumentException("Invalid reference region");
            times[i]=(r.start+r.end)/2;if(i>0&&times[i]<=times[i-1])throw new IllegalArgumentException("Region centres must increase");
            anchors[i]=measure(a,r,re,im);
        }
        return fit(times,anchors,referenceIndices,ceiling);
    }
    static float[] measure(AudioEngine.Audio a,Region r)throws IOException{
        if(a==null||a.rate()!=RATE||a.channels()!=2||r==null||!Double.isFinite(r.start)||!Double.isFinite(r.end)||
                r.start<0||r.end<=r.start||r.end>a.frames()/(double)RATE||r.end-r.start>30)
            throw new IllegalArgumentException("Invalid reference region");
        return measure(a,r,new double[N],new double[N]);
    }
    private static float[] measure(AudioEngine.Audio a,Region r,double[] re,double[] im)throws IOException{
            int start=(int)(r.start*RATE),end=(int)(r.end*RATE);
            if(end-start<N)throw new IllegalArgumentException("Region shorter than FFT");
            int rows=(end-start-N)/H+1;
            // Source already retained by caller; account for the long region's
            // input, Gaussian temporary and output matrices, with spare headroom.
            long need=3L*rows*B*4+32L*1024*1024;
            if(AudioEngine.availableHeap()<need)throw new AudioEngine.MemoryAdmissionException("Insufficient heap for Astra region");
            float[][] power=new float[rows][B];
            for(int t=0;t<rows;t++){
                AudioEngine.interrupt();int pos=start+t*H;
                for(int c=0;c<2;c++){
                    Arrays.fill(im,0);
                    for(int j=0;j<N;j++){float v=a.pcm()[(pos+j)*2+c];if(!Float.isFinite(v))throw new IOException("Nonfinite profile source");re[j]=v*WINDOW[j];}
                    StudioDiagnostics.fft(re,im);
                    for(int b=0;b<B;b++)power[t][b]+=(float)((re[b]*re[b]+im[b]*im[b])*.5);
                }
            }
            return anchor(power,r.end-r.start>1.2);

    }
    static float[] anchor(float[][] power,boolean longRegion)throws IOException{
        if(power==null||power.length==0)throw new IllegalArgumentException("Empty spectrum");
        float[][] p=longRegion?HissSpectralCore.gaussian(power,4,5):power;
        float[] column=new float[p.length];double[] log=new double[B];
        double index=(longRegion?.03:.5)*(p.length-1);int k=(int)Math.floor(index);double f=index-k;
        for(int b=0;b<B;b++){
            AudioEngine.interrupt();for(int t=0;t<p.length;t++)column[t]=p[t][b];Arrays.sort(column);
            double q=column[k]+f*((double)column[Math.min(k+1,column.length-1)]-column[k]);
            if(!longRegion)q=(float)((float)q*1.34f);
            double d=10*Math.log10(Math.max(1e-20,q));log[b]=longRegion?d:(float)d;
        }
        double[] kernel=new double[81];double sum=0;
        for(int j=-40;j<=40;j++){kernel[j+40]=Math.exp(-.5*j*j/100.0);sum+=kernel[j+40];}
        float[] out=new float[B];
        for(int b=0;b<B;b++){
            double v=0;for(int j=-40;j<=40;j++){int k2=b+j;if(k2<0)k2=-k2-1;if(k2>=B)k2=2*B-k2-1;v+=kernel[j+40]*log[k2];}
            out[b]=(float)(v/sum);
        }
        return out;
    }
    static HissProfileCandidate.Frozen fit(double[] times,float[][] anchors,int[] indices,double[] ceiling){
        float[][] bounded=new float[anchors.length][B];float[] values=new float[indices.length];
        for(int b=0;b<B;b++){
            for(int j=0;j<indices.length;j++)values[j]=anchors[indices[j]][b];Arrays.sort(values);
            double ref=values.length%2==1?values[values.length/2]:((double)values[values.length/2-1]+values[values.length/2])/2;
            ref=Math.min(ref,ceiling[b]);
            for(int i=0;i<anchors.length;i++)bounded[i][b]=(float)Math.max(ref-3,Math.min(ref+3.2,anchors[i][b]));
        }
        return new HissProfileCandidate.Frozen(times,bounded);
    }
}
