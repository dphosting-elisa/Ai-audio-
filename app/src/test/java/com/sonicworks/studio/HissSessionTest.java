package com.sonicworks.studio;

import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.*;

public class HissSessionTest {
    private static AudioEngine.Audio original(){
        float[] a=new float[4096*2];for(int i=0;i<a.length;i++)a[i]=(float)(.02*Math.sin(i*.03));
        return new AudioEngine.Audio(a,48000,2);
    }
    @Test public void offRequiresApprovalAndBorrowsExactSource()throws Exception{
        var source=original();var s=new HissSession(source);var p=s.render(HissSession.Mode.OFF,0);
        assertSame(source,p.audio());assertEquals(p.sourceHash(),p.candidateHash());assertTrue(p.handoffEligible());
        try{s.approvedForMaster(p.revision());fail();}catch(IOException expected){}
        s.approve(p.revision());assertSame(source,s.approvedForMaster(p.revision()));
        float[] residual=new float[16];s.readResidual(p.revision(),10,8,residual);assertArrayEquals(new float[16],residual,0);
        try{s.readResidual(p.revision(),0,8,source.pcm());fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void selectionChangesInvalidateApprovalEvenOnFailure()throws Exception{
        var s=new HissSession(original());var p=s.render(HissSession.Mode.OFF,0);s.approve(p.revision());
        try{s.render(HissSession.Mode.CUSTOM,14);fail();}catch(IllegalArgumentException expected){}
        try{s.approvedForMaster(p.revision());fail();}catch(IOException expected){}
        var next=s.render(HissSession.Mode.CUSTOM,0);assertNotEquals(p.revision(),next.revision());
        try{s.approve(p.revision());fail();}catch(IOException expected){}
        s.approve(next.revision());s.reset();
        try{s.approvedForMaster(next.revision());fail();}catch(IOException expected){}
    }
    @Test public void insufficientProfileNeverSilentlyApprovesOff()throws Exception{
        var s=new HissSession(original());var p=s.render(HissSession.Mode.STRONG,0);
        assertFalse(p.handoffEligible());assertEquals(0,p.depth(),0);
        try{s.approve(p.revision());fail();}catch(IOException expected){}
        var a=s.render(HissSession.Mode.ADAPTIVE,0);assertFalse(a.handoffEligible());
        var off=s.render(HissSession.Mode.OFF,0);s.approve(off.revision());assertNotNull(s.approvedForMaster(off.revision()));
    }
    @Test public void changedSourceAndClosedSessionRejectApproval()throws Exception{
        var x=original();var s=new HissSession(x);var p=s.render(HissSession.Mode.OFF,0);s.approve(p.revision());
        x.pcm()[0]=.1f;
        try{s.approvedForMaster(p.revision());fail();}catch(IOException expected){}
        try{s.render(HissSession.Mode.OFF,0);fail();}catch(IOException expected){}
        var second=new HissSession(original());var q=second.render(HissSession.Mode.OFF,0);second.approve(q.revision());second.close();
        try{second.approvedForMaster(q.revision());fail();}catch(IOException expected){}
    }
    @Test public void cancellationInvalidatesPriorApproval()throws Exception{
        var s=new HissSession(original());var p=s.render(HissSession.Mode.OFF,0);s.approve(p.revision());
        Thread.currentThread().interrupt();
        try{s.render(HissSession.Mode.LIGHT,0);fail();}catch(IOException expected){}finally{Thread.interrupted();}
        // A cancelled call may be rejected before entering a new operation.
        // A UI cancellation must reset the session explicitly on its owner worker.
        s.reset();try{s.approvedForMaster(p.revision());fail();}catch(IOException expected){}
    }
}
