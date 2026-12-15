package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;

/** Read-only source-range comparison. Reports measured proxies, never an automatic mastering score. */
final class ReleaseValidation {
    record Playback(double[] shares,double monoLoss,double worstActiveMonoLoss,int severeWindows,int activeWindows,int worstStart){}
    static Playback playback(AudioEngine.Audio a,int start,int end,StreamingCodecCheck.Control control)throws IOException{
        int ch=a.channels(),rate=a.rate(),block=Math.max(1,rate*2/5);
        if(start<0||end>a.frames()||start>=end)throw new IOException("Invalid playback range");
        AudioEngine.Biquad[][] hp=new AudioEngine.Biquad[3][ch],lp=new AudioEngine.Biquad[3][ch];
        double[] lows={150,300,80},highs={8000,3500,12000},energy=new double[3];
        for(int k=0;k<3;k++)for(int c=0;c<ch;c++){
            hp[k][c]=QualityIntelligence.highpass(rate,Math.min(lows[k],rate*.2));
            lp[k][c]=QualityIntelligence.lowpass(rate,highs[k]);
        }
        int n=(end-start+block-1)/block;double[] levels=new double[n],monoBlocks=new double[n];
        double total=0,mono=0,max=0,window=0,windowMono=0;
        for(int i=start;i<end;i++){
            if(((i-start)&16383)==0){AudioEngine.interrupt();if(control!=null)control.check();}
            double sum=0,frameEnergy=0,phone=0;
            for(int c=0;c<ch;c++){
                double x=a.pcm()[i*ch+c];sum+=x;frameEnergy+=x*x;
                for(int k=0;k<3;k++){
                    double v=lp[k][c].tick(hp[k][c].tick(x));
                    if(k==1)phone+=v;else energy[k]+=v*v;
                }
            }
            energy[1]+=phone*phone/ch;double folded=sum*sum/ch;
            total+=frameEnergy;mono+=folded;window+=frameEnergy;windowMono+=folded;
            int relative=i-start;
            if((relative+1)%block==0||i==end-1){
                int j=relative/block,frames=relative%block+1;levels[j]=window/(frames*(double)ch);
                monoBlocks[j]=ratio(windowMono,window);max=Math.max(max,levels[j]);window=windowMono=0;
            }
        }
        double worst=0;int active=0,severe=0,worstStart=-1;
        for(int j=0;j<n;j++)if(levels[j]>Math.max(1e-14,max*.001)){
            active++;if(monoBlocks[j]<-6)severe++;
            if(worstStart<0||monoBlocks[j]<worst){worst=monoBlocks[j];worstStart=j*block;}
        }
        for(int k=0;k<3;k++)energy[k]=ratio(energy[k],total);
        return new Playback(energy,ratio(mono,total),worst,severe,active,worstStart);
    }
    private static double ratio(double a,double b){return b>1e-20?10*Math.log10(Math.max(1e-20,a/b)):0;}
    record Check(String status,String detail){}
    static String translation(AudioEngine.Audio source,int start,int end,AudioEngine.Audio master,StreamingCodecCheck.Control control)throws IOException{return translationCheck(source,start,end,master,control).detail();}
    static Check translationCheck(AudioEngine.Audio source,int start,int end,AudioEngine.Audio master,StreamingCodecCheck.Control control)throws IOException{
        if(source.rate()!=master.rate()||source.channels()!=master.channels()||end-start!=master.frames())
            return new Check("INCOMPLETE — range/layout mismatch","PLAYBACK TRANSLATION — not comparable: source/render layout or range mismatch.");
        Playback s=playback(source,start,end,control),m=playback(master,0,master.frames(),control);
        StringBuilder b=new StringBuilder("PLAYBACK TRANSLATION • matched source range, relative-energy proxies only\n");
        String[] names={"Small stereo speaker (150–8000 Hz)","Phone mono (300–3500 Hz)","Bass-limited stereo (80–12000 Hz)"};
        for(int i=0;i<3;i++)b.append(String.format(Locale.US,"%s: %+.2f → %+.2f dB relative to full range (change %+.2f dB)\n",names[i],s.shares()[i],m.shares()[i],m.shares()[i]-s.shares()[i]));
        b.append(String.format(Locale.US,"Mono fold-down: %+.2f → %+.2f dB; worst active 400 ms mono loss %+.2f → %+.2f dB\nActive windows below -6 dB mono retention: %d/%d → %d/%d. Worst master window starts %s relative to selected range.\n",
            s.monoLoss(),m.monoLoss(),s.worstActiveMonoLoss(),m.worstActiveMonoLoss(),s.severeWindows(),s.activeWindows(),m.severeWindows(),m.activeWindows(),m.worstStart()<0?"n/a":String.format(Locale.US,"%.3f s",m.worstStart()/(double)master.rate())));
        boolean advisory=m.monoLoss()<s.monoLoss()-.5||m.worstActiveMonoLoss()<s.worstActiveMonoLoss()-1||m.severeWindows()>s.severeWindows();
        if(advisory)b.append("Advisory: investigate increased mono loss in audition.\n");
        else b.append("No increased mono-loss advisory at the trial thresholds.\n");
        return new Check(s.activeWindows()==0||m.activeWindows()==0?"INCOMPLETE — no active audio":advisory?"REVIEW — increased mono loss":"PASS — no increased mono-loss advisory",b.append("No physical device response, audibility or tonal ideal inferred. Use existing monitor modes to listen.").toString());
    }
    record ReferenceResult(int bands,double before,double after){}
    static ReferenceResult referenceDistance(double[] source,double[] master,double[] ref,int rate,int refRate){
        double sum=0,before=0,after=0;int count=0;
        for(int i=0;i<source.length&&i<master.length&&i<ref.length&&i+1<StudioDiagnostics.EDGES.length;i++){
            if(StudioDiagnostics.EDGES[i+1]>Math.min(rate,refRate)*.48||source[i]<.003||ref[i]<.003)continue;
            double w=Math.sqrt(source[i]*ref[i]);
            before+=w*Math.abs(10*Math.log10(source[i]/ref[i]));
            after+=w*Math.abs(10*Math.log10(Math.max(1e-12,master[i])/ref[i]));sum+=w;count++;
        }
        return count<5||sum==0?new ReferenceResult(count,Double.NaN,Double.NaN):new ReferenceResult(count,before/sum,after/sum);
    }
    static String reference(AudioEngine.Audio source,int start,int end,AudioEngine.Audio master,StudioDiagnostics.Scan reference,int refRate)throws IOException{return referenceCheck(source,start,end,master,reference,refRate).detail();}
    static Check referenceCheck(AudioEngine.Audio source,int start,int end,AudioEngine.Audio master,StudioDiagnostics.Scan reference,int refRate)throws IOException{
        if(reference==null)return new Check("SKIPPED — no loaded reference","REFERENCE VALIDATION — skipped: no comparable reference loaded. Existing reference-master engine unchanged.");
        if(start<0||end>source.frames()||start>=end||source.rate()!=master.rate()||source.channels()!=master.channels()||end-start!=master.frames())
            return new Check("INCOMPLETE — range/layout mismatch","REFERENCE VALIDATION — not comparable: source/render layout or range mismatch.");
        double[] s=StudioDiagnostics.spectrum(source.rate(),source.channels(),end-start,(at,len,out)->System.arraycopy(source.pcm(),(start+(int)at)*source.channels(),out,0,len*source.channels())).bands();
        double[] m=StudioDiagnostics.spectralBands(master);
        ReferenceResult r=referenceDistance(s,m,reference.bands(),source.rate(),refRate);
        if(!Double.isFinite(r.before()))return new Check("INCOMPLETE — insufficient shared bands","REFERENCE VALIDATION — insufficient shared source/reference energy ("+r.bands()+" eligible bands); no score.");
        return new Check(String.format(Locale.US,"MEASURED — distance %.3f → %.3f dB (%d bands)",r.before(),r.after(),r.bands()),String.format(Locale.US,"REFERENCE VALIDATION • frozen eligible source/reference bands: %d\nRelative spectral distance to loaded reference: %.3f → %.3f dB (change %+.3f dB).\n%s\nReference similarity is advisory, not an ideal sound target or evidence of audible improvement. No automatic EQ or loudness matching.",
            r.bands(),r.before(),r.after(),r.after()-r.before(),r.after()<r.before()-.05?"Measured distance decreased.":r.after()>r.before()+.05?"Measured distance increased; audition before deciding.":"Measured distance effectively unchanged."));
    }
}
