package com.sonicworks.studio;

import java.io.IOException;
import java.util.Arrays;

/** Research-only candidate proof. Same frozen source locations, never reselect targets after DSP. */
final class HissCandidateProof {
    private static final int N=HissEvidence.N,B=N/2+1;
    private static final int LO=(int)Math.ceil(4000.0*N/48000),HI=(int)Math.floor(12000.0*N/48000);
    private static final double[] W=new double[N];
    static {for(int i=0;i<N;i++)W[i]=.5-.5*Math.cos(2*Math.PI*i/N);}
    record Result(boolean technicalSafe,boolean safe,boolean objective,boolean adaptiveEligible,double medianTargetDb,
                  double targetCoverage,double worstProtectedLowDb,double worstProtectedTonalDb,
                  double worstProtectedResidualDb,double loudnessDelta,double sourcePeakDb,
                  double candidatePeakDb,double correlationDrop,int changedSamples,String detail){}
    private HissCandidateProof(){}
    private static double db(double p){return 10*Math.log10(Math.max(1e-25,p));}
    private static double median(double[] a,int n){if(n==0)return 0;Arrays.sort(a,0,n);return n%2==0?(a[n/2-1]+a[n/2])/2:a[n/2];}
    private static double correlation(double l,double r,double cross){return l>1e-20&&r>1e-20?cross/Math.sqrt(l*r):0;}
    private static boolean active(HissEvidence.Region r){return r.kind()==HissEvidence.Kind.PROTECTED||r.kind()==HissEvidence.Kind.UNCERTAIN;}
    static Result verify(float[] source,float[] candidate,int rate,int ch,HissEvidence.Evidence evidence)throws IOException{
        if(source==null||candidate==null||source.length!=candidate.length||source.length==0||
                (ch!=1&&ch!=2)||source.length%ch!=0||rate!=48000||evidence==null)
            throw new IllegalArgumentException("Invalid proof input");
        DeliveryMeter before=new DeliveryMeter(rate,ch),after=new DeliveryMeter(rate,ch);
        int changed=0,railsBefore=0,railsAfter=0;double l0=0,r0=0,c0=0,l1=0,r1=0,c1=0;
        for(int i=0;i<source.length;i+=ch){
            if((i&65535)==0)AudioEngine.interrupt();
            for(int c=0;c<ch;c++){
                float x=source[i+c],y=candidate[i+c];
                if(!Float.isFinite(x)||!Float.isFinite(y)||Math.abs(x)>16||Math.abs(y)>16)throw new IOException("Invalid PCM");
                if(Float.floatToRawIntBits(x)!=Float.floatToRawIntBits(y))changed++;
                if(Math.abs(x)>=1)railsBefore++;if(Math.abs(y)>=1)railsAfter++;
                before.putSample(x);after.putSample(y);
            }
            if(ch==2){
                double x=source[i],y=source[i+1],u=candidate[i],v=candidate[i+1];
                l0+=x*x;r0+=y*y;c0+=x*y;l1+=u*u;r1+=v*v;c1+=u*v;
            }
        }
        var m0=before.finish();var m1=after.finish();
        double delta=m1.lufs()-m0.lufs(),corrDrop=ch==2?correlation(l0,r0,c0)-correlation(l1,r1,c1):0;
        double worstLow=0,worstTonal=0,worstResidual=-250;
        double[] reductions=new double[evidence.regions().size()];int targets=0,passing=0,protectedCount=0;
        double[] a=new double[B],b=new double[B],re=new double[N],im=new double[N];
        for(var region:evidence.regions()){
            AudioEngine.interrupt();int start=region.start();
            if(start<0||(long)start+HissEvidence.FRAMES>source.length/ch)throw new IOException("Frozen evidence outside source");
            if(!active(region)&&region.kind()!=HissEvidence.Kind.QUIET_BROADBAND)continue;
            power(source,ch,start,a,re,im);power(candidate,ch,start,b,re,im);
            if(region.kind()==HissEvidence.Kind.QUIET_BROADBAND){
                double cut=db(sum(a,LO,HI))-db(sum(b,LO,HI));reductions[targets++]=cut;if(cut>=1.5)passing++;
            }else{
                protectedCount++;
                double p=sum(a,1,LO),q=sum(b,1,LO);
                if(p>1e-8)worstLow=Math.max(worstLow,Math.abs(db(p)-db(q)));
                // Preserve high-band salient peaks chosen only on the source.
                for(int j=LO+3;j<HI-3;j++){
                    double neighbor=(a[j-3]+a[j-2]+a[j+2]+a[j+3])/4;
                    if(a[j]>Math.max(1e-7,10*neighbor)&&a[j]>=a[j-1]&&a[j]>=a[j+1]){
                        double p3=a[j-1]+a[j]+a[j+1],q3=b[j-1]+b[j]+b[j+1];
                        worstTonal=Math.max(worstTonal,Math.abs(db(p3)-db(q3)));
                    }
                }
                double energy=0,residual=0;
                for(int i=start*ch;i<(start+HissEvidence.FRAMES)*ch;i++){
                    double x=source[i],d=x-candidate[i];energy+=x*x;residual+=d*d;
                }
                if(energy>1e-12)worstResidual=Math.max(worstResidual,db(residual/energy));
            }
        }
        double med=median(reductions,targets),coverage=targets==0?0:(double)passing/targets;
        // Initial conservative hypotheses. These are not calibrated perceptual limits.
        boolean technicalSafe=railsAfter<=railsBefore&&m1.truePeakDb()<=Math.min(0,m0.truePeakDb()+.10)&&
                Math.abs(delta)<=.35&&corrDrop<=.015;
        boolean safe=technicalSafe&&worstLow<=.35&&worstTonal<=.5&&worstResidual<=-28;
        boolean objective=targets>=4&&med>=3&&coverage>=.75;
        boolean eligible=safe&&objective&&evidence.supported()&&protectedCount>=4&&changed>0;
        return new Result(technicalSafe,safe,objective,eligible,med,coverage,worstLow,worstTonal,worstResidual,delta,
                m0.truePeakDb(),m1.truePeakDb(),corrDrop,changed,
                eligible?"Provisional evidence and preservation gates passed; audition still required.":
                !technicalSafe?"Technical safety gate refused candidate.":!safe?"Musical preservation warning; not eligible for Adaptive.":!objective?"Insufficient frozen-target improvement.":"Adaptive evidence insufficient.");
    }
    private static double sum(double[] p,int a,int b){double s=0;for(int i=a;i<b;i++)s+=p[i];return s;}
    private static void power(float[] x,int ch,int start,double[] p,double[] re,double[] im)throws IOException{
        Arrays.fill(p,0);
        for(int t=0;t<8;t++){
            AudioEngine.interrupt();
            for(int c=0;c<ch;c++){
                Arrays.fill(im,0);
                int pos=start+t*N;for(int i=0;i<N;i++)re[i]=x[(pos+i)*ch+c]*W[i];
                StudioDiagnostics.fft(re,im);
                for(int b=0;b<B;b++)p[b]+=(re[b]*re[b]+im[b]*im[b])/(8*ch);
            }
        }
    }
}
