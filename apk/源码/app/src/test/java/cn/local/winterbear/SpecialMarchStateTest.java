package cn.local.winterbear;

import org.junit.Test;
import static org.junit.Assert.*;
import static cn.local.winterbear.SpecialMarchState.Visibility.*;

public class SpecialMarchStateTest {
    @Test public void unknownAtStartCannotAuthorizeAnActiveRally(){
        SpecialMarchState state=new SpecialMarchState();
        state.observe(UNKNOWN,1000);assertFalse(state.available());
        state.observe(ABSENT,1700);assertTrue(state.available());
    }
    @Test public void mustSeeSubmittedSpecialMarchBeforeAnEmptyFrameCanReleaseIt(){
        SpecialMarchState state=new SpecialMarchState();state.submitted();
        for(long t=1000;t<15000;t+=700)state.observe(ABSENT,t);
        assertTrue(state.occupied());assertFalse(state.available());
        state.observe(PRESENT,16000);state.observe(ABSENT,17000);
        assertTrue(state.occupied());state.observe(ABSENT,17700);assertTrue(state.available());
    }
    @Test public void uncertainOrWidelySeparatedFramesCannotProveDisappearance(){
        SpecialMarchState state=new SpecialMarchState();state.observe(PRESENT,1000);
        state.observe(ABSENT,2000);state.observe(UNKNOWN,2700);state.observe(ABSENT,3400);
        assertTrue(state.occupied());state.observe(ABSENT,12000);assertTrue(state.occupied());
        state.observe(ABSENT,12700);assertTrue(state.available());
    }
    @Test public void sameCaptureDoesNotCountTwiceAndReappearanceCancelsAbsence(){
        SpecialMarchState state=new SpecialMarchState();state.observe(PRESENT,1000);
        state.observe(ABSENT,2000);state.observe(ABSENT,2000);assertTrue(state.occupied());
        state.observe(PRESENT,2700);state.observe(ABSENT,3400);assertTrue(state.occupied());
        state.observe(ABSENT,4100);assertTrue(state.available());
    }
    @Test public void submittedButNeverSeenIsReportedAfterManyClearFrames(){
        SpecialMarchState state=new SpecialMarchState();state.submitted();
        for(long t=1000;t<20000;t+=700)state.observe(ABSENT,t);
        assertFalse("short span is not enough",state.neverAppeared());
        for(long t=20000;t<=32000;t+=700)state.observe(ABSENT,t);
        assertTrue(state.neverAppeared());
        state.observe(PRESENT,33000);assertFalse(state.neverAppeared());assertTrue(state.occupied());
    }
    @Test public void unknownFramesDoNotCountAsMissingSpecial(){
        SpecialMarchState state=new SpecialMarchState();state.submitted();
        for(long t=1000;t<60000;t+=700)state.observe(UNKNOWN,t);
        assertFalse(state.neverAppeared());
    }
    @Test public void unknownAfterEightShortAbsencesCannotTriggerTheMissingBarTimeout(){
        SpecialMarchState state=new SpecialMarchState();state.submitted();
        for(long t=1000;t<=8000;t+=1000)state.observe(ABSENT,t);
        assertFalse(state.neverAppeared());
        state.observe(UNKNOWN,31000);
        assertFalse("unknown time is not clear absence evidence",state.neverAppeared());
        assertTrue("uncertainty must still reserve the submitted team",state.occupied());
    }
    @Test public void clearEvidenceMustRestartAfterUnknownAndCanEventuallyTimeOut(){
        SpecialMarchState state=new SpecialMarchState();state.submitted();
        for(long t=1000;t<=8000;t+=1000)state.observe(ABSENT,t);
        state.observe(UNKNOWN,9000);
        state.observe(ABSENT,32000);
        assertFalse("one new clear frame cannot bridge an unknown interval",state.neverAppeared());
        for(long t=37000;t<=67000;t+=5000)state.observe(ABSENT,t);
        assertTrue("eight clear frames across 35 seconds still report a missing bar",state.neverAppeared());
    }
    @Test public void expiredFrameBreaksMissingBarEvidenceWithoutFreeingTheTeam(){
        SpecialMarchState state=new SpecialMarchState();state.submitted();
        for(long t=1000;t<=8000;t+=1000)state.observe(ABSENT,t);
        state.uncertain();state.observe(ABSENT,32000);
        assertFalse(state.neverAppeared());
        assertTrue(state.occupied());assertFalse(state.available());
    }
    @Test public void staleRecognitionClearsOnlyDisappearanceEvidence(){
        SpecialMarchState state=new SpecialMarchState();state.observe(PRESENT,1000);
        state.observe(ABSENT,2000);state.uncertain();state.observe(ABSENT,3000);
        assertTrue(state.occupied());state.observe(ABSENT,3700);assertTrue(state.available());
    }
}
