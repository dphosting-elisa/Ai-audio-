package com.sonicworks.studio.acr;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class OrderAcrBridgeTest {
    @Test public void rawBoundaryReproducesExactProtectedFixtureAndSelectedDownstream()throws Exception{
        Path root=Files.createTempDirectory("order-acr-test-");
        try{
            Path wav=root.resolve("fixture.wav"),importDir=Files.createDirectory(root.resolve("import"));WorkbenchFixtures.generate(wav);
            WorkbenchIo.Imported imported;try(var in=Files.newInputStream(wav)){imported=WorkbenchIo.importWav(in,importDir);}
            Path raw=root.resolve("source.f32"),downstream=root.resolve("selected.f32");
            try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(importDir.resolve("source.f64"))));
                var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(raw)))){
                for(int j=0;j<2*imported.frames();j++){double x=Double.longBitsToDouble(Long.reverseBytes(in.readLong()));float f=(float)x;assertEquals(x,(double)f,0);out.writeInt(Integer.reverseBytes(Float.floatToIntBits(f)));}
                assertEquals(-1,in.read());
            }
            String original=WorkbenchIo.hash(raw);
            var result=OrderAcrBridge.render(raw,original,imported.frames(),OrderAcrBridge.Profile.HYBRID_K,root,17,48000,downstream,x->{});
            assertEquals(WorkbenchFixtures.SOURCE,result.inputF64Sha());assertEquals(WorkbenchFixtures.VALVE,result.valveF64Sha());assertEquals(WorkbenchFixtures.TAPE,result.tapeF64Sha());assertEquals(WorkbenchFixtures.TAPE,result.selectedF64Sha());
            assertEquals(original,WorkbenchIo.hash(raw));assertEquals(result.downstreamF32Sha(),WorkbenchIo.hash(downstream));assertEquals(8L*imported.frames(),Files.size(downstream));assertEquals(96000,result.excerpt().length);
            try(var file=new RandomAccessFile(downstream.toFile(),"r")){file.seek(17L*8);for(float x:result.excerpt())assertEquals(Float.floatToIntBits(x),Integer.reverseBytes(file.readInt()));}
            try(var files=Files.list(root)){assertFalse(files.anyMatch(f->f.getFileName().toString().startsWith("order-acr-pair-")));}
        }finally{WorkbenchIo.remove(root);}
    }
}
