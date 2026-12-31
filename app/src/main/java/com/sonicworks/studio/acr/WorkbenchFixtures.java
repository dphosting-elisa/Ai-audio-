package com.sonicworks.studio.acr;
import java.io.*;
import java.nio.file.*;

final class WorkbenchFixtures {
    static final int FRAMES=768137;
    static final String SOURCE="654d540fb1fc3437ada1c6774c9b08d07e9f232299081155d009edb278463781",
        VALVE="74445c19eccaeaae5bb0ff053ce6e35f1b9e4eaf438b9de02887114614f0f4a3",
        TAPE="e4b2fd63d7370e3bb77a3310ec851a6e53a822d3552e88acf519e888eded21e5";
    static void generate(Path p)throws IOException{
        try(DataOutputStream d=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(p,StandardOpenOption.CREATE_NEW)))){
            WorkbenchIo.header(d,FRAMES,16);long state=0x4821AC12L;
            for(int f=0;f<FRAMES;f++){
                if(f%8192==0)WorkbenchIo.check();
                int p4=f%(48000*4),env=p4<117600?Math.min(480,Math.min(p4,117600-p4)):0;
                for(int c=0;c<2;c++){
                    state=(1664525L*state+1013904223L)&0xffffffffL;
                    int noise=(int)((state>>>24)&255)-128;
                    int phase=(f*(c==0?11:13))%480,wave=(phase<240?phase:480-phase)-120;
                    int phase2=(f*37)%192,wave2=(phase2<96?phase2:192-phase2)-48;
                    int bass=((f%400)<200?f%400:400-f%400)-100;
                    int q=(wave*35+wave2*27+bass*48)*env/480+noise/3;
                    WorkbenchIo.writeSample(d,q,16);
                }
            }
        }
    }
}
