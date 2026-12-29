package com.sonicworks.studio.dsr;
import java.io.*;
import java.nio.*;
import java.nio.file.*;

/** Admission and lifecycle checks for the historical G/H candidate boundary. */
public final class DsrGhSessionSmoke {
    static void require(boolean b,String m){if(!b)throw new AssertionError(m);}
    interface Job {void run()throws IOException;}
    static void reject(Job j)throws Exception{try{j.run();throw new AssertionError("Admission did not reject");}catch(IOException expected){}}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("gh-session-smoke-"),source=root.resolve("source.f32"),zero=root.resolve("silent.f32"),shortFile=root.resolve("short.f32");int frames=144017;
        try{
            ByteBuffer b=ByteBuffer.allocate(frames*8).order(ByteOrder.LITTLE_ENDIAN);
            for(int i=0;i<frames;i++){double env=.15+.85*(.5+.5*Math.sin(i*.0002));b.putFloat((float)(env*.15*Math.sin(i*.034)+.006*Math.sin(i*.87)));b.putFloat((float)(env*.12*Math.sin(i*.043)+.004*Math.cos(i*.73)));}
            Files.write(source,b.array());Files.write(zero,new byte[frames*8]);Files.write(shortFile,new byte[8]);
            var x=DsrGhResearchSession.inspect(source,48000);var z=DsrGhResearchSession.inspect(zero,48000);var s=DsrGhResearchSession.inspect(shortFile,48000);
            Path privateRoot;
            try(var session=new DsrGhResearchSession(x,root)){
                reject(()->session.protect(null));reject(()->session.protect(s));reject(()->session.protect(new DsrGhResearchSession.Input(x.file(),x.rate(),x.frames(),"wrong")));
                reject(()->session.protect(DsrGhResearchSession.inspect(source,44100)));
                var g=session.fingerprint();privateRoot=g.raw().file().getParent();
                require(session.fingerprint()==g,"G cache");var h=session.protect(g.raw());require(session.protect(g.raw())==h,"H cache");
                reject(()->session.protect(x));
                require(x.equals(DsrGhResearchSession.inspect(source,48000)),"Base preserved");
                try(var f=Files.list(privateRoot)){require(f.count()==2,"Unexpected partial scratch");}
            }require(!Files.exists(privateRoot),"Close did not clean");
            try(var session=new DsrGhResearchSession(x,root)){
                var h=session.protect(x);require(h.raw().sha256().equals(x.sha256()),"Zero residual bypass not exact");
                Thread.currentThread().interrupt();try{session.fingerprint();throw new AssertionError("Cancellation not honored");}catch(InterruptedIOException expected){}finally{Thread.interrupted();}
                try(var f=Files.list(h.raw().file().getParent())){require(f.count()==1,"Cancelled output remained");}
            }
            try(var session=new DsrGhResearchSession(z,root)){reject(session::fingerprint);}
            try(var session=new DsrGhResearchSession(x,root)){Files.write(source,new byte[]{1},StandardOpenOption.WRITE);reject(session::fingerprint);}
            try(var f=Files.list(root)){require(f.count()==3,"Scratch remains");}
            System.out.println("DSR G/H session: explicit identity, length/rate checks, G/H cache binding, zero residual, no-profile rejection, cancellation and cleanup PASS");
        }finally{Files.deleteIfExists(shortFile);Files.deleteIfExists(zero);Files.deleteIfExists(source);Files.deleteIfExists(root);}
    }
}
