package cn.local.winterbear;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiveMapCheckTest {
    @Test public void changingClientNeedsFreshEvidenceOnTheNewMap(){
        assertFalse(LiveMapCheck.eligible("android","assistant"));
        assertFalse(LiveMapCheck.eligible("com.android.systemui","assistant"));
        assertFalse(LiveMapCheck.eligible("assistant","assistant"));
        assertFalse(LiveMapCheck.eligible("","assistant"));
        assertTrue(LiveMapCheck.eligible("game.app","assistant"));
        assertTrue(LiveMapCheck.crossClient("mini.host","game.app"));
        assertFalse(LiveMapCheck.crossClient("game.app","game.app"));
        LiveMapCheck check=new LiveMapCheck();
        assertFalse(read(check,"mini.host",1080,6,1000));
        assertFalse(read(check,"game.app",1080,6,1600));
        assertFalse(check.accept("game.app",1080,2400,false,6,2300,2400));
        assertFalse(read(check,"game.app",1080,5,3000));
        assertTrue(read(check,"game.app",1080,5,3550));
    }
    @Test public void launchWaitsForTheBoundPackageAndCancelsOnExit(){
        LiveMapCheck.Launch launch=new LiveMapCheck.Launch("game",1000);
        assertEquals(LiveMapCheck.Launch.Step.WAIT,launch.next("game","assistant",true,1200));
        assertEquals(LiveMapCheck.Launch.Step.WAIT,launch.next("game","unrelated",true,1800));
        assertEquals(LiveMapCheck.Launch.Step.READ,launch.next("game","game",true,2600));
        assertEquals(LiveMapCheck.Launch.Step.READ,launch.next("game","game",true,3300));
        assertEquals(LiveMapCheck.Launch.Step.CANCEL,launch.next("game","other",true,3400));
    }
    @Test public void launchIsBoundToOneTargetAndHasALimit(){
        LiveMapCheck.Launch launch=new LiveMapCheck.Launch("game",1000);
        assertEquals(LiveMapCheck.Launch.Step.CANCEL,launch.next("other","other",true,1200));
        assertEquals(LiveMapCheck.Launch.Step.CANCEL,launch.next("game","game",false,2000));
        assertEquals(LiveMapCheck.Launch.Step.CANCEL,launch.next("game","game",true,61000));
        assertEquals(LiveMapCheck.Launch.Step.CANCEL,new LiveMapCheck.Launch("",0).next("","",true,100));
    }
    @Test public void sameNumberWithDifferentCapacityNeedsAnotherFrame(){
        LiveMapCheck c=new LiveMapCheck();
        assertFalse(c.accept("game",1080,2400,true,2,5,false,1000,1100));
        assertFalse(c.accept("game",1080,2400,true,2,6,false,1600,1700));
        assertTrue(c.accept("game",1080,2400,true,2,6,false,2200,2300));
    }
    @Test public void readableFullCountDoesNotConfirmHiddenBarSample(){LiveMapCheck c=new LiveMapCheck();assertFalse(c.accept("game",1080,2400,true,6,true,1000,1100));assertFalse(c.accept("game",1080,2400,true,-1,true,1600,1700));assertTrue(c.accept("game",1080,2400,true,-1,true,2200,2300));}
    @Test public void hiddenMarchBarStillValidatesTwoRealMapFrames(){LiveMapCheck c=new LiveMapCheck();assertFalse(c.accept("game",1080,2400,true,-1,true,1000,1100));assertTrue(c.accept("game",1080,2400,true,-1,true,1600,1700));}
    @Test public void hiddenFlagWithoutMapCannotValidate(){LiveMapCheck c=new LiveMapCheck();assertFalse(c.accept("game",1080,2400,false,-1,true,1000,1100));assertFalse(c.accept("game",1080,2400,false,-1,true,1600,1700));}
    private boolean read(LiveMapCheck c,String app,int w,int used,long at){return c.accept(app,w,2400,true,used,at,at+100);}
    @Test public void allValidCountsNeedTwoRealReadings(){
        for(int used=0;used<=6;used++){
            LiveMapCheck c=new LiveMapCheck();assertFalse(read(c,"game",1080,used,1000));assertTrue(read(c,"game",1080,used,1600));
        }
    }
    @Test public void unknownCountResetsEarlierEvidence(){LiveMapCheck c=new LiveMapCheck();read(c,"game",1080,5,1000);assertFalse(read(c,"game",1080,-1,1600));assertFalse(read(c,"game",1080,5,2200));}
    @Test public void switchingAppsRequiresTwoNewReadings(){LiveMapCheck c=new LiveMapCheck();read(c,"a",1080,5,1000);assertFalse(read(c,"b",1080,5,1600));assertTrue(read(c,"b",1080,5,2200));}
    @Test public void changingDimensionsRequiresTwoNewReadings(){LiveMapCheck c=new LiveMapCheck();read(c,"game",1080,5,1000);assertFalse(read(c,"game",720,5,1600));assertTrue(read(c,"game",720,5,2200));}
    @Test public void readingsMustBeSeparated(){LiveMapCheck c=new LiveMapCheck();read(c,"game",1080,5,1000);assertFalse(read(c,"game",1080,5,1200));assertTrue(read(c,"game",1080,5,1600));}
    @Test public void staleScreenshotCannotValidate(){LiveMapCheck c=new LiveMapCheck();read(c,"game",1080,5,1000);assertFalse(c.accept("game",1080,2400,true,5,1600,6001));assertFalse(read(c,"game",1080,5,7000));}
    @Test public void numbersWithoutMapAnchorCannotValidate(){LiveMapCheck c=new LiveMapCheck();read(c,"game",1080,5,1000);assertFalse(c.accept("game",1080,2400,false,5,1600,1700));assertFalse(read(c,"game",1080,5,2200));}
    @Test public void changingCountRequiresNewConfirmation(){LiveMapCheck c=new LiveMapCheck();read(c,"game",1080,5,1000);assertFalse(read(c,"game",1080,6,1600));assertTrue(read(c,"game",1080,6,2200));}
    @Test public void longGapCannotReuseFirstReading(){LiveMapCheck c=new LiveMapCheck();read(c,"game",1080,5,1000);assertFalse(read(c,"game",1080,5,8000));assertTrue(read(c,"game",1080,5,8600));}
    @Test public void missingForegroundAppNeverValidates(){LiveMapCheck c=new LiveMapCheck();assertFalse(read(c,"",1080,5,1000));assertFalse(read(c,"",1080,5,1600));assertFalse(read(c,null,1080,5,2200));}
}
