package com.sonicworks.studio;

import java.util.*;
import static com.sonicworks.studio.RefinementDsp.*;

public final class Research10GuidanceTest {
    private static int count;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);count++;System.out.println("PASS "+name);}
    static Recipe none(){return new Recipe("Bypass",List.of(),List.of(),0,0);}
    static Recipe bell(String name,double hz,boolean side){var fs=List.of(new Filter(Kind.PEAK,hz,.9,-.75));return new Recipe(name,side?List.of():fs,side?fs:List.of(),0,0);}
    static RefinementAdvisor.Advice narrow(double hz,int votes,boolean side){
        var e=new RefinementAdvisor.Evidence(hz,100,votes,6,1);
        return new RefinementAdvisor.Advice(bell("Narrow",hz,side),"fixture",side?List.of():List.of(e),side?List.of(e):List.of(),100);
    }
    static RefinementBroadAdvisor.Advice broad(double hz,int votes){
        return new RefinementBroadAdvisor.Advice(bell("Broad",hz,false),List.of(new RefinementBroadAdvisor.Evidence(hz,100,votes,3)),List.of(),null,null,null,100,100);
    }
    static float[] noise(int rate,int seconds) {
        Random r=new Random(901);float[] out=new float[2*rate*seconds];double a=0,b=0;
        for(int i=0;i<out.length;i+=2){double w=r.nextGaussian()*.04,z=r.nextGaussian()*.04;a=.90*a+.10*w;b=.9*b+.1*z;out[i]=(float)(a+w*.2);out[i+1]=(float)(.8*a+.35*b+z*.08+w*.12);}
        return out;
    }
    record Trial(RefinementAdvisor.Advice n,RefinementBroadAdvisor.Advice b,RefinementGuidance.Choice choice){}
    static Trial analyse(float[] pcm,int rate)throws Exception{
        int hash=Arrays.hashCode(pcm);
        var n=RefinementAdvisor.analyse(pcm,rate);var b=RefinementBroadAdvisor.analyse(pcm,rate);
        if(hash!=Arrays.hashCode(pcm))throw new AssertionError("source changed");
        return new Trial(n,b,RefinementGuidance.choose(n,b));
    }
    public static void main(String[] args)throws Exception{
        check(RefinementGuidance.choose(narrow(800,75,false),broad(315,96)).recipe().name().equals("Broad"),"well-separated stronger broad support gets first audition");
        check(RefinementGuidance.choose(narrow(800,75,false),broad(630,96)).recipe().name().equals("Narrow"),"overlap retains single narrow corrective route");
        check(RefinementGuidance.choose(narrow(800,80,false),broad(315,91)).recipe().name().equals("Narrow"),"ambiguous evidence retains single narrow route");
        check(RefinementGuidance.choose(narrow(800,80,true),broad(800,97)).recipe().name().equals("Broad"),"side and stereo evidence not treated as same process");
        var pair=new Recipe("Two broad bells",List.of(new Filter(Kind.PEAK,315,.9,-.75),new Filter(Kind.PEAK,1000,.9,-.75)),List.of(),0,0);
        var weak=new RefinementBroadAdvisor.Advice(pair,List.of(new RefinementBroadAdvisor.Evidence(315,100,99,3),new RefinementBroadAdvisor.Evidence(1000,100,65,3)),List.of(),null,null,null,100,100);
        check(RefinementGuidance.choose(narrow(2500,80,false),weak).recipe().name().equals("Narrow"),"two-filter plan does not hide weaker second bell");
        for(boolean a:new boolean[]{true,false}){
            var blind=new RefinementBlindTrial(a);
            check(blind.isRefined(false)!=blind.isRefined(true)&&blind.label(blind.isRefined(false)).equals("A"),"blind mapping bijective "+a);
            check(blind.result(RefinementBlindTrial.Preference.A).contains("Preference: "+(a?"Refined":"Original")+".")&&blind.result(RefinementBlindTrial.Preference.B).contains("Preference: "+(a?"Original":"Refined")+"."),"blind preference attribution "+a);
            check(blind.result(RefinementBlindTrial.Preference.NO_PREFERENCE).contains("Preference: No preference.")&&blind.result(RefinementBlindTrial.Preference.REVEAL_ONLY).contains("Preference: Not recorded."),"blind neutral and reveal-only "+a);
        }
        for(int sr:new int[]{44100,48000}){
            float[] base=noise(sr,16);
            var neutral=analyse(base,sr);
            check(neutral.choice.recipe().bypass(),"neutral correlated broadband control "+sr);
            check(analyse(new float[2*sr*4],sr).choice.recipe().bypass(),"silence bypass "+sr);
            check(analyse(Arrays.copyOf(base,1024),sr).choice.recipe().bypass(),"short source bypass "+sr);
            var boost=render(base,sr,new Recipe("Injected broad excess",List.of(new Filter(Kind.PEAK,750,.9,6)),List.of(),0,0));
            var broad=analyse(boost,sr);
            check(!broad.b.tonal().bypass()&&!broad.choice.recipe().bypass(),"persistent broad contrast detected "+sr);
            check(broad.choice.recipe().eq().stream().allMatch(f->f.db()<0&&f.db()>=-1.25)&&broad.choice.recipe().side().isEmpty(),"bounded no-widening guided route "+sr);
            float[] corrected=render(boost,sr,broad.choice.recipe());
            var post=analyse(corrected,sr);
            double target=broad.choice.recipe().eq().get(0).hz();
            double before=broad.b.evidence().stream().min(Comparator.comparingDouble(e->Math.abs(e.hz()-target))).orElseThrow().medianDb();
            double after=post.b.evidence().stream().min(Comparator.comparingDouble(e->Math.abs(e.hz()-target))).orElseThrow().medianDb();
            check(after<before-.1,"injected contrast reduced "+sr+" ("+String.format(Locale.US,"%.3f -> %.3f dB",before,after)+")");
            float[] swapped=boost.clone();for(int i=0;i<swapped.length;i+=2){float x=swapped[i];swapped[i]=swapped[i+1];swapped[i+1]=x;}
            check(analyse(swapped,sr).choice.recipe().equals(broad.choice.recipe()),"channel-swap plan symmetry "+sr);
            System.arraycopy(base,boost.length/4,boost,boost.length/4,boost.length-boost.length/4);
            check(analyse(boost,sr).choice.recipe().bypass(),"first-quarter-only broad excess bypass "+sr);
            float[] mono=base.clone();for(int i=0;i<mono.length;i+=2)mono[i+1]=mono[i];
            var m=analyse(mono,sr);
            check(m.b.openPresence()==null&&m.b.focusPresence()==null&&m.b.focusBass()==null,"dual mono cannot suggest spatial widening/focusing "+sr);
            float[] tone=new float[base.length];
            for(int i=0;i<tone.length;i+=2){float t=(float)(.1*Math.sin(2*Math.PI*800*i/(2*sr)));tone[i]=tone[i+1]=t;}
            check(analyse(tone,sr).choice.recipe().bypass(),"isolated tone not judged a defect "+sr);
        }
        System.out.println("PASS "+count+" checks; synthetic and routing evidence only, not subjective quality.");
    }
}
