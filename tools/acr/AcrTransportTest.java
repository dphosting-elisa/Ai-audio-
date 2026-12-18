package com.sonicworks.studio.acr;
import java.io.*;import java.util.*;
public final class AcrTransportTest {
    static int checks;
    static void ok(boolean b,String s){if(!b)throw new AssertionError(s);checks++;System.out.println("PASS "+s);}
    static class Source implements AcrTransport.Source {
        boolean blind,closed;int[] order={0,1,2};
        public int frames(){return 1200;}
        public int read(int slot,int frame,float[] out,int n){for(int j=0;j<n;j++){out[2*j]=order[slot]*10000+frame+j;out[2*j+1]=-out[2*j];}return n;}
        public String label(int slot){return blind?""+(char)('A'+slot):""+order[slot];}
        public boolean isBlind(){return blind;}public void beginBlind(Random r){blind=true;order=new int[]{2,0,1};}public void reveal(){blind=false;}public void resetOrder(){order=new int[]{0,1,2};}public void close(){closed=true;}
    }
    static class Sink implements AcrTransport.Sink {
        long head;int accepted,limit=100;boolean playing,closed;float first;int writes;
        public void play(){playing=true;}public void pause(){playing=false;}public long consumed(){return head;}
        public void flush(){if(playing)throw new AssertionError();head=0;accepted=0;}
        public int write(float[] b,int n){writes++;first=b[0];int k=Math.min(limit,n);accepted+=k;return k;}
        public void close(){closed=true;}
    }
    public static void main(String[] args)throws Exception{
        Source s=new Source();Sink a=new Sink();AcrTransport t=new AcrTransport(s,a);
        ok(t.state().frame()==0&&!t.state().playing(),"initial paused");t.play();t.pump();ok(a.first==0&&a.accepted==100,"first partial write");
        t.pump();ok(a.first==100&&a.accepted==200,"partial remainder exact");ok(t.state().frame()==0,"queued is not consumed");a.head=75;
        t.select(1);ok(t.state().frame()==75&&a.accepted==0&&t.state().playing(),"switch preserves consumed frame and flushes");t.pump();ok(a.first==10075,"new variant exact frame");
        a.head=23;t.pause();ok(t.state().frame()==98&&!t.state().playing(),"pause preserves consumed frame");t.select(2);t.play();t.pump();ok(a.first==20098,"paused selection and resume");
        t.seek(1198);t.pump();ok(a.first==21198&&a.accepted==2,"seek near end");t.pump();ok(t.state().playing(),"drain before EOF");a.head=2;t.pump();ok(!t.state().playing()&&t.state().frame()==1200,"EOF after drain");
        t.play();t.pump();ok(a.first==20000,"restart from EOF");a.head=12;t.beginBlind(new Random(1));ok(!t.state().playing()&&t.state().frame()==12&&t.state().a().equals("A"),"blind pauses and hides names");t.play();t.pump();ok(a.first==20012,"blind mapping exact");t.reveal();ok(t.state().a().equals("2")&&t.state().playing(),"reveal preserves mapping and playback");
        t.resetOrder();ok(!t.state().playing()&&t.state().a().equals("0"),"reset pauses");t.seek(40);a.limit=0;t.play();t.pump();ok(a.first==40&&a.accepted==0,"zero write");a.limit=100;t.pump();ok(a.first==40&&a.accepted==100,"zero write retry");
        a.head=101;try{t.state();throw new AssertionError();}catch(IOException expected){ok(true,"invalid playback head fails closed");}t.close();t.close();ok(a.closed&&s.closed,"idempotent close");try{t.play();throw new AssertionError();}catch(IllegalStateException expected){ok(true,"closed rejects playback");}
        System.out.println("TOTAL "+checks);
    }
}
