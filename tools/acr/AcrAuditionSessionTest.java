package com.sonicworks.studio.acr;
import java.io.*;import java.nio.*;import java.nio.file.*;import java.security.*;import java.util.*;
/** Desktop research tests, not Android runtime evidence. */
public final class AcrAuditionSessionTest {
 static int checks;
 static void ok(boolean yes,String label){if(!yes)throw new AssertionError(label);checks++;System.out.println("PASS "+label);}
 interface Attempt{void run()throws Exception;}
 static void reject(Attempt a,String label)throws Exception{try{a.run();}catch(IOException|IllegalArgumentException|IllegalStateException e){ok(true,label);return;}throw new AssertionError("Accepted "+label);}
 static final class Memory implements AcrReference.Store{final double[] x;Memory(int n){x=new double[n*2];}public int frames(){return x.length/2;}public void read(int a,double[] b,int n){System.arraycopy(x,2*a,b,0,2*n);}public void write(int a,double[] b,int n){System.arraycopy(b,0,x,2*a,2*n);}}
 static String hash(Path p)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));}
 static String save(Path p,Memory x)throws Exception{ByteBuffer b=ByteBuffer.allocate(x.x.length*8).order(ByteOrder.LITTLE_ENDIAN);for(double v:x.x)b.putDouble(v);Files.write(p,b.array());return hash(p);}
 static void receipt(Path run,Properties p)throws Exception{try(OutputStream o=Files.newOutputStream(run.resolve("COMPLETE.properties"))){p.store(o,"test");}}
 public static void main(String[] args)throws Exception{Path root=Files.createTempDirectory("acr-test-");try{
 for(boolean high:new boolean[]{false,true}){int n=high?768137:48000;Memory x=new Memory(n),i=new Memory(n),k=new Memory(n);
 for(int t=0;t<n;t++){double g=high?(t<12000?.015625:t>=n-12345?.125:1):.125;x.x[2*t]=((t*17)%256-128)/256.0*g;x.x[2*t+1]=((t*31)%512-256)/512.0*g;}
 if(high){for(int t=719997;t<720003;t++)x.x[2*t]=.97;x.x[2*720001+1]=-.98;}
 var r=AcrReference.renderPair(x,i,k);Path source=root.resolve("source-"+high),run=Files.createDirectory(root.resolve("run-"+high));String sx=save(source,x),si=save(run.resolve("valve.f64"),i),sk=save(run.resolve("tape.f64"),k);
 Properties p=new Properties();String[] keys={"frames","rate","channels","sourceSha256","valveSha256","tapeSha256","commonGainDb","referencePeakDb","valveMatchedPeakDb","tapeMatchedPeakDb"};String[] vals={""+n,"48000","2",sx,si,sk,""+r.commonGainDb(),""+r.referencePeakDb(),""+r.valveMatchedPeakDb(),""+r.tapeMatchedPeakDb()};for(int j=0;j<keys.length;j++)p.setProperty(keys[j],vals[j]);receipt(run,p);
 AcrAuditionSession s=AcrAuditionSession.open(source,run,n,sx,si,sk);try(s){ok(high?r.commonGainDb()<0:r.commonGainDb()==0,"shared headroom "+high);System.out.println(s.measurements());float[] out=new float[2048];int frame=high?719900:1000;Memory[] ms={x,i,k};double g=Math.pow(10,r.commonGainDb()/20);
 for(int slot=0;slot<3;slot++){int got=s.read(slot,frame,out,1024);boolean same=got==1024;for(int j=0;j<got*2;j++)same&=Float.floatToIntBits(out[j])==Float.floatToIntBits((float)(ms[slot].x[frame*2+j]*(slot==0?g:1)));ok(same,"same frame slot "+slot);}
 ok(s.read(0,n-3,out,1024)==3&&s.read(2,n,out,1024)==0,"EOF");reject(()->s.read(0,-1,out,10),"negative seek");s.beginBlind(new Random(123));ok(s.label(0).equals("A")&&s.label(2).equals("C"),"blind labels");reject(s::measurements,"blind metrics hidden");reject(s::commonGainDb,"blind gain hidden");reject(s::resetOrder,"unrevealed mapping fixed");float[][] blind=new float[3][2];for(int j=0;j<3;j++)s.read(j,frame,blind[j],1);s.reveal();Set<String> labels=new HashSet<>();for(int j=0;j<3;j++){labels.add(s.label(j));s.read(j,frame,out,1);ok(blind[j][0]==out[0]&&blind[j][1]==out[1],"reveal keeps slot "+j);}ok(labels.size()==3,"unique blind mapping");s.resetOrder();ok(s.label(0).equals("ORIGINAL"),"named order");}
 reject(()->s.read(0,0,new float[2],1),"closed session");ok(hash(source).equals(sx)&&hash(run.resolve("valve.f64")).equals(si)&&hash(run.resolve("tape.f64")).equals(sk),"captures unchanged");reject(()->AcrAuditionSession.open(source,run,n,"0".repeat(64),si,sk),"wrong trusted hash");p.setProperty("rate","44100");receipt(run,p);reject(()->AcrAuditionSession.open(source,run,n,sx,si,sk),"wrong rate");p.setProperty("rate","48000");p.setProperty("commonGainDb","1");receipt(run,p);reject(()->AcrAuditionSession.open(source,run,n,sx,si,sk),"positive common gain");p.setProperty("commonGainDb",""+r.commonGainDb());Files.delete(run.resolve("valve.f64"));Files.createLink(run.resolve("valve.f64"),source);p.setProperty("valveSha256",sx);receipt(run,p);reject(()->AcrAuditionSession.open(source,run,n,sx,sx,sk),"alias");}
 System.out.println("TOTAL CHECKS "+checks);
 }finally{try(var w=Files.walk(root)){for(Path p:w.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}}
}
