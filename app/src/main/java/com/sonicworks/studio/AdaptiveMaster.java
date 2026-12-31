package com.sonicworks.studio;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BiConsumer;
import static com.sonicworks.studio.AudioEngine.*;

/** Conservative deterministic mastering. All decisions are inspectable, no trained model. */
final class AdaptiveMaster {
    private record Profile(double[] eq, double balance, double crest, boolean musicEvidence, double[] fractions) {}
    private record Candidate(String name, Metrics metrics,double gain,double compression,double limiting,double trim,double[] eq,double balance,double score,boolean acceptable,double[] dynamic,String guard,double residual,double attackLoss,NoiseRepair.Outcome noise,CreativeTone.Outcome creative,ProducerTone.Focus focus,double producerBenefit,int clicksRepaired,String restoration,ProductionProfiles.Tone production,MixPolish.Outcome polish,DetailDynamics.Outcome detail,SectionIntelligence.Outcome sections,QualityIntelligence.Signature signature,WhistleRepair.Outcome whistle) {}
    private static final double[] FREQ={85,280,1000,3200,8500};
    private static final Locale LOCALE=Locale.US;
    private static boolean isMastering(Edit e){return e.mode().equals("Auto Studio")||e.mode().equals("Auto Master")||e.mode().equals("Adaptive Preview")||e.mode().equals("Natural Master")||e.mode().equals("Enhanced Master")||e.mode().equals("Clarity Preview")||e.mode().equals("Section Master")||CreativeTone.creative(e.mode())||e.mode().equals("Auto Producer")||e.mode().equals("Presence Focus")||e.mode().equals("Restore & Master")||ProductionProfiles.enabled(e.mode())||MixPolish.enabled(e.mode())||DetailDynamics.enabled(e.mode())||e.mode().equals("Auto Producer Pro")||e.mode().equals("Auto Producer Pro v2")||e.mode().equals("Auto Producer Pro v3")||e.mode().equals("Auto Producer Pro v4")||e.mode().equals("Auto Producer Pro v5")||e.mode().equals("Auto Producer Pro v6")||e.mode().equals("Adaptive Sections");}
    private static Biquad band(int rate,double hz,double q){
        double w=2*Math.PI*Math.min(hz,rate*.42)/rate,al=Math.sin(w)/(2*q),c=Math.cos(w);
        return new Biquad(al,0,-al,1+al,-2*c,1-al);
    }
    private static Biquad bell(int rate,double hz,double gain,double q){
        double A=Math.pow(10,gain/40),w=2*Math.PI*Math.min(hz,rate*.42)/rate,al=Math.sin(w)/(2*q),c=Math.cos(w);
        return new Biquad(1+al*A,-2*c,1-al*A,1+al/A,-2*c,1-al/A);
    }
    private static Profile profile(Audio a, Metrics before,double strength)throws IOException{
        int rate=a.rate(),ch=a.channels(),frames=a.frames();
        Biquad[][] filters=new Biquad[ch][5];double[] power=new double[5],channel=new double[ch];
        for(int c=0;c<ch;c++)for(int k=0;k<5;k++)filters[c][k]=band(rate,FREQ[k],.8);
        double total=0;
        for(int i=0;i<frames;i++){
            if((i&16383)==0)interrupt();
            for(int c=0;c<ch;c++){double x=a.pcm()[i*ch+c];total+=x*x;channel[c]+=x*x;for(int k=0;k<5;k++){double y=filters[c][k].tick(x);power[k]+=y*y;}}
        }
        double[] eq=new double[5];int active=0;
        for(int k=0;k<5;k++)if(power[k]>total*.015)active++;
        boolean evidence=frames>=rate*2L&&active>=3&&before.lufs()>-55;
        if(evidence){
            // Only cut pronounced local excesses; no forced genre curve or high-frequency boosts.
            for(int k=1;k<4;k++){
                double left=power[k-1],right=power[k+1];
                if(left>total*.006&&right>total*.006){
                    double excess=10*Math.log10(Math.max(1e-20,power[k])/Math.sqrt(left*right));
                    eq[k]=-clamp((excess-7)*.20,0,1.6)*strength;
                }
            }
            if(rate>=32000&&power[4]>total*.23&&power[3]>total*.025)eq[4]=-clamp((power[4]/total-.23)*5,0,1.2)*strength;
            if(power[0]>total*.58&&power[1]>total*.02)eq[0]=-clamp((power[0]/total-.58)*5,0,1.5)*strength;
        }
        double balance=0;
        if(evidence&&ch==2&&before.correlation()>.45&&Math.min(channel[0],channel[1])>total*.10){
            double delta=10*Math.log10(channel[0]/channel[1]);
            if(Math.abs(delta)>3.5)balance=Math.copySign(Math.min(.7,(Math.abs(delta)-3.5)*.15)*strength,delta);
        }
        double[] fractions=new double[5];
        for(int k=0;k<5;k++)fractions[k]=total>0?power[k]/total:0;
        return new Profile(eq,balance,before.samplePeak()-before.rms(),evidence,fractions);
    }
    private static void prepare(Audio original,Audio a,Edit e,double[] mean,Profile p,boolean adaptive)throws IOException{
        int ch=a.channels(),rate=a.rate();float[] out=a.pcm(),src=original.pcm();
        Biquad[] lo=new Biquad[ch],hi=new Biquad[ch],manualBell=new Biquad[ch],manualBell2=new Biquad[ch],manualBell3=new Biquad[ch];Biquad[][] eq=new Biquad[ch][5];
        for(int c=0;c<ch;c++){
            lo[c]=shelf(rate,160,e.bass(),false);hi[c]=shelf(rate,4500,e.treble(),true);if(e.bellDb()!=0)manualBell[c]=bell(rate,e.bellHz(),e.bellDb(),e.bellQ());if(e.bell2Db()!=0)manualBell2[c]=bell(rate,e.bell2Hz(),e.bell2Db(),e.bell2Q());if(e.bell3Db()!=0)manualBell3[c]=bell(rate,e.bell3Hz(),e.bell3Db(),e.bell3Q());
            if(adaptive)for(int k=0;k<5;k++)if(Math.abs(p.eq[k])>.01&&FREQ[k]<rate*.42)eq[c][k]=bell(rate,FREQ[k],p.eq[k],.85);
        }
        double fi=Math.min(a.frames(),Math.max(0,e.fadeIn())*rate),fo=Math.min(a.frames(),Math.max(0,e.fadeOut())*rate);
        double left=adaptive&&p.balance>0?amp(-p.balance):1,right=adaptive&&p.balance<0?amp(p.balance):1;
        for(int i=0;i<a.frames();i++){
            if((i&16383)==0)interrupt();
            double fade=(fi>0?Math.min(1,i/fi):1)*(fo>0?Math.min(1,(a.frames()-1-i)/fo):1);
            for(int c=0;c<ch;c++){
                double x=src[(i+e.start())*ch+c]-mean[c];
                if(e.bass()!=0)x=lo[c].tick(x);if(e.treble()!=0)x=hi[c].tick(x);if(manualBell[c]!=null)x=manualBell[c].tick(x);if(manualBell2[c]!=null)x=manualBell2[c].tick(x);if(manualBell3[c]!=null)x=manualBell3[c].tick(x);
                if(adaptive)for(int k=0;k<5;k++)if(eq[c][k]!=null)x=eq[c][k].tick(x);
                out[i*ch+c]=(float)(x*fade*(c==0?left:right));
            }
        }
    }
    // Stereo-linked dynamic band attenuation, with smoothed time-dependent gain.
    static double[] dynamicEq(Audio a,double[] fractions,double strength)throws IOException{
        int ch=a.channels(),rate=a.rate();double[] result=new double[2];
        if(strength<=0||a.frames()<rate*2L)return result;
        double[] hz={280,6200},maxDb={1.1,1.4};
        Biquad[][] filters=new Biquad[2][ch];
        for(int k=0;k<2;k++)for(int c=0;c<ch;c++)filters[k][c]=band(rate,hz[k],1.1);
        double[] env={0,0},g={0,0},goals={0,0},mixes={0,0},steps={0,0};double total=0;
        double detect=1-Math.exp(-1.0/(rate*.065)),attack=1-Math.exp(-1.0/(rate*.045)),release=1-Math.exp(-1.0/(rate*.28));
        double[] frame=new double[ch];double[][] filtered=new double[2][ch];
        for(int i=0;i<a.frames();i++){
            if((i&16383)==0)interrupt();
            double power=0;for(int c=0;c<ch;c++){frame[c]=a.pcm()[i*ch+c];power+=frame[c]*frame[c]/ch;}
            total+=detect*(power-total);
            for(int k=0;k<2;k++){
                if(hz[k]>=rate*.42)continue;
                double bp=0;for(int c=0;c<ch;c++){filtered[k][c]=filters[k][c].tick(frame[c]);bp+=filtered[k][c]*filtered[k][c]/ch;}
                env[k]+=detect*(bp-env[k]);
                double ratio=env[k]/Math.max(1e-12,total),threshold=Math.max(k==0?.24:.07,fractions[k==0?1:4]*2.8);
                if((i&7)==0){
                    double excess=total>1e-5?10*Math.log10(Math.max(1e-12,ratio/threshold)):0;
                    goals[k]=clamp(excess*.32,0,maxDb[k]*strength);
                    steps[k]=(amp(-g[k])-1-mixes[k])/8;
                }
                g[k]+=(goals[k]>g[k]?attack:release)*(goals[k]-g[k]);result[k]=Math.max(result[k],g[k]);
                mixes[k]+=steps[k];double mix=mixes[k];
                for(int c=0;c<ch;c++)frame[c]+=filtered[k][c]*mix;
            }
            for(int c=0;c<ch;c++)a.pcm()[i*ch+c]=(float)frame[c];
        }return result;
    }
    // Linked RMS compressor, no make-up gain; bounded gain reduction and smooth attack/release.
    private static double compress(Audio a,double threshold,double strength)throws IOException{
        int rate=a.rate(),ch=a.channels();double env=0,g=1,max=0;
        double detect=1-Math.exp(-1.0/(rate*.025)),att=1-Math.exp(-1.0/(rate*.018)),rel=1-Math.exp(-1.0/(rate*.22));
        double min=amp(-1.6*strength),powerThreshold=amp(threshold)*amp(threshold);
        for(int i=0;i<a.frames();i++){
            if((i&16383)==0)interrupt();double power=0;
            for(int c=0;c<ch;c++){double x=a.pcm()[i*ch+c];power+=x*x/ch;}
            env+=detect*(power-env);
            double requested=env>powerThreshold?Math.max(min,Math.pow(env/powerThreshold,-.16*strength)):1;
            g+=(requested<g?att:rel)*(requested-g);
            max=Math.max(max,-db(g));
            for(int c=0;c<ch;c++)a.pcm()[i*ch+c]*=(float)g;
        }return max;
    }
    // 4x interpolated peak detector and linked lookahead gain envelope.
    // The final output is measured separately; this is not a certified true-peak limiter.
    private static double limit(Audio a,double drive,double ceiling,double maxReduction)throws IOException{
        int frames=a.frames(),ch=a.channels(),block=Math.max(1,a.rate()/1000),n=(frames+block-1)/block;
        double gain=amp(drive),limit=amp(ceiling-.25),minGain=amp(-maxReduction);
        double[][] k=new double[3][16];double weight=0;
        for(int p=0;p<3;p++){
            double norm=0,abs=0;double frac=(p+1)*.25;
            for(int t=0;t<16;t++){double x=t-7-frac;double v=Math.sin(Math.PI*x)/(Math.PI*x)*(.5+.5*Math.cos(Math.PI*x/8));k[p][t]=v;norm+=v;}
            for(int t=0;t<16;t++){k[p][t]/=norm;abs+=Math.abs(k[p][t]);}weight=Math.max(weight,abs);
        }
        double[] needed=new double[n],ahead=new double[n];
        for(int b=0;b<n;b++){
            if((b&127)==0)interrupt();
            int start=b*block,end=Math.min(frames,start+block);double bound=0,peak=0;
            for(int i=Math.max(0,start-7)*ch;i<Math.min(frames,end+8)*ch;i++)bound=Math.max(bound,Math.abs(a.pcm()[i]));
            if(bound*weight*gain<=limit){needed[b]=1;continue;}
            for(int i=start;i<end;i++)for(int c=0;c<ch;c++){
                peak=Math.max(peak,Math.abs(a.pcm()[i*ch+c]));
                for(int p=0;p<3;p++){double v=0;for(int t=0;t<16;t++){int j=i+t-7;if(j>=0&&j<frames)v+=a.pcm()[j*ch+c]*k[p][t];}peak=Math.max(peak,Math.abs(v));}
            }
            needed[b]=Math.max(minGain,Math.min(1,limit/Math.max(1e-20,peak*gain)));
        }
        // Anticipate upcoming peaks by five blocks (approx. 5 ms).
        for(int b=0;b<n;b++){double g=1;for(int j=b;j<Math.min(n,b+6);j++)g=Math.min(g,needed[j]);ahead[b]=g;}
        double current=ahead[0],release=1-Math.exp(-block/(a.rate()*.085)),max=0;
        for(int b=0;b<n;b++){
            if((b&127)==0)interrupt();double goal=ahead[b];
            double next=goal<current?goal:Math.min(goal,current+release*(1-current));
            int start=b*block,end=Math.min(frames,start+block);
            for(int i=start;i<end;i++){
                double g=current+(next-current)*(i-start+1)/(end-start);
                max=Math.max(max,-db(g));for(int c=0;c<ch;c++)a.pcm()[i*ch+c]*=(float)(gain*g);
            }
            current=next;
        }
        return max;
    }
    private static void gain(Audio a,double db)throws IOException{
        float g=(float)amp(db);for(int i=0;i<a.pcm().length;i++){if((i&65535)==0)interrupt();a.pcm()[i]*=g;}
    }
    private static Candidate candidate(Audio original,Audio a,Edit e,Metrics before,double[] mean,Profile p,QualityIntelligence.Plan quality,ProducerTone.Choice producer,Restoration.Plan restoration,ProducerPro.Plan pro,ProducerV4.Choice v4choice,ProducerV5.Plan v5plan,boolean adaptive)throws IOException{
        double strength=clamp(e.strength(),0,1);
        boolean mastering=isMastering(e);
        boolean pure=!adaptive&&e.fadeIn()==0&&e.fadeOut()==0&&e.bass()==0&&e.treble()==0&&e.bellDb()==0&&e.bell2Db()==0&&e.bell3Db()==0&&Arrays.stream(mean).allMatch(v->v==0)&&!e.mode().startsWith("Hum Repair")&&!e.mode().equals("Rumble Repair")&&!e.mode().equals("Noise Repair")&&!e.mode().equals("Click Repair")&&!e.mode().equals("Whistle Repair");
        boolean v5=e.mode().equals("Auto Producer Pro v5")||e.mode().equals("Auto Producer Pro v6"),v4=e.mode().equals("Auto Producer Pro v4")||v5,v3=e.mode().equals("Auto Producer Pro v3")||v4;
        prepare(original,a,e,mean,p,adaptive&&!v3);
        if(e.mode().equals("Hum Repair 50 Hz"))StudioDiagnostics.hum(a,50,strength);
        if(e.mode().equals("Hum Repair 60 Hz"))StudioDiagnostics.hum(a,60,strength);
        if(e.mode().equals("Rumble Repair"))QualityIntelligence.rumble(a,strength);
        NoiseRepair.Outcome noise=e.mode().equals("Noise Repair")?NoiseRepair.process(a,strength):null;
        int clicksRepaired=e.mode().equals("Click Repair")?ClickRepair.apply(a,strength):0;
        WhistleRepair.Outcome whistle=e.mode().equals("Whistle Repair")?WhistleRepair.apply(a,strength):null;
        String restorationReport=adaptive&&restoration!=null&&restoration.active()?Restoration.apply(a,restoration,strength):null;
        if(adaptive&&quality!=null&&mastering&&!v3)QualityIntelligence.resonance(a,quality);
        if(adaptive&&e.mode().equals("Clarity Preview"))QualityIntelligence.clarity(a,strength);
        String colour=producer!=null?producer.mode():e.mode();if(v3||(pro!=null&&pro.active()&&!colour.equals("Section Master")))colour="None";
        CreativeTone.Outcome creative=adaptive&&(CreativeTone.creative(colour)||colour.equals("Section Master"))?CreativeTone.apply(a,colour,producer!=null?strength*.65:strength,before.correlation()):null;
        ProducerTone.Focus focus=adaptive&&e.mode().equals("Presence Focus")?ProducerTone.focus(a,strength,before.correlation()):null;
        ProductionProfiles.Tone production=adaptive&&ProductionProfiles.enabled(e.mode())?ProductionProfiles.apply(a,e.mode(),strength,before.correlation()):null;
        MixPolish.Outcome polish=adaptive&&MixPolish.enabled(e.mode())?MixPolish.apply(a,e.mode(),strength,before.correlation()):null;
        if(adaptive&&!v4&&pro!=null&&!pro.mix().isEmpty())polish=MixPolish.apply(a,pro.mix(),strength*.65,before.correlation());
        DetailDynamics.Outcome detail=adaptive&&DetailDynamics.enabled(e.mode())?DetailDynamics.apply(a,e.mode(),strength):adaptive&&!v4&&pro!=null&&!pro.detail().isEmpty()?DetailDynamics.apply(a,pro.detail(),strength*.65):null;
        if(adaptive&&v4&&v4choice!=null&&v4choice.active()){double amount=strength*.65*v4choice.fraction();if(MixPolish.enabled(v4choice.mode()))polish=MixPolish.apply(a,v4choice.mode(),amount,before.correlation());else if(DetailDynamics.enabled(v4choice.mode()))detail=DetailDynamics.apply(a,v4choice.mode(),amount);}
        if(adaptive&&v5&&v5plan!=null&&v5plan.active())ProducerV5.apply(a,v5plan,strength,before.correlation());
        SectionIntelligence.Outcome sections=adaptive&&e.mode().equals("Adaptive Sections")?SectionIntelligence.apply(a,strength):null;
        double[] dynamic=adaptive&&p.musicEvidence&&sections==null&&!MixPolish.enabled(e.mode())&&!DetailDynamics.enabled(e.mode())&&!v3&&(pro==null||!pro.active())?dynamicEq(a,p.fractions,strength):new double[2];
        double compression=0;
        Metrics mid=pure?before:analyse(a,false);
        // Never compress an already dense or quiet recording purely to hit a target.
        if(adaptive&&!v3&&mastering&&p.musicEvidence&&p.crest>14&&mid.lufs()>-45&&e.target()-mid.lufs()>1.5)
            compression=compress(a,mid.rms()+7,strength);
        if(compression>.001)mid=analyse(a,false);
        double wanted=e.gain();
        if(mastering&&mid.lufs()>-70)wanted+=clamp((e.target()-mid.lufs())*strength,-24,12);
        double limiting=0,applied=wanted,trim=0;
        if(adaptive&&!v3&&mastering&&wanted>0&&strength>0&&p.crest>10&&mid.samplePeak()+wanted>e.ceiling()-.5){
            // Maximum 2 dB local reduction. Anything beyond that becomes global attenuation.
            limiting=limit(a,wanted,e.ceiling(),2*strength);
        }else{
            double peak=pure?before.estimatedPeak():db(estimatedPeak(a,amp(mid.samplePeak())));
            if(peak>-299)applied=Math.min(wanted,e.ceiling()-.2-peak);
            gain(a,applied);
        }
        Metrics after=analyse(a);
        if(after.estimatedPeak()>e.ceiling()-.15){
            trim=e.ceiling()-.2-after.estimatedPeak();gain(a,trim);after=analyse(a);
        }
        boolean pass=after.estimatedPeak()<=e.ceiling()+.01&&after.clips()==0&&Double.isFinite(after.rms());
        double eqCost=0;for(double v:p.eq)eqCost+=Math.abs(v);
        double crestLoss=Math.max(0,p.crest-(after.samplePeak()-after.rms()));
        double intended=before.lufs()+clamp((e.target()-before.lufs())*strength,-24,12)+e.gain();
        double targetError=mastering&&after.lufs()>-70?Math.abs(intended-after.lufs()):0;
        // A measurable loudness benefit may justify bounded dynamics; EQ only when a strong excess exists.
        double score=(e.mode().equals("Auto Master")?1:.55)*targetError+.55*compression+.55*limiting+.25*crestLoss+(adaptive&&!v3?.12*eqCost+.2*Math.abs(p.balance):0);
        
        String guard=pass?"passed":"peak / clipping / finite-value guard failed";
        if(adaptive&&crestLoss>3.5){pass=false;guard="crest factor loss > 3.5 dB";}
        if(adaptive&&after.correlation()<before.correlation()-.10){pass=false;guard="stereo correlation fell by > 0.10";}
        if(adaptive&&p.musicEvidence&&!v3){
            Profile measured=Arrays.stream(p.eq).anyMatch(v->v<-.1)?profile(a,after,strength):null;double improvement=0;
            for(int k=0;k<5;k++)if(p.eq[k]<-.1)improvement+=Math.max(0,Math.min(1.5,10*Math.log10(Math.max(1e-12,p.fractions[k])/Math.max(1e-12,measured.fractions[k]))));
            score-=Math.min(1.8,improvement*.65);
            score+=.10*(dynamic[0]+dynamic[1]);
        }
        double residual=0,attackLoss=0,producerBenefit=0;QualityIntelligence.Signature measured=null;
        if(quality!=null){
            measured=pure?quality.source():QualityIntelligence.signature(a);
            residual=QualityIntelligence.residual(quality,measured);
            if(adaptive&&producer!=null)producerBenefit=pro==null?ProducerTone.benefit(producer,measured,before,after):ProducerPro.benefit(pro,producer,quality.source(),measured,before,after);
            attackLoss=Math.max(0,quality.source().transientIndex()-measured.transientIndex());
            score+=residual+.35*attackLoss;
            if(adaptive&&attackLoss>2){pass=false;guard="short-time attack crest loss > 2 dB";}
        }
        return new Candidate(adaptive?"Adaptive":"Preservation",after,applied,compression,limiting,trim,adaptive&&!v3?p.eq:new double[5],adaptive&&!v3?p.balance:0,score,pass,dynamic,guard,residual,attackLoss,noise,creative,focus,producerBenefit,clicksRepaired,restorationReport,production,polish,detail,sections,measured,whistle);
    }
    private static void validateBell(double hz,double gain,double q,int rate)throws IOException{
        if(!Double.isFinite(hz)||!Double.isFinite(gain)||!Double.isFinite(q)||hz<20||hz>20000||Math.abs(gain)>6||q<.3||q>8)throw new IOException("Invalid parametric EQ settings");
        if(gain!=0&&hz>rate*.42)throw new IOException("Bell frequency exceeds supported range for source sample rate");
    }
    static Result render(Audio original,Edit e,BiConsumer<Integer,String> progress,Metrics knownSource,boolean keepAlternate)throws IOException{
        long started=System.nanoTime();
        validateBell(e.bellHz(),e.bellDb(),e.bellQ(),original.rate());
        validateBell(e.bell2Hz(),e.bell2Db(),e.bell2Q(),original.rate());
        validateBell(e.bell3Hz(),e.bell3Db(),e.bell3Q(),original.rate());
        if(e.start()<0||e.end()>original.frames()||e.start()>=e.end())throw new IOException("Invalid trim region");
        progress.accept(5,"Analysing selected source");
        int ch=original.channels();checkRender((long)(e.end()-e.start())*ch);float[] data;try{data=Arrays.copyOfRange(original.pcm(),e.start()*ch,e.end()*ch);}catch(OutOfMemoryError oom){throw new IOException("Not enough memory for a full-length candidate; try a shorter selected range.",oom);}Audio a=new Audio(data,original.rate(),ch);
        Metrics before=knownSource!=null&&e.start()==0&&e.end()==original.frames()?knownSource:analyse(a);double strength=clamp(e.strength(),0,1);double[] mean=new double[ch];
        if(!e.mode().equals("Manual")&&before.dc()>.001){
            for(int i=0;i<data.length;i++){if((i&65535)==0)interrupt();mean[i%ch]+=data[i];}
            for(int c=0;c<ch;c++)mean[c]=mean[c]/a.frames()*strength;
        }
        boolean mastering=isMastering(e);
        boolean near=before.lufs()>-70&&Math.abs(e.target()-before.lufs())<1.0;
        progress.accept(18,"Assessing tonal balance and dynamics");
        Profile p=mastering&&strength>0?profile(a,before,strength):new Profile(new double[5],0,before.samplePeak()-before.rms(),false,new double[5]);
        boolean tonal=Arrays.stream(p.eq).anyMatch(v->Math.abs(v)>.2)||Math.abs(p.balance)>.2;
        boolean preview=e.mode().equals("Adaptive Preview")||e.mode().equals("Clarity Preview")||CreativeTone.creative(e.mode())||e.mode().equals("Section Master")||e.mode().equals("Presence Focus")||ProductionProfiles.enabled(e.mode())||MixPolish.enabled(e.mode())||DetailDynamics.enabled(e.mode())||e.mode().equals("Adaptive Sections");
        Restoration.Plan restoration=Restoration.enabled(e.mode())&&strength>0?Restoration.assess(a):null;
        boolean restoreTrial=restoration!=null&&restoration.active();
        QualityIntelligence.Plan quality=(mastering||restoreTrial)&&strength>0&&!e.mode().equals("Natural Master")?QualityIntelligence.plan(QualityIntelligence.signature(a),strength):null;
        ProducerTone.Choice producer=(e.mode().equals("Auto Producer")||e.mode().equals("Auto Producer Pro")||e.mode().equals("Auto Producer Pro v2")||e.mode().equals("Auto Producer Pro v3")||e.mode().equals("Auto Producer Pro v4")||e.mode().equals("Auto Producer Pro v5")||e.mode().equals("Auto Producer Pro v6"))&&quality!=null&&original.rate()>=12000?ProducerTone.choose(quality.source(),before.correlation(),ch):null;
        ProducerPro.Plan pro=(e.mode().equals("Auto Producer Pro")||e.mode().equals("Auto Producer Pro v2")||e.mode().equals("Auto Producer Pro v3")||e.mode().equals("Auto Producer Pro v4")||e.mode().equals("Auto Producer Pro v5")||e.mode().equals("Auto Producer Pro v6"))&&producer!=null?ProducerPro.choose(quality.source(),producer,before,ch):null;
        boolean producerTrial=producer!=null&&(!producer.mode().equals("None")||(pro!=null&&pro.active()));
        boolean evidence=quality!=null&&(quality.bands().length>0||(quality.source().broadband()&&(quality.source().highEvent()>4||quality.source().lowEvent()>5)));
        boolean tryAdaptive=mastering&&!e.mode().equals("Natural Master")&&strength>0&&before.lufs()>-55&&((!near&&p.crest>10)||tonal||evidence||(p.musicEvidence&&(e.mode().equals("Auto Studio")||e.mode().equals("Enhanced Master")))||preview||producerTrial)||restoreTrial;
        long analysed=System.nanoTime();
        progress.accept(30,"Rendering preservation candidate");
        Candidate base=candidate(original,a,e,before,mean,p,quality,producer,restoration,pro,null,null,false),chosen=base;
        long baseDone=System.nanoTime();ProcessorTrials.Screening screening=null;boolean v3=e.mode().equals("Auto Producer Pro v3"),v4=e.mode().equals("Auto Producer Pro v4");ProducerV4.Screen v4screen=null;boolean v5=e.mode().equals("Auto Producer Pro v5")||e.mode().equals("Auto Producer Pro v6");ProducerV5.Screen v5screen=null;
        if(v5){tryAdaptive=false;if(quality!=null&&strength>0&&before.lufs()>-55){progress.accept(42,"Testing verified processor combinations");v5screen=e.mode().equals("Auto Producer Pro v6")?ProducerV6.screen(a,pro,quality.source(),strength,before.correlation()):ProducerV5.screen(a,pro,quality.source(),strength,before.correlation());tryAdaptive=v5screen.selected().active();}}
        if(v4){tryAdaptive=false;if(quality!=null&&strength>0&&before.lufs()>-55){progress.accept(42,"Searching processor strengths");v4screen=ProducerV4.screen(a,pro,quality.source(),strength,before.correlation());tryAdaptive=v4screen.selected().active();}}
        if(v3){tryAdaptive=false;if(pro!=null&&pro.active()&&strength>0&&before.lufs()>-55){progress.accept(42,"Screening individual processors on excerpts");screening=ProcessorTrials.screen(a,pro,strength,before.correlation());pro=screening.selected();tryAdaptive=pro.active();}else if(pro!=null)pro=new ProducerPro.Plan("","","No eligible source proposal.");}
        Audio alternate=null;Candidate alternateInfo=null;boolean cached=false;
        String decision=mastering?"Preservation path; no eligible adaptive trial.":"Manual/repair path; mastering comparison not requested."; String comparison=v5screen!=null?"\n"+v5screen.report():v4screen!=null?"\n"+v4screen.report():screening==null?"":"\n"+screening.report();
        if(tryAdaptive){
            progress.accept(52,"Evaluating adaptive EQ and dynamics");
            Audio trial=a;
            Runtime runtime=Runtime.getRuntime();long free=runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory());
            // Keep a second buffer only if heap budget leaves 64 MiB reserve.
            if(free>(long)data.length*4+64L*1024*1024){
                try{trial=new Audio(new float[data.length],a.rate(),a.channels());cached=true;}catch(OutOfMemoryError ignored){trial=a;}
            }
            Candidate alt=candidate(original,trial,e,before,mean,p,quality,producer,restoration,pro,v4screen==null?null:v4screen.selected(),v5screen==null?null:v5screen.selected(),true);
            comparison+=String.format(LOCALE,"\nPreservation score %.3f / %s; adaptive score %.3f / %s (lower is preferred).\nAdaptive trial: loudness %.2f LUFS; peak %.2f dBTP; static EQ %s; dynamic reductions %.2f / %.2f dB; compressor %.2f dB; limiter %.2f dB.",base.score,base.guard,alt.score,alt.guard,alt.metrics.lufs(),alt.metrics.estimatedPeak(),Arrays.toString(alt.eq),alt.dynamic[0],alt.dynamic[1],alt.compression,alt.limiting);
            comparison+=String.format(LOCALE,"\nResidual tonal/event penalty: %.3f → %.3f; attack crest loss %.2f / %.2f dB.",base.residual,alt.residual,base.attackLoss,alt.attackLoss);
            boolean creativePass=producerTrial&&alt.producerBenefit>.12&&alt.score<=base.score+.45&&alt.attackLoss<=1.5;
            if(e.mode().equals("Auto Producer Pro v2")&&pro!=null&&alt.signature!=null){CreativeEvaluation.Assessment assessment=CreativeEvaluation.assess(quality.source(),alt.signature,pro,producer,before,alt.metrics,alt.score-base.score,alt.attackLoss);creativePass=assessment.eligible();comparison+="\n"+assessment.describe();}
            if(v3&&screening!=null){ProcessorTrials.Comparison verified=ProcessorTrials.verify(screening,trial);boolean usefulMix=pro.mix().isEmpty()||verified.mixUseful(),usefulDe=pro.detail().isEmpty()||verified.deEssUseful();CreativeEvaluation.Assessment checked=CreativeEvaluation.assess(quality.source(),alt.signature,pro,producer,before,alt.metrics,alt.score-base.score,alt.attackLoss);creativePass=usefulMix&&usefulDe&&checked.spectralDrift()<=1.25&&alt.attackLoss<=1&&alt.score-base.score<=.35&&alt.metrics.correlation()>=before.correlation()-.06;comparison+="\nFull-render paired excerpt verification: "+verified.describe()+" • "+(creativePass?"eligible":"not eligible");comparison+="\n"+checked.describe()+" (v3 uses paired event/direction checks rather than v2 eligibility).";}
            if(v4&&v4screen!=null){ProducerV4.Check check=ProducerV4.evaluate(v4screen.context(),ProducerV4.measure(trial,v4screen.context().starts(),v4screen.context().length()),v4screen.selected().mode());CreativeEvaluation.Assessment checked=CreativeEvaluation.assess(quality.source(),alt.signature,pro,producer,before,alt.metrics,alt.score-base.score,alt.attackLoss);creativePass=check.eligible()&&checked.spectralDrift()<=1.25&&alt.attackLoss<=1&&alt.score-base.score<=.35&&alt.metrics.correlation()>=before.correlation()-.06;comparison+="\nv4 full-render paired verification: "+check.description()+" • "+(creativePass?"eligible":"not eligible")+"\n"+String.format(LOCALE,"v4 guard metrics: spectral drift %.3f dB; attack loss %.2f dB; extra technical cost %.3f. Signal proxies only.",checked.spectralDrift(),alt.attackLoss,alt.score-base.score);}
            if(v5&&v5screen!=null){StringBuilder verification=new StringBuilder();boolean verified=ProducerV5.verify(v5screen,trial,verification);CreativeEvaluation.Assessment checked=CreativeEvaluation.assess(quality.source(),alt.signature,pro,producer,before,alt.metrics,alt.score-base.score,alt.attackLoss);creativePass=verified&&checked.spectralDrift()<=1.25&&alt.attackLoss<=1&&alt.score-base.score<=.35&&alt.metrics.correlation()>=before.correlation()-.06;comparison+="\n"+verification.toString().replace("v5 full-render",e.mode().equals("Auto Producer Pro v6")?"v6 full-render":"v5 full-render")+"\n"+String.format(LOCALE,(e.mode().equals("Auto Producer Pro v6")?"v6":"v5")+" guard metrics: spectral drift %.3f dB; attack loss %.2f dB; extra technical cost %.3f • %s. Signal proxies only.",checked.spectralDrift(),alt.attackLoss,alt.score-base.score,creativePass?"eligible":"not eligible");}
            if(alt.polish!=null)comparison+="\nAdaptive trial "+alt.polish.describe();
            if(alt.detail!=null)comparison+="\nAdaptive trial "+alt.detail.describe();
            if(alt.sections!=null)comparison+="\nAdaptive trial "+alt.sections.describe();
            if(producer!=null&&!v4&&!v5)comparison+=String.format(LOCALE,"\nProducer directional benefit %.3f; creative acceptance %s (technical guard also required).",alt.producerBenefit,creativePass?"eligible":"not eligible");
            if(alt.acceptable&&((v3||v4||v5)?creativePass:preview||restoreTrial||creativePass||!base.acceptable||alt.score<base.score-(e.mode().equals("Enhanced Master")?.05:.12))){chosen=alt;if(cached&&keepAlternate&&base.acceptable){alternate=a;alternateInfo=base;}a=trial;decision=preview?"Adaptive audition selected by user; technical safety guards passed.":restoreTrial?"Evidence-gated restoration trial selected; technical guards passed. Confirm by listening.":creativePass?"Producer tonal intent met directional and safety checks; confirm by listening.":"Adaptive candidate selected by bounded technical score; confirm by listening.";}
            else{progress.accept(72,cached?"Retaining preservation candidate":"Restoring preservation candidate (memory fallback)");if(cached){if(keepAlternate&&alt.acceptable){alternate=trial;alternateInfo=alt;}}else chosen=candidate(original,a,e,before,mean,p,quality,producer,restoration,pro,null,null,false);decision=alt.acceptable?((v3||v4||v5)?"Adaptive rejected: paired processor verification or full-render guard margin failed.":"Adaptive rejected: measured score improvement did not exceed the selection margin."):"Adaptive rejected: "+alt.guard;}
        }
        if((v3||v4||v5)&&!tryAdaptive)decision="Preservation retained: no sampled processor earned a full-render trial.";
        long trialsDone=System.nanoTime();
        progress.accept(88,"Verifying output");
        if(!chosen.acceptable)throw new IOException("Output quality guard failed; previous render retained");
        Metrics after=chosen.metrics;
        String report=String.format(LOCALE,"%s • %s candidate\n%s\nIntegrated loudness: %.2f → %.2f LUFS (target %.1f)\nEstimated peak: %.2f → %.2f dBTP\nGlobal gain %+.2f dB · final safety trim %+.2f dB\nCompressor max reduction %.2f dB · limiter max reduction %.2f dB\nAdaptive bell EQ (85 / 280 / 1k / 3.2k / 8.5k Hz): %+.1f / %+.1f / %+.1f / %+.1f / %+.1f dB\nManual shelves %+.1f / %+.1f dB · stereo correction %+.2f dB\nPeak guard passed. %s%s",
            e.mode(),chosen.name,decision,before.lufs(),after.lufs(),e.target(),before.estimatedPeak(),after.estimatedPeak(),chosen.gain,chosen.trim,chosen.compression,chosen.limiting,chosen.eq[0],chosen.eq[1],chosen.eq[2],chosen.eq[3],chosen.eq[4],e.bass(),e.treble(),chosen.balance,
            mastering&&Math.abs(after.lufs()-e.target())>1?"Loudness target not forced. ":"",before.clips()>0?"Near-full-scale input samples detected; this does not restore clipped detail.":"");
        report+=String.format(LOCALE,"\nDynamic low-mid / high-band max reduction %.2f / %.2f dB.\nSource band energy ratios (overlapping filters): %s",chosen.dynamic[0],chosen.dynamic[1],Arrays.toString(Arrays.stream(p.fractions).map(v->Math.round(v*1000)/1000.0).toArray()))+comparison;
        if(quality!=null)report+="\nResonance trial plan: "+QualityIntelligence.describe(quality)+(quality.bands().length==0?" (no filters required).":chosen.name.equals("Adaptive")&&mastering&&!v3&&!v4&&!v5?" (applied).":" (not applied).")+"\nSpectral event / resonance penalties are heuristic, not listening scores.";
        if(e.mode().equals("Clarity Preview")&&chosen.name.equals("Adaptive"))report+="\nCenter-channel low-mid cut and presence lift applied; affects any centered source, not isolated vocals.";
        if(producer!=null)report+="\nProducer suggestion: "+producer.describe()+"\nCreative profile selection is heuristic and audition-based; no genre or vocal classification.";
        if(restoration!=null)report+="\n"+restoration.describe()+"\n"+(chosen.restoration!=null?chosen.restoration:"No restoration applied.");
        if(pro!=null&&!v4&&!v5)report+="\n"+pro.describe();
        if(v5screen!=null)report+="\n"+(e.mode().equals("Auto Producer Pro v6")?"v6":"v5")+" selected processor chain: "+(chosen.name.equals("Adaptive")?v5screen.selected().describe():"Preservation; no automatic processor applied.");
        if(v4screen!=null)report+="\nv4 selected processor: "+(chosen.name.equals("Adaptive")?v4screen.selected().describe():"Preservation; no automatic processor applied.");
        if(chosen.sections!=null)report+="\n"+chosen.sections.describe();
        if(chosen.detail!=null)report+="\n"+chosen.detail.describe();
        if(chosen.polish!=null)report+="\n"+chosen.polish.describe();
        if(chosen.production!=null)report+="\n"+chosen.production.describe();
        if(chosen.focus!=null)report+="\n"+chosen.focus.describe();
        if(chosen.creative!=null)report+="\n"+chosen.creative.describe()+"\nUser-selected sound character / local correction; not proof of vocal separation or musical section recognition.";
        if(e.bellDb()!=0)report+=String.format(LOCALE,"\nManual parametric bell %.0f Hz, %+.1f dB, Q %.2f.",e.bellHz(),e.bellDb(),e.bellQ());
        if(e.bell2Db()!=0||e.bell3Db()!=0)report+=String.format(LOCALE,"\nManual bells 2/3: %.0f Hz %+.1f dB Q %.2f / %.0f Hz %+.1f dB Q %.2f.",e.bell2Hz(),e.bell2Db(),e.bell2Q(),e.bell3Hz(),e.bell3Db(),e.bell3Q());
        if(e.mode().equals("Click Repair"))report+="\nIsolated spike repair: "+chosen.clicksRepaired+" channel samples adjusted; explicit mode, audition musical transients.";
        if(chosen.whistle!=null)report+="\n"+chosen.whistle.describe();
        if(chosen.noise!=null)report+=String.format(LOCALE,"\nNoise repair: %s Quiet-window gap %.1f dB; max spectral cut %.2f dB.",chosen.noise.detail(),chosen.noise.quietGap(),chosen.noise.maxCut());
        if(e.mode().equals("Rumble Repair"))report+="\nUser-selected 25 Hz high-pass blend applied; check sub-bass by listening.";
        if(e.mode().startsWith("Hum Repair"))report+="\nUser-selected narrow notch at fundamental and first two harmonics. Compare with source; musical bass can be affected.";
        report+=String.format(LOCALE,"\nEngine timing: source analysis %.2f s; preservation %.2f s; adaptive trial / fallback %.2f s.\nSecond candidate buffer: %s. Alternate audition: %s.",(analysed-started)/1e9,(baseDone-analysed)/1e9,(trialsDone-baseDone)/1e9,cached?"retained without re-render":"not allocated",alternate!=null?"available":"not available");
        progress.accept(92,"Preparing preview");
        report=report.replaceAll("(?<![0-9.])-0\\.0+(?![0-9])", "0.00");
        return new Result(a,before,after,report,alternate,alternateInfo==null?null:alternateInfo.metrics,alternateInfo==null?null:alternateInfo.name);
    }
}
