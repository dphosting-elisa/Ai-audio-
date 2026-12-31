package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Small deterministic positive and negative controls; no imported audio, storage or network. */
final class RestorationTestLab {
    record Fixture(String name,Audio clean,Audio damaged,boolean[] targets){}
    record Reading(String name,int events,double beforeError,double afterError,int outsideChanges,boolean pass){}
    static Fixture impulses(){
        int rate=48000;float[] clean=new float[rate*2*2];boolean[] targets=new boolean[clean.length];
        for(int i=0;i<clean.length/2;i++){double t=i/(double)rate;clean[2*i]=(float)(.025*Math.sin(2*Math.PI*200*t));clean[2*i+1]=(float)(.02*Math.sin(2*Math.PI*300*t));}
        float[] bad=clean.clone();int p=rate/2*2,q=rate*3/2*2;
        bad[p]+=.25f;targets[p]=true;bad[q]-=.25f;bad[q+2]-=.25f;targets[q]=targets[q+2]=true;
        return new Fixture("Isolated one/two-sample impulses",new Audio(clean,rate,2),new Audio(bad,rate,2),targets);
    }
    static Fixture plateaus(){
        int rate=48000;float[] clean=new float[rate*2];boolean[] targets=new boolean[clean.length];
        for(int center:new int[]{1000,2000,3000,4000})for(int j=-7;j<=7;j++)clean[center+j]=(float)(.6-.01*j*j);
        float[] bad=clean.clone();for(int i=0;i<bad.length;i++){bad[i]=Math.min(.55f,bad[i]);targets[i]=bad[i]!=clean[i];}
        return new Fixture("Repeated clipped plateaus",new Audio(clean,rate,1),new Audio(bad,rate,1),targets);
    }
    static Reading run(Fixture f)throws IOException{
        Audio a=f.damaged();Edit e=new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab");
        Result r=RestorationLab.render(a,e,(p,s)->{},null);
        double before=0,after=0;int outside=0,n=0;
        for(int i=0;i<a.pcm().length;i++){if((i&65535)==0)interrupt();
            if(f.targets()[i]){double x=a.pcm()[i]-f.clean().pcm()[i],y=r.audio().pcm()[i]-f.clean().pcm()[i];before+=x*x;after+=y*y;n++;}
            else if(Float.floatToRawIntBits(a.pcm()[i])!=Float.floatToRawIntBits(r.audio().pcm()[i]))outside++;
        }
        return new Reading(f.name(),r.timeline().size(),Math.sqrt(before/Math.max(1,n)),Math.sqrt(after/Math.max(1,n)),outside,r.timeline().size()>0&&after<before&&outside==0);
    }
    record GlobalFixture(String name,Audio clean,Audio damaged,String mode){}
    static GlobalFixture globalFixture(String kind){return globalFixture(kind,16000,1,74123);}
    static GlobalFixture globalFixture(String kind,int rate,int channels,long seed){
        int frames=rate*8;float[] clean=new float[frames*channels],damaged=new float[clean.length];java.util.Random random=new java.util.Random(seed);double coloured=0;
        for(int i=0;i<frames;i++){double t=i/(double)rate;
            double envelope=kind.startsWith("noise")?(t<2||t>=7?0:Math.min(1,Math.min((t-2)*10,(7-t)*10))):1;
            double x=envelope*(.11*Math.sin(2*Math.PI*317*t)+.07*Math.sin(2*Math.PI*719*t)+.035*Math.sin(2*Math.PI*1243*t));
            for(int c=0;c<channels;c++){
                double defect=switch(kind){case "hum"->.018*Math.sin(2*Math.PI*50*t)+.009*Math.sin(2*Math.PI*100*t)+.004*Math.sin(2*Math.PI*150*t);case "rumble"->.035*Math.sin(2*Math.PI*7*t);case "noise"->.0015*(2*random.nextDouble()-1);case "noise-coloured"->{coloured=.85*coloured+.15*(2*random.nextDouble()-1);yield .005*coloured;}case "mixed"->.018*Math.sin(2*Math.PI*50*t)+.009*Math.sin(2*Math.PI*100*t)+.004*Math.sin(2*Math.PI*150*t)+.035*Math.sin(2*Math.PI*7*t);default->0;};
                double y=c==0?x:.7*x;
                clean[i*channels+c]=(float)y;damaged[i*channels+c]=(float)(y+defect);
            }
        }
        return new GlobalFixture(kind+" ("+rate+" Hz, "+channels+" ch)",new Audio(clean,rate,channels),new Audio(damaged,rate,channels),kind.startsWith("noise")?"Verified Noise Repair":"Restoration Lab");
    }
    static double error(Audio clean,Audio other)throws IOException{
        double sum=0;for(int i=0;i<clean.pcm().length;i++){if((i&65535)==0)interrupt();double d=clean.pcm()[i]-other.pcm()[i];sum+=d*d;}return Math.sqrt(sum/clean.pcm().length);
    }
    static String globalReport(GlobalFixture f)throws IOException{
        Audio a=f.damaged();Result r=RestorationLab.render(a,new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,f.mode()),(p,s)->{},null);
        double before=error(f.clean(),a),after=error(f.clean(),r.audio());boolean unchanged=IntegratedStudio.sameSelection(a,0,r.audio());
        String verdict=unchanged?"REFUSED / unchanged — no demonstrated repair":after<before?"IMPROVED — known-reference RMSE reduced":"NO IMPROVEMENT — review before use";
        String evidence="";for(String line:r.report().split("\n"))if(line.startsWith("Restoration evidence:")||line.startsWith("Restoration guard:")||line.startsWith("Local repairs accepted")||line.startsWith("Frozen harmonic")||line.startsWith("Frozen sub-12")||line.startsWith("Frozen quiet-window")||line.startsWith("Reduced global retry")||line.startsWith("Global arbitration")||line.startsWith("Cumulative restoration")||line.startsWith("Cumulative complement"))evidence+=line+"\n";
        return String.format(Locale.US,"%s: %s\nFull-track RMSE %.8f → %.8f (%.2f%% reduction).\n%s",f.name(),verdict,before,after,100*(1-after/Math.max(1e-20,before)),evidence);
    }
    static double unityError(int rate,int channels,int frames)throws IOException{
        float[] pcm=new float[frames*channels];java.util.Random random=new java.util.Random(912);
        for(int i=0;i<pcm.length;i++)pcm[i]=(float)(.5*(2*random.nextDouble()-1));
        var dry=new Audio(pcm,rate,channels);var out=new Audio(pcm.clone(),rate,channels);
        NoiseRepair.unity(out);double max=0;
        for(int i=0;i<pcm.length;i++)max=Math.max(max,Math.abs((double)pcm[i]-out.pcm()[i]));
        return max;
    }
    static String transientControl()throws IOException{
        int rate=48000;float[] pcm=new float[rate*2*2];
        for(int i=0;i<pcm.length/2;i++){double t=i/(double)rate;double burst=0;
            for(double onset:new double[]{.4,.9,1.4})if(t>=onset&&t<onset+.025)burst+=.2*Math.exp(-180*(t-onset))*Math.cos(2*Math.PI*3600*(t-onset));
            pcm[i*2]=(float)(.03*Math.sin(2*Math.PI*200*t)+burst);pcm[i*2+1]=(float)(.02*Math.sin(2*Math.PI*250*t)+burst*.9);
        }
        var a=new Audio(pcm,rate,2);var r=RestorationLab.render(a,new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab"),(p,msg)->{},null);
        return "Shared musical-like transient control: "+(IntegratedStudio.sameSelection(a,0,r.audio())?"PASS — exact PCM retained":"CHANGED — investigate")+"; "+r.timeline().size()+" accepted local events.";
    }
    static GlobalFixture musicalFixture(boolean damage){
        int rate=48000,frames=rate*8;float[] clean=new float[frames*2],bad=new float[clean.length];java.util.Random rng=new java.util.Random(1212);
        for(int i=0;i<frames;i++){
            double t=i/(double)rate,beat=t%.5,phrase=t%2,env=Math.min(1,Math.min(t*12,(8-t)*12));
            double bass=.05*Math.sin(2*Math.PI*(t<4?110:123.47)*t)*(Math.exp(-2*beat));
            double chord=0;for(double hz:new double[]{261.63,329.63,392,523.25})chord+=.022*Math.sin(2*Math.PI*hz*t+.2*Math.sin(2*Math.PI*5*t))*Math.exp(-phrase);
            double kick=.08*Math.exp(-20*beat)*Math.sin(2*Math.PI*(75*beat-25*beat*beat));
            double hit=.05*Math.exp(-80*beat)*Math.sin(2*Math.PI*4100*t);
            double noise=.0015*(2*rng.nextDouble()-1),hum=.012*Math.sin(2*Math.PI*50*t)+.006*Math.sin(2*Math.PI*100*t),rumble=.023*Math.sin(2*Math.PI*7*t);
            for(int c=0;c<2;c++){double y=env*(bass+kick+hit*(c==0?1:.8)+chord*(c==0?1:.7));clean[2*i+c]=(float)y;bad[2*i+c]=(float)(y+(damage?hum+rumble+noise:0));}
        }
        return new GlobalFixture(damage?"Complex musical-like mixed interference":"Complex clean music control",new Audio(clean,rate,2),new Audio(bad,rate,2),"Restoration Lab");
    }
    static String exclusionControl()throws IOException{
        var f=impulses();Audio a=f.damaged();Edit e=new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab");
        Result all=RestorationLab.render(a,e,(p,s)->{},null);var key=all.timeline().get(0);
        Result partial=RestorationLab.render(a,e,(p,s)->{},null,null,java.util.Set.of(key));
        boolean exact=true;for(int i=key.startFrame()*a.channels();i<key.endFrame()*a.channels();i++)exact&=Float.floatToRawIntBits(a.pcm()[i])==Float.floatToRawIntBits(partial.audio().pcm()[i]);
        return "Local exclusion control: "+(exact&&partial.timeline().size()==1&&!partial.timeline().contains(key)?"PASS":"FAIL")+"; excluded samples unchanged, remaining verified events "+partial.timeline().size()+".";
    }
    static String report()throws IOException{
        StringBuilder s=new StringBuilder("Synthetic restoration controls — known clean reference.\nNo changes to loaded recording. Error is measured only at deliberately damaged samples.\n\n");
        for(Fixture f:new Fixture[]{impulses(),plateaus()}){var x=run(f);s.append(String.format(Locale.US,"%s: %s\nAccepted events %d; target RMSE %.8f → %.8f; outside-target sample changes %d.\n\n",x.name(),x.pass()?"PASS":"FAIL",x.events(),x.beforeError(),x.afterError(),x.outsideChanges()));}
        Audio clean=impulses().clean();var r=RestorationLab.render(clean,new Edit(0,clean.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab"),(p,msg)->{},null);
        boolean same=IntegratedStudio.sameSelection(clean,0,r.audio());s.append("Undamaged control: ").append(same?"PASS — exact PCM retained":"FAIL — PCM changed").append("\n\nGLOBAL CONTROLS — exploratory, refusal is not a repair pass\n");
        for(String kind:new String[]{"hum","rumble","noise"})s.append(globalReport(globalFixture(kind))).append('\n');
        s.append("EXTENDED CONTROLS — additional signal types, not general accuracy proof\n");
        for(var fixture:new GlobalFixture[]{globalFixture("noise",44100,2,1234),globalFixture("noise-coloured",48000,2,573),globalFixture("mixed")})s.append(globalReport(fixture)).append('\n');
        for(int rate:new int[]{16000,44100,48000}){
            double err=unityError(rate,rate==16000?1:2,4099);
            s.append(String.format(Locale.US,"FFT unity reconstruction %d Hz: %s; maximum absolute error %.10g.\n",rate,err<=1e-6?"PASS":"FAIL",err));
        }
        s.append(transientControl()).append('\n').append(exclusionControl()).append("\n\nCOMPLEX MUSICAL-LIKE CONTROLS\n");
        s.append(globalReport(musicalFixture(true))).append('\n');
        var cleanMusic=musicalFixture(false);var a=cleanMusic.damaged();var cleanResult=RestorationLab.render(a,new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab"),(p,msg)->{},null);
        s.append("Complex clean music: ").append(IntegratedStudio.sameSelection(a,0,cleanResult.audio())?"PASS — exact PCM retained":"CHANGED — investigate").append("\nSynthetic controls do not establish real-world repair accuracy.");
        return s.toString();
    }
}
