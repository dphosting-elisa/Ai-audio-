package com.sonicworks.studio.acr;

import org.junit.Test;
import static org.junit.Assert.*;

/** Independent SciPy/pyloudnorm synthetic oracle with partial tail and nonzero shared gain. */
public class AcrReferenceTest {
    static final class Memory implements AcrReference.Store {
        final double[] pcm;
        Memory(int n){pcm=new double[2*n];}
        public int frames(){return pcm.length/2;}
        public void read(int a,double[] out,int n){System.arraycopy(pcm,2*a,out,0,2*n);}
        public void write(int a,double[] in,int n){System.arraycopy(in,0,pcm,2*a,2*n);}
    }
    @Test public void originalBlockBoundariesAndSharedGainMatchPython()throws Exception {
        int n=768137;Memory x=new Memory(n),i=new Memory(n),k=new Memory(n);
        for(int t=0;t<n;t++){
            double gain=t<12000?.015625:t>=n-12345?.125:1;
            x.pcm[2*t]=((t*17)%256-128)/256.0*gain;
            x.pcm[2*t+1]=((t*31)%512-256)/512.0*gain;
        }
        for(int t=719997;t<720003;t++)x.pcm[2*t]=.97;
        x.pcm[2*720001+1]=-.98;
        var r=AcrReference.renderPair(x,i,k);
        assertEquals(-4.686941989494275,r.referenceLufs(),1e-9);
        assertEquals(1.3049437145298306,r.valveGainDb(),1e-9);
        assertEquals(2.651942120843059,r.tapeGainDb(),1e-9);
        assertEquals(-2.039015065231289,r.commonGainDb(),1e-9);
        assertEquals(1.0290150652312888,r.referencePeakDb(),1e-9);
        assertEquals(-1.258811092732174,r.valveMatchedPeakDb(),1e-9);
        assertEquals(-1.7514296414532944,r.tapeMatchedPeakDb(),1e-9);
        int[] idx={0,1,11999,12000,719997,719999,720000,720001,720002,768135,768136};
        double[] vi={-.007213432906127098,-.007176798371886306,-.006179129809735343,-.0062991141728585415,.01909909014958901,.009705931102031985,.272475437251554,.06531026588994873,.6045533563868305,.08877377697731748,.5922011600830188,.1770156040061263,.586950414056489,.162710022513906,.5858416765145792,-.6599398511846917,.5934939830078747,.23850412282324518,.04450625902286862,-.034920776437007216,-.055979526173044684,-.02933015359375063};
        double[] vk={-.008416703715338411,-.008366142629768166,-.007179288724055927,-.007337606147568912,.012028039002883474,.00014046262863987152,.294025337048354,.06661495048487617,.5723887314095367,.08770231634597649,.5623732024599608,.18198460585036177,.5600156468247457,.16845388537022887,.5546423719517292,-.5836014442157185,.5699803594845922,.23311388840534156,.047479076415352296,-.04062444126217034,-.06764043842130964,-.034454454080995775};
        for(int j=0;j<idx.length;j++)for(int c=0;c<2;c++){
            assertEquals(vi[2*j+c],i.pcm[2*idx[j]+c],1e-10);
            assertEquals(vk[2*j+c],k.pcm[2*idx[j]+c],1e-10);
        }
        assertEquals(.97,x.pcm[2*720000],0);
        assertEquals(-.98,x.pcm[2*720001+1],0);
    }
    @Test public void admissionRejectsShortAliasedAndSilentInputs()throws Exception {
        var a=new Memory(19200);var b=new Memory(19200);var c=new Memory(19200);
        try{AcrReference.renderPair(a,a,b);fail();}catch(IllegalArgumentException expected){}
        try{AcrReference.renderPair(new Memory(100),new Memory(100),new Memory(100));fail();}catch(IllegalArgumentException expected){}
        try{AcrReference.renderPair(a,b,c);fail();}catch(java.io.IOException expected){}
    }
}
