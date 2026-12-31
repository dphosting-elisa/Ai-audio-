package com.sonicworks.studio;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
public class RepairEditStateTest{
    Edit edit(){return new Edit(123,987,0,0,0,0,0,.8,-14,-1,"Restoration Lab");}
    @Test public void checkpointRoundTripPreservesExactTrimAndTargets(){
        var a=new CorrectionTimeline.Region("Impulse repair",13,15);var b=new CorrectionTimeline.Region("Plateau reconstruction",34,42);
        var state=new RepairEditState(edit(),Set.of(a,b));
        assertEquals(state,RepairEditState.decode(edit(),state.encode()));assertEquals(Set.of(),RepairEditState.decode(edit(),"").exclusions());
        assertNotEquals(state,new RepairEditState(edit(),Set.of(a)));
        assertEquals(state.encode(),new RepairEditState(edit(),new LinkedHashSet<>(List.of(b,a))).encode());
    }
    @Test public void invalidRecordsRefused(){
        for(String bad:new String[]{"I:-1:2;","P:1:999;","X:1:2;","I:2:1;","I:1:2;I:1:2;"}){
            try{RepairEditState.decode(edit(),bad);fail(bad);}catch(IllegalArgumentException expected){}
        }
    }
}
