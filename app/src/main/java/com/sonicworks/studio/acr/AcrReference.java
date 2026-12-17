package com.sonicworks.studio.acr;

import java.io.IOException;
import java.util.Arrays;

/** Isolated Float64 port of recovered full-song ACR I/K; no production caller. */
public final class AcrReference {
    public static final int RATE=48000, BLOCK=15*RATE, PAD=RATE;
    public enum Profile {
        VALVE_I(3.2,.32,.50), HYBRID_K(4.,0.,.65);
        final double drive,bias,mix;
        Profile(double d,double b,double m){drive=d;bias=b;mix=m;}
    }
    /** Random-access interleaved stereo Float64 store. Implementations must not alias. */
    public interface Store {
        int frames();
        void read(int frame,double[] interleaved,int count)throws IOException;
        void write(int frame,double[] interleaved,int count)throws IOException;
    }
    public record Result(double referenceLufs,double valveGainDb,double tapeGainDb,double commonGainDb,
                         double referencePeakDb,double valveMatchedPeakDb,double tapeMatchedPeakDb){}
    private AcrReference(){}
    private static void check()throws IOException{if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("ACR cancelled");}
    static double[] filter(double[] x,double[] h,double z1,double z2){
        double[] y=new double[x.length];
        for(int i=0;i<x.length;i++){
            double v=x[i],o=h[0]*v+z1;
            z1=h[1]*v-h[4]*o+z2;z2=h[2]*v-h[5]*o;y[i]=o;
        }
        return y;
    }
    static double[] zeroPhase(double[] x,double[] h,double[] zi){
        int n=x.length,p=9;double[] e=new double[n+2*p];
        for(int i=0;i<p;i++){e[i]=2*x[0]-x[p-i];e[p+n+i]=2*x[n-1]-x[n-2-i];}
        System.arraycopy(x,0,e,p,n);
        double[] f=filter(e,h,zi[0]*e[0],zi[1]*e[0]);reverse(f);
        double[] r=filter(f,h,zi[0]*f[0],zi[1]*f[0]);reverse(r);
        return Arrays.copyOfRange(r,p,p+n);
    }
    private static void reverse(double[] a){for(int i=0,j=a.length-1;i<j;i++,j--){double t=a[i];a[i]=a[j];a[j]=t;}}
    // Centered form of SciPy prepad/remove alignment. Same nonzero FIR terms,
    // in ascending source order; zero extension outside input.
    static double[] resample(double[] x,int up,int down,double[] taps)throws IOException{
        int n=(int)(((long)x.length*up+down-1)/down),half=(taps.length-1)/2;
        double[] y=new double[n];
        for(int k=0;k<n;k++){
            if((k&65535)==0)check();
            int pos=k*down+half;
            int first=Math.max(0,(pos-(taps.length-1)+up-1)/up),last=Math.min(x.length-1,pos/up);
            double sum=0;for(int j=first;j<=last;j++)sum+=x[j]*(taps[pos-j*up]*up);
            y[k]=sum;
        }
        return y;
    }
    static double[] shape(double[] hi,Profile p)throws IOException{
        double[] u=resample(hi,8,1,AcrCoefficients.FIR8);
        double bias=Math.tanh(p.bias),den=p.drive*(1-bias*bias);
        for(int i=0;i<u.length;i++){if((i&65535)==0)check();u[i]=(Math.tanh(p.drive*u[i]+p.bias)-bias)/den;}
        double[] z=resample(u,1,8,AcrCoefficients.FIR8);
        for(int i=0;i<z.length;i++)z[i]-=hi[i];
        return zeroPhase(z,AcrCoefficients.HP,AcrCoefficients.HP_ZI);
    }
    static void renderBlock(double[] input,int frames,int offset,int count,double[] valve,double[] tape)throws IOException{
        for(int c=0;c<2;c++){
            double[] v=new double[frames];for(int i=0;i<frames;i++)v[i]=input[2*i+c];
            double[] lo=zeroPhase(v,AcrCoefficients.LP,AcrCoefficients.LP_ZI);
            double[] hi=new double[frames];for(int i=0;i<frames;i++)hi[i]=v[i]-lo[i];
            for(Profile p:Profile.values()){
                double[] delta=shape(hi,p),out=p==Profile.VALVE_I?valve:tape;
                for(int i=0;i<count;i++)out[2*i+c]=v[offset+i]+p.mix*delta[offset+i];
            }
        }
    }
    // Full-file K weighting, causal zero initial state, followed by original
    // pyloudnorm block rounding and strict/inclusive gate distinctions.
    static double loudness(Store x)throws IOException{
        int n=x.frames(),nb=(int)Math.rint((n/(double)RATE-.4)/(.4*.25))+1;
        double[][] energy=new double[2][nb];int[] start=new int[nb],end=new int[nb];
        for(int j=0;j<nb;j++){start[j]=(int)(.4*(j*.25)*RATE);end[j]=Math.min(n,(int)(.4*(j*.25+1)*RATE));}
        double[][] ring=new double[2][19202],state=new double[2][4];double[] buf=new double[2*48000];int gate=0;
        for(int a=0;a<n;a+=48000){check();int count=Math.min(48000,n-a);x.read(a,buf,count);
            for(int i=0;i<count;i++){
                int t=a+i;
                for(int c=0;c<2;c++){
                    double v=buf[2*i+c];double[] s=state[c];
                    for(int k=0;k<2;k++){double[] h=k==0?AcrCoefficients.KS:AcrCoefficients.KH;int q=k*2;
                        double o=h[0]*v+s[q];s[q]=h[1]*v-h[4]*o+s[q+1];s[q+1]=h[2]*v-h[5]*o;v=o;}
                    ring[c][t%ring[c].length]=v*v;
                }
                while(gate<nb&&end[gate]==t+1){
                    for(int c=0;c<2;c++){double sum=0;for(int j=start[gate];j<end[gate];j++)sum+=ring[c][j%ring[c].length];energy[c][gate]=(1.0/(.4*RATE))*sum;}gate++;
                }
            }
        }
        double[] l=new double[nb];double a=0,b=0;int count=0;
        for(int j=0;j<nb;j++){l[j]=-.691+10*Math.log10(energy[0][j]+energy[1][j]);if(l[j]>=-70){a+=energy[0][j];b+=energy[1][j];count++;}}
        if(count==0)return Double.NEGATIVE_INFINITY;
        double relative=-.691+10*Math.log10(a/count+b/count)-10;a=0;b=0;count=0;
        for(int j=0;j<nb;j++)if(l[j]>relative&&l[j]>-70){a+=energy[0][j];b+=energy[1][j];count++;}
        return count==0?Double.NEGATIVE_INFINITY:-.691+10*Math.log10(a/count+b/count);
    }
    static double peak(Store x)throws IOException{
        double max=0;int n=x.frames();
        for(int a=0;a<n;a+=BLOCK){check();int b=Math.min(n,a+BLOCK),l=Math.max(0,a-64),r=Math.min(n,b+64),len=r-l;
            double[] buf=new double[len*2];x.read(l,buf,len);
            for(int c=0;c<2;c++){double[] v=new double[len];for(int i=0;i<len;i++)v[i]=buf[2*i+c];
                double[] z=resample(v,4,1,AcrCoefficients.FIR4);for(int i=(a-l)*4;i<(b-l)*4;i++)max=Math.max(max,Math.abs(z[i]));}
        }
        return 20*Math.log10(max);
    }
    private static void gain(Store x,double g)throws IOException{
        double[] buf=new double[96000];for(int a=0;a<x.frames();a+=48000){check();int n=Math.min(48000,x.frames()-a);x.read(a,buf,n);for(int i=0;i<2*n;i++)buf[i]*=g;x.write(a,buf,n);}
    }
    /** Both candidates are required by original common headroom calculation. */
    public static Result renderPair(Store input,Store valve,Store tape)throws IOException{
        int n=input.frames();
        // API admission, separate from DSP. Caller must supply independent stores.
        if(n<19200||valve.frames()!=n||tape.frames()!=n||input==valve||input==tape||valve==tape)throw new IllegalArgumentException("ACR requires distinct equal-length 48 kHz stereo stores, >=400 ms");
        double ref=loudness(input);if(!Double.isFinite(ref))throw new IOException("No finite reference loudness");
        for(int a=0;a<n;a+=BLOCK){check();int b=Math.min(a+BLOCK,n),l=Math.max(0,a-PAD),r=Math.min(n,b+PAD);
            double[] v=new double[2*(r-l)],i=new double[2*(b-a)],k=new double[2*(b-a)];input.read(l,v,r-l);
            renderBlock(v,r-l,a-l,b-a,i,k);valve.write(a,i,b-a);tape.write(a,k,b-a);
        }
        double ig=ref-loudness(valve),kg=ref-loudness(tape);
        if(!Double.isFinite(ig)||!Double.isFinite(kg))throw new IOException("No finite candidate loudness");
        gain(valve,Math.pow(10,ig/20));gain(tape,Math.pow(10,kg/20));
        double rp=peak(input),ip=peak(valve),kp=peak(tape),shift=Math.min(0,-1.01-Math.max(rp,Math.max(ip,kp)));
        gain(valve,Math.pow(10,shift/20));gain(tape,Math.pow(10,shift/20));
        return new Result(ref,ig,kg,shift,rp,ip,kp);
    }
}
