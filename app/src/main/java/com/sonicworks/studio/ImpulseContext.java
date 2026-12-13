package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Conservative context vetoes, not a calibrated defect classifier. */
final class ImpulseContext {
    record Assessment(List<LocalRestoration.Event> strong,int candidates,int clustered,int bright,int transientEvents,int shared,int edge){}
    static double x(Audio a,int c,int i){return a.pcm()[i*a.channels()+c];}
    static Assessment assess(Audio a,LocalRestoration.Plan p)throws IOException{
        ArrayList<LocalRestoration.Event> strong=new ArrayList<>(),clicks=new ArrayList<>();
        for(var e:p.events())if(e.clip())strong.add(e);else clicks.add(e);
        int cluster=0,bright=0,trans=0,shared=0,edge=0,near=Math.max(1,a.rate()/50),window=Math.max(16,a.rate()/500);
        for(int k=0;k<clicks.size();k++){
            interrupt();var e=clicks.get(k);int s=e.start(),t=e.end(),c=e.channel();
            if(s-window<1||t+window>=a.frames()){edge++;continue;}
            // Nearby candidates, even in another channel, are ambiguous bursts.
            if((k>0&&s-clicks.get(k-1).start()<=near)||(k+1<clicks.size()&&clicks.get(k+1).start()-s<=near)){cluster++;continue;}
            double peak=0,left=0,right=0,derivative=0,energy=0;int count=0;
            for(int i=s;i<t;i++){double expected=x(a,c,s-1)+(x(a,c,t)-x(a,c,s-1))*(i-s+1)/(t-s+1.0);peak=Math.max(peak,Math.abs(x(a,c,i)-expected));}
            for(int i=s-window;i<t+window;i++){
                if(i>=s-1&&i<=t+1)continue;
                double v=x(a,c,i),d=v-x(a,c,i-1);energy+=v*v;derivative+=d*d;count++;
                if(i<s)left+=v*v;else right+=v*v;
            }
            double rms=Math.sqrt(energy/Math.max(1,count)),diff=Math.sqrt(derivative/Math.max(1,count));
            // Strong isolated impulse relative to surrounding first-difference activity.
            if(peak<Math.max(.045,12*diff)||diff>Math.max(.002,.30*rms)){bright++;continue;}
            // Reject events near attacks, decays, or large background level transitions.
            if(Math.max(left,right)>4*Math.max(1e-8,Math.min(left,right))&&Math.max(left,right)>window*1e-6){trans++;continue;}
            if(a.channels()==2){
                int other=1-c;double otherPeak=0;
                for(int i=s-2;i<t+2;i++)otherPeak=Math.max(otherPeak,Math.abs(x(a,other,i)-x(a,other,i-1)));
                if(otherPeak>Math.max(.012,.20*peak)){shared++;continue;}
            }
            strong.add(e);
        }
        strong.sort(Comparator.comparingInt(LocalRestoration.Event::start).thenComparingInt(LocalRestoration.Event::channel));
        return new Assessment(List.copyOf(strong),clicks.size(),cluster,bright,trans,shared,edge);
    }
    static String describe(Assessment a){
        int eligible=a.candidates()-a.clustered()-a.bright()-a.transientEvents()-a.shared()-a.edge();
        return String.format(Locale.US,"Impulse context: %d initial channel candidates; %d eligible after context vetoes; %d clustered (20 ms), %d high derivative/background activity, %d nearby level transitions, %d coincident other-channel activity, %d insufficient edge context. Eligibility is not proof of a defect.\n",a.candidates(),eligible,a.clustered(),a.bright(),a.transientEvents(),a.shared(),a.edge());
    }
    static LocalRestoration.Plan conservative(LocalRestoration.Plan p,Assessment a){
        int clicks=0,clips=0;for(var e:a.strong())if(e.clip())clips++;else clicks++;
        return new LocalRestoration.Plan(a.strong(),clips,clicks,p.refused()+p.clicks()-clicks);
    }
}
