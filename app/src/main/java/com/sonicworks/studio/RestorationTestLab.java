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
    static String report()throws IOException{
        StringBuilder s=new StringBuilder("Synthetic restoration controls — known clean reference.\nNo changes to loaded recording. Error is measured only at deliberately damaged samples.\n\n");
        for(Fixture f:new Fixture[]{impulses(),plateaus()}){var x=run(f);s.append(String.format(Locale.US,"%s: %s\nAccepted events %d; target RMSE %.8f → %.8f; outside-target sample changes %d.\n\n",x.name(),x.pass()?"PASS":"FAIL",x.events(),x.beforeError(),x.afterError(),x.outsideChanges()));}
        Audio clean=impulses().clean();var r=RestorationLab.render(clean,new Edit(0,clean.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab"),(p,msg)->{},null);
        boolean same=IntegratedStudio.sameSelection(clean,0,r.audio());s.append("Undamaged control: ").append(same?"PASS — exact PCM retained":"FAIL — PCM changed").append("\nSynthetic controls do not establish real-world repair accuracy.");
        return s.toString();
    }
}
