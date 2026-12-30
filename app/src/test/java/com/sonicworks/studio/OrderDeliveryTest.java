package com.sonicworks.studio;

import com.sonicworks.studio.dsr.*;
import java.io.*;
import java.nio.file.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class OrderDeliveryTest {
    @Test public void fullTrackDeliveryVerifiedAndRejectsTamperedCandidate()throws Exception{
        Path root=Files.createTempDirectory("order-delivery-test-"),wav=root.resolve("source.wav");
        try{
            DsrWorkbenchSession.synthetic(wav);String sourceHash=DsrWorkbenchSession.hash(wav);
            try(var in=Files.newInputStream(wav);var source=DsrWorkbenchSession.open(in,root,x->{});
                var dsr=new Dsr01ResearchSession(source.original.file(),48000,root)){
                var e=dsr.render(Dsr01ResearchSession.Mode.E_RECONSTRUCTION);
                var raw=DsrGhResearchSession.inspect(e.rawFloat32(),48000);
                var result=OrderDelivery.verify(source.original,raw,source.originalWav,sourceHash,root);
                assertEquals(result.sha(),DsrWorkbenchSession.hash(result.path()));
                assertEquals(sourceHash,result.sourceSha());assertEquals(raw.sha256(),result.candidateSha());
                assertEquals(source.wav.frames(),result.frames());assertTrue(result.peakDb()<=-1.0);
                assertTrue(result.maxError()<=.5/8388608.0+1e-15);
                assertEquals(24,DsrWorkbenchSession.parse(result.path()).bits());
                assertEquals(sourceHash,DsrWorkbenchSession.hash(wav));
                Files.delete(result.path());
                // Modify the candidate without updating its fingerprint: fail before export.
                try(var out=new RandomAccessFile(raw.file().toFile(),"rw")){out.seek(88);out.write(0x11);}
                try{OrderDelivery.verify(source.original,raw,source.originalWav,sourceHash,root);fail("Tampered candidate admitted");}
                catch(IOException expected){assertTrue(expected.getMessage().contains("changed"));}
            }
            try(var files=Files.list(root)){assertEquals(1,files.count());}
        }finally{DsrWorkbenchSession.remove(root);}
    }
}
