package com.sonicworks.studio;

import java.io.InterruptedIOException;
import java.util.List;

/** Research-only, ordered Float64 reference. No mastering, clipping or adaptive gain here. */
final class RefinementDsp {
    static final String VERSION="AAR-static-0.1";
    enum Kind { PEAK, LOW }
    record Filter(Kind kind,double hz,double q,double db) {
        Filter {
            if(kind==null||!Double.isFinite(hz)||hz<=0||!Double.isFinite(q)||q<.1||q>20||
                !Double.isFinite(db)||Math.abs(db)>6) throw new IllegalArgumentException("Invalid refinement filter");
        }
    }
    record Recipe(String name,List<Filter> eq,List<Filter> side,double preDb,double postDb) {
        Recipe {
            if(name==null||name.isBlank()||eq==null||side==null||eq.size()>8||side.size()>8||
                !Double.isFinite(preDb)||!Double.isFinite(postDb)||Math.abs(preDb)>12||Math.abs(postDb)>12)
                throw new IllegalArgumentException("Invalid refinement recipe");
            eq=List.copyOf(eq);side=List.copyOf(side);
        }
        boolean bypass(){return eq.isEmpty()&&side.isEmpty()&&preDb==0&&postDb==0;}
    }
    static double amp(double db){return Math.pow(10,db/20);}
    static double[] coefficients(Filter f,int rate){
        if(rate<8000||rate>192000||f.hz()>=rate*.5)throw new IllegalArgumentException("Filter outside native Nyquist");
        double a=Math.pow(10,f.db()/40),w=2*Math.PI*f.hz()/rate,al=Math.sin(w)/(2*f.q()),c=Math.cos(w);
        double[] v;
        if(f.kind()==Kind.PEAK) v=new double[]{1+al*a,-2*c,1-al*a,1+al/a,-2*c,1-al/a};
        else {
            double b=2*Math.sqrt(a)*al;
            v=new double[]{a*((a+1)-(a-1)*c+b),2*a*((a-1)-(a+1)*c),a*((a+1)-(a-1)*c-b),
                (a+1)+(a-1)*c+b,-2*((a-1)+(a+1)*c),(a+1)+(a-1)*c-b};
        }
        double den=v[3];for(int i=0;i<v.length;i++)v[i]/=den;
        return v;
    }
    private static final class Biquad {
        final double[] c;double z1,z2;
        Biquad(Filter f,int rate){c=coefficients(f,rate);}
        double tick(double x){double y=c[0]*x+z1;z1=c[1]*x-c[4]*y+z2;z2=c[2]*x-c[5]*y;return y;}
    }
    /** State belongs to one full recording; never restart filters at block boundaries. */
    static final class State {
        private final Biquad[] left,right,side;
        private final double pre,post;
        private final boolean bypass;
        double l,r;
        State(Recipe plan,int rate){
            if(rate<8000||rate>192000)throw new IllegalArgumentException("Unsupported rate");
            left=filters(plan.eq(),rate);right=filters(plan.eq(),rate);side=filters(plan.side(),rate);
            pre=amp(plan.preDb());post=amp(plan.postDb());bypass=plan.bypass();
        }
        private static Biquad[] filters(List<Filter> fs,int rate){
            Biquad[] result=new Biquad[fs.size()];for(int i=0;i<result.length;i++)result[i]=new Biquad(fs.get(i),rate);return result;
        }
        private static double chain(Biquad[] filters,double x){for(Biquad f:filters)x=f.tick(x);return x;}
        void tick(double a,double b){
            if(!Double.isFinite(a)||!Double.isFinite(b))throw new IllegalArgumentException("Nonfinite PCM");
            if(bypass){l=a;r=b;return;}
            a=chain(left,a)*pre;b=chain(right,b)*pre;
            double m=(a+b)/2,s=chain(side,(a-b)/2);
            l=(m+s)*post;r=(m-s)*post;
            if(!Double.isFinite(l)||!Double.isFinite(r))throw new IllegalArgumentException("Nonfinite refinement result");
        }
        /** Supports arbitrary even-sized blocks and in-place Double arrays. */
        void process(double[] src,int offset,double[] dst,int out,int samples)throws InterruptedIOException {
            if(offset<0||out<0||samples<0||(offset&1)!=0||(out&1)!=0||(samples&1)!=0||samples>src.length-offset||samples>dst.length-out)
                throw new IllegalArgumentException("Invalid stereo block");
            if(src==dst&&offset!=out&&offset<out+samples&&out<offset+samples)throw new IllegalArgumentException("Overlapping stereo blocks");
            for(int j=0;j<samples;j+=2){if((j&32767)==0)interrupt();tick(src[offset+j],src[offset+j+1]);dst[out+j]=l;dst[out+j+1]=r;}
        }
    }
    static void interrupt()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Refinement cancelled");}
    /** Application boundary: Float32 PCM exactly widens to double, cast once after all filters. */
    static float[] render(float[] pcm,int rate,Recipe recipe)throws InterruptedIOException{
        if(pcm.length==0||(pcm.length&1)!=0)throw new IllegalArgumentException("Stereo PCM required");
        State s=new State(recipe,rate);
        boolean bypass=recipe.bypass();
        float[] out=bypass?pcm:new float[pcm.length];
        for(int i=0;i<pcm.length;i+=2){
            if((i&32767)==0)interrupt();s.tick(pcm[i],pcm[i+1]);
            if(!bypass){out[i]=(float)s.l;out[i+1]=(float)s.r;if(!Float.isFinite(out[i])||!Float.isFinite(out[i+1]))throw new IllegalArgumentException("Float boundary overflow");}
        }return out;
    }
    /** Apply a constant gain directly after the Float64 filter path, one final cast only. */
    static void renderInto(float[] pcm,float[] out,int rate,Recipe recipe,double gain)throws InterruptedIOException{
        if(out==pcm||out.length!=pcm.length||pcm.length==0||(pcm.length&1)!=0||!Double.isFinite(gain)||gain<=0)throw new IllegalArgumentException("Invalid render destination/gain");
        State s=new State(recipe,rate);
        for(int i=0;i<pcm.length;i+=2){
            if((i&32767)==0)interrupt();s.tick(pcm[i],pcm[i+1]);out[i]=(float)(s.l*gain);out[i+1]=(float)(s.r*gain);
            if(!Float.isFinite(out[i])||!Float.isFinite(out[i+1]))throw new IllegalArgumentException("Float boundary overflow");
        }
    }
}
