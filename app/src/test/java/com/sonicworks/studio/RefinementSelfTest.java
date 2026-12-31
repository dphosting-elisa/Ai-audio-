package com.sonicworks.studio;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static com.sonicworks.studio.RefinementDsp.*;

/** Standalone synthetic checks, also invoked by JUnit on the Android CI runner. */
public final class RefinementSelfTest {
    private static int checks;
    static void check(boolean yes,String reason){if(!yes)throw new AssertionError(reason);checks++;}
    static void close(double a,double b,double eps,String reason){check(Math.abs(a-b)<=eps,reason+": "+a+" != "+b);}
    static Recipe recipe(){return new Recipe("trial",List.of(new Filter(Kind.PEAK,700,1.1,-1.4)),List.of(new Filter(Kind.PEAK,1600,.8,1.8)),0,0);}
    static double[] render(double[] x,Recipe recipe,int rate,int block)throws Exception{
        double[] y=new double[x.length];State s=new State(recipe,rate);
        for(int k=0;k<x.length;k+=block)s.process(x,k,y,k,Math.min(block,x.length-k));
        return y;
    }
    private static double response(Filter f,int rate,double hz){
        double[] c=coefficients(f,rate);double w=2*Math.PI*hz/rate;
        double x=c[0]+c[1]*Math.cos(w)+c[2]*Math.cos(2*w),y=-c[1]*Math.sin(w)-c[2]*Math.sin(2*w);
        double u=1+c[4]*Math.cos(w)+c[5]*Math.cos(2*w),v=-c[4]*Math.sin(w)-c[5]*Math.sin(2*w);
        return 20*Math.log10(Math.hypot(x,y)/Math.hypot(u,v));
    }
    static void runChecks()throws Exception{
        checks=0;Random rng=new Random(1234);double[] x=new double[32772];for(int i=0;i<x.length;i++)x[i]=rng.nextGaussian()*.04;
        Recipe none=new Recipe("bypass",List.of(),List.of(),0,0);
        check(Arrays.equals(x,render(x,none,48000,512)),"exact bypass");
        for(int rate:new int[]{44100,48000,96000}){
            double[] y=render(x,recipe(),rate,x.length);
            check(Arrays.equals(y,render(x,recipe(),rate,222)),"block parity "+rate);
            double[] swap=x.clone();for(int j=0;j<swap.length;j+=2){swap[j]=x[j+1];swap[j+1]=x[j];}
            double[] sy=render(swap,recipe(),rate,512);
            double swapErr=0;for(int j=0;j<y.length;j+=2){swapErr=Math.max(swapErr,Math.abs(sy[j]-y[j+1]));swapErr=Math.max(swapErr,Math.abs(sy[j+1]-y[j]));}
            close(swapErr,0,1e-15,"channel swap");
            Recipe sideOnly=new Recipe("side",List.of(),recipe().side(),0,0);
            double[] yy=render(x,sideOnly,rate,2048);
            double midErr=0;for(int j=0;j<x.length;j+=2)midErr=Math.max(midErr,Math.abs((x[j]+x[j+1])*.5-(yy[j]+yy[j+1])*.5));
            close(midErr,0,1e-15,"side-only preserves mid");
            for(int j=0;j<swap.length;j+=2)swap[j+1]=swap[j];
            check(Arrays.equals(swap,render(swap,sideOnly,rate,222)),"mono remains exact");
            check(Arrays.equals(new double[8192],render(new double[8192],recipe(),rate,222)),"silence");
            close(response(new Filter(Kind.PEAK,1800,.65,1.8),rate,1800),1.8,1e-8,"peak frequency response");
            close(response(new Filter(Kind.LOW,100,.9998489885977783,-1.5),rate,0),-1.5,1e-7,"shelf DC");
            close(response(new Filter(Kind.LOW,100,.707,-1.5),rate,rate/2.0),0,1e-8,"shelf Nyquist");
            for(var a:RefinementRecipes.ANCHORS){
                check(Arrays.equals(render(x,a.recipe(),rate,x.length),render(x,a.recipe(),rate,510)),"anchor block continuity");
                check(RefinementRecipes.find(a.sha256(),48000,2)==a.recipe(),"exact file identity");
                check(RefinementRecipes.find(a.sha256(),44100,2)==null,"wrong anchor rate denied");
            }
        }
        check(RefinementRecipes.find("52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a",48000,2)==null,"newer filename alias denied");
        check(RefinementRecipes.findVerifiedTransfer("52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a",
            "531d9d51a0d32975151c34760ca61749e7fb9182a5e00dd0306bbdfe8588959d",48000,2)==RefinementRecipes.ANCHORS.get(3).recipe(),"phone source paired identity");
        check(RefinementRecipes.findVerifiedTransfer("52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a","wrong pcm",48000,2)==null,"transfer rejects different audio");
        check(RefinementRecipes.findVerifiedTransfer("wrong file","531d9d51a0d32975151c34760ca61749e7fb9182a5e00dd0306bbdfe8588959d",48000,2)==null,"transfer rejects different file");
        check(RefinementRecipes.findVerifiedTransfer("52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a",
            "531d9d51a0d32975151c34760ca61749e7fb9182a5e00dd0306bbdfe8588959d",44100,2)==null,"transfer rejects resampling");
        check(RefinementRecipes.find("One Step Closer.wav",48000,2)==null,"title rejected");
        boolean invalid=false;try{new State(new Recipe("invalid",List.of(new Filter(Kind.PEAK,24000,1,1)),List.of(),0,0),48000);}catch(IllegalArgumentException e){invalid=true;}check(invalid,"Nyquist validation");
        invalid=false;try{new Filter(Kind.PEAK,100,Double.NaN,1);}catch(IllegalArgumentException e){invalid=true;}check(invalid,"nonfinite Q rejected");
        invalid=false;try{render(new double[]{0,Double.NaN},recipe(),48000,2);}catch(IllegalArgumentException e){invalid=true;}check(invalid,"nonfinite input rejected");
        float[] f=new float[x.length];for(int i=0;i<x.length;i++)f[i]=(float)x[i];float[] saved=f.clone();
        check(RefinementDsp.render(f,48000,none)==f,"application bypass reuses exact PCM");
        float[] out=RefinementDsp.render(f,48000,recipe());check(Arrays.equals(f,saved)&&out!=f,"source unchanged");
        float[] out2=new float[f.length];RefinementDsp.renderInto(f,out2,48000,recipe(),1);check(Arrays.equals(out,out2),"single Float64 cast boundary");
        check(!RefinementAdvisor.analyse(new float[48000*2*2],48000).proposed(),"silence advisor bypass");
        float[] tone=new float[48000*2*3];for(int j=0;j<tone.length/2;j++)tone[j*2]=tone[j*2+1]=(float)(.12*Math.sin(2*Math.PI*1000*j/48000));
        check(!RefinementAdvisor.analyse(tone,48000).proposed(),"isolated tone advisor bypass");
        // Wideband context with a persistent localized 800 Hz elevation, synthetic not a song.
        float[] broad=new float[48000*2*4];
        for(int j=0;j<broad.length/2;j++){
            double t=j/48000.0;float n=(float)(.04*rng.nextGaussian());
            broad[2*j]=(float)(n+.095*Math.sin(2*Math.PI*800*t)+.025*Math.sin(2*Math.PI*630*t)+.025*Math.sin(2*Math.PI*1000*t));
            broad[2*j+1]=broad[2*j];
        }
        var advice=RefinementAdvisor.analyse(broad,48000);check(advice.proposed(),"localized advisory example");check(advice.recipe().eq().size()+advice.recipe().side().size()==1,"one conservative bell");
        var f0=advice.recipe().eq().isEmpty()?advice.recipe().side().get(0):advice.recipe().eq().get(0);check(f0.db()==-.75,"bounded advisory cut, never widening");
        System.out.println("Refinement standalone checks: "+checks+" PASS");
    }
    public static void main(String[] args)throws Exception{
        if(args.length==0){runChecks();return;}
        // Python produces little-endian Float64 synthetic inputs; return raw Float64 output for comparison.
        if(args.length!=4)throw new IllegalArgumentException("anchor-index rate in.f64 out.f64");
        int which=Integer.parseInt(args[0]),rate=Integer.parseInt(args[1]);
        byte[] raw=Files.readAllBytes(Path.of(args[2]));if(raw.length%16!=0)throw new IOException("Not stereo F64");
        double[] x=new double[raw.length/8];ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().get(x);
        double[] y=render(x,RefinementRecipes.ANCHORS.get(which).recipe(),rate,510);
        ByteBuffer b=ByteBuffer.allocate(raw.length).order(ByteOrder.LITTLE_ENDIAN);b.asDoubleBuffer().put(y);Files.write(Path.of(args[3]),b.array());
    }
}
