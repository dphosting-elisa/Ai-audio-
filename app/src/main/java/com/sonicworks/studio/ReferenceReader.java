package com.sonicworks.studio;
import java.io.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Reference-only spectral profile. Same distributed FFT positions and normalization as full PCM scan. */
final class ReferenceReader {
    record Profile(StudioDiagnostics.Scan scan,int rate,long frames,String detail){}
    static Profile wav(File file)throws IOException{
        try(RandomAccessFile f=new RandomAccessFile(file,"r")){
            WavInfo info=wavInfo(f);
            int ch=info.channels(),rate=info.rate();
            byte[] bytes=new byte[65536*info.align()];
            var spec=StudioDiagnostics.spectrum(rate,ch,info.frames(),(start,len,out)->{
                f.seek(info.position()+start*info.align());
                int count=len*info.align();f.readFully(bytes,0,count);
                try(DataInputStream input=new DataInputStream(new ByteArrayInputStream(bytes,0,count))){
                    for(int i=0;i<len*ch;i++)out[i]=readPcm(input,info);
                }
            });
            // ReferenceMatch only consumes bands; no fabricated full-track level or stereo statistics.
            var scan=new StudioDiagnostics.Scan(spec.bands(),new double[0],Double.NaN,Double.NaN,Double.NaN,Double.NaN,spec.voice(),spec.hum50(),spec.hum60(),spec.windows());
            return new Profile(scan,rate,info.frames(),"Low-memory WAV spectral analysis");
        }
    }
}
