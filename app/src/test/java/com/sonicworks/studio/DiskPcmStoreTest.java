package com.sonicworks.studio;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
public class DiskPcmStoreTest{
    @Rule public TemporaryFolder folder=new TemporaryFolder();
    @Test public void roundTripAndRandomAccess()throws Exception{
        assertTrue(DiskPcmStore.selfTest(folder.getRoot()).startsWith("PASS"));
        assertEquals(0,folder.getRoot().list().length);
    }
    @Test public void checksumAndLengthCorruptionRefused()throws Exception{
        var a=new Audio(new float[]{-0f,.2f,-.3f,.4f},48000,2);
        try(var store=DiskPcmStore.write(folder.getRoot(),a)){
            assertEquals(PcmFingerprint.sha256(a),store.verify());
            float[] b=new float[2];store.readFrames(0,1,b);assertEquals(Float.floatToRawIntBits(-0f),Float.floatToRawIntBits(b[0]));
            try(RandomAccessFile f=new RandomAccessFile(store.testFile(),"rw")){f.seek(12);f.write(1);}
            try{store.verify();fail("corruption accepted");}catch(IOException expected){}
            try(RandomAccessFile f=new RandomAccessFile(store.testFile(),"rw")){f.setLength(15);}
            try{store.verify();fail("truncation accepted");}catch(IOException expected){}
        }
        assertEquals(0,folder.getRoot().list().length);
    }
}
