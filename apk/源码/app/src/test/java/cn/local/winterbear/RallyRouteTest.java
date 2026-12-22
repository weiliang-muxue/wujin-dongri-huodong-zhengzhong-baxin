package cn.local.winterbear;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;
import static cn.local.winterbear.BearFlow.*;
import static cn.local.winterbear.MarchFlowTest.*;

public class RallyRouteTest {
    private static MarchFlow lookingForTrap(int used){
        MarchFlow m=proactive(true);
        Frame clear=map(used);clear.worldMapChrome=true;
        assertEquals(Kind.WAIT,m.next(clear,1000).kind);
        assertEquals(Kind.WAIT,m.next(clear,1500).kind);
        assertEquals(MarchFlow.Phase.RALLY_TARGET,m.phase);
        return m;
    }
    @Test public void attackHidingSecondReadingNeedsAFreshPairBeforeTapping(){
        MarchFlow m=lookingForTrap(6);
        Frame target=bearAt(6,536,1406);target.trapByLabel=true;
        assertEquals(Kind.WAIT,m.next(target,3000).kind);
        assertEquals(Kind.WAIT,m.next(map(6),3600).kind);
        assertEquals(MarchFlow.Phase.RALLY_TARGET,m.phase);
        assertEquals(Kind.WAIT,m.next(target,3960).kind);
        target.bearX+=2;
        Decision d=m.next(target,4370);
        assertEquals(Kind.NAVIGATE,d.kind);
        assertEquals(538,d.x);assertEquals(1406,d.y);
    }
    @Test public void coveredSpecialHeadingBreaksPairAndCannotAuthorizeTap(){
        MarchFlow m=lookingForTrap(6);
        Frame target=proactiveTarget();
        assertEquals(Kind.WAIT,m.next(target,1950).kind);
        target.specialMarch=SpecialMarchState.Visibility.UNKNOWN;
        assertEquals(Kind.WAIT,m.next(target,2350).kind);
        assertFalse(m.pending());
        target.specialMarch=SpecialMarchState.Visibility.ABSENT;
        assertEquals(Kind.WAIT,m.next(target,2700).kind);
        assertEquals(Kind.NAVIGATE,m.next(target,3100).kind);
    }
    @Test public void missingBearCannotHoldFollowersOrTapTheLastPosition(){
        MarchFlow m=lookingForTrap(2);
        assertEquals(Kind.WAIT,m.next(bearAt(2,536,1406),3000).kind);
        assertEquals(Kind.WAIT,m.next(map(2),3600).kind);
        assertEquals(Kind.WAIT,m.next(map(2),4400).kind);
        assertEquals(MarchFlow.Phase.MAP,m.phase);
        Frame target=bearAt(2,536,1406);target.mapBearProbe=true;
        assertEquals(Kind.WAIT,m.next(target,4800).kind);
        Decision d=m.next(target,5450);
        assertEquals(Kind.NAVIGATE,d.kind);
        assertEquals(target.shortcutX,d.x);
        assertEquals(MarchFlow.Phase.ENTER_LIST,m.phase);
    }
    @Test public void fullOrdinaryMarchesCanRetryOnlyOnFreshConfirmedTarget(){
        MarchFlow m=lookingForTrap(6);
        assertEquals(Kind.WAIT,m.next(map(6),3600).kind);
        assertEquals(MarchFlow.Phase.MAP,m.phase);
        Frame target=proactiveTarget();target.mapBearProbe=true;
        assertEquals(Kind.WAIT,m.next(target,4100).kind);
        Decision d=m.next(target,4650);
        assertEquals(Kind.NAVIGATE,d.kind);
        assertEquals(target.bearX,d.x);
        assertEquals(target.bearY,d.y);
    }
    @Test public void newPositionAfterLongPanNeedsTwoNewMapsWhenFollowersAreFull(){
        MarchFlow m=lookingForTrap(6);
        assertEquals(Kind.WAIT,m.next(bearAt(6,628,1582),2200).kind);
        assertEquals(Kind.WAIT,m.next(bearAt(6,620,1506),3200).kind);
        assertEquals(Kind.WAIT,m.next(bearAt(6,612,1422),5100).kind);
        assertEquals(MarchFlow.Phase.MAP,m.phase);
        Frame stopped=bearAt(6,608,1418);stopped.mapBearProbe=true;
        assertEquals(Kind.WAIT,m.next(stopped,6000).kind);
        Decision d=m.next(stopped,6900);
        assertEquals(Kind.NAVIGATE,d.kind);
        assertEquals(608,d.x);assertEquals(1418,d.y);
    }
    @Test public void visibleTrapNeverShortensRejectedLaunchCooldown(){
        for(Frame warning:new Frame[]{overflow(),late()}){
            MarchFlow m=proactive(true);openRallyDialog(m,2);
            assertEquals(Kind.NAVIGATE,m.next(rallyDialog(),3600).kind);m.complete(true,3700);
            assertEquals(Kind.PRESET,m.next(deploy(1),4600).kind);m.complete(true,4700);
            assertEquals(Kind.DEPLOY,m.next(deploy(1),5600).kind);m.complete(true,5700);
            assertEquals(Kind.NAVIGATE,m.next(warning,6700).kind);m.complete(true,6800);
            assertEquals(Kind.BACK,m.next(deploy(1),7800).kind);m.complete(true,7900);
            Frame target=proactiveTarget();target.mapBearProbe=true;
            for(long now:new long[]{8800,9500,10200,14900})
                assertEquals(Kind.WAIT,m.next(target,now).kind);
            assertEquals(0,m.submitted);assertFalse(m.pending());
            assertEquals(Kind.WAIT,m.next(target,16100).kind);
            assertEquals(Kind.NAVIGATE,m.next(target,16700).kind);
        }
    }
    @Test public void activePreviewReportsBearAndNeverTouchesGame(){
        for(boolean together:new boolean[]{false,true}){
            MarchFlow m=proactive(together);m.dry=true;
            for(long now=1100;now<5000;now+=300){
                Decision d=m.next(proactiveTarget(),now);
                assertEquals(Kind.WAIT,d.kind);
                assertTrue(d.message.contains("已找到白熊"));
                assertFalse(m.pending());
            }
            Frame ambiguous=proactiveTarget();ambiguous.bearAmbiguous=true;
            assertTrue(m.next(ambiguous,5500).message.contains("多个目标"));
            assertTrue(m.next(map(1),6000).message.contains("未看清"));
        }
    }
    @Test public void findTheBearInEveryDirectionAfterMapDrags(){
        for(int x:new int[]{180,540,900})for(int y:new int[]{600,1200,1800}){
            MarchFlow m=proactive(false);
            assertEquals(Kind.WAIT,m.next(bearAt(1,460,950),1000).kind);
            assertEquals(Kind.WAIT,m.next(bearAt(1,x,y),1400).kind);
            Decision tap=m.next(bearAt(1,x+3,y+1),1700);
            assertEquals(Kind.NAVIGATE,tap.kind);
            assertEquals(x+3,tap.x);assertEquals(y+1,tap.y);
        }
    }
    @Test public void noClickWhilePanningOrZooming(){
        MarchFlow m=proactive(false);
        for(int i=0;i<15;i++){
            Frame f=bearAt(0,100+i*55,950);
            assertEquals(Kind.WAIT,m.next(f,1000+i*300).kind);
        }
        Frame f=bearAt(0,870,950);f.bearSize=120;
        assertEquals(Kind.WAIT,m.next(f,5500).kind);
        assertFalse(m.pending());
    }
    @Test public void requireTwoFreshDistinctBearReadings(){
        MarchFlow m=proactive(false);
        Frame f=proactiveTarget();
        assertEquals(Kind.WAIT,m.next(f,1200).kind);
        f.ageMillis=400;
        assertEquals(Kind.WAIT,m.next(f,1600).kind);
        assertEquals(Kind.WAIT,m.next(map(0),1700).kind);
        f.ageMillis=0;
        assertEquals(Kind.WAIT,m.next(f,1900).kind);
        f.ageMillis=4600;
        assertEquals(Kind.WAIT,m.next(f,2200).kind);
        f.ageMillis=0;
        assertEquals(Kind.WAIT,m.next(f,2600).kind);
        assertEquals(Kind.NAVIGATE,m.next(f,2900).kind);
    }

    private static MarchFlow atTrap(){
        MarchFlow m=flow();
        m.setPresets(127);m.startParallel(1000,1);
        Frame map=bearAt(6,540,1200);
        assertEquals(Kind.WAIT,m.next(map,1100).kind);
        assertEquals(Kind.WAIT,m.next(map,1700).kind);
        assertEquals(MarchFlow.Phase.RALLY_TARGET,m.phase);
        assertEquals(Kind.WAIT,m.next(map,2300).kind);
        Decision d=m.next(map,2900);
        assertEquals(Kind.NAVIGATE,d.kind);
        assertEquals(540,d.x);assertEquals(1200,d.y);
        m.complete(true,3000);
        assertEquals(MarchFlow.Phase.RALLY_CARD,m.phase);
        return m;
    }
    private static Frame card(String coordinate){
        Frame f=new Frame();
        RallyWords.card(Arrays.asList(new RallyWords.Line("狩猎陷阱",400,800),
                new RallyWords.Line(coordinate,470,1100),new RallyWords.Line("集 结",770,1400)),f);
        return f;
    }
    @Test public void sixOutOfSixDoesNotPreventActiveFirstTeam(){
        MarchFlow m=atTrap();
        assertEquals(Kind.JOIN,m.next(card("582, 704"),4000).kind);
        m.complete(true,4100);
        Frame launch=new Frame();launch.screenWidth=1080;
        RallyWords.dialog(Arrays.asList(new RallyWords.Line("发起集结",540,1610),
                new RallyWords.Line("发起集结",540,900)),launch);
        assertEquals(1610,m.next(launch,5000).y);m.complete(true,5100);
        assertEquals(Kind.PRESET,m.next(deploy(0),6000).kind);m.complete(true,6100);
        assertEquals(Kind.DEPLOY,m.next(deploy(0),7000).kind);m.complete(true,7100);
        assertEquals(Kind.WAIT,m.next(map(6),8000).kind);
        assertFalse(m.enabled[0]);
        for(int i=1;i<7;i++)assertTrue(m.enabled[i]);
    }
    @Test public void cardMustIdentifyATrapAndIgnoreLegacyCoordinates(){
        Frame notTrap=new Frame();
        RallyWords.card(Arrays.asList(new RallyWords.Line("巨兽",300,400),
                new RallyWords.Line("集结",400,930)),notTrap);
        assertEquals(Kind.WAIT,atTrap().next(notTrap,4000).kind);
        assertEquals(Kind.JOIN,atTrap().next(card("583,704"),4000).kind);
        assertEquals(Kind.JOIN,atTrap().next(card(""),4000).kind);
        assertEquals(Kind.PAUSE,atTrap().next(card(""),12000).kind);
        Frame duplicate=new Frame();
        RallyWords.card(Arrays.asList(new RallyWords.Line("狩猎陷阱",400,500),
                new RallyWords.Line("集结",200,800),new RallyWords.Line("集结",700,800)),duplicate);
        assertFalse(duplicate.trapCard);
        RallyWords.dialog(Arrays.asList(new RallyWords.Line("发起集结",500,1600)),duplicate);
        assertEquals(0,duplicate.rallyStartX);
    }

    @Test public void missingBearInParallelHandsControlBackToFollowers(){
        MarchFlow m=flow();m.startParallel(1000,1);
        Frame map=map(2);map.worldMapChrome=true;
        m.next(map,1100);m.next(map,1800);m.next(map,2800);
        assertEquals(Kind.WAIT,m.next(map,8500).kind);
        assertEquals(MarchFlow.Phase.MAP,m.phase);
        m.next(map,9400);
        assertEquals(Kind.NAVIGATE,m.next(map,10100).kind);
        assertEquals(1,m.selectedPreset());
    }
    @Test public void unreadableOrdinaryCounterStillRequiresTwoMapAndTwoBearFrames(){
        MarchFlow m=proactive(true);
        Frame target=bearAt(-1,180,1100);
        assertEquals(250,m.next(target,1100).retryMillis);
        assertFalse(m.needsMapEntry());
        target.ageMillis=250;
        assertEquals(Kind.WAIT,m.next(target,1350).kind);
        assertEquals(MarchFlow.Phase.MAP,m.phase);
        target.ageMillis=0;
        assertEquals(200,m.next(target,1600).retryMillis);
        assertEquals(MarchFlow.Phase.RALLY_TARGET,m.phase);
        assertEquals(Kind.WAIT,m.next(target,1800).kind);
        assertEquals(Kind.WAIT,m.next(bearAt(-1,550,1200),2050).kind);
        Decision tap=m.next(bearAt(-1,552,1203),2300);
        assertEquals(Kind.NAVIGATE,tap.kind);
        assertEquals(552,tap.x);assertEquals(1203,tap.y);
    }
    @Test public void uncertainSpecialBarGivesFollowersAnUninterruptedPairOfReadings(){
        MarchFlow m=proactive(true);
        Frame target=bearAt(2,220,920);
        assertEquals(Kind.WAIT,m.next(target,1000).kind);
        target.specialMarch=SpecialMarchState.Visibility.UNKNOWN;
        assertEquals(Kind.WAIT,m.next(target,1250).kind);
        target.specialMarch=SpecialMarchState.Visibility.ABSENT;
        assertEquals(Kind.NAVIGATE,m.next(target,1800).kind);
        assertEquals(MarchFlow.Phase.ENTER_LIST,m.phase);
        assertNotEquals(m.rallyTeam-1,m.selectedPreset());
    }
    @Test public void leaderIsIndependentOfFollowerPresetBackoff(){
        MarchFlow m=flow();m.setPresets(3);m.startParallel(1000,2);
        enter(m,1);
        m.presetX[0]=0; // Lost the only follower between navigation and list confirmation.
        assertEquals(Kind.WAIT,m.next(list(),2700).kind);
        assertEquals(MarchFlow.Phase.RETURN_MAP,m.phase);
        Frame target=bearAt(1,770,1250);target.mapBearProbe=true;
        assertEquals(Kind.WAIT,m.next(target,3500).kind);
        Decision open=m.next(target,4300);
        assertEquals(Kind.NAVIGATE,open.kind);assertEquals(target.bearX,open.x);
        m.complete(true,4370);assertEquals(MarchFlow.Phase.RALLY_CARD,m.phase);
    }
    @Test public void emptyOrExpiringListRechecksAReturningLeader(){
        for(boolean expiring:new boolean[]{false,true}){
            MarchFlow m=proactive(true);
            Frame busy=bearAt(1,220,1000);
            busy.specialMarch=SpecialMarchState.Visibility.PRESENT;
            assertEquals(Kind.WAIT,m.next(busy,1000).kind);
            assertEquals(Kind.NAVIGATE,m.next(busy,1600).kind);m.complete(true,1700);
            Frame page=list();page.rows.clear();
            if(expiring)page.rows.add(new Row(0,900,700,true,8));
            assertEquals(expiring?Kind.SCROLL:Kind.WAIT,m.next(page,3000).kind);
            if(expiring)m.complete(true,3100);
            Decision back=m.next(page,21600);
            assertEquals(Kind.BACK,back.kind);assertEquals(page.backX,back.x);
            m.complete(true,21700);
            Frame home=bearAt(-1,210,950);
            assertEquals(Kind.WAIT,m.next(home,22500).kind);
            assertEquals(Kind.WAIT,m.next(home,23300).kind);
            assertEquals(Kind.WAIT,m.next(home,23550).kind);
            assertEquals(MarchFlow.Phase.RALLY_TARGET,m.phase);
            assertEquals(Kind.WAIT,m.next(home,23800).kind);
            assertEquals(Kind.NAVIGATE,m.next(home,24050).kind);
        }
    }
    @Test public void listReviewNeverInventsABackButtonOrSkipsAnAvailableRally(){
        MarchFlow m=proactive(true);enter(m,0);
        Frame page=list();page.rows.clear();page.backX=page.backY=0;
        assertEquals(Kind.WAIT,m.next(page,21600).kind);
        assertEquals(MarchFlow.Phase.RETURN_MAP,m.phase);
        assertFalse(m.pending());
        m=proactive(true);enter(m,0);
        assertEquals(Kind.JOIN,m.next(list(),21600).kind);
    }
    @Test public void leaderHandoffReadsFreshVacanciesBeforeFollowingWithoutReusingLeader(){
        MarchFlow m=atTrap();
        assertEquals(Kind.JOIN,m.next(card(""),4000).kind);m.complete(true,4100);
        assertEquals(Kind.NAVIGATE,m.next(rallyDialog(),5000).kind);m.complete(true,5100);
        assertEquals(Kind.PRESET,m.next(deploy(0),6000).kind);m.complete(true,6100);
        assertEquals(Kind.DEPLOY,m.next(deploy(0),7000).kind);m.complete(true,7100);
        // The special bar has not appeared yet. Keep its reservation while
        // letting the other six presets follow on fresh, matching readings.
        Frame target=bearAt(2,300,1000);
        assertEquals(550,m.next(target,8000).retryMillis);
        assertTrue(m.needsMapEntry());
        target.marchUsed=3;
        assertEquals(Kind.WAIT,m.next(target,8550).kind);
        assertEquals(Kind.NAVIGATE,m.next(target,9100).kind);
        assertEquals(MarchFlow.Phase.ENTER_LIST,m.phase);
        assertEquals(1,m.selectedPreset());
    }
    @Test public void seventhCanFollowWithoutASavedTapPoint(){
        MarchFlow m=flow();m.setPresets(127);m.startParallel(1000,1);
        m.presetX[6]=m.presetY[6]=0;m.nextPreset=6;
        Frame map=bearAt(2,200,650);map.specialMarch=SpecialMarchState.Visibility.PRESENT;
        m.next(map,1100);
        assertEquals(Kind.NAVIGATE,m.next(map,1800).kind);m.complete(true,1900);
        assertEquals(Kind.JOIN,m.next(list(),2800).kind);m.complete(true,2900);
        Frame form=deploy(0);form.presetX[6]=762;form.presetY[6]=427;
        Decision d=m.next(form,3900);
        assertEquals(Kind.PRESET,d.kind);assertEquals(762,d.x);
        m.complete(true,4000);
        assertEquals(Kind.WAIT,m.next(form,4700).kind);
        form.activePreset=6;
        assertEquals(Kind.DEPLOY,m.next(form,5400).kind);
    }

    @Test public void oneActiveThenSixDifferentFollowersInTheSameSession(){
        MarchFlow m=flow();m.setPresets(127);m.startParallel(1000,1);
        m.presetX[6]=m.presetY[6]=0;
        Frame here=bearAt(0,820,1220);
        m.next(here,1100);m.next(here,1800);m.next(here,2400);
        assertEquals(Kind.NAVIGATE,m.next(here,3000).kind);m.complete(true,3100);
        assertEquals(Kind.JOIN,m.next(card("582,704"),4000).kind);m.complete(true,4100);
        assertEquals(Kind.NAVIGATE,m.next(rallyDialog(),5000).kind);m.complete(true,5100);
        assertEquals(Kind.PRESET,m.next(deploy(0),6000).kind);m.complete(true,6100);
        assertEquals(0,m.selectedPreset());
        assertEquals(Kind.DEPLOY,m.next(deploy(0),7000).kind);m.complete(true,7100);
        here.specialMarch=SpecialMarchState.Visibility.PRESENT;
        assertEquals(Kind.WAIT,m.next(here,8000).kind);
        assertEquals(Kind.WAIT,m.next(here,8400).kind); // still inside the minimum capture interval
        assertEquals(Kind.NAVIGATE,m.next(here,11800).kind);m.complete(true,11900);
        for(int slot=1;slot<=6;slot++){
            long t=13000+(slot-1)*4500L;
            assertEquals(Kind.JOIN,m.next(list(),t).kind);m.complete(true,t+100);
            assertEquals(slot,m.selectedPreset());
            Frame formation=deploy(slot);formation.presetX[slot]=100+slot*110;formation.presetY[slot]=427;
            assertEquals(Kind.PRESET,m.next(formation,t+1000).kind);m.complete(true,t+1100);
            assertEquals(Kind.DEPLOY,m.next(formation,t+2000).kind);m.complete(true,t+2100);
            assertEquals(Kind.WAIT,m.next(list(),t+3000).kind);
        }
        assertEquals(7,m.submitted);
        assertEquals(MarchFlow.Phase.RETURN_MAP,m.phase);
    }
    @Test public void onlyActiveWaitsWhenHiddenAndResumesWithFreshEvidence(){
        MarchFlow m=proactive(false);
        for(int i=1;i<10;i++)assertEquals(Kind.WAIT,m.next(map(4),1000+i*2000).kind);
        assertTrue(m.running);
        assertEquals(Kind.WAIT,m.next(proactiveTarget(),19300).kind);
        assertEquals(Kind.NAVIGATE,m.next(proactiveTarget(),19700).kind);
    }
    @Test public void pauseAndOverlayInterruptionDiscardLocation(){
        MarchFlow m=proactive(false);
        m.next(proactiveTarget(),1000);m.suspend(1100,false);m.resume(1600);
        assertEquals(Kind.WAIT,m.next(proactiveTarget(),1700).kind);
        assertEquals(Kind.NAVIGATE,m.next(proactiveTarget(),2100).kind);
        m.deferPending();
        assertEquals(Kind.WAIT,m.next(proactiveTarget(),2300).kind);
        assertEquals(Kind.NAVIGATE,m.next(proactiveTarget(),2600).kind);
    }
}
