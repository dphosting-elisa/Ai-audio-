package com.sonicworks.studio;

import java.io.IOException;

/** Recording-specific numerical research fixture, NOT a general preset.
 * Both source identities are mandatory, including exact float PCM and layout.
 * No UI, automatic invocation, or normal mastering caller.
 */
final class AstraOriginalTrial {
    static final String ORIGINAL="b7ca848d41916fa271358214b04f4ea395c400f7bbf13d9705762ea01bdd0691";
    static final String MASTER="42e997e825c3b9f8b9b54a67e8a293dad2c294d870566bca9ef76e2fd0658b0f";
    private AstraOriginalTrial(){}
    static java.util.List<AstraProfile.Region> referenceRegions(){
        return java.util.List.of(new AstraProfile.Region(12,13.1),new AstraProfile.Region(26.5,27),
                new AstraProfile.Region(27.6,28.2),new AstraProfile.Region(34.6,35.15),
                new AstraProfile.Region(86.75,87.5),new AstraProfile.Region(152,152.75),
                new AstraProfile.Region(213,213.4));
    }
    static HissProfileCandidate.Frozen profile(AudioEngine.Audio source)throws IOException{
        require(source,ORIGINAL);
        return fixedRecipe(source);
    }
    /** Explicit cross-recording experiment. Never changes the exact reference gate.
     * Relearn anchors from this input, using original absolute ceilings and timestamps.
     * No claim that the fixed locations are quiet or represent noise.
     */
    static final double MIN_TRIAL_SECONDS=213.4;
    static boolean supportsUnlockedTrial(int rate,int channels,int frames){
        return rate==48000&&channels==2&&frames>=Math.ceil(MIN_TRIAL_SECONDS*48000);
    }
    static HissProfileCandidate.Frozen unlockedProfile(AudioEngine.Audio source)throws IOException{
        if(source==null||!supportsUnlockedTrial(source.rate(),source.channels(),source.frames()))
            throw new IOException("Unlocked original recipe requires 48 kHz stereo and at least 3:33.4 of audio; fixed timestamps are not scaled or truncated");
        return fixedRecipe(source);
    }
    private static HissProfileCandidate.Frozen fixedRecipe(AudioEngine.Audio source)throws IOException{
        double[][] points={{1,11.9},{12,13.1},{26.5,27},{27.6,28.2},{34.6,35.15},{40,45},{55,60},{81.85,82.25},{86.75,87.5},{91,120},{120,145},{152,152.75},{155,165},{170,193},{195,197},{211.5,212},{213,213.4}};
        AstraProfile.Region[] regions=new AstraProfile.Region[points.length];
        for(int i=0;i<points.length;i++)regions[i]=new AstraProfile.Region(points[i][0],points[i][1]);
        double[] hz={0,1000,2000,3000,4000,6000,24000},db={-39,-37,-36,-36,-37,-38,-38};
        double[] ceiling=new double[1025];for(int b=0;b<ceiling.length;b++){
            double f=b*48000.0/2048;int i=1;while(i<hz.length-1&&f>hz[i])i++;
            ceiling[b]=db[i-1]+(db[i]-db[i-1])*(f-hz[i-1])/(hz[i]-hz[i-1]);
        }
        return AstraProfile.learn(source,regions,new int[]{1,2,3,4,8,11,16},ceiling);
    }
    static HissSpectralCore.Result render(AudioEngine.Audio original,AudioEngine.Audio target,double depth)throws IOException{
        require(original,ORIGINAL);
        require(target,target==original?ORIGINAL:MASTER);
        AudioEngine.checkRender(target.pcm().length);
        var p=profile(original);
        return HissSpectralCore.renderAstra(original.pcm(),target.pcm(),48000,2,depth,p);
    }
    private static void require(AudioEngine.Audio a,String expected)throws IOException{
        if(a==null||a.rate()!=48000||a.channels()!=2||a.frames()!=10314240||!expected.equals(PcmFingerprint.sha256(a)))
            throw new IOException("Original Astra recipe is locked to the exact verified trial PCM; no generalisation");
    }
}
