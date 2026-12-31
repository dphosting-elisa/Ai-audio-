package com.sonicworks.studio.dsr;

import java.io.IOException;
import static com.sonicworks.studio.dsr.Dsr01Reconstruction.*;
import static com.sonicworks.studio.dsr.Dsr02Fingerprint.*;

/** Original DSR03 H process(): protect the residual of a SAME-source, already aligned G.
 * Not source separation, not automatic G normalization or production mastering.
 * Reference Python SHA-256 76c3d47dd4babaf115c80f426b9c24d96ccc3a6d3d785d1d514f55e751fb36cb.
 */
public final class Dsr03MusicalProtection {
    static final double[] FREQ={0,3000,4500,6000,12000,15000,20000,24000},WEIGHT={0,0,.4,1,1,.65,.25,0};
    private Dsr03MusicalProtection(){}
    public record Report(int frames,int stftFrames,int validFrames,int maxBlockFrames,double q10Db,double q45Db){}
    private static float[][] timeFilter(float[][] x,double sigma)throws IOException{
        double[] w=gaussianWeights(sigma);int r=w.length/2,n=x.length;float[][] y=new float[n][B];
        for(int i=0;i<n;i++){check();for(int j=0;j<B;j++){double v=0;for(int k=-r;k<=r;k++)v+=x[reflect(i+k,n)][j]*w[k+r];y[i][j]=(float)v;}}
        return y;
    }
    private static double[][] smoothDouble(double[][] x,double t,double f)throws IOException{
        int n=x.length;double[] wt=gaussianWeights(t),wf=gaussianWeights(f);int rt=wt.length/2,rf=wf.length/2;
        double[][] tmp=new double[n][B],out=new double[n][B];
        for(int i=0;i<n;i++){check();for(int j=0;j<B;j++){double v=0;for(int k=-rt;k<=rt;k++)v+=x[reflect(i+k,n)][j]*wt[k+rt];tmp[i][j]=v;}}
        for(int i=0;i<n;i++){check();for(int j=0;j<B;j++){double v=0;for(int k=-rf;k<=rf;k++)v+=tmp[i][reflect(j+k,B)]*wf[k+rf];out[i][j]=v;}}
        return out;
    }
    private static double smoothDouble(double x){x=Math.max(0,Math.min(1,x));return x*x*(3-2*x);}
    private static float absSquared(float a,float b){float m=(float)Math.hypot(a,b);return m*m;}
    public static Report render(Source source,Source alignedG,Sink sink,int rate)throws IOException{
        validate(source,rate);validate(alignedG,rate);int frames=source.frames(),count=(frames+PAD+H-1)/H;
        if(alignedG.frames()!=frames)throw new IOException("H candidate and source lengths differ");
        double[] f=new double[B];float[] freq=new float[B];int highBins=0;
        for(int j=0;j<B;j++){f[j]=j*(double)rate/N;freq[j]=interpolate(f[j],FREQ,WEIGHT);if(f[j]>=3000&&f[j]<14000)highBins++;}
        if(highBins==0)throw new IOException("H activity band unavailable");
        Fourier fft=new Fourier();float[] data=new float[N*2],other=new float[N*2],a=new float[B],b=new float[B],c=new float[B],d=new float[B],power=new float[B],midDb=new float[count],values=new float[count];float max=-Float.MAX_VALUE;
        for(int i=0;i<count;i++){check();frame(source,i,data);fft.forward(data,0,a,b);fft.forward(data,1,c,d);power(a,b,c,d,power);
            midDb[i]=(float)(10f*(float)Math.log10(Math.max(sum(power,f,250,4000),1e-20f)));max=Math.max(max,midDb[i]);
        }
        int valid=0;double duration=frames/(double)rate;
        for(int i=0;i<count;i++){double t=i*H/(double)rate;if(t>1&&t<duration-1&&midDb[i]>max-90)values[valid++]=midDb[i];}
        double q10=quantile(values,valid,.1),q45=quantile(values,valid,.45);
        float[] sourceEmit=new float[H*2];
        Overlap ola=new Overlap(frames,(start,n,residual)->{
            source.read(start,n,sourceEmit,0);
            for(int j=0;j<2*n;j++){sourceEmit[j]-=residual[j];if(!Float.isFinite(sourceEmit[j]))throw new IOException("Nonfinite H sample");}
            sink.write(start,n,sourceEmit);
        });
        float[] rendered=new float[N*2];int maximum=0;
        for(int k=0;k<count;k+=BLOCK){
            check();int lo=Math.max(0,k-HALO),hi=Math.min(count,k+BLOCK+HALO),n=hi-lo;maximum=Math.max(maximum,n);
            float[][] r0=new float[n][B],i0=new float[n][B],r1=new float[n][B],i1=new float[n][B];
            float[][] p=new float[n][B],crossR=new float[n][B],crossI=new float[n][B],p0=new float[n][B],p1=new float[n][B],ridge=new float[n][B];
            float[] broad=new float[n],activity=new float[n],prevMag=new float[B];
            for(int t=0;t<n;t++){check();frame(source,lo+t,data);frame(alignedG,lo+t,other);
                fft.forward(data,0,a,b);fft.forward(data,1,c,d);power(a,b,c,d,p[t]);
                float fluxSum=0;
                for(int j=0;j<B;j++){
                    crossR[t][j]=a[j]*c[j]+b[j]*d[j];crossI[t][j]=b[j]*c[j]-a[j]*d[j];p0[t][j]=absSquared(a[j],b[j]);p1[t][j]=absSquared(c[j],d[j]);
                    float mag=(float)Math.sqrt(p[t][j]+1e-20f);
                    if(t>0&&f[j]>=3000&&f[j]<14000)fluxSum+=Math.max(0,mag-prevMag[j])/Math.max(mag,1e-10f);
                    prevMag[j]=mag;
                }
                broad[t]=fluxSum/highBins;activity[t]=midDb[lo+t];float[] avg=gaussian1(p[t],5);for(int j=0;j<B;j++)ridge[t][j]=p[t][j]/Math.max(avg[j],1e-20f);
                for(int j=0;j<data.length;j++)data[j]-=other[j];fft.forward(data,0,r0[t],i0[t]);fft.forward(data,1,r1[t],i1[t]);
            }
            p=null;ridge=timeFilter(ridge,2);crossR=gaussian2(crossR,3,2);crossI=gaussian2(crossI,3,2);p0=gaussian2(p0,3,2);p1=gaussian2(p1,3,2);
            broad=gaussian1(broad,1);activity=gaussian1(activity,3);
            double[][] conf=new double[n][B];
            for(int t=0;t<n;t++){check();double quiet=1-smoothDouble((activity[t]-q10)/Math.max(q45-q10,1));float attack=smooth((broad[t]-.20f)/.25f);
                for(int j=0;j<B;j++){
                    float r=0;for(int m=-2;m<=2;m++)r=Math.max(r,ridge[t][reflect(j+m,B)]);
                    float tonal=smooth((r-1.3f)/3),coh=clip(absSquared(crossR[t][j],crossI[t][j])/Math.max(p0[t][j]*p1[t][j],1e-20f),0,1),coherent=smooth((coh-.35f)/.55f);
                    conf[t][j]=freq[j]*(.12+.88*quiet)*(1-.92f*tonal)*(1-.80f*coherent)*(1-.75f*attack);
                }
            }
            double[][] mask=smoothDouble(conf,.8,.8);float[] g=new float[B];
            for(int t=k;t<Math.min(k+BLOCK,count);t++){check();int z=t-lo;
                for(int j=0;j<B;j++)g[j]=(float)Math.max(0,Math.min(1,mask[z][j]));
                fft.inverse(r0[z],i0[z],g,rendered,0);fft.inverse(r1[z],i1[z],g,rendered,1);ola.add(t*H,rendered);
            }
        }
        ola.flush(PAD+frames);if(ola.output!=frames)throw new IOException("H output length mismatch");return new Report(frames,count,valid,maximum,q10,q45);
    }
}
