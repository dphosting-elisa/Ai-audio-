package com.sonicworks.studio;
import java.io.IOException;
/** Bounded prefix alignment; raw full-decode safety metrics remain separate. */
final class CodecAlignment {
    private static final int MAX_LAG=8192, WINDOW=4096;
    private final AudioEngine.Audio source;
    private final float[] prefix;
    private final int ch;
    private int filled;private long samples;
    private int lag=-1;private boolean decided;
    private CodecMetrics aligned;
    CodecAlignment(AudioEngine.Audio a){
        source=a;ch=a.channels();
        int capacity=Math.min(a.frames()+MAX_LAG,Math.max(2*WINDOW+MAX_LAG,a.rate()*3+MAX_LAG));
        prefix=new float[capacity*ch];
    }
    void put(double value)throws IOException{
        if(!decided){
            prefix[filled++]=(float)value;samples++;
            if(filled==prefix.length)decide();
        }else{
            long n=samples++;
            if(aligned!=null&&n>=(long)lag*ch&&n<(long)(lag+source.frames())*ch)aligned.put(value);
        }
    }
    private void decide()throws IOException{
        decided=true;
        int available=filled/ch,limit=Math.min(MAX_LAG,available-WINDOW);
        int a=Math.min(source.frames()-WINDOW,source.rate()/2);
        int b=Math.min(source.frames()-WINDOW,source.rate()*2);
        if(a<0||b-a<WINDOW/2||limit<0)return;
        limit=Math.min(limit,available-b-WINDOW);
        if(limit<0)return;
        int l1=find(a,limit),l2=find(b,limit);
        if(l1<0||l2<0||Math.abs(l1-l2)>1)return;
        lag=l1;aligned=new CodecMetrics(source.rate(),ch);
        int end=Math.min(filled,(lag+source.frames())*ch);
        for(int i=lag*ch;i<end;i++){if((i&65535)==0)AudioEngine.interrupt();aligned.put(prefix[i]);}
    }
    private int find(int start,int limit)throws IOException{
        double[] scores=new double[limit+1];double best=-2;int winner=-1;
        for(int k=0;k<=limit;k++){
            if((k&255)==0)AudioEngine.interrupt();
            double xy=0,xx=0,yy=0;
            for(int i=0;i<WINDOW;i+=8)for(int c=0;c<ch;c++){
                double x=source.pcm()[(start+i)*ch+c],y=prefix[(start+i+k)*ch+c];
                xy+=x*y;xx+=x*x;yy+=y*y;
            }
            double v=xx>1e-5&&yy>1e-5?xy/Math.sqrt(xx*yy):-2;
            scores[k]=v;if(v>best){best=v;winner=k;}
        }
        double other=-2;
        for(int k=0;k<=limit;k++)if(Math.abs(k-winner)>16)other=Math.max(other,scores[k]);
        return best>=.92&&best-other>=.01?winner:-1;
    }
    record Result(int delay,CodecMetrics.Result metrics){}
    Result finish()throws IOException{
        if(!decided)decide();
        if(aligned==null||samples<(long)(lag+source.frames())*ch)return null;
        CodecMetrics.Result r=aligned.finish();
        return r.frames()==source.frames()?new Result(lag,r):null;
    }
}
