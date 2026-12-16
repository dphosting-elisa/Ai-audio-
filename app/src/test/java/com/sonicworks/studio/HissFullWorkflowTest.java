package com.sonicworks.studio;

import org.junit.Test;
import java.util.Random;
import java.io.*;
import java.nio.file.Files;
import static org.junit.Assert.*;

/** Real nonzero DSP path, synthetic material only. No private recording uploaded. */
public class HissFullWorkflowTest {
    @Test public void nonzeroStereoRestorationAuditionApprovalMasterAndReadback()throws Exception{
        final int rate=48000,frames=32*rate+137;float[] pcm=new float[frames*2];
        Random r=new Random(216);
        for(int i=0;i<frames;i++){
            double t=i/(double)rate,phase=t%4;
            double env=Math.max(0,Math.min(1,Math.min((phase-1)*20,(4-phase)*20)));
            double v=.001*r.nextGaussian()+env*(.12*Math.sin(2*Math.PI*375*t)+.008*Math.sin(2*Math.PI*6000*t));
            pcm[i*2]=(float)v;pcm[i*2+1]=(float)(v*.8);
        }
        var a=new AudioEngine.Audio(pcm,rate,2);String hash=PcmFingerprint.sha256(a);
        long began=System.nanoTime();var s=new HissSession(a);var p=s.render(HissSession.Mode.MODERATE,0);
        assertEquals(p.detail(),8,p.depth(),0);assertNotNull(p.proof());
        assertTrue(p.detail(),p.proof().technicalSafe());assertTrue(p.handoffEligible());
        assertTrue(p.proof().changedSamples()>0);assertNotEquals(hash,p.candidateHash());
        assertEquals(hash,PcmFingerprint.sha256(a));
        // Measure raw energy change inside a known quiet passage well away from transitions.
        double x=0,y=0;for(int i=rate/4*2;i<rate*3/4*2;i++){x+=(double)pcm[i]*pcm[i];float v=p.audio().pcm()[i];y+=(double)v*v;}
        assertTrue("Expected quiet noise reduction",10*Math.log10(x/y)>1.5);
        double restoredSeconds=(System.nanoTime()-began)/1e9;
        File dir=Files.createTempDirectory("hiss-full-workflow").toFile();
        try{
            try(var files=HissAuditionFiles.prepare(dir,s,p.revision(),24)){
                assertTrue(files.original.length()>44);assertEquals(files.original.length(),files.restored.length());assertEquals(files.original.length(),files.residual.length());
            }
            s.approve(p.revision(),true);
            assertSame(p.audio(),s.approvedForMaster(p.revision()));
            var edit=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE);
            long masterStart=System.nanoTime();
            var receipt=HissMasterHandoff.run(s,p.revision(),edit,(n,m)->{});
            assertEquals(hash,receipt.originalHash());assertEquals(p.candidateHash(),receipt.restoredHash());
            assertEquals(a.frames(),receipt.result().audio().frames());assertEquals(2,receipt.result().audio().channels());
            assertTrue(receipt.independentPeakDb()<=-.99);
            assertEquals(receipt.finalHash(),PcmFingerprint.sha256(receipt.result().audio()));assertEquals(hash,PcmFingerprint.sha256(a));
            File wav=new File(dir,"verified.wav");
            try(OutputStream out=new FileOutputStream(wav)){AudioEngine.writeWav(out,receipt.result().audio(),24,1,true);}
            try(InputStream in=new FileInputStream(wav)){
                var decoded=DeliveryReadback.verify(in,receipt.result().audio(),false);
                assertEquals(a.frames(),decoded.frames());assertEquals(2,decoded.channels());assertEquals(rate,decoded.rate());
                assertTrue(decoded.meter().truePeakDb()<=-.99);
            }
            assertTrue(wav.delete());
            System.out.printf(java.util.Locale.US,"ABHR nonzero stereo %.2f s: restore/profile %.2f s, master+readback %.2f s; heap available %.1f MiB%n",a.seconds(),restoredSeconds,(System.nanoTime()-masterStart)/1e9,AudioEngine.availableHeap()/1048576.0);
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();s.close();}
    }
    @Test public void frozenProfileRowMatchesScalarQueries(){
        double[] t={1,2,3,4};float[][] a=new float[4][1025];Random r=new Random(49);
        for(float[] row:a)for(int b=0;b<row.length;b++)row[b]=-80+30*r.nextFloat();
        var p=new HissProfileCandidate.Frozen(t,a);
        for(double sec:new double[]{-1,1,1.01,1.9,2,2.75,3.99,4,5}){
            float[] row=new float[1025];p.fill(sec,row);
            for(int b=0;b<row.length;b++)assertEquals((float)p.db(sec,b),row[b],0);
        }
    }
}
