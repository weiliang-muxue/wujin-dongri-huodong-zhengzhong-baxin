package cn.local.winterbear;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static cn.local.winterbear.PresetConfirmation.Result.*;

public class PresetConfirmationTest {
    @Test public void onlyFreshSelectedFrameCanDeploy() {
        PresetConfirmation selection=new PresetConfirmation();
        assertEquals(WAIT,selection.check(3,3,100));
        selection.tapped(1500);
        assertEquals(WAIT,selection.check(3,3,1499));
        assertEquals(WAIT,selection.check(3,5,2000));
        assertEquals(READY,selection.check(3,3,2001));
    }
    @Test public void retryOnceAndResetForNextSelection() {
        PresetConfirmation selection=new PresetConfirmation();
        selection.tapped(5000);
        assertEquals(WAIT,selection.check(3,-1,6599));
        assertEquals(RETRY,selection.check(3,5,6600));
        selection.tapped(7000);
        assertEquals(WAIT,selection.check(3,-1,10499));
        assertEquals(STOP,selection.check(3,-1,10500));
        selection.reset();
        assertEquals(WAIT,selection.check(5,5,10600));
        selection.tapped(10700);
        assertEquals(READY,selection.check(5,5,10701));
    }
}
