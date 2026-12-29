package com.sonicworks.studio;
import java.util.Random;
import static com.sonicworks.studio.RefinementDsp.*;

/** Deterministic signals, not a substitute for music listening. */
public final class RefinementBroadSelfTest {
    private static int checks;
    private static void check(boolean v,String why){if(!v)throw new AssertionError(why);checks++;}
    static void run()throws Exception{
        checks=0;int rate=48000,frames=rate*5;
        float[] x=new float[frames*2];
        var s=RefinementBroadAdvisor.analyse(x,rate);
        check(s.tonal().bypass()&&s.active()==0,"Silence bypass");
        check(s.openPresence()==null&&s.focusPresence()==null&&s.focusBass()==null,"Silence spatial bypass");
        for(int j=0;j<frames;j++)x[2*j]=x[2*j+1]=(float)(.2*Math.sin(2*Math.PI*630*j/rate));
        s=RefinementBroadAdvisor.analyse(x,rate);check(s.tonal().bypass(),"Isolated tone is not broad excess");
        check(s.openPresence()==null&&s.focusPresence()==null,"Mono cannot justify opening");
        // Deterministic dense multitone: elevated broad group with active shoulders and stereo presence.
        double[] hz={250,315,400,500,560,630,710,800,1000,1250,1600,2000,2500,3150};
        Random random=new Random(921875);double[] phase=new double[hz.length];
        for(int i=0;i<hz.length;i++)phase[i]=random.nextDouble()*2*Math.PI;
        for(int j=0;j<frames;j++){
            double m=0,side=0;
            for(int i=0;i<hz.length;i++){
                double a=hz[i]>=500&&hz[i]<=800?.065:.018, p=2*Math.PI*hz[i]*j/rate+phase[i];
                m+=a*Math.sin(p);side+=a*.43*Math.cos(p);
            }
            x[2*j]=(float)(m+side);x[2*j+1]=(float)(m-side);
        }
        s=RefinementBroadAdvisor.analyse(x,rate);
        check(!s.tonal().bypass(),"Persistent broadband excess proposal");
        check(s.tonal().eq().size()<=2&&s.tonal().eq().stream().allMatch(f->f.db()<0&&f.db()>=-1.25),"Bounded attenuation");
        check(s.openPresence()!=null&&s.focusPresence()!=null,"Measured band allows opposite explicit intentions");
        check(s.tonal().side().isEmpty(),"No automatic side processing");
        for(int j=0;j<x.length;j+=2){float t=x[j];x[j]=x[j+1];x[j+1]=t;}
        var swapped=RefinementBroadAdvisor.analyse(x,rate);
        check(s.tonal().equals(swapped.tonal()),"Channel-swap tonal invariance");
        check(s.spatial().equals(swapped.spatial()),"Channel-swap spatial invariance");
        check(s.openPresence().equals(swapped.openPresence()),"Channel-swap creative suggestion");
        check(RefinementBroadAdvisor.analyse(new float[16],rate).tonal().bypass(),"Short source bypass");
        x[0]=Float.NaN;try{RefinementBroadAdvisor.analyse(x,rate);throw new AssertionError("Nonfinite source admitted");}catch(IllegalArgumentException expected){checks++;}
        System.out.println("Refinement broad advisor: "+checks+"/"+checks+" checks PASS");
    }
    public static void main(String[] args)throws Exception{run();}
}
