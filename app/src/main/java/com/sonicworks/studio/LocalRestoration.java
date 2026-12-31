package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Frozen sparse waveform repairs. No inference of original clipped amplitudes. */
final class LocalRestoration {
    record Event(int channel,int start,int end,boolean clip,float[] replacement){}
    record Plan(List<Event> events,int clips,int clicks,int refused){}
    static float sample(Audio a,int c,int i){return a.pcm()[i*a.channels()+c];}
    static double boundary(Audio a,Event e){
        int c=e.channel(),s=e.start(),t=e.end();
        double left=sample(a,c,s-1)-sample(a,c,s-2),right=sample(a,c,t+1)-sample(a,c,t);
        return Math.abs(sample(a,c,s)-sample(a,c,s-1)-left)+Math.abs(sample(a,c,t)-sample(a,c,t-1)-right);
    }
    static Plan plan(Audio a,double strength)throws IOException{
        int ch=a.channels(),frames=a.frames(),maxRun=Math.max(3,Math.min(96,a.rate()/1000));ArrayList<Event> candidates=new ArrayList<>();int refused=0,clips=0,clicks=0;
        double[] peaks=new double[ch*2];int[] repeats=new int[ch*2];final float[] pcm=a.pcm();
        for(int c=0;c<ch;c++){
            double positive=0,negative=0;
            for(int i=0,j=c;i<frames;i++,j+=ch){if((i&16383)==0)interrupt();float x=pcm[j];if(x<0)negative=Math.max(negative,Math.abs(x));else positive=Math.max(positive,Math.abs(x));}
            peaks[2*c]=positive;peaks[2*c+1]=negative;
        }
        // Fixed thresholds: computed from the same signed extrema.
        double[] floors=new double[ch*2];for(int k=0;k<floors.length;k++)floors[k]=peaks[k]*.985;
        // Only repeated, nearly identical extrema with rising/falling shoulders.
        for(int c=0;c<ch;c++)for(int i=3;i<frames-3;i++){
            if((i&16383)==0)interrupt();int index=i*ch+c;float x=pcm[index];double v=Math.abs(x);int key=2*c+(x<0?1:0);
            if(v<.1||v<floors[key]||Math.abs(x-pcm[index-ch])<=1e-6)continue;
            // Preserve float subtraction (not double) and original run handling.
            int end=i+1;while(end<frames&&Math.abs(pcm[end*ch+c]-x)<=1e-6){end++;if((end&16383)==0)interrupt();}
            double sign=Math.signum(x);
            int len=end-i;if(len<3)continue;
            int start=i;i=end-1;
            if(len>maxRun||end+2>=frames){refused++;continue;}
            double left=sign*sample(a,c,start-1),right=sign*sample(a,c,end);
            double dl=left-sign*sample(a,c,start-2),dr=right-sign*sample(a,c,end+1);
            if(dl<.0002||dr<.0002||left>=v||right>=v||v-left>dl*2.5||v-right>dr*2.5||dl/dr>4||dr/dl>4){refused++;continue;}
            double span=len+1,peak=0;float[] replacement=new float[len];
            for(int j=0;j<len;j++){double t=(j+1)/span,t2=t*t,t3=t2*t;double y=(2*t3-3*t2+1)*left+(t3-2*t2+t)*span*dl+(-2*t3+3*t2)*right+(t3-t2)*span*(-dr);peak=Math.max(peak,y);replacement[j]=(float)(sign*(v+strength*(y-v)));}
            if(peak<=v*1.002||peak>v*1.35){refused++;continue;}
            boolean valid=true;for(float y:replacement)if(sign*y<v-1e-6)valid=false;
            if(!valid){refused++;continue;}
            if(candidates.size()>=10000)return new Plan(List.of(),0,0,refused+1);
            candidates.add(new Event(c,start,end,true,replacement));repeats[key]++;
        }
        ArrayList<Event> events=new ArrayList<>();
        for(Event e:candidates){int key=2*e.channel()+(sample(a,e.channel(),e.start())<0?1:0);if(repeats[key]>=3){events.add(e);clips++;}else refused++;}
        long repairedFrames=0;for(Event e:events)repairedFrames+=e.end()-e.start();
        if(repairedFrames>Math.max(96,frames*(long)ch/100))return new Plan(List.of(),0,0,refused+clips);
        // Conservative isolated one/two-sample click detector, freeze exact original indices.
        for(int c=0;c<ch;c++)for(int i=2;i<frames-3;i++){
            if((i&16383)==0)interrupt();
            int index=i*ch+c;
            double p=pcm[index-ch],x=pcm[index],r=pcm[index+ch],s=pcm[index+2*ch];
            double d=x-p,rs=r-s,one=Math.abs(x-(p+r)*.5);
            int len=0;
            // Necessary conditions of original strict max(.045,...) tests.
            // No detector threshold, replacement or overlap rule is changed.
            if(Math.abs(d)>.045&&Math.abs(rs)>.045&&Math.signum(d)==Math.signum(rs)&&Math.abs(x-r)<=Math.max(.008,.15*Math.abs(d))){
                double q=pcm[index-2*ch],t=pcm[index+3*ch];
                double base2=Math.abs(p-q)+Math.abs(s-t)+Math.abs(s-p);
                double threshold=Math.max(.045,8*base2+.008);
                if(Math.abs(d)>threshold&&Math.abs(rs)>threshold)len=2;
            }
            if(len==0&&one>.045){
                double q=pcm[index-2*ch],base=Math.abs(p-q)+Math.abs(r-s)+Math.abs(r-p);
                if(one>Math.max(.045,8*base+.008))len=1;
            }
            if(len==0)continue;
            boolean overlap=false;for(Event e:events)if(e.channel()==c&&e.start()<i+len+3&&e.end()>i-3){overlap=true;break;}
            if(overlap){i+=len-1;continue;}
            float[] repl=new float[len];double end=sample(a,c,i+len);
            for(int j=0;j<len;j++)repl[j]=(float)(sample(a,c,i+j)+strength*(p+(end-p)*(j+1)/(len+1)-sample(a,c,i+j)));
            if(events.size()>=10000||clicks+1>Math.max(5,a.seconds()*ch*6))return new Plan(List.copyOf(events.stream().filter(Event::clip).collect(java.util.stream.Collectors.toList())),clips,0,refused+clicks+1);
            events.add(new Event(c,i,i+len,false,repl));clicks++;i+=len+2;
        }
        events.sort(Comparator.comparingInt(Event::start).thenComparingInt(Event::channel));
        return new Plan(List.copyOf(events),clips,clicks,refused);
    }
    static List<CorrectionTimeline.Region> applyVerified(Audio a,Plan p,StringBuilder report)throws IOException{
        return applyVerified(a,p,report,null);
    }
    static List<CorrectionTimeline.Region> applyVerified(Audio a,Plan p,StringBuilder report,List<RestorationProof.Local> receipts)throws IOException{
        ArrayList<CorrectionTimeline.Region> regions=new ArrayList<>();int accepted=0;
        for(Event e:p.events()){
            interrupt();int c=e.channel(),s=e.start(),t=e.end();double before=boundary(a,e);float[] old=new float[t-s];
            RestorationProof.Local receipt=receipts==null?null:RestorationProof.capture(a,e);
            for(int j=s;j<t;j++){old[j-s]=sample(a,c,j);a.pcm()[j*a.channels()+c]=e.replacement()[j-s];}
            double after=boundary(a,e);boolean ok=Double.isFinite(after)&&before>1e-7&&after<=before*.8;
            if(e.clip()){double max=0;for(int j=s;j<t;j++)max=Math.max(max,Math.abs(sample(a,c,j)));ok&=max>Math.abs(old[0])*1.001;}
            if(!ok){for(int j=s;j<t;j++)a.pcm()[j*a.channels()+c]=old[j-s];continue;}
            if(receipts!=null)receipts.add(receipt);
            accepted++;regions.add(new CorrectionTimeline.Region(e.clip()?"Plateau reconstruction":"Impulse repair",s,t));
        }
        report.append(String.format(Locale.US,"Local restoration: %d proposed plateau channel events, %d proposed impulse channel events, %d refused/ambiguous; %d accepted after boundary slope verification (>=20%% improvement). Only accepted sample locations changed before safety gain. Reconstruction is an estimate, not recovered original audio.\n",p.clips(),p.clicks(),p.refused(),accepted));
        return List.copyOf(regions);
    }
}
