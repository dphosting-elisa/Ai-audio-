package com.sonicworks.studio;
import static com.sonicworks.studio.AudioEngine.*;
/** Five broad EQ controls fitted to relative band energies. No absolute loudness matching. */
final class ReferenceMatch {
    record Plan(double low,double bell1,double bell2,double bell3,double high,int bands,boolean eligible){}
    static Plan fit(StudioDiagnostics.Scan source,StudioDiagnostics.Scan ref,int rate,int refRate,double strength){
        double[] s=source.bands(),r=ref.bands();double[][] x=new double[9][5];double[] y=new double[9],w=new double[9];double mean=0,ws=0;int count=0;
        for(int i=0;i<9;i++){double f=Math.sqrt(StudioDiagnostics.EDGES[i]*StudioDiagnostics.EDGES[i+1]);
            if(StudioDiagnostics.EDGES[i+1]>Math.min(rate,refRate)*.48||s[i]<.003||r[i]<.003)continue;
            double l=Math.log(f/160)/Math.log(2),h=Math.log(f/4500)/Math.log(2);x[i][0]=1/(1+Math.exp(3*l));x[i][4]=1/(1+Math.exp(-3*h));
            double[] hz={250,1000,3200};for(int k=0;k<3;k++){double d=Math.log(f/hz[k])/Math.log(2);x[i][k+1]=Math.exp(-.5*d*d/.8);}
            y[i]=clamp(10*Math.log10(r[i]/s[i]),-8,8);w[i]=Math.sqrt(Math.min(s[i],r[i]));ws+=w[i];mean+=w[i]*y[i];count++;
        }
        if(count<5||ws<=0||strength<=0)return new Plan(0,0,0,0,0,count,false);
        mean/=ws;double[] mx=new double[5],g=new double[5];for(int k=0;k<5;k++){for(int i=0;i<9;i++)mx[k]+=w[i]*x[i][k]/ws;}
        for(int i=0;i<9;i++){y[i]-=mean;for(int k=0;k<5;k++)x[i][k]-=mx[k];}
        // Bounded ridge coordinate descent on approximate broad EQ shapes.
        for(int iter=0;iter<24;iter++)for(int k=0;k<5;k++){double n=0,d=.12;for(int i=0;i<9;i++){double e=y[i]*.5;for(int j=0;j<5;j++)if(j!=k)e-=x[i][j]*g[j];n+=w[i]*x[i][k]*e;d+=w[i]*x[i][k]*x[i][k];}g[k]=clamp(n/d,-1.5,1.5);}
        strength=clamp(strength,0,1);for(int k=0;k<5;k++)g[k]*=strength;
        return new Plan(g[0],g[1],g[2],g[3],g[4],count,true);
    }
}
