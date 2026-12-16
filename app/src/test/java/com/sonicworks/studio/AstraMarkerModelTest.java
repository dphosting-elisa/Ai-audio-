package com.sonicworks.studio;

import org.junit.Test;
import static org.junit.Assert.*;

public class AstraMarkerModelTest {
    @Test public void cursorAndLengthClampAtRecordingEdges(){
        var m=new AstraMarkerModel(10000);
        m.length(5000);m.navigate(-100);
        assertEquals(0,m.current().startMs());assertEquals(1200,m.current().endMs());
        m.navigate(10001);assertEquals(8800,m.current().startMs());assertEquals(10000,m.current().endMs());
        m.length(1);assertEquals(9750,m.current().startMs());assertEquals(10000,m.zoomEnd());
    }
    @Test public void fineCursorDoesNotMoveViewportAndNavigationRecentres(){
        var m=new AstraMarkerModel(20000);
        m.navigate(10000);assertEquals(7500,m.zoomStart());assertEquals(12500,m.zoomEnd());
        m.fineCursor(11300);assertEquals(11300,m.cursor());assertEquals(7500,m.zoomStart());
        m.fineCursor(20000);assertEquals(12500,m.cursor());assertEquals(7500,m.zoomStart());
        m.navigate(19000);assertEquals(15000,m.zoomStart());assertEquals(20000,m.zoomEnd());
        m.fineCursor(0);assertEquals(15000,m.cursor());
        var shortTrack=new AstraMarkerModel(2000);shortTrack.navigate(1000);
        assertEquals(0,shortTrack.zoomStart());assertEquals(2000,shortTrack.zoomEnd());
    }
    @Test public void sortedSelectionsRoundTripThroughExistingParser(){
        var m=new AstraMarkerModel(20000);
        for(int t:new int[]{16000,2000,6000,12000}){m.cursor(t);m.add();}
        var regions=AstraRegionText.parse(m.validatedText(),20);
        assertEquals(4,regions.size());assertEquals(1.75,regions.get(0).start(),0);
        assertEquals(16.25,regions.get(3).end(),0);
        var copy=new AstraMarkerModel(20000);copy.load(regions);
        assertEquals(m.text(),copy.text());
        m.undo();assertEquals(3,m.marks().size());
        try{m.validatedText();fail();}catch(IllegalArgumentException expected){}
        m.clear();assertTrue(m.marks().isEmpty());
    }
    @Test public void rejectsOverlapAndDoesNotExceedSeven(){
        var m=new AstraMarkerModel(20000);m.cursor(1000);m.add();
        try{m.add();fail();}catch(IllegalArgumentException expected){}
        for(int i=2;i<=7;i++){m.cursor(i*2000);m.add();}
        m.cursor(18000);try{m.add();fail();}catch(IllegalArgumentException expected){}
        assertEquals(7,m.marks().size());
    }
    @Test public void envelopeIsBoundedReadOnlyAndIncludesBothChannels()throws Exception{
        float[] x=new float[2*48000*2];x[2*480+1]=-.75f;x[2*960]=.3f;
        var a=new AudioEngine.Audio(x,48000,2);String hash=PcmFingerprint.sha256(a);
        var e=AstraMarkerModel.envelope(a);
        assertEquals(2000,e.durationMs());assertEquals(200,e.peaks().length);
        assertEquals(.75f,e.peaks()[1],0);assertEquals(.3f,e.peaks()[2],0);
        float[] copy=e.peaks();copy[1]=0;assertEquals(.75f,e.peaks()[1],0);
        assertEquals(hash,PcmFingerprint.sha256(a));
    }
}
