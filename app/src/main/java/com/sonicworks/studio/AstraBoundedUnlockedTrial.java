package com.sonicworks.studio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Research-only bounded prefix of the original unlocked trial.
 * Fixed absolute timestamps are retained, never scaled, shifted, padded or truncated.
 * On the established >=213.4s path delegate to the original implementation.
 * This is NOT automatic gap discovery; short reference windows can contain music.
 */
final class AstraBoundedUnlockedTrial {
    static final int RATE=48000;
    static final double MIN_SECONDS=87.5;
    private static final double[][] POINTS={{1,11.9},{12,13.1},{26.5,27},{27.6,28.2},
        {34.6,35.15},{40,45},{55,60},{81.85,82.25},{86.75,87.5},{91,120},
        {120,145},{152,152.75},{155,165},{170,193},{195,197},{211.5,212},{213,213.4}};
    private static final int[] REFS={1,2,3,4,8,11,16};
    record Plan(HissProfileCandidate.Frozen profile,List<AstraProfile.Region> references,
                int anchors,boolean originalPath,String detail){
        Plan{references=List.copyOf(references);}
        boolean available(){return profile!=null;}
    }
    private AstraBoundedUnlockedTrial(){}
    private static double[] originalCeiling(){
        double[] hz={0,1000,2000,3000,4000,6000,24000},db={-39,-37,-36,-36,-37,-38,-38};
        double[] c=new double[1025];
        for(int b=0;b<c.length;b++){
            double f=b*RATE/2048.0;int i=1;while(i<hz.length-1&&f>hz[i])i++;
            c[b]=db[i-1]+(db[i]-db[i-1])*(f-hz[i-1])/(hz[i]-hz[i-1]);
        }
        return c;
    }

    static boolean supports(int rate,int channels,int frames){
        return rate==RATE&&channels==2&&frames>=Math.ceil(MIN_SECONDS*RATE);
    }
    static Plan estimate(AudioEngine.Audio src)throws IOException{
        if(src==null||!supports(src.rate(),src.channels(),src.frames()))
            return new Plan(null,List.of(),0,false,"Requires >=1:27.5 and 48 kHz stereo.");
        if(AstraOriginalTrial.supportsUnlockedTrial(src.rate(),src.channels(),src.frames()))
            return new Plan(AstraOriginalTrial.unlockedProfile(src),AstraOriginalTrial.referenceRegions(),
                    POINTS.length,true,"Original unlocked path, unmodified.");
        List<AstraProfile.Region> points=new ArrayList<>(),refs=new ArrayList<>();
        ArrayList<Integer> remapped=new ArrayList<>();
        double secs=src.frames()/(double)RATE;
        for(int i=0;i<POINTS.length;i++){
            if(POINTS[i][1]>secs)continue;
            var region=new AstraProfile.Region(POINTS[i][0],POINTS[i][1]);
            for(int k:REFS)if(k==i){remapped.add(points.size());refs.add(region);break;}
            points.add(region);
        }
        if(refs.size()<5)return new Plan(null,refs,points.size(),false,"Not enough complete fixed reference windows.");
        // Conservative source-only eligibility: refuse digital silence/near-silence
        // among the required fixed short regions; these are still not noise evidence.
        for(var r:refs){
            AudioEngine.interrupt();int a=(int)(r.start()*RATE),z=(int)(r.end()*RATE);
            double sum=0;for(int i=2*a;i<2*z;i++){
                float v=src.pcm()[i];if(!Float.isFinite(v))throw new IOException("Nonfinite source");
                sum+=(double)v*v;
            }
            if(sum/(2.0*(z-a))<=1e-9)
                return new Plan(null,refs,points.size(),false,"A retained reference window is silent or near-silent; no trial.");
        }
        var profile=AstraProfile.learn(src,points.toArray(new AstraProfile.Region[0]),
                remapped.stream().mapToInt(Integer::intValue).toArray(),originalCeiling());
        return new Plan(profile,refs,points.size(),false,
                "Manual bounded trial: retained complete original timestamp windows only; not validated gaps. Final available anchor extends to the end. Audition required.");
    }
}
