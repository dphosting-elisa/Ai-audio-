package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;
final class DetectorBenchmark{
    static String run()throws IOException{
        int rate=48000,frames=rate*60;checkRender((long)frames*2);float[] pcm=new float[frames*2];
        for(int i=0;i<frames;i++){if((i&16383)==0)interrupt();double t=i/(double)rate;double x=.05*Math.sin(2*Math.PI*317*t)+.025*Math.sin(2*Math.PI*719*t);pcm[i*2]=(float)x;pcm[i*2+1]=(float)(.7*x);}
        for(int frame:new int[]{rate*3,rate*17,rate*31,rate*48})pcm[frame*2]+=.25f;
        var a=new Audio(pcm,rate,2);String hash=PcmFingerprint.sha256(a);long start=System.nanoTime();var plan=LocalRestoration.plan(a,.8);double first=(System.nanoTime()-start)/1e9;
        start=System.nanoTime();var repeat=LocalRestoration.plan(a,.8);double second=(System.nanoTime()-start)/1e9;
        if(plan.events().size()!=repeat.events().size()||plan.clips()!=repeat.clips()||plan.clicks()!=repeat.clicks()||plan.refused()!=repeat.refused()||!hash.equals(PcmFingerprint.sha256(a)))throw new IOException("Detector repeatability failed");
        for(int i=0;i<plan.events().size();i++){var x=plan.events().get(i);var y=repeat.events().get(i);if(x.start()!=y.start()||x.end()!=y.end()||x.channel()!=y.channel()||x.clip()!=y.clip()||!java.util.Arrays.equals(x.replacement(),y.replacement()))throw new IOException("Detector plan mismatch");}
        return String.format(Locale.US,"PASS — detector repeatability and unchanged source\n60 s; 48 kHz stereo; %d frames.\nDetection first %.3f s; repeat %.3f s.\nEvents %d; plateau %d; impulses %d; refused %d.\nSource PCM SHA-256: %s\nGenerated control only; no comparison to v0.40 device speed. Old/new plan equivalence tested separately in CI.",frames,first,second,plan.events().size(),plan.clips(),plan.clicks(),plan.refused(),hash);
    }
}
