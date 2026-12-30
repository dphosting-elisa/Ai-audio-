package com.sonicworks.studio;
import java.util.*;
import static com.sonicworks.studio.RefinementDsp.*;
public final class Research11CalibrationTest {
    static int count;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);count++;System.out.println("PASS "+name);}
    static Recipe empty(){return new Recipe("None",List.of(),List.of(),0,0);}
    static RefinementBroadAdvisor.Advice evidence(List<RefinementBroadAdvisor.Evidence> ev,double low,double presence){
        return new RefinementBroadAdvisor.Advice(empty(),ev,
            List.of(new RefinementBroadAdvisor.Spatial(200,500,low*.5,-8),new RefinementBroadAdvisor.Spatial(500,1200,low*.5,-8),
                    new RefinementBroadAdvisor.Spatial(1200,4000,presence,-7)),null,null,null,256,250);
    }
    static RefinementBroadAdvisor.Evidence ev(double hz,int eligible,int votes,double median){return new RefinementBroadAdvisor.Evidence(hz,eligible,votes,median);}
    static float[] noise(int rate,int seconds){
        Random r=new Random(277);float[] x=new float[2*rate*seconds];double a=0,b=0;
        for(int i=0;i<x.length;i+=2){double w=r.nextGaussian()*.04,z=r.nextGaussian()*.03;a=.9*a+.1*w;b=.9*b+.1*z;x[i]=(float)(a+.2*w);x[i+1]=(float)(.8*a+.4*b+.1*z);}
        return x;
    }
    public static void main(String[] args)throws Exception{
        var whisky=evidence(List.of(ev(500,211,112,1.99),ev(629.9605,181,100,2.14)),.423,.068);
        var osc=evidence(List.of(ev(500,213,87,1.17),ev(629.9605,214,118,2.02),ev(793.7005,217,101,1.54)),.336,.17);
        var w=RefinementCalibratedAdvisor.clarity(whisky,48000).recipe();var o=RefinementCalibratedAdvisor.clarity(osc,48000).recipe();
        check(w.eq().get(0).hz()==500&&o.eq().get(0).hz()==629.96,"distinct whole-recording centers from two measured fixtures");
        check(w.eq().size()==2&&o.eq().size()==2&&w.eq().get(1).db()>o.eq().get(1).db(),"conditional presence intent uses measured band ratio");
        check(w.side().isEmpty()&&o.side().isEmpty()&&w.preDb()==0&&w.postDb()==0,"no inferred spatial processing or historical gain");
        check(RefinementCalibratedAdvisor.clarity(evidence(List.of(ev(500,211,90,1.99)),.4,.1),48000).recipe().bypass(),"insufficient persistence bypass");
        check(RefinementCalibratedAdvisor.clarity(evidence(List.of(ev(500,99,99,10)),.4,.1),48000).recipe().bypass(),"insufficient distributed coverage bypass");
        var huge=RefinementCalibratedAdvisor.clarity(evidence(List.of(ev(500,250,250,20)),.7,.031),48000).recipe();
        check(huge.eq().get(0).db()==-1.5&&huge.eq().get(1).db()<=.8,"bounded strength");
        check(RefinementCalibratedAdvisor.clarity(evidence(List.of(ev(500,220,180,2)),.3,.01),48000).recipe().eq().size()==1,"weak presence activity cannot lift");
        check(RefinementCalibratedAdvisor.clarity(evidence(List.of(ev(500,220,180,2)),.3,.28),48000).recipe().eq().size()==1,"low-mid relatively small cannot lift");
        check(RefinementCalibratedAdvisor.clarity(whisky,8000).recipe().eq().size()==1,"low-rate presence guard");
        for(int sr:new int[]{44100,48000}){
            float[] pcm=noise(sr,43);int before=Arrays.hashCode(pcm);
            // first segment quiet, second active, tail quiet
            for(int i=0;i<2*sr*20;i++)pcm[i]*=.005f;
            for(int i=2*sr*40;i<pcm.length;i++)pcm[i]*=.005f;
            before=Arrays.hashCode(pcm);
            var range=RefinementExcerpt.select(pcm,sr);
            check(range.frames()==20*sr&&range.start()==20*sr,"active section chosen "+sr);
            var output=RefinementExcerpt.render(pcm,sr,w,range);
            check(Arrays.equals(output.original(),Arrays.copyOfRange(pcm,2*range.start(),2*(range.start()+range.frames()))),"original crop exact "+sr);
            float[] full=RefinementDsp.render(pcm,sr,w);
            check(Arrays.equals(output.refined(),Arrays.copyOfRange(full,2*range.start(),2*(range.start()+range.frames()))),"continuous state crop Float32 bit parity "+sr);
            check(Arrays.hashCode(pcm)==before,"source unchanged "+sr);
            var offset=new RefinementExcerpt.Range(sr*13+137,sr*3+9);
            var out2=RefinementExcerpt.render(pcm,sr,w,offset);
            check(Arrays.equals(out2.refined(),Arrays.copyOfRange(full,2*offset.start(),2*(offset.start()+offset.frames()))),"non-block-aligned crop parity "+sr);
            var shortP=noise(sr,4);
            check(RefinementExcerpt.select(shortP,sr).equals(new RefinementExcerpt.Range(0,sr*4)),"short valid source whole-range audition "+sr);
            try{RefinementExcerpt.select(new float[2*sr*3],sr);throw new AssertionError("silence accepted");}
            catch(IllegalArgumentException expected){check(true,"silence rejected "+sr);}
            try{RefinementExcerpt.render(pcm,sr,w,new RefinementExcerpt.Range(pcm.length/2,sr));throw new AssertionError("invalid range accepted");}
            catch(IllegalArgumentException expected){check(true,"out-of-range rejected "+sr);}
            try{Thread.currentThread().interrupt();RefinementExcerpt.render(pcm,sr,w,offset);throw new AssertionError("cancel failed");}
            catch(java.io.InterruptedIOException expected){check(true,"interrupt propagated "+sr);}finally{Thread.interrupted();}
        }
        System.out.println("PASS "+count+" checks; routing controls and exact excerpt samples, no subjective claim.");
    }
}
