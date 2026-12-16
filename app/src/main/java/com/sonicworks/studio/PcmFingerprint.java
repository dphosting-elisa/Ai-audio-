package com.sonicworks.studio;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.io.IOException;
import static com.sonicworks.studio.AudioEngine.*;

/** Local raw float PCM SHA-256. Not a fingerprint of quantised/dithered exported bytes. */
final class PcmFingerprint {
    static String sha256(Audio a)throws IOException{
        try(var timing=RestorationTrace.span("PCM fingerprints (all calls)")){
        final MessageDigest md;
        try{md=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException(e);}
        byte[] b=new byte[65536];
        put(b,0,a.rate());put(b,4,a.channels());put(b,8,a.frames());md.update(b,0,12);
        float[] x=a.pcm();int pos=0;
        for(int i=0;i<x.length;i++){if((i&65535)==0)interrupt();
            put(b,pos,Float.floatToRawIntBits(x[i]));pos+=4;
            if(pos==b.length){md.update(b);pos=0;}
        }
        if(pos>0)md.update(b,0,pos);
        byte[] digest=md.digest();char[] out=new char[digest.length*2];String hex="0123456789abcdef";
        for(int i=0;i<digest.length;i++){out[2*i]=hex.charAt((digest[i]&255)>>>4);out[2*i+1]=hex.charAt(digest[i]&15);}
        return new String(out);
        }
    }
    private static void put(byte[] b,int pos,int v){b[pos]=(byte)v;b[pos+1]=(byte)(v>>>8);b[pos+2]=(byte)(v>>>16);b[pos+3]=(byte)(v>>>24);}
}
