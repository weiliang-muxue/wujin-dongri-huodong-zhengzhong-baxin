package cn.local.winterbear;
import org.junit.Test;
import static org.junit.Assert.*;
import static cn.local.winterbear.BearFlow.Kind;

public class MarchFlowTest {
    @Test public void failedShortcutNeedsNewCapacityPairBeforeAlternateRoute(){
        MarchFlow f=flow();enter(f,4);
        BearFlow.Frame both=map(5);
        both.allianceX=800;both.allianceY=2300;
        assertEquals(Kind.WAIT,f.next(both,2800).kind);
        both.ageMillis=600;
        assertEquals(Kind.WAIT,f.next(both,4900).kind);
        assertEquals(MarchFlow.Phase.ENTER_LIST,f.phase);
        both.ageMillis=0;
        assertEquals(Kind.WAIT,f.next(both,5200).kind);
        assertTrue(f.preferAlliance());
        assertEquals(MarchFlow.Phase.MAP,f.phase);
        assertEquals(Kind.WAIT,f.next(both,6100).kind);
        BearFlow.Decision second=f.next(both,6800);
        assertEquals(Kind.NAVIGATE,second.kind);assertEquals(800,second.x);
        f.complete(true,6900);
        BearFlow.Frame war=new BearFlow.Frame();war.warX=410;war.warY=720;
        assertEquals(410,f.next(war,7800).x);f.complete(true,7900);
        assertEquals(Kind.JOIN,f.next(list(),9100).kind);
        assertFalse(f.preferAlliance());
    }

    @Test public void twoFailedEntriesWaitForManualListWithoutHammeringMap(){
        MarchFlow f=flow();enter(f,4);
        assertEquals(Kind.WAIT,f.next(map(4),5000).kind);
        assertEquals(Kind.WAIT,f.next(map(4),5800).kind);
        assertEquals(Kind.NAVIGATE,f.next(map(4),6500).kind);
        f.complete(true,6600);
        for(int t=10000;t<19000;t+=1100){
            assertEquals(Kind.WAIT,f.next(map(4),t).kind);
            assertTrue(f.running);assertFalse(f.pending());
        }
        assertEquals(Kind.JOIN,f.next(list(),20000).kind);
    }

    @Test public void entryNeverReusesFreeSlotsAfterMapIsFull(){
        MarchFlow f=flow();enter(f,5);
        assertEquals(Kind.WAIT,f.next(map(6),2600).kind);
        assertEquals(MarchFlow.Phase.MAP,f.phase);
        assertEquals(Kind.WAIT,f.next(map(6),3600).kind);
        assertEquals(Kind.WAIT,f.next(map(6),4300).kind);
        assertEquals(6,f.queueClockCount());
    }

    @Test public void changedCountNeedsTwoFreshReadsToReopenBlockedEntrance(){
        MarchFlow f=flow();enter(f,5);
        assertEquals(Kind.WAIT,f.next(map(5),5000).kind);
        assertEquals(Kind.WAIT,f.next(map(5),5800).kind);
        assertEquals(Kind.NAVIGATE,f.next(map(5),6500).kind);f.complete(true,6600);
        assertEquals(Kind.WAIT,f.next(map(5),10000).kind);
        assertEquals(Kind.WAIT,f.next(map(5),10800).kind);
        assertEquals(Kind.WAIT,f.next(map(5),11500).kind);
        assertEquals(Kind.WAIT,f.next(map(4),13200).kind);
        assertEquals(Kind.WAIT,f.next(map(4),14100).kind);
        assertEquals(Kind.NAVIGATE,f.next(map(4),14900).kind);
    }

    @Test public void lostListRecoversAfterLongOverlayWithoutSendingABlindGesture(){
        MarchFlow f=flow();enter(f,3);
        assertEquals(Kind.WAIT,f.next(noOpenSeats(),3000).kind);
        for(int t=4000;t<=26000;t+=1000){
            assertEquals(Kind.WAIT,f.next(new BearFlow.Frame(),t).kind);
            assertTrue(f.running);assertFalse(f.pending());
        }
        assertEquals(Kind.JOIN,f.next(list(),27500).kind);
        assertEquals(0,f.selectedPreset());
    }

    @Test public void unknownEntryCanRecoverWithoutAnotherStart(){
        MarchFlow f=flow();enter(f,2);
        for(int t=3000;t<30000;t+=1500){
            assertEquals(Kind.WAIT,f.next(new BearFlow.Frame(),t).kind);
            assertTrue(f.running);assertFalse(f.pending());
        }
        assertEquals(Kind.JOIN,f.next(list(),31000).kind);
    }

    private static BearFlow.Frame noOpenSeats(){
        BearFlow.Frame page=list();page.rallyCards=true;page.rows.clear();
        page.rows.add(new BearFlow.Row(0,920,810,false,100));
        page.rows.add(new BearFlow.Row(1,920,1350,true,-1));
        return page;
    }
    @Test public void twoBlockedCapturesPageEarlyButSameCaptureCannotScroll(){
        MarchFlow f=flow();enter(f,3);
        BearFlow.Frame page=noOpenSeats();
        BearFlow.Decision first=f.next(page,3000);
        assertEquals(Kind.WAIT,first.kind);assertTrue(first.retryMillis<800);
        page.ageMillis=600;
        assertEquals(Kind.WAIT,f.next(page,3600).kind);
        page.ageMillis=0;
        assertEquals(Kind.SCROLL,f.next(page,3800).kind);f.complete(true,4300);
        assertEquals(Kind.WAIT,f.next(page,5100).kind);
        assertEquals(Kind.JOIN,f.next(list(),5800).kind);
        assertEquals(0,f.selectedPreset());
    }

    @Test public void obscuredListAndLoadingScreenBreakTheScrollPair(){
        MarchFlow f=flow();enter(f,3);
        assertEquals(Kind.WAIT,f.next(noOpenSeats(),3000).kind);
        assertEquals(Kind.WAIT,f.next(new BearFlow.Frame(),3600).kind);
        assertEquals(Kind.WAIT,f.next(noOpenSeats(),4300).kind);
        BearFlow.Frame notice=list();notice.rallyBanner=true;
        assertEquals(Kind.WAIT,f.next(notice,5000).kind);
        assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
    }

    @Test public void losingASeatMovesToAnotherRowWithoutSpendingThePreset(){
        MarchFlow f=flow();enter(f,5);
        assertEquals(Kind.JOIN,f.next(list(),3000).kind);f.complete(true,3100);
        BearFlow.Frame other=list();other.rallyCards=true;
        other.rows.add(new BearFlow.Row(1,910,1480,true,120));
        assertEquals(Kind.WAIT,f.next(other,3950).kind);
        assertEquals(Kind.WAIT,f.next(other,4750).kind);
        assertEquals(MarchFlow.Phase.FIND,f.phase);
        BearFlow.Decision retry=f.next(other,5100);
        assertEquals(Kind.JOIN,retry.kind);assertEquals(1480,retry.y);
        assertEquals(0,f.selectedPreset());assertEquals(0,f.submitted);
    }

    @Test public void delayedFormationStillUsesTheRequestedPreset(){
        MarchFlow f=flow();enter(f,5);
        assertEquals(Kind.JOIN,f.next(list(),3000).kind);f.complete(true,3100);
        assertEquals(Kind.WAIT,f.next(noOpenSeats(),4000).kind);
        assertEquals(Kind.PRESET,f.next(deploy(),4800).kind);
    }

    private static MarchFlow afterFollowTap(){
        MarchFlow m=flow();enter(m,2);
        assertEquals(Kind.JOIN,m.next(list(),3000).kind);m.complete(true,3100);
        assertEquals(Kind.PRESET,m.next(deploy(),4400).kind);m.complete(true,4500);
        assertEquals(Kind.DEPLOY,m.next(deploy(0),5300).kind);m.complete(true,5400);
        return m;
    }
    @Test public void missingVerificationPageDoesNotStopOrReplayTheSend(){
        MarchFlow m=afterFollowTap();
        for(int t=6700;t<70000;t+=1000){
            BearFlow.Decision d=m.next(new BearFlow.Frame(),t);
            assertEquals(Kind.WAIT,d.kind);
            if(t>15000)assertTrue(d.message.contains("自动复查"));
            assertTrue(m.running);assertFalse(m.pending());assertEquals(0,m.submitted);
        }
        assertEquals(1,m.nextPreset);
        assertEquals(Kind.WAIT,m.next(list(),71000).kind);
        assertEquals(MarchFlow.Phase.RETURN_MAP,m.phase);
        assertEquals(Kind.BACK,m.next(list(),72000).kind);m.complete(true,72100);
        assertEquals(Kind.WAIT,m.next(map(6),73000).kind);
        assertEquals(Kind.WAIT,m.next(map(6),74000).kind);
        assertEquals(Kind.WAIT,m.next(map(5),75000).kind);
        assertEquals(Kind.NAVIGATE,m.next(map(5),76000).kind);
    }
    @Test public void unknownAfterTapStillObeysDeadlineAndManualPause(){
        MarchFlow m=afterFollowTap();
        m.suspend(18000,false);
        assertEquals(Kind.WAIT,m.next(list(),21000).kind);assertFalse(m.running);
        m.resume(25000);
        assertEquals(Kind.WAIT,m.next(new BearFlow.Frame(),51000).kind);
        assertEquals(Kind.PAUSE,m.next(list(),1801000).kind);
        assertFalse(m.running);
    }
    @Test public void leaderObservationSurvivesLongUnknownPageWithoutSecondSend(){
        MarchFlow m=proactive(true);openRallyDialog(m);
        assertEquals(Kind.NAVIGATE,m.next(rallyDialog(),3800).kind);m.complete(true,3900);
        assertEquals(Kind.PRESET,m.next(deploy(1),4900).kind);m.complete(true,5000);
        assertEquals(Kind.DEPLOY,m.next(deploy(1),6000).kind);m.complete(true,6100);
        for(int t=7100;t<35000;t+=1000){
            assertEquals(Kind.WAIT,m.next(new BearFlow.Frame(),t).kind);
            assertEquals(0,m.submitted);assertTrue(m.running);
        }
        BearFlow.Frame busy=map(3);busy.specialMarch=SpecialMarchState.Visibility.PRESENT;
        assertEquals(Kind.WAIT,m.next(busy,36000).kind);assertEquals(1,m.submitted);
        assertEquals(MarchFlow.Phase.MAP,m.phase);
        assertEquals(Kind.WAIT,m.next(busy,37000).kind);
        assertEquals(Kind.NAVIGATE,m.next(busy,38000).kind);
        assertFalse(m.enabled[1]);
    }
    @Test public void bannerPreemptsGreenPlusesAndNeverProvesDeployment(){
        for(int stage=0;stage<4;stage++){
            MarchFlow m=flow();enter(m,3);
            if(stage>0){assertEquals(Kind.JOIN,m.next(list(),3000).kind);m.complete(true,3100);}
            if(stage>1){assertEquals(Kind.PRESET,m.next(deploy(),4400).kind);m.complete(true,4500);}
            if(stage>2){assertEquals(Kind.DEPLOY,m.next(deploy(0),5300).kind);m.complete(true,5400);}
            BearFlow.Frame notice=list();notice.rallyBanner=true;
            assertEquals(Kind.WAIT,m.next(notice,6800).kind);assertFalse(m.pending());
            assertEquals(MarchFlow.Phase.RETURN_MAP,m.phase);assertEquals(0,m.submitted);
            assertEquals(Kind.BACK,m.next(notice,7400).kind);m.complete(true,7500);
            assertEquals(Kind.WAIT,m.next(map(6),8300).kind);
            assertEquals(Kind.WAIT,m.next(map(6),9100).kind);
            assertEquals(Kind.WAIT,m.next(map(5),10500).kind);
            assertEquals(Kind.NAVIGATE,m.next(map(5),11200).kind);
        }
    }
    @Test public void zoomedOutMapRequiresTwoFreshSlotReadingsAfterReturn(){
        MarchFlow m=flow();
        assertEquals(Kind.WAIT,m.next(map(5),1200).kind);
        for(int t=2000;t<=82000;t+=2000){
            assertEquals(Kind.WAIT,m.next(new BearFlow.Frame(),t).kind);
            assertTrue(m.running);assertFalse(m.pending());
        }
        assertEquals(Kind.WAIT,m.next(map(5),83000).kind);
        assertEquals(Kind.NAVIGATE,m.next(map(5),84000).kind);
    }
    @Test public void delayedReturnCanOnlyResumeOnTheMapAfterNavigationExpires(){
        MarchFlow m=afterFollowTap();
        assertEquals(Kind.WAIT,m.next(list(),18000).kind);
        assertEquals(Kind.WAIT,m.next(new BearFlow.Frame(),41000).kind);
        assertEquals(Kind.WAIT,m.next(list(),42000).kind);assertFalse(m.pending());
        assertEquals(Kind.WAIT,m.next(map(6),47000).kind);
        assertEquals(MarchFlow.Phase.MAP,m.phase);
    }
    @Test public void captureRateLimitsAreBoundedAndNeverAuthorizeActions(){
        MarchFlow f=flow();
        assertEquals(500,f.captureBackoff());
        assertEquals(1000,f.captureBackoff());
        assertEquals(0,f.captureBackoff());
        assertFalse(f.pending());
        assertEquals(Kind.WAIT,f.next(map(2),1000).kind);
        assertEquals(500,f.captureBackoff());
        assertEquals(Kind.NAVIGATE,f.next(map(2),1900).kind);
        assertEquals(0,f.captureBackoff());
        f.stop();assertEquals(0,f.captureBackoff());
    }
    @Test public void fastFollowupOnlyUsesRowsFromTheNextList(){
        MarchFlow f=flow();enter(f,2);
        assertEquals(Kind.JOIN,f.next(list(),3000).kind);f.complete(true,3100);
        assertEquals(Kind.PRESET,f.next(deploy(),4400).kind);f.complete(true,4500);
        assertEquals(Kind.DEPLOY,f.next(deploy(0),5300).kind);f.complete(true,5400);
        BearFlow.Decision next=f.next(list(),6700);
        assertEquals(Kind.WAIT,next.kind);assertEquals(300,next.retryMillis);
        BearFlow.Frame changed=list();changed.rows.clear();
        changed.rows.add(new BearFlow.Row(0,925,1630,true,40));
        BearFlow.Decision join=f.next(changed,7000);
        assertEquals(Kind.JOIN,join.kind);assertEquals(1630,join.y);
        assertEquals(1,f.selectedPreset());
    }
    private static BearFlow.Frame nextList(int y,int seconds,long age){
        BearFlow.Frame f=list();f.rallyCards=true;f.screenWidth=1080;f.screenHeight=2400;
        f.ageMillis=age;f.rows.clear();f.rows.add(new BearFlow.Row(0,964,y,true,seconds));
        return f;
    }
    @Test public void changedRowAfterDispatchCanJoinWithoutAnotherCapture(){
        MarchFlow f=afterFollowTap();
        assertTrue(f.canScanNextRally(5900));
        BearFlow.Decision d=f.next(nextList(1320,11,450),6250);
        assertEquals(Kind.JOIN,d.kind);assertEquals(1320,d.y);assertEquals(964,d.x);
        assertEquals(1,f.submitted);assertEquals(1,f.selectedPreset());
        assertTrue(f.pendingInTime(6800));assertFalse(f.pendingInTime(6801));
        f.complete(true,6300);
        assertEquals(MarchFlow.Phase.FORMATION,f.phase);
        assertEquals(Kind.PRESET,f.next(deploy(),6650).kind);
    }
    @Test public void verifyingTheSameOrUnclearRowRequiresAnotherList(){
        for(int issue=0;issue<6;issue++){
            MarchFlow f=afterFollowTap();
            BearFlow.Frame page=nextList(1320,40,500);
            if(issue==0)page=nextList(705,60,500);
            if(issue==1)page.backX=0;
            if(issue==2)page.rallyCards=false;
            if(issue==3)page=nextList(1320,10,500);
            if(issue==4)page=nextList(1320,60,1600);
            if(issue==5)page=nextList(1320,60,1810);
            BearFlow.Decision d=f.next(page,7400);
            assertEquals(Kind.WAIT,d.kind);assertEquals(1,f.submitted);
            assertFalse(f.pending());assertEquals(MarchFlow.Phase.FIND,f.phase);
            assertEquals(1720,f.next(nextList(1720,35,100),8000).y);
        }
    }
    @Test public void oldOrRejectedDispatchDoesNotJoinAnotherRally(){
        MarchFlow f=afterFollowTap();
        assertEquals(Kind.WAIT,f.next(nextList(1320,60,900),6200).kind);
        assertEquals(0,f.submitted);assertEquals(MarchFlow.Phase.VERIFY,f.phase);
        BearFlow.Frame page=nextList(1320,60,250);
        page.troopOverflow=true;page.dialogOkX=540;page.dialogOkY=1540;
        assertEquals(Kind.NAVIGATE,f.next(page,6600).kind);
        assertEquals(0,f.submitted);assertEquals(0,f.nextPreset);
        assertFalse(f.canScanNextRally(6650));
    }
    @Test public void noFastJoinAfterLastSlotOrLateConfirmation(){
        MarchFlow f=flow();enter(f,5);
        assertEquals(Kind.JOIN,f.next(list(),3000).kind);f.complete(true,3100);
        assertEquals(Kind.PRESET,f.next(deploy(),4400).kind);f.complete(true,4500);
        assertEquals(Kind.DEPLOY,f.next(deploy(0),5300).kind);f.complete(true,5400);
        assertFalse(f.canScanNextRally(6000));
        assertEquals(Kind.WAIT,f.next(nextList(1320,60,300),6500).kind);
        assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
        f=afterFollowTap();
        assertFalse(f.canScanNextRally(12400));
        assertEquals(Kind.WAIT,f.next(nextList(1320,60,100),12400).kind);
        assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
    }
    private static HuntMarches.Row clock(HuntMarches.Type type,int seconds){return new HuntMarches.Row(0,seconds,type);}
    private static BearFlow.Frame clocks(int used,HuntMarches.Row... rows){
        BearFlow.Frame frame=map(used);frame.queueClockSample=true;frame.queueRows=rows;return frame;
    }
    @Test public void visibleClocksOnlyScheduleANewMapCheck(){
        MarchFlow flow=flow();flow.next(map(6),1000);flow.next(map(6),1700);
        assertEquals(6,flow.queueClockCount());
        HuntMarches.Row food=clock(HuntMarches.Type.MEAT,2);
        BearFlow.Frame sample=clocks(6,food,food,food,food,clock(HuntMarches.Type.RALLY,93),clock(HuntMarches.Type.RETURN,7));
        sample.ageMillis=1000;
        BearFlow.Decision first=flow.next(sample,2800);
        assertEquals(Kind.WAIT,first.kind);assertTrue(first.message.contains("返回中 00:06"));assertEquals(5400,first.retryMillis);
        assertEquals(Kind.WAIT,flow.next(map(6),8800).kind);assertEquals(6,flow.queueClockCount());
        sample=clocks(6,food,food,food,food,food,clock(HuntMarches.Type.RALLY,31));
        BearFlow.Decision next=flow.next(sample,9100);
        assertTrue(next.message.contains("集结中 00:31"));assertFalse(flow.pending());
        assertEquals(Kind.WAIT,flow.next(map(5),10000).kind);
        assertEquals(Kind.NAVIGATE,flow.next(map(5),10600).kind);
    }
    @Test public void expiredClockDoesNotFreeTheSelectedPreset(){
        MarchFlow flow=flow();flow.setPresets(1);flow.start(1000);enter(flow,0);sendFromList(flow,3000,0);
        flow.next(map(1),7200);flow.next(map(1),8000);flow.next(map(1),8600);
        assertEquals(1,flow.queueClockCount());
        BearFlow.Decision wait=flow.next(clocks(1,clock(HuntMarches.Type.RALLY,1)),9000);
        assertTrue(wait.message.contains("集结中 00:01"));assertEquals(400,wait.retryMillis);
        assertEquals(Kind.WAIT,flow.next(map(1),11000).kind);
        wait=flow.next(clocks(1,clock(HuntMarches.Type.RETURN,13)),11400);
        assertTrue(wait.message.contains("返回中 00:13"));assertEquals(1,flow.submitted);
        assertEquals(Kind.WAIT,flow.next(map(0),13000).kind);
        assertEquals(Kind.NAVIGATE,flow.next(map(0),13700).kind);
        flow.complete(true,13800);sendFromList(flow,15000,0);assertEquals(2,flow.submitted);
    }
    @Test public void unrelatedResourceReturningDoesNotReleaseTheOnlyPreset(){
        MarchFlow flow=flow();flow.setPresets(1);flow.start(1000);enter(flow,1);sendFromList(flow,3000,0);
        flow.next(map(2),7200);flow.next(map(2),8000);flow.next(map(2),8700);
        flow.next(clocks(2,clock(HuntMarches.Type.IRON,1),clock(HuntMarches.Type.RALLY,62)),9100);
        flow.next(map(1),11300);assertEquals(Kind.WAIT,flow.next(map(1),11900).kind);
        assertEquals(1,flow.queueClockCount());
        BearFlow.Decision wait=flow.next(clocks(1,clock(HuntMarches.Type.RETURN,10)),12100);
        assertTrue(wait.message.contains("返回中 00:10"));assertFalse(flow.pending());
        flow.next(map(0),13200);assertEquals(Kind.NAVIGATE,flow.next(map(0),13800).kind);
    }
    @Test public void onePresetFollowsItsRallyPastAnExternalReturnAndAnotherRally(){
        MarchFlow flow=flow();flow.setPresets(1);flow.start(1000);enter(flow,2);sendFromList(flow,3000,0);
        // The joined rally was 60 seconds from its 3s screenshot, hence its departure is at 63s.
        flow.next(map(3),7500);flow.next(map(3),8200);flow.next(map(3),8800);
        BearFlow.Decision decision=flow.next(clocks(3,clock(HuntMarches.Type.RETURN,4),
                clock(HuntMarches.Type.RALLY,121),clock(HuntMarches.Type.RALLY,54)),9000);
        assertTrue(decision.message.contains("集结中 00:54"));assertFalse(flow.pending());
        flow.next(map(2),14300);flow.next(map(2),15000);
        decision=flow.next(clocks(2,clock(HuntMarches.Type.RALLY,115),clock(HuntMarches.Type.RALLY,48)),15300);
        assertTrue(decision.message.contains("集结中 00:48"));assertEquals(1,flow.submitted);
        flow.next(map(2),64000);flow.next(map(2),64600);
        decision=flow.next(clocks(2,clock(HuntMarches.Type.RALLY,65),clock(HuntMarches.Type.RETURN,11)),65000);
        assertTrue(decision.message.contains("返回中 00:11"));
        flow.next(map(1),76200);flow.next(map(1),76800);
        assertEquals(Kind.WAIT,flow.next(clocks(1,clock(HuntMarches.Type.RALLY,53)),77100).kind);
        assertFalse(flow.pending());assertEquals(Kind.WAIT,flow.next(map(1),77800).kind);
        assertEquals(Kind.NAVIGATE,flow.next(map(1),78500).kind);flow.complete(true,78600);
        sendFromList(flow,80000,0);assertEquals(2,flow.submitted);
    }
    @Test public void unreadableQueueFramePreservesAnOccupiedSinglePreset(){
        MarchFlow flow=flow();flow.setPresets(1);flow.start(1000);enter(flow,0);sendFromList(flow,3000,0);
        flow.next(map(1),7200);flow.next(map(1),8000);flow.next(map(1),8600);
        BearFlow.Frame frame=clocks(1);frame.queueRows=null;
        assertEquals(Kind.WAIT,flow.next(frame,9000).kind);
        assertEquals(Kind.WAIT,flow.next(map(1),11300).kind);assertEquals(1,flow.queueClockCount());
        assertTrue(flow.next(clocks(1,clock(HuntMarches.Type.RALLY,51)),11700).message.contains("集结中 00:51"));
        assertTrue(flow.running);assertFalse(flow.pending());
    }
    @Test public void resourceOrUnreadableClocksCannotAuthorizeDispatch(){
        MarchFlow flow=flow();flow.next(map(6),1000);flow.next(map(6),1700);
        BearFlow.Frame resources=clocks(6,clock(HuntMarches.Type.IRON,8));
        BearFlow.Decision wait=flow.next(resources,2100);
        assertTrue(wait.message.contains("倒计时未读清"));assertEquals(1800,wait.retryMillis);assertFalse(flow.pending());
        flow.next(map(6),4700);resources.ageMillis=6000;
        wait=flow.next(resources,11000);assertEquals(Kind.WAIT,wait.kind);assertTrue(flow.running);assertEquals(-1,flow.queueClockCount());
        flow.suspend(11100,false);assertEquals(Kind.WAIT,flow.next(map(0),12000).kind);assertFalse(flow.running);
    }
    @Test public void fiveMinuteReturnWithSlowFramesFillsTheFreedSlot(){
        MarchFlow f=flow();f.setPresets(1<<3);f.start(1000);enter(f,5);
        sendFromList(f,3000,3);
        assertEquals(1,f.submitted);assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
        assertEquals(Kind.WAIT,f.next(map(6),8000).kind);
        for(long t=10000;t<310000;t+=5000){
            // Even a stale image showing an open slot cannot start navigation.
            BearFlow.Frame view=map(t%10000==0?5:6);view.ageMillis=t%10000==0?5200:100;
            assertEquals(Kind.WAIT,f.next(view,t).kind);assertTrue(f.running);assertFalse(f.pending());
        }
        assertEquals(Kind.WAIT,f.next(map(5),310000).kind);
        assertEquals(Kind.NAVIGATE,f.next(map(5),310900).kind);f.complete(true,311000);
        BearFlow.Frame oldList=list();oldList.ageMillis=4500;
        assertEquals(Kind.WAIT,f.next(oldList,316000).kind);assertFalse(f.pending());
        sendFromList(f,317000,3);assertEquals(2,f.submitted);
    }
    @Test public void intermittentSlowFrameCanNeitherSupplyNorEraseARecentVacancyReading(){
        MarchFlow flow=flow();assertEquals(Kind.WAIT,flow.next(map(5),2000).kind);
        BearFlow.Frame stale=map(6);stale.ageMillis=4500;
        assertEquals(Kind.WAIT,flow.next(stale,7000).kind);
        assertEquals(Kind.NAVIGATE,flow.next(map(5),8100).kind);
        flow=flow();flow.next(map(5),2000);flow.next(stale,18000);
        assertEquals(Kind.WAIT,flow.next(map(5),20000).kind);
        assertEquals(Kind.NAVIGATE,flow.next(map(5),21000).kind);
    }
    @Test public void expiredImagesCannotActOrConfirmASecondDispatch(){
        MarchFlow f=flow();enter(f,5);f.next(list(),3000);f.complete(true,3100);
        f.next(deploy(),4400);f.complete(true,4500);
        BearFlow.Frame old=deploy();old.ageMillis=4001;
        assertEquals(Kind.WAIT,f.next(old,10000).kind);assertFalse(f.pending());
        assertEquals(Kind.DEPLOY,f.next(deploy(),11000).kind);f.complete(true,11100);
        BearFlow.Frame list=list();list.ageMillis=4001;
        assertEquals(Kind.WAIT,f.next(list,17000).kind);assertEquals(0,f.submitted);
        assertEquals(MarchFlow.Phase.VERIFY,f.phase);assertFalse(f.pending());
        assertEquals(Kind.WAIT,f.next(list(),17800).kind);assertEquals(1,f.submitted);
        f.suspend(18000,false);assertEquals(Kind.WAIT,f.next(map(5),20000).kind);assertFalse(f.running);
    }
    @Test public void staleFramesDoNotTurnMissingPageIntoAnImmediateTimeout(){
        MarchFlow f=flow();BearFlow.Frame unknown=new BearFlow.Frame();
        assertEquals(Kind.WAIT,f.next(unknown,1000).kind);
        unknown.ageMillis=6000;assertEquals(Kind.WAIT,f.next(unknown,20000).kind);
        unknown.ageMillis=20;assertEquals(Kind.WAIT,f.next(unknown,21000).kind);assertTrue(f.running);
        assertEquals(Kind.PAUSE,f.next(unknown,37000).kind);
    }
    @Test public void switchingFromHuntDismissesOldPageBeforeCountingMapSlots(){
        MarchFlow flow=flow();BearFlow.Frame page=new BearFlow.Frame();page.navigationBack=true;page.backX=30;page.backY=400;
        assertEquals(Kind.BACK,flow.next(page,1000).kind);flow.complete(true,1100);
        assertEquals(MarchFlow.Phase.RETURN_MAP,flow.phase);assertEquals(0,flow.submitted);
        assertEquals(Kind.WAIT,flow.next(map(1),2200).kind);
        assertEquals(MarchFlow.Phase.MAP,flow.phase);
    }
    @Test public void interruptedNavigationRetriesFromTheObservedMap(){
        MarchFlow flow=flow();flow.next(map(3),1000);
        assertEquals(Kind.NAVIGATE,flow.next(map(3),1600).kind);
        flow.suspend(1650,true);flow.resume(2000);
        assertEquals(Kind.NAVIGATE,flow.next(map(3),2100).kind);
    }
    @Test public void timeoutAndCancellationReserveSubmittedDeployUntilObserved(){
        for(boolean timeout:new boolean[]{false,true}){
            MarchFlow flow=flow();enter(flow,3);flow.next(list(),3000);flow.complete(true,3100);
            flow.next(deploy(),4400);flow.complete(true,4500);flow.next(deploy(),5300);
            GestureGate gate=new GestureGate();long ticket=gate.begin();
            assertTrue(gate.isActive(ticket));flow.suspend(timeout?8300:5350,gate.inFlight());gate.cancel();
            flow.resume(9000);assertEquals(MarchFlow.Phase.VERIFY,flow.phase);
            assertEquals(Kind.WAIT,flow.next(deploy(),9100).kind);
            flow.next(list(),10000);assertEquals(1,flow.submitted);
        }
    }
    @Test public void interruptedPresetIsSelectedAgainBeforeDeploy(){
        MarchFlow flow=flow();enter(flow,3);flow.next(list(),3000);flow.complete(true,3100);
        assertEquals(Kind.PRESET,flow.next(deploy(),4400).kind);
        flow.suspend(4450,true);flow.resume(5000);
        assertEquals(Kind.PRESET,flow.next(deploy(),5100).kind);
        flow.complete(true,5200);assertEquals(Kind.DEPLOY,flow.next(deploy(),6000).kind);
    }
    @Test public void everySelectionSendsOnlyItsEnabledPresetsThenWraps(){
        for(int selection=1;selection<=63;selection++){
            MarchFlow flow=flow();flow.setPresets(selection);flow.start(1000);enter(flow,0);
            long time=3000;
            for(int preset=0;preset<6;preset++)if((selection&(1<<preset))!=0){
                sendFromList(flow,time,preset);time+=5000;
            }
            assertEquals(Integer.bitCount(selection),flow.submitted);
            assertEquals(MarchFlow.Phase.RETURN_MAP,flow.phase);
            flow.next(map(0),time);flow.next(map(0),time+1000);
            assertEquals(Kind.NAVIGATE,flow.next(map(0),time+1600).kind);flow.complete(true,time+1700);
            sendFromList(flow,time+3000,Integer.numberOfTrailingZeros(selection));
        }
    }
    @Test public void changingSelectionInvalidatesThePausedFormation(){
        MarchFlow flow=flow();enter(flow,4);
        flow.next(list(),3000);flow.complete(true,3100);flow.suspend(4000,false);
        assertTrue(flow.canResume(4100));flow.setPresets(1<<4);
        assertFalse(flow.canResume(4200));flow.start(5000);
        assertEquals(MarchFlow.Phase.MAP,flow.phase);
        assertTrue(flow.enabled[4]);assertFalse(flow.enabled[0]);
    }
    @Test public void unchangedSelectionPreservesPauseResume(){
        MarchFlow flow=flow();enter(flow,4);flow.suspend(3000,false);
        flow.setPresets(PresetOrder.ALL);assertTrue(flow.canResume(4000));
    }
    @Test public void missingChosenFlagDoesNotSelectAnotherFormation(){
        MarchFlow flow=flow();flow.setPresets(1<<5);flow.start(1000);enter(flow,5);
        flow.next(list(),3000);flow.complete(true,3100);
        BearFlow.Frame formation=deploy();formation.savedPreset[5]=false;
        assertEquals(Kind.WAIT,flow.next(formation,4400).kind);assertEquals(0,flow.submitted);
    }
    @Test public void shortRalliesScrollImmediatelyAndStayInList(){
        MarchFlow flow=flow();enter(flow,3);
        for(int attempt=0;attempt<8;attempt++){
            long now=3000+attempt*1500;
            assertEquals(Kind.SCROLL,flow.next(timed(9,4,0),now).kind);
            assertEquals(Kind.WAIT,flow.next(timed(9,4,0),now+50).kind);
            flow.complete(true,now+100);
            assertEquals(MarchFlow.Phase.FIND,flow.phase);
        }
        assertEquals(0,flow.submitted);assertEquals(0,flow.nextPreset);
        assertEquals(Kind.JOIN,flow.next(timed(8,33),16000).kind);
    }
    @Test public void shortRalliesDoNotRefreshTheListWhenCapacityReadingAges(){
        MarchFlow flow=flow();enter(flow,3);
        flow.next(timed(9),3000);flow.complete(true,3100);
        assertEquals(Kind.SCROLL,flow.next(timed(5,2),200000).kind);
        assertEquals(MarchFlow.Phase.FIND,flow.phase);
        flow.complete(true,200100);
        assertEquals(Kind.WAIT,flow.next(timed(33),201000).kind);
        assertEquals(MarchFlow.Phase.RETURN_MAP,flow.phase);
    }
    @Test public void deferredScrollReadsTheNewScreenBeforeChoosingAgain(){
        MarchFlow flow=flow();enter(flow,4);
        assertEquals(Kind.SCROLL,flow.next(timed(5),3000).kind);
        flow.deferPending();
        assertFalse(flow.pending());assertEquals(Kind.JOIN,flow.next(timed(33),3500).kind);
        assertEquals(0,flow.submitted);
    }
    @Test public void pauseAndResumeKeepListPositionAndRemainingSlots(){
        MarchFlow flow=flow();enter(flow,4);
        flow.next(timed(5),3000);flow.complete(true,3100);
        flow.suspend(4000,false);assertTrue(flow.canResume(5000));flow.resume(5000);
        assertEquals(MarchFlow.Phase.FIND,flow.phase);
        assertEquals(Kind.JOIN,flow.next(timed(33),5000).kind);
    }
    @Test public void pauseBeforeUnsentJoinUsesFreshTimerOnResume(){
        MarchFlow flow=flow();enter(flow,4);
        assertEquals(Kind.JOIN,flow.next(timed(13),3000).kind);
        flow.suspend(3100,false);flow.resume(7000);
        assertEquals(Kind.SCROLL,flow.next(timed(9),7000).kind);
        assertEquals(0,flow.nextPreset);assertEquals(0,flow.submitted);
    }
    @Test public void pauseDuringDeployDoesNotSubmitTwiceAfterResume(){
        MarchFlow flow=flow();enter(flow,3);
        flow.next(list(),3000);flow.complete(true,3100);
        flow.next(deploy(),4400);flow.complete(true,4500);
        assertEquals(Kind.DEPLOY,flow.next(deploy(),5300).kind);
        flow.suspend(5350,true);flow.resume(6500);
        assertEquals(MarchFlow.Phase.VERIFY,flow.phase);
        assertEquals(1,flow.nextPreset);
        assertEquals(Kind.WAIT,flow.next(deploy(),6500).kind);
        flow.next(list(),7600);assertEquals(1,flow.submitted);
    }
    @Test public void pauseBeforeDeployWasSentCanResumeThatAction(){
        MarchFlow flow=flow();enter(flow,3);
        flow.next(list(),3000);flow.complete(true,3100);
        flow.next(deploy(),4400);flow.complete(true,4500);
        flow.next(deploy(),5300);flow.suspend(5350,false);flow.resume(6000);
        assertEquals(0,flow.nextPreset);assertEquals(Kind.DEPLOY,flow.next(deploy(),6000).kind);
    }
    @Test public void stoppingOrExpiringRequiresANewSession(){
        MarchFlow flow=flow();flow.suspend(2000,false);
        assertFalse(flow.canResume(1801000));
        flow.start(2000000);flow.stop();assertFalse(flow.canResume(2001000));
    }
    @Test public void presetTapUsesItsObservedPositionAfterLayoutMoves(){
        MarchFlow flow=flow();enter(flow,4);flow.next(list(),3000);flow.complete(true,3100);
        BearFlow.Frame moved=deploy();moved.presetX[0]=144;moved.presetY[0]=527;
        BearFlow.Decision action=flow.next(moved,4400);
        assertEquals(Kind.PRESET,action.kind);assertEquals(144,action.x);assertEquals(527,action.y);
    }
    static BearFlow.Frame timed(int... seconds){
        BearFlow.Frame f=list();f.rows.clear();
        for(int i=0;i<seconds.length;i++)f.rows.add(new BearFlow.Row(i,900,700+i*600,true,seconds[i]));return f;
    }
    static BearFlow.Frame late(){BearFlow.Frame f=new BearFlow.Frame();f.rallyTooLate=true;f.cancelX=310;f.cancelY=1540;return f;}
    @Test public void countdownBoundaryAndUnknownSkipToNextRally(){
        for(int seconds:new int[]{-1,0,1,8,9}){MarchFlow f=flow();enter(f,4);assertEquals(1300,f.next(timed(seconds,33),3000).y);}
        MarchFlow f=flow();enter(f,4);assertEquals(700,f.next(timed(10,33),3000).y);
    }
    @Test public void countdownDeductsCaptureAgeBeforeJoining(){
        MarchFlow f=flow();enter(f,4);BearFlow.Frame frame=timed(10,33);frame.ageMillis=1;
        assertEquals(1300,f.next(frame,3000).y);
        assertFalse(CountdownDigits.canJoin(11,1001));assertTrue(CountdownDigits.canJoin(11,1000));
        assertFalse(CountdownDigits.canJoin(60,4001));assertFalse(CountdownDigits.canJoin(60,-1));
    }
    @Test public void countdownExpiresBeforeDeployAndReturnsWithoutSending(){
        MarchFlow f=flow();enter(f,5);assertEquals(Kind.JOIN,f.next(timed(13),3000).kind);f.complete(true,3100);
        assertEquals(Kind.PRESET,f.next(deploy(),4400).kind);f.complete(true,4500);
        assertEquals(Kind.WAIT,f.next(deploy(),6100).kind);assertEquals(MarchFlow.Phase.RETURN_LIST,f.phase);
        assertEquals(Kind.BACK,f.next(deploy(),7200).kind);assertEquals(0,f.submitted);assertEquals(0,f.nextPreset);
    }
    private static MarchFlow waitingToSend(int seconds,long age){
        MarchFlow f=flow();enter(f,5);
        BearFlow.Frame row=timed(seconds);row.ageMillis=age;
        assertEquals(Kind.JOIN,f.next(row,3000).kind);f.complete(true,3100);
        assertEquals(Kind.PRESET,f.next(deploy(),4400).kind);f.complete(true,4500);
        return f;
    }
    @Test public void travelTimeUsesSelectedTeamAndSubtractsRecognitionAndSetup(){
        for(int seconds:new int[]{8,10,11,14,16,35,65}){
            for(int delay:new int[]{0,1,800,1500}){
                MarchFlow f=waitingToSend(seconds+5,delay);
                BearFlow.Frame confirmed=deploy();confirmed.travelSeconds=seconds;
                BearFlow.Decision decision=f.next(confirmed,6000);
                if(delay==0)assertEquals(Kind.DEPLOY,decision.kind);
                else{
                    assertEquals(Kind.WAIT,decision.kind);assertEquals(MarchFlow.Phase.RETURN_LIST,f.phase);
                    assertEquals(Kind.BACK,f.next(deploy(),6500).kind);f.complete(true,6580);
                    assertEquals(1300,f.next(timed(14,83),7450).y);
                    assertEquals(0,f.submitted);assertEquals(0,f.nextPreset);assertEquals(0,f.selectedPreset());
                }
            }
        }
    }
    @Test public void deadlineIsCheckedAgainAtGestureDispatch(){
        MarchFlow f=waitingToSend(19,0);
        BearFlow.Frame confirmed=deploy();confirmed.travelSeconds=14;
        assertEquals(Kind.DEPLOY,f.next(confirmed,5750).kind);
        assertTrue(f.pendingInTime(6000));assertFalse(f.pendingInTime(6001));
        f.deferPending();assertEquals(Kind.WAIT,f.next(confirmed,6300).kind);
        assertEquals(MarchFlow.Phase.RETURN_LIST,f.phase);assertEquals(0,f.submitted);
    }
    @Test public void fastFollowReceivesNewPagesAndStillRequiresTheRightHighlight(){
        MarchFlow f=flow();enter(f,4);
        assertEquals(Kind.JOIN,f.next(timed(32),2300).kind);f.complete(true,2370);
        assertEquals(Kind.WAIT,f.next(deploy(),2570).kind);
        assertEquals(Kind.PRESET,f.next(deploy(),2770).kind);f.complete(true,2840);
        assertEquals(Kind.WAIT,f.next(deploy(1),3180).kind);
        assertEquals(Kind.DEPLOY,f.next(deploy(),3580).kind);f.complete(true,3650);
        assertEquals(Kind.WAIT,f.next(list(),4130).kind);assertEquals(1,f.submitted);
    }
    @Test public void staleTimeDialogAndInvalidCancelDoNotAuthorizeRecovery(){
        MarchFlow f=flow();atVerify(f);
        BearFlow.Frame old=late();old.ageMillis=1500;
        assertEquals(Kind.WAIT,f.next(old,6600).kind);
        BearFlow.Frame missing=late();missing.cancelY=0;
        assertEquals(Kind.WAIT,f.next(missing,7100).kind);
        missing=late();missing.screenWidth=300;
        assertEquals(Kind.WAIT,f.next(missing,7750).kind);
        assertEquals(Kind.NAVIGATE,f.next(late(),8300).kind);f.complete(true,8400);
        assertEquals(Kind.WAIT,f.next(old,11700).kind);
        assertEquals(Kind.PAUSE,f.next(overflow(),12200).kind);
        assertEquals(0,f.submitted);assertEquals(0,f.nextPreset);
    }
    @Test public void travelTimeMustBelongToConfirmedTeamNotPreviousSelection(){
        MarchFlow f=waitingToSend(20,0);
        BearFlow.Frame old=deploy(1);old.travelSeconds=60;
        assertEquals(Kind.WAIT,f.next(old,5100).kind);
        BearFlow.Frame fresh=deploy();fresh.travelSeconds=11;
        assertEquals(Kind.DEPLOY,f.next(fresh,5650).kind);
    }
    @Test public void unreadableTravelGetsFreshRetryAndNeverAuthorizesBlindDeploy(){
        for(int unknown:new int[]{0,-1}){
            MarchFlow f=waitingToSend(21,0);
            BearFlow.Frame unclear=deploy();unclear.travelSeconds=unknown;
            assertEquals(Kind.WAIT,f.next(unclear,5200).kind);assertFalse(f.pending());
            BearFlow.Frame same=deploy();same.travelSeconds=unknown;same.ageMillis=600;
            assertEquals(Kind.WAIT,f.next(same,5800).kind);assertEquals(MarchFlow.Phase.SEND,f.phase);
            assertEquals(Kind.WAIT,f.next(unclear,6200).kind);assertEquals(MarchFlow.Phase.RETURN_LIST,f.phase);
            assertEquals(0,f.submitted);assertEquals(0,f.nextPreset);
            f=waitingToSend(25,0);
            assertEquals(Kind.WAIT,f.next(unclear,5200).kind);
            assertEquals(Kind.DEPLOY,f.next(deploy(),5700).kind);
        }
    }
    @Test public void leaderTimeWarningCancelsWithoutAdvancingFollowingTeam(){
        for(boolean parallel:new boolean[]{false,true}){
            MarchFlow f=proactive(parallel);openRallyDialog(f,2);
            assertEquals(Kind.NAVIGATE,f.next(rallyDialog(),3600).kind);f.complete(true,3700);
            assertEquals(Kind.PRESET,f.next(deploy(1),4600).kind);f.complete(true,4700);
            assertEquals(Kind.DEPLOY,f.next(deploy(1),5600).kind);f.complete(true,5700);
            BearFlow.Decision cancel=f.next(late(),6700);
            assertEquals(Kind.NAVIGATE,cancel.kind);assertEquals(310,cancel.x);f.complete(true,6800);
            assertEquals(Kind.BACK,f.next(deploy(1),7800).kind);f.complete(true,7900);
            assertEquals(Kind.WAIT,f.next(map(2),8800).kind);
            assertEquals(0,f.submitted);assertEquals(0,f.nextPreset);assertTrue(f.running);
            if(parallel){
                assertFalse(f.enabled[1]);
                assertEquals(Kind.WAIT,f.next(map(2),9500).kind);
                assertEquals(Kind.NAVIGATE,f.next(map(2),10200).kind);
            }else{
                assertEquals(Kind.WAIT,f.next(proactiveTarget(),9800).kind);
                assertEquals(Kind.WAIT,f.next(proactiveTarget(),20000).kind);
                assertEquals(Kind.NAVIGATE,f.next(proactiveTarget(),20500).kind);
            }
        }
    }
    @Test public void latePopupCancelsReturnsAndUsesSameUnsentPresetOnDifferentRally(){
        MarchFlow f=flow();enter(f,5);f.next(list(),3000);f.complete(true,3100);f.next(deploy(),4400);f.complete(true,4500);f.next(deploy(),5300);f.complete(true,5400);
        BearFlow.Decision cancel=f.next(late(),6700);assertEquals(Kind.NAVIGATE,cancel.kind);assertEquals(310,cancel.x);f.complete(true,6800);
        assertEquals(Kind.WAIT,f.next(late(),8100).kind);
        assertEquals(Kind.BACK,f.next(deploy(),9200).kind);f.complete(true,9300);
        assertEquals(1300,f.next(timed(33,57),10600).y);assertEquals(0,f.nextPreset);assertEquals(0,f.submitted);
        f.complete(true,10700);assertEquals(100,f.next(deploy(),12000).x);f.complete(true,12100);
        assertEquals(Kind.DEPLOY,f.next(deploy(),13000).kind);f.complete(true,13100);f.next(timed(33,57),14400);
        assertEquals(1,f.submitted);assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
    }
    @Test public void stuckLatePopupOnlyRetriesCancelOnceAndStops(){
        MarchFlow f=flow();atVerify(f);f.next(late(),6700);f.complete(true,6800);
        assertEquals(310,f.next(late(),9800).x);f.complete(true,9900);
        assertEquals(Kind.PAUSE,f.next(late(),14700).kind);assertEquals(0,f.submitted);assertEquals(0,f.nextPreset);
    }
    @Test public void dryModeNeverCancelsAWarning(){
        MarchFlow f=flow();f.dry=true;assertEquals(Kind.WAIT,f.next(late(),1000).kind);
    }
    @Test public void timerFormatRejectsInvalidMinutesSecondsAndUnknownGlyphs(){
        assertEquals(9,CountdownDigits.seconds(new int[]{0,0,0,0,0,9}));
        assertEquals(10,CountdownDigits.seconds(new int[]{0,0,0,0,1,0}));
        assertEquals(61,CountdownDigits.seconds(new int[]{0,0,0,1,0,1}));
        assertEquals(-1,CountdownDigits.seconds(new int[]{0,0,6,0,0,0}));
        assertEquals(-1,CountdownDigits.seconds(new int[]{0,0,0,0,6,0}));
        assertEquals(-1,CountdownDigits.seconds(new int[]{0,0,0,0,-1,0}));
    }
    static void atVerify(MarchFlow f){enter(f,3);f.next(list(),3000);f.complete(true,3100);f.next(deploy(),4400);f.complete(true,4500);f.next(deploy(),5300);f.complete(true,5400);}
    static BearFlow.Frame overflow(){BearFlow.Frame e=new BearFlow.Frame();e.troopOverflow=true;e.dialogOkX=550;e.dialogOkY=1500;return e;}
    @Test public void persistentOverflowDoesNotSkipSeveralPresets(){MarchFlow f=flow();atVerify(f);assertEquals(Kind.NAVIGATE,f.next(overflow(),6700).kind);f.complete(true,6800);assertEquals(Kind.WAIT,f.next(overflow(),8100).kind);assertEquals(Kind.BACK,f.next(deploy(),9200).kind);f.complete(true,9300);assertEquals(Kind.JOIN,f.next(list(),10700).kind);f.complete(true,10800);assertEquals(100,f.next(deploy(),12100).x);assertEquals(0,f.submitted);}
    @Test public void cursorIsReservedBeforePauseAfterDeploy(){MarchFlow f=flow();atVerify(f);assertEquals(1,f.nextPreset);f.stop();f.start(7000);assertEquals(1,f.nextPreset);}
    @Test public void returningFromDetailHasBoundedBackAttempts(){MarchFlow f=flow();enter(f,3);f.next(list(),3000);f.complete(true,3100);BearFlow.Frame detail=list();detail.rallyList=false;f.next(detail,4400);for(int i=0;i<6;i++){assertEquals(Kind.BACK,f.next(detail,5500+i*1200).kind);f.complete(true,5600+i*1200);}assertEquals(Kind.PAUSE,f.next(detail,14000).kind);}
    @Test public void stuckOverflowRetriesOnceThenStops(){MarchFlow f=flow();atVerify(f);f.next(overflow(),6700);f.complete(true,6800);assertEquals(Kind.NAVIGATE,f.next(overflow(),9800).kind);f.complete(true,9900);assertEquals(Kind.WAIT,f.next(overflow(),11000).kind);assertEquals(Kind.PAUSE,f.next(overflow(),14700).kind);assertEquals(0,f.nextPreset);}
    @Test public void failedDeployGestureDoesNotReserveNextPreset(){MarchFlow f=flow();enter(f,3);f.next(list(),3000);f.complete(true,3100);f.next(deploy(),4400);f.complete(true,4500);assertEquals(Kind.DEPLOY,f.next(deploy(),5300).kind);f.complete(false,5400);assertFalse(f.running);assertEquals(0,f.nextPreset);}
    @Test public void failedRowStaysExcludedAfterAnotherJoin(){MarchFlow f=flow();enter(f,3);f.next(list(),3000);f.complete(true,3100);f.next(list(),9200);BearFlow.Frame other=list();other.rows.add(new BearFlow.Row(1,900,1400,true,60));assertEquals(1400,f.next(other,10000).y);f.complete(true,10100);f.next(deploy(),11200);f.complete(true,11300);f.next(deploy(),12200);f.complete(true,12300);f.next(other,13400);assertEquals(1400,f.next(other,14500).y);}
    @Test public void unexpectedMapRechecksBeforeContinuing(){for(MarchFlow.Phase p:new MarchFlow.Phase[]{MarchFlow.Phase.FIND,MarchFlow.Phase.FORMATION,MarchFlow.Phase.SEND}){MarchFlow f=flow();enter(f,3);f.phase=p;assertEquals(Kind.WAIT,f.next(map(6),3000).kind);assertEquals(MarchFlow.Phase.MAP,f.phase);assertEquals(Kind.WAIT,f.next(map(6),4000).kind);assertEquals(Kind.WAIT,f.next(map(6),5000).kind);}}
    static MarchFlow flow(){MarchFlow f=new MarchFlow();f.dry=false;for(int i=0;i<PresetOrder.COUNT;i++){f.enabled[i]=true;f.presetX[i]=100+i*100;f.presetY[i]=150;}f.start(1000);return f;}
    static BearFlow.Frame map(int used){BearFlow.Frame f=new BearFlow.Frame();f.map=true;f.marchUsed=used;f.specialMarch=SpecialMarchState.Visibility.ABSENT;f.shortcutX=950;f.shortcutY=800;return f;}
    static BearFlow.Frame hidden(){BearFlow.Frame f=map(-1);f.marchHidden=true;return f;}
    @Test public void ordinaryFollowDoesNotRequireEitherALeaderOrASpecialBar(){
        for(SpecialMarchState.Visibility visibility:SpecialMarchState.Visibility.values()){
            for(int count:new int[]{-1,0,1,5,6}){
                MarchFlow f=flow();
                BearFlow.Frame first=count<0?hidden():map(count);
                first.worldMapChrome=true;first.specialMarch=visibility;
                assertEquals(Kind.WAIT,f.next(first,1100).kind);
                assertEquals(Kind.WAIT,f.next(first,1400).kind);
                assertEquals(count==6?Kind.WAIT:Kind.NAVIGATE,f.next(first,1700).kind);
                if(count==6){assertEquals(6,f.queueClockCount());assertFalse(f.pending());}
                else assertEquals(0,f.selectedPreset());
            }
            MarchFlow f=flow();BearFlow.Frame unreadable=map(-1);
            unreadable.specialMarch=visibility;unreadable.worldMapChrome=true;
            assertEquals(Kind.WAIT,f.next(unreadable,1100).kind);
            assertEquals(Kind.WAIT,f.next(unreadable,2100).kind);
            assertFalse(f.pending());assertEquals(MarchFlow.Phase.MAP,f.phase);
        }
    }
    private static MarchFlow submittedLeader(){
        MarchFlow f=flow();f.startParallel(1000,1);openRallyDialog(f,0);
        assertEquals(Kind.NAVIGATE,f.next(rallyDialog(),3600).kind);f.complete(true,3700);
        assertEquals(Kind.PRESET,f.next(deploy(0),4600).kind);f.complete(true,4700);
        assertEquals(Kind.DEPLOY,f.next(deploy(0),5600).kind);f.complete(true,5700);
        return f;
    }
    @Test public void firstMapAfterLeaderCountsButEntryNeedsNewMatchingCapture(){
        MarchFlow f=submittedLeader();
        BearFlow.Frame frame=hidden();frame.worldMapChrome=true;
        frame.specialMarch=SpecialMarchState.Visibility.PRESENT;frame.shortcutX=888;
        assertEquals(Kind.WAIT,f.next(frame,6600).kind);assertTrue(f.needsMapEntry());
        frame.shortcutX=969;frame.ageMillis=250;
        assertEquals(Kind.WAIT,f.next(frame,7200).kind);
        frame.ageMillis=60;
        BearFlow.Decision join=f.next(frame,7450);
        assertEquals(Kind.NAVIGATE,join.kind);assertEquals(969,join.x);
        assertEquals(1,f.selectedPreset());assertFalse(f.enabled[0]);
        f=submittedLeader();assertEquals(Kind.WAIT,f.next(frame,6600).kind);
        BearFlow.Frame full=map(6);full.specialMarch=SpecialMarchState.Visibility.PRESENT;
        assertEquals(Kind.WAIT,f.next(full,7300).kind);
        assertEquals(Kind.WAIT,f.next(full,8100).kind);assertEquals(6,f.queueClockCount());
        assertFalse(f.pending());
    }
    @Test public void missingSubmittedSpecialNeverStopsOrdinaryFollowersOrReleasesLeader(){
        MarchFlow f=submittedLeader();
        BearFlow.Frame full=map(6);full.worldMapChrome=true;
        for(long t=6600;t<=46600;t+=4000){
            assertEquals(Kind.WAIT,f.next(full,t).kind);assertTrue(f.running);
        }
        assertEquals(Kind.WAIT,f.next(map(5),47500).kind);
        assertEquals(Kind.NAVIGATE,f.next(map(5),48300).kind);
        assertEquals(1,f.selectedPreset());assertFalse(f.enabled[0]);
    }
    static BearFlow.Frame list(){BearFlow.Frame f=new BearFlow.Frame();f.header=true;f.rallyList=true;f.backX=60;f.backY=300;f.rows.add(new BearFlow.Row(0,900,700,true,60));return f;}
    static BearFlow.Frame deploy(){return deploy(0);}
    static BearFlow.Frame deploy(int active){BearFlow.Frame f=new BearFlow.Frame();f.activePreset=active;f.formation=true;f.deploy=true;f.travelSeconds=8;f.deployX=800;f.deployY=2200;f.backX=60;f.backY=300;java.util.Arrays.fill(f.savedPreset,true);return f;}
    static void enter(MarchFlow f,int used){assertEquals(Kind.WAIT,f.next(map(used),1000).kind);assertEquals(Kind.NAVIGATE,f.next(map(used),1600).kind);f.complete(true,1700);}
    static void sendFromList(MarchFlow f,long t,int preset){
        assertEquals(Kind.JOIN,f.next(list(),t).kind);f.complete(true,t+100);
        BearFlow.Decision select=f.next(deploy(),t+1400);assertEquals(Kind.PRESET,select.kind);assertEquals(100+preset*100,select.x);f.complete(true,t+1500);
        assertEquals(Kind.DEPLOY,f.next(deploy(preset),t+2300).kind);f.complete(true,t+2400);
        assertEquals(Kind.WAIT,f.next(list(),t+3700).kind);
    }
    static BearFlow.Frame map(int used,int capacity){BearFlow.Frame f=map(used);f.marchCapacity=capacity;return f;}
    @Test public void fiveQueueAccountIsFullAtFiveOfFive(){MarchFlow f=flow();for(int t=1000;t<30000;t+=1000)assertEquals(Kind.WAIT,f.next(map(5,5),t).kind);assertEquals(MarchFlow.Phase.MAP,f.phase);}
    @Test public void fiveQueueAccountJoinsWithFreeSlot(){
        MarchFlow f=flow();
        assertEquals(Kind.WAIT,f.next(map(4,5),1000).kind);
        assertEquals(Kind.NAVIGATE,f.next(map(4,5),1600).kind);f.complete(true,1700);
        // 4/5 leaves exactly one slot: after one deploy the batch returns to the map.
        sendFromList(f,3000,0);assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
    }
    @Test public void capacityChangeNeedsNewConfirmation(){MarchFlow f=flow();f.next(map(4,6),1000);assertEquals(Kind.WAIT,f.next(map(4,5),1600).kind);assertEquals(Kind.NAVIGATE,f.next(map(4,5),2200).kind);}
    @Test public void capacityBecomingFullAtSmallerCapCancelsNavigation(){MarchFlow f=flow();assertEquals(Kind.WAIT,f.next(map(3,5),1000).kind);assertEquals(Kind.NAVIGATE,f.next(map(3,5),1600).kind);f.complete(true,1700);assertEquals(Kind.WAIT,f.next(map(5,5),3000).kind);assertEquals(MarchFlow.Phase.MAP,f.phase);}
    @Test public void zeroThroughFiveAllowAfterTwoReadings(){for(int n=0;n<6;n++){MarchFlow f=flow();enter(f,n);}}
    @Test public void fullCapacityNeverClicks(){MarchFlow f=flow();for(int t=1000;t<30000;t+=1000)assertEquals(Kind.WAIT,f.next(map(6),t).kind);}
    @Test public void mapWithoutMarchBarAllowsAttemptWithoutExpand(){MarchFlow f=flow();assertEquals(Kind.WAIT,f.next(hidden(),1000).kind);assertEquals(Kind.NAVIGATE,f.next(hidden(),1600).kind);}
    @Test public void unreadableVisibleCounterDoesNotBecomeHidden(){MarchFlow f=flow();assertEquals(Kind.WAIT,f.next(map(-1),1000).kind);assertEquals(Kind.PAUSE,f.next(map(-1),16000).kind);}
    @Test public void otherScreensWithoutMarchBarNeverCountAsMap(){MarchFlow f=flow();BearFlow.Frame x=new BearFlow.Frame();assertEquals(Kind.WAIT,f.next(x,1000).kind);assertEquals(Kind.PAUSE,f.next(x,17000).kind);}
    @Test public void changingReadingNeedsNewConfirmation(){MarchFlow f=flow();f.next(map(4),1000);assertEquals(Kind.WAIT,f.next(map(5),1600).kind);assertEquals(Kind.NAVIGATE,f.next(map(5),2200).kind);}
    @Test public void unknownResetsCountEvidence(){MarchFlow f=flow();f.next(map(5),1000);f.next(map(-1),1600);assertEquals(Kind.WAIT,f.next(map(5),2200).kind);}
    @Test public void returningTroopAllowsImmediateRecheck(){MarchFlow f=flow();f.next(map(6),1000);f.next(map(6),1600);assertEquals(Kind.WAIT,f.next(map(5),2200).kind);assertEquals(Kind.NAVIGATE,f.next(map(5),2800).kind);}
    @Test public void consecutiveRalliesStayInListAndAdvancePresets(){MarchFlow f=flow();enter(f,3);sendFromList(f,3000,0);assertEquals(MarchFlow.Phase.FIND,f.phase);sendFromList(f,8000,1);assertEquals(MarchFlow.Phase.FIND,f.phase);sendFromList(f,13000,2);assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);assertEquals(3,f.submitted);assertEquals(3,f.nextPreset);}
    @Test public void onlyOneFreeSlotReturnsAfterOneAttempt(){MarchFlow f=flow();enter(f,5);sendFromList(f,3000,0);assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);assertEquals(Kind.BACK,f.next(list(),8000).kind);}
    @Test public void simultaneousReturnDoesNotPauseOrRepeatSamePreset(){MarchFlow f=flow();enter(f,5);sendFromList(f,3000,0);f.next(list(),8000);f.complete(true,8100);f.next(map(5),9400);f.next(map(5),10500);assertEquals(Kind.NAVIGATE,f.next(map(5),11100).kind);assertEquals(1,f.nextPreset);}
    @Test public void lastPresetWrapsToFirst(){MarchFlow f=flow();f.nextPreset=PresetOrder.COUNT-1;enter(f,4);sendFromList(f,3000,PresetOrder.COUNT-1);sendFromList(f,8000,0);assertEquals(1,f.nextPreset);}
    @Test public void disabledPresetsAreSkipped(){MarchFlow f=flow();f.enabled[0]=false;enter(f,5);sendFromList(f,3000,1);}
    @Test public void missingPresetMarkerWaitsBrieflyThenPauses(){MarchFlow f=flow();enter(f,5);f.next(list(),3000);f.complete(true,3100);BearFlow.Frame d=deploy();d.savedPreset[0]=false;assertEquals(Kind.WAIT,f.next(d,4400).kind);assertEquals(Kind.PAUSE,f.next(d,10400).kind);}
    @Test public void transientMissingPresetDoesNotStopTheSession(){MarchFlow f=flow();enter(f,5);f.next(list(),3000);f.complete(true,3100);BearFlow.Frame d=deploy();d.savedPreset[0]=false;assertEquals(Kind.WAIT,f.next(d,4400).kind);assertEquals(Kind.PRESET,f.next(deploy(),5500).kind);assertTrue(f.running);}
    @Test public void readableFullCounterOverridesMissingAnchor(){MarchFlow f=flow();BearFlow.Frame m=hidden();m.marchUsed=6;for(int t=1000;t<10000;t+=1000)assertEquals(Kind.WAIT,f.next(m,t).kind);assertEquals(MarchFlow.Phase.MAP,f.phase);}
    @Test public void readableCounterLimitsBatchEvenWhenAnchorMissing(){MarchFlow f=flow();BearFlow.Frame m=hidden();m.marchUsed=5;f.next(m,1000);assertEquals(Kind.NAVIGATE,f.next(m,1600).kind);f.complete(true,1700);sendFromList(f,3000,0);assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);}
    @Test public void canJoinEighthOtherRally(){MarchFlow f=flow();enter(f,5);BearFlow.Frame s=list();s.rows.clear();for(int i=0;i<8;i++)s.rows.add(new BearFlow.Row(i,800,400+i*100,i==7,60));assertEquals(1100,f.next(s,3000).y);}
    @Test public void staleCapacityReturnsBeforeNewJoin(){MarchFlow f=flow();enter(f,5);assertEquals(Kind.WAIT,f.next(list(),92000).kind);assertEquals(Kind.BACK,f.next(list(),93300).kind);}
    @Test public void capacityBecomingFullCancelsNavigation(){MarchFlow f=flow();enter(f,5);assertEquals(Kind.WAIT,f.next(map(6),3000).kind);assertEquals(MarchFlow.Phase.MAP,f.phase);}
    @Test public void absentShortcutWaits(){MarchFlow f=flow();BearFlow.Frame m=map(5);m.shortcutX=0;f.next(m,1000);assertEquals(Kind.WAIT,f.next(m,1600).kind);assertTrue(f.running);}
    @Test public void allianceFallbackSequence(){MarchFlow f=flow();BearFlow.Frame m=map(5);m.shortcutX=0;m.allianceX=800;m.allianceY=2300;f.next(m,1000);assertEquals(800,f.next(m,1600).x);f.complete(true,1700);BearFlow.Frame w=new BearFlow.Frame();w.warX=400;w.warY=700;assertEquals(400,f.next(w,3000).x);f.complete(true,3100);BearFlow.Frame tab=new BearFlow.Frame();tab.rallyX=200;tab.rallyY=400;assertEquals(200,f.next(tab,4400).x);f.complete(true,4500);assertEquals(Kind.JOIN,f.next(list(),5800).kind);}
    @Test public void cityUsesWildernessButton(){MarchFlow f=flow();BearFlow.Frame c=new BearFlow.Frame();c.worldX=980;c.worldY=2350;assertEquals(980,f.next(c,1000).x);}
    @Test public void nativeAutoJoinDoesNotBlockBear(){MarchFlow f=flow();enter(f,3);BearFlow.Frame s=list();s.autoJoin=true;assertEquals(Kind.JOIN,f.next(s,3000).kind);}
    @Test public void dryModeNeverClicksEvenWithoutMarchBar(){MarchFlow f=flow();f.dry=true;for(int t=1000;t<20000;t+=1000){assertEquals(Kind.WAIT,f.next(hidden(),t).kind);assertEquals(Kind.WAIT,f.next(list(),t).kind);}assertFalse(f.pending());}
    @Test public void failedGestureDoesNotAdvance(){MarchFlow f=flow();enter(f,5);f.next(list(),3000);f.complete(false,3100);assertFalse(f.running);assertEquals(0,f.nextPreset);}
    @Test public void lateCallbackCannotResume(){MarchFlow f=flow();enter(f,5);f.next(list(),3000);f.stop();f.complete(true,3100);assertFalse(f.running);assertFalse(f.pending());}
    @Test public void conflictingAnchorsStop(){MarchFlow f=flow();BearFlow.Frame s=map(5);s.header=true;assertEquals(Kind.PAUSE,f.next(s,1000).kind);}
    @Test public void deadlineStopsEveryPhase(){for(MarchFlow.Phase p:MarchFlow.Phase.values()){MarchFlow f=flow();f.phase=p;assertEquals(Kind.PAUSE,f.next(map(5),1801000).kind);assertFalse(f.running);}}
    @Test public void startsInListByCheckingMapOnce(){MarchFlow f=flow();assertEquals(Kind.WAIT,f.next(list(),1000).kind);assertEquals(Kind.BACK,f.next(list(),2200).kind);}
    @Test public void departingRallyDetailReturnsToListInsteadOfPausing(){MarchFlow f=flow();enter(f,4);f.next(list(),3000);f.complete(true,3100);BearFlow.Frame d=list();d.rallyList=false;assertEquals(Kind.WAIT,f.next(d,4400).kind);assertEquals(Kind.BACK,f.next(d,5500).kind);f.complete(true,5600);BearFlow.Frame s=list();s.rows.add(new BearFlow.Row(1,900,1400,true,60));assertEquals(1400,f.next(s,7000).y);}
    @Test public void fullRaceSkipsRowWithoutAdvancingPreset(){MarchFlow f=flow();enter(f,4);f.next(list(),3000);f.complete(true,3100);assertEquals(Kind.WAIT,f.next(list(),9200).kind);BearFlow.Frame s=list();s.rows.add(new BearFlow.Row(1,900,1400,true,60));assertEquals(1400,f.next(s,10000).y);assertEquals(0,f.nextPreset);}
    @Test public void presetDeploysDirectlyWithoutTroopData(){MarchFlow f=flow();enter(f,4);f.next(list(),3000);f.complete(true,3100);assertEquals(Kind.PRESET,f.next(deploy(),4400).kind);f.complete(true,4500);assertEquals(Kind.DEPLOY,f.next(deploy(),5300).kind);assertEquals(0,f.submitted);assertEquals(Kind.WAIT,f.next(deploy(),6400).kind);}
    @Test public void sendStillNeedsVisibleDeployButton(){MarchFlow f=flow();enter(f,4);f.next(list(),3000);f.complete(true,3100);f.next(deploy(),4400);f.complete(true,4500);BearFlow.Frame d=deploy();d.deploy=false;assertEquals(Kind.WAIT,f.next(d,5300).kind);assertEquals(Kind.DEPLOY,f.next(deploy(),6400).kind);}
    @Test public void overflowPopupBeforeSendIsDismissed(){MarchFlow f=flow();enter(f,4);f.next(list(),3000);f.complete(true,3100);f.next(deploy(),4400);f.complete(true,4500);assertEquals(Kind.NAVIGATE,f.next(overflow(),5300).kind);assertEquals(0,f.submitted);}
    @Test public void recordedOverflowReturnsToListBeforeFreshJoin(){MarchFlow f=flow();enter(f,5);f.next(list(),3000);f.complete(true,3100);f.next(deploy(),4400);f.complete(true,4500);f.next(deploy(),5300);f.complete(true,5400);BearFlow.Frame e=new BearFlow.Frame();e.troopOverflow=true;e.dialogOkX=550;e.dialogOkY=1500;assertEquals(550,f.next(e,6700).x);f.complete(true,6800);assertEquals(Kind.BACK,f.next(deploy(),8100).kind);f.complete(true,8200);assertEquals(Kind.JOIN,f.next(list(),9500).kind);f.complete(true,9600);assertEquals(100,f.next(deploy(),10900).x);assertEquals(0,f.submitted);}
    static BearFlow.Frame oldTaskPage(){BearFlow.Frame f=new BearFlow.Frame();f.navigationBack=true;f.backX=30;f.backY=400;return f;}
    static BearFlow.Frame bearAt(int used,int x,int y){
        BearFlow.Frame f=map(used);
        f.screenWidth=1080;f.screenHeight=2400;f.worldMapChrome=true;
        f.bearX=x;f.bearY=y;f.bearSize=200;return f;
    }
    static BearFlow.Frame proactiveTarget(){return bearAt(6,320,910);}
    @Test public void slowAnalysisDoesNotRepeatFullDelayOrAuthorizeAnOldBear(){
        MarchFlow f=flow();
        BearFlow.Frame map=hidden();map.ageMillis=320;
        assertEquals(230,f.next(map,1600).retryMillis);
        map.ageMillis=400;
        assertEquals(Kind.WAIT,f.next(map,2050).kind); // captures 370 ms apart
        assertEquals(Kind.NAVIGATE,f.next(map,2250).kind);
        f=proactive(true);
        BearFlow.Frame target=proactiveTarget();target.mapBearProbe=true;
        target.ageMillis=2300;
        assertEquals(100,f.next(target,3300).retryMillis);
        assertEquals(Kind.WAIT,f.next(target,5700).kind);
        assertEquals(MarchFlow.Phase.RALLY_TARGET,f.phase);
        assertEquals(Kind.WAIT,f.next(target,8100).kind);
        target.ageMillis=1500;
        assertEquals(Kind.WAIT,f.next(target,9800).kind); // prior capture was too old again
        assertEquals(MarchFlow.Phase.RALLY_TARGET,f.phase);
        assertFalse(f.pending());
        assertEquals(Kind.NAVIGATE,f.next(target,11400).kind);
    }
    @Test public void repeatedlySlowPairsYieldToFollowing(){
        MarchFlow f=proactive(true);BearFlow.Frame target=proactiveTarget();
        target.mapBearProbe=true;target.ageMillis=2300;
        for(long t:new long[]{3300,5700,8100,10500,12900})assertEquals(Kind.WAIT,f.next(target,t).kind);
        assertEquals(MarchFlow.Phase.MAP,f.phase);assertFalse(f.pending());
        target.ageMillis=100;target.marchUsed=5;
        assertEquals(Kind.WAIT,f.next(target,13400).kind);
        assertEquals(Kind.NAVIGATE,f.next(target,14000).kind);
        assertEquals(MarchFlow.Phase.ENTER_LIST,f.phase);
    }
    @Test public void mapProbeRequiresTwoStableFreshBearsAndAFreeSpecialSlot(){
        MarchFlow f=proactive(true);
        BearFlow.Frame a=proactiveTarget(),b=proactiveTarget();a.mapBearProbe=b.mapBearProbe=true;
        b.bearX+=10;
        assertEquals(Kind.WAIT,f.next(a,1100).kind);
        assertEquals(Kind.WAIT,f.next(b,1200).kind);
        BearFlow.Decision d=f.next(b,1460);
        assertEquals(Kind.NAVIGATE,d.kind);assertEquals(b.bearX,d.x);assertEquals(b.bearY,d.y);
        f=proactive(true);f.next(a,1100);
        b.bearX+=120;
        assertEquals(Kind.WAIT,f.next(b,1500).kind);
        assertEquals(Kind.NAVIGATE,f.next(b,1850).kind);
        f=proactive(true);f.next(a,1100);b.bearAmbiguous=true;
        assertEquals(Kind.WAIT,f.next(b,1500).kind);
        assertEquals(Kind.WAIT,f.next(a,1850).kind);
        f=proactive(true);f.next(a,1100);
        assertEquals(Kind.WAIT,f.next(a,3300).kind); // first location expired
        f=proactive(true);f.next(a,1100);
        a.specialMarch=SpecialMarchState.Visibility.PRESENT;
        assertEquals(Kind.WAIT,f.next(a,1500).kind);assertFalse(f.pending());
    }
    @Test public void returningMapIsTheFirstReadingAndCannotReuseAnEarlierVacancy(){
        MarchFlow f=flow();
        BearFlow.Frame map=bearAt(5,300,800);map.shortcutX=978;
        assertEquals(Kind.WAIT,f.next(map,1100).kind);
        f.phase=MarchFlow.Phase.RETURN_MAP;
        assertEquals(Kind.WAIT,f.next(map,1800).kind);
        assertTrue(f.needsMapEntry());map.shortcutX=943;
        assertEquals(943,f.next(map,2500).x);
    }
    static BearFlow.Frame trapCard(){
        BearFlow.Frame f=new BearFlow.Frame();
        f.trapCard=true;f.rallyButtonX=320;f.rallyButtonY=610;return f;
    }
    static BearFlow.Frame rallyDialog(){BearFlow.Frame f=new BearFlow.Frame();f.rallyStartX=410;f.rallyStartY=820;return f;}
    static MarchFlow proactive(boolean parallel){MarchFlow f=flow();if(parallel)f.startParallel(1000,2);else f.startRally(1000,2);return f;}
    static void openRallyDialog(MarchFlow f){openRallyDialog(f,6);}
    static void openRallyDialog(MarchFlow f,int used){
        BearFlow.Frame target=bearAt(used,320,910);
        if(f.parallel){
            assertEquals(Kind.WAIT,f.next(target,1000).kind);
            assertEquals(Kind.WAIT,f.next(target,1500).kind);
        }
        assertEquals(MarchFlow.Phase.RALLY_TARGET,f.phase);
        assertEquals(Kind.WAIT,f.next(target,1600).kind);
        BearFlow.Decision open=f.next(target,1850);
        assertEquals(Kind.NAVIGATE,open.kind);assertEquals(320,open.x);assertEquals(910,open.y);
        f.complete(true,1900);
        assertEquals(MarchFlow.Phase.RALLY_CARD,f.phase);
        assertEquals(Kind.JOIN,f.next(trapCard(),2600).kind);f.complete(true,2700);
        assertEquals(MarchFlow.Phase.RALLY_DIALOG,f.phase);
    }
    @Test public void activeOnlySwitchReturnsThroughTwoOldPagesThenResumesItsTarget(){
        MarchFlow f=proactive(false);
        assertEquals(Kind.BACK,f.next(oldTaskPage(),1200).kind);f.complete(true,1300);
        assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
        assertEquals(Kind.BACK,f.next(oldTaskPage(),2300).kind);f.complete(true,2400);
        assertEquals(Kind.WAIT,f.next(proactiveTarget(),3400).kind);
        assertEquals(MarchFlow.Phase.RALLY_TARGET,f.phase);
        assertEquals(Kind.WAIT,f.next(proactiveTarget(),4200).kind);assertEquals(Kind.NAVIGATE,f.next(proactiveTarget(),4500).kind);assertEquals(0,f.submitted);
    }
    @Test public void activeOnlyRecoveryHonorsStaleFramesAndManualPause(){
        MarchFlow f=proactive(false);BearFlow.Frame stale=oldTaskPage();stale.ageMillis=5000;
        assertEquals(Kind.WAIT,f.next(stale,1200).kind);assertFalse(f.pending());
        assertEquals(Kind.BACK,f.next(oldTaskPage(),2200).kind);f.complete(true,2300);
        f.suspend(2600,false);assertTrue(f.canResumeTask(4000,true,false,2));f.resume(4000);
        assertEquals(Kind.BACK,f.next(oldTaskPage(),4100).kind);f.complete(true,4200);
        assertEquals(Kind.WAIT,f.next(proactiveTarget(),5200).kind);
        assertEquals(MarchFlow.Phase.RALLY_TARGET,f.phase);assertEquals(Kind.WAIT,f.next(proactiveTarget(),6000).kind);assertEquals(Kind.NAVIGATE,f.next(proactiveTarget(),6300).kind);
    }
    @Test public void activeOnlyRecoveryKeepsTheCommonBackAttemptLimit(){
        MarchFlow f=proactive(false);
        for(int i=0;i<6;i++){long now=1200+i*1000;assertEquals(Kind.BACK,f.next(oldTaskPage(),now).kind);f.complete(true,now+70);}
        assertEquals(Kind.PAUSE,f.next(oldTaskPage(),7200).kind);assertFalse(f.pending());
    }
    @Test public void activeOnlyRecoveryKeepsTheCommonTimeout(){
        MarchFlow f=proactive(false);assertEquals(Kind.BACK,f.next(oldTaskPage(),1200).kind);f.complete(true,1300);
        assertEquals(Kind.PAUSE,f.next(oldTaskPage(),22000).kind);
    }
    @Test public void followingAndParallelSwitchStillResumeOrdinaryMapChecks(){
        for(boolean parallel:new boolean[]{false,true}){
            MarchFlow f=parallel?proactive(true):flow();
            assertEquals(Kind.BACK,f.next(oldTaskPage(),1200).kind);f.complete(true,1300);
            assertEquals(Kind.WAIT,f.next(map(2),2300).kind);assertEquals(MarchFlow.Phase.MAP,f.phase);
            assertEquals(Kind.WAIT,f.next(map(2),3100).kind);assertEquals(Kind.NAVIGATE,f.next(map(2),3700).kind);
        }
    }
    @Test public void recognitionOnlyNeverNavigatesAnOldTaskPage(){
        for(int mode=0;mode<3;mode++){
            MarchFlow f=mode==0?flow():proactive(mode==2);f.dry=true;
            assertEquals(Kind.WAIT,f.next(oldTaskPage(),1200).kind);assertFalse(f.pending());
        }
    }
    @Test public void correctActiveDialogIsNotClosedByNavigationRecovery(){
        for(boolean parallel:new boolean[]{false,true}){
            MarchFlow f=proactive(parallel);openRallyDialog(f);
            BearFlow.Frame dialog=rallyDialog();dialog.navigationBack=true;dialog.backX=30;dialog.backY=400;
            BearFlow.Decision start=f.next(dialog,3800);assertEquals(Kind.NAVIGATE,start.kind);assertEquals(410,start.x);
            f.complete(true,3900);assertEquals(MarchFlow.Phase.RALLY_FORMATION,f.phase);
        }
    }
    @Test public void missingActiveDialogStopsBothModesInsteadOfWaitingForever(){
        for(boolean parallel:new boolean[]{false,true}){
            MarchFlow f=proactive(parallel);openRallyDialog(f);
            assertEquals(Kind.WAIT,f.next(proactiveTarget(),3800).kind);
            assertEquals(Kind.WAIT,f.next(proactiveTarget(),14000).kind);assertFalse(f.pending());
            BearFlow.Decision timeout=f.next(proactiveTarget(),19000);
            assertEquals(Kind.PAUSE,timeout.kind);assertTrue(timeout.message.contains("窗口"));assertEquals(0,f.submitted);
        }
    }
    @Test public void lateActiveDialogContinuesWithoutRepeatingTheTargetClick(){
        for(boolean parallel:new boolean[]{false,true}){
            MarchFlow f=proactive(parallel);openRallyDialog(f);
            for(long now=3800;now<18000;now+=1000){assertEquals(Kind.WAIT,f.next(proactiveTarget(),now).kind);assertFalse(f.pending());}
            assertEquals(Kind.NAVIGATE,f.next(rallyDialog(),18000).kind);f.complete(true,18100);
            assertEquals(Kind.PRESET,f.next(deploy(1),19000).kind);f.complete(true,19100);
            assertEquals(Kind.DEPLOY,f.next(deploy(1),20000).kind);assertEquals(0,f.submitted);
        }
    }
    @Test public void activeDialogWaitCanResumeAfterManualPause(){
        MarchFlow f=proactive(false);openRallyDialog(f);assertEquals(Kind.WAIT,f.next(proactiveTarget(),3800).kind);
        f.suspend(5000,false);f.resume(25000);
        assertEquals(Kind.WAIT,f.next(proactiveTarget(),25100).kind);
        assertEquals(Kind.NAVIGATE,f.next(rallyDialog(),26000).kind);assertEquals(0,f.submitted);
    }
    static MarchFlow submittedProactive(){
        MarchFlow f=proactive(false);openRallyDialog(f);
        assertEquals(Kind.NAVIGATE,f.next(rallyDialog(),3800).kind);f.complete(true,3900);
        assertEquals(Kind.PRESET,f.next(deploy(1),4900).kind);f.complete(true,5000);
        assertEquals(Kind.DEPLOY,f.next(deploy(1),6000).kind);f.complete(true,6100);
        assertEquals(Kind.WAIT,f.next(proactiveTarget(),7100).kind);return f;
    }
    @Test public void pausedTimeDoesNotCountTowardMissingSpecialConfirmation(){
        MarchFlow f=submittedProactive();
        for(long now=11000;now<=18000;now+=1000)assertEquals(Kind.WAIT,f.next(proactiveTarget(),now).kind);
        f.suspend(18100,false);f.resume(50000);
        assertEquals(Kind.WAIT,f.next(proactiveTarget(),50100).kind);assertTrue(f.running);assertFalse(f.pending());
    }
    @Test public void pauseSeparatesTheTwoSpecialDisappearanceObservations(){
        MarchFlow f=submittedProactive();BearFlow.Frame busy=proactiveTarget();busy.specialMarch=SpecialMarchState.Visibility.PRESENT;
        assertEquals(Kind.WAIT,f.next(busy,11000).kind);
        assertEquals(Kind.WAIT,f.next(proactiveTarget(),11800).kind);
        f.suspend(12000,false);f.resume(12600);
        assertEquals(Kind.WAIT,f.next(proactiveTarget(),12900).kind);assertFalse(f.pending());
        assertEquals(Kind.WAIT,f.next(proactiveTarget(),13700).kind);assertEquals(Kind.NAVIGATE,f.next(proactiveTarget(),14000).kind);
    }
    @Test public void activeRallyWaitsForSpecialMarchThenItsConfirmedDisappearance(){
        MarchFlow f=submittedProactive();
        assertEquals(MarchFlow.Phase.RALLY_TARGET,f.phase);
        assertEquals(1,f.submitted);assertTrue(f.activeRally);
        BearFlow.Frame nextTarget=bearAt(5,190,1000);
        // Ordinary march counts do not show the active team. A pre-appearance
        // empty frame must not release the just-submitted special march.
        assertEquals(Kind.WAIT,f.next(nextTarget,10200).kind);
        nextTarget.specialMarch=SpecialMarchState.Visibility.PRESENT;
        assertEquals(Kind.WAIT,f.next(nextTarget,10900).kind);
        nextTarget.specialMarch=SpecialMarchState.Visibility.ABSENT;
        assertEquals(Kind.WAIT,f.next(nextTarget,11600).kind);
        assertEquals(Kind.WAIT,f.next(nextTarget,12300).kind);
        assertEquals(Kind.NAVIGATE,f.next(nextTarget,12600).kind);
    }
    @Test public void activeRallyRejectsGenericButtonWithoutBear(){
        MarchFlow f=flow();f.dry=false;f.start(1000);f.startRally(1000,1);
        BearFlow.Frame target=map(5);target.trapCard=true;target.rallyButtonX=300;target.rallyButtonY=600;
        assertEquals(Kind.WAIT,f.next(target,1200).kind);
        assertFalse(f.pending());
    }
    @Test public void activeRallyNeedsVisibleDeployButtonAfterPresetConfirmation(){
        MarchFlow f=proactive(false);openRallyDialog(f);
        assertEquals(Kind.NAVIGATE,f.next(rallyDialog(),3500).kind);f.complete(true,3600);
        assertEquals(Kind.PRESET,f.next(deploy(1),4500).kind);f.complete(true,4600);
        BearFlow.Frame form=deploy(1);form.deploy=false;form.deployX=form.deployY=0;
        assertEquals(Kind.WAIT,f.next(form,5500).kind);assertFalse(f.pending());
        assertEquals(Kind.DEPLOY,f.next(deploy(1),6600).kind);
    }
    @Test public void ambiguousBearCannotBeOverriddenByGenericMarker(){
        MarchFlow f=proactive(false);
        BearFlow.Frame target=proactiveTarget();target.bearAmbiguous=true;target.trapCard=true;
        target.rallyButtonX=320;target.rallyButtonY=610;
        assertEquals(Kind.WAIT,f.next(target,1200).kind);
        assertEquals(Kind.WAIT,f.next(target,1800).kind);assertFalse(f.pending());
    }
    @Test public void parallelRallyHasItsOwnSlotEvenWhenSixFollowSlotsAreFull(){
        openRallyDialog(proactive(true),6);
    }
    @Test public void sameRallyTaskCanResumeButChangedTeamOrModeCannot(){
        MarchFlow f=proactive(true);openRallyDialog(f);
        f.suspend(3000,false);
        // This is the effective follow selection reapplied by BearService.start.
        f.setPresets(PresetOrder.ALL&~(1<<1));
        assertTrue(f.canResumeTask(4000,true,true,2));
        assertFalse(f.canResumeTask(4000,true,true,3));
        assertFalse(f.canResumeTask(4000,true,false,2));
        assertFalse(f.canResumeTask(4000,false,false,2));
        f.resume(4000);assertEquals(MarchFlow.Phase.RALLY_DIALOG,f.phase);
        BearFlow.Frame dialog=new BearFlow.Frame();dialog.rallyStartX=410;dialog.rallyStartY=820;
        assertEquals(Kind.NAVIGATE,f.next(dialog,4100).kind);
    }
    @Test public void parallelModeReservesTeamAndContinuesJoiningAfterRally(){
        MarchFlow f=flow();f.dry=false;f.startParallel(1000,2);
        assertFalse(f.enabled[1]);
        openRallyDialog(f,3);
        BearFlow.Frame dialog=new BearFlow.Frame();dialog.rallyStartX=410;dialog.rallyStartY=820;
        assertEquals(Kind.NAVIGATE,f.next(dialog,3600).kind);f.complete(true,3700);
        BearFlow.Frame form=deploy(1);form.presetX[1]=240;form.presetY[1]=330;
        assertEquals(Kind.PRESET,f.next(form,4600).kind);f.complete(true,4700);
        assertEquals(Kind.DEPLOY,f.next(form,5600).kind);f.complete(true,5700);
        assertEquals(Kind.WAIT,f.next(map(4),6600).kind);
        assertEquals(MarchFlow.Phase.MAP,f.phase);assertEquals(1,f.submitted);
        BearFlow.Frame again=map(4);again.rallyButtonX=320;again.rallyButtonY=610;
        assertEquals(Kind.WAIT,f.next(again,10000).kind);
        BearFlow.Decision follow=f.next(again,10700);
        assertEquals(Kind.NAVIGATE,follow.kind);assertNotEquals(1,f.selectedPreset());
    }
    @Test public void parallelModeNeedsVisibleTargetToLaunch(){
        MarchFlow f=flow();f.dry=false;f.startParallel(1000,2);
        BearFlow.Frame hidden=map(3);hidden.rallyButtonX=320;hidden.rallyButtonY=610;
        assertEquals(Kind.WAIT,f.next(hidden,1200).kind);
        assertEquals(Kind.NAVIGATE,f.next(hidden,1900).kind);assertNotEquals(1,f.selectedPreset());
    }
    @Test public void entryIsNeededOnlyOnAFrameThatMayNavigate(){
        MarchFlow f=flow();
        assertFalse(f.needsMapEntry());
        BearFlow.Frame first=map(1);first.shortcutX=first.allianceX=0;
        assertEquals(Kind.WAIT,f.next(first,1000).kind);
        assertTrue(f.needsMapEntry());
        assertEquals(Kind.NAVIGATE,f.next(map(1),1600).kind);
        f.complete(true,1700);
        assertTrue(f.needsMapEntry());
        assertEquals(Kind.JOIN,f.next(list(),3000).kind);
        f.complete(true,3100);
        assertFalse(f.needsMapEntry());
    }
    @Test public void unexpectedFormationRequiresBothLandmarksAndReturnsWithoutSending(){
        MarchFlow flow=flow();enter(flow,2);
        BearFlow.Frame page=deploy();page.backX=52;page.backY=301;page.formation=false;
        assertEquals(Kind.WAIT,flow.next(page,3000).kind);
        page.formation=true;
        assertEquals(Kind.BACK,flow.next(page,4100).kind);
        flow.complete(true,4200);
        assertEquals(Kind.JOIN,flow.next(list(),5400).kind);
        assertEquals(0,flow.submitted);
    }
    @Test public void leaderOneIsExcludedAfterResumeAndAcrossTheWholeFollowBatch(){
        MarchFlow f=flow();
        f.setPresets(PresetOrder.FIRST_SIX);
        f.startParallel(1000,1);
        enter(f,0);
        f.suspend(1900,false);
        f.setPresets(PresetOrder.followers(PresetOrder.FIRST_SIX,1));
        assertTrue(f.canResumeTask(2100,true,true,1));
        f.resume(2100);
        for(int slot=1;slot<=5;slot++)sendFromList(f,3000+slot*5000L,slot);
        assertEquals(5,f.submitted);
        assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
        f.next(map(0),34000);
        f.next(map(0),35000);
        assertEquals(Kind.NAVIGATE,f.next(map(0),35700).kind);
        assertEquals(1,f.selectedPreset());
    }
    @Test public void activeSpecialAndSixFollowersUseIndependentQuotas(){
        MarchFlow f=flow();f.startParallel(1000,2);
        BearFlow.Frame target=bearAt(0,320,910);
        openRallyDialog(f,0);
        BearFlow.Frame dialog=new BearFlow.Frame();dialog.rallyStartX=410;dialog.rallyStartY=820;
        assertEquals(Kind.NAVIGATE,f.next(dialog,3600).kind);f.complete(true,3700);
        assertEquals(Kind.PRESET,f.next(deploy(1),4600).kind);f.complete(true,4700);
        assertEquals(Kind.DEPLOY,f.next(deploy(1),5600).kind);f.complete(true,5700);
        target.specialMarch=SpecialMarchState.Visibility.PRESENT;
        assertEquals(Kind.WAIT,f.next(target,6600).kind);
        assertTrue(f.needsMapEntry());
        assertEquals(Kind.NAVIGATE,f.next(target,7200).kind);f.complete(true,7300);
        long time=12300;
        for(int preset:new int[]{0,2,3,4,5,6}){sendFromList(f,time,preset);time+=5000;}
        assertEquals(7,f.submitted);assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
        target.marchUsed=6;
        f.next(target,time);f.next(target,time+800);
        assertEquals(Kind.WAIT,f.next(target,time+1600).kind);assertEquals(6,f.queueClockCount());
        // All ordinary followers return while the independent active march remains.
        target.marchUsed=0;f.next(target,time+2400);
        assertEquals(Kind.NAVIGATE,f.next(target,time+3200).kind);
        assertEquals(MarchFlow.Phase.ENTER_LIST,f.phase);assertNotEquals(1,f.selectedPreset());
    }
    @Test public void specialAlreadyPresentOrUnknownDoesNotStartAnotherActiveRally(){
        for(SpecialMarchState.Visibility visibility:new SpecialMarchState.Visibility[]{SpecialMarchState.Visibility.PRESENT,SpecialMarchState.Visibility.UNKNOWN}){
            MarchFlow f=flow();f.startRally(1000,2);
            BearFlow.Frame target=bearAt(0,320,910);target.specialMarch=visibility;
            assertEquals(Kind.WAIT,f.next(target,1200).kind);assertFalse(f.pending());
        }
    }
    @Test public void idleSpecialSlotKeepsLongForecastInterval(){
        MarchFlow f=flow();f.startParallel(1000,2);
        BearFlow.Frame busy=map(6);
        f.next(busy,1000);f.next(busy,1700);
        HuntMarches.Row row=clock(HuntMarches.Type.RALLY,300);
        BearFlow.Frame sample=clocks(6,row,row,row,row,row,row);
        // Special slot is free and no target is visible: no reason to poll every 750 ms.
        assertEquals(8000,f.next(sample,2100).retryMillis);
    }
    @Test public void ordinaryQueueForecastCannotDelaySpecialReturnConfirmation(){
        MarchFlow f=flow();f.startParallel(1000,2);
        BearFlow.Frame busy=map(6);busy.specialMarch=SpecialMarchState.Visibility.PRESENT;
        f.next(busy,1000);f.next(busy,1700);
        HuntMarches.Row row=clock(HuntMarches.Type.RALLY,300);
        BearFlow.Frame sample=clocks(6,row,row,row,row,row,row);sample.specialMarch=SpecialMarchState.Visibility.PRESENT;
        assertEquals(8000,f.next(sample,2100).retryMillis);
        BearFlow.Frame returned=map(6);
        assertEquals(750,f.next(returned,10200).retryMillis);
        returned=bearAt(6,280,930);
        assertEquals(Kind.WAIT,f.next(returned,10950).kind);
        assertEquals(MarchFlow.Phase.RALLY_TARGET,f.phase);
        assertEquals(Kind.WAIT,f.next(returned,11700).kind);
        assertEquals(Kind.NAVIGATE,f.next(returned,12000).kind);
    }
    @Test public void activeRallyDoesNotBypassConflictingPagesOrRejectionDialogs(){
        MarchFlow f=flow();f.startRally(1000,2);
        BearFlow.Frame conflict=map(0);conflict.formation=true;
        assertEquals(Kind.PAUSE,f.next(conflict,1200).kind);assertFalse(f.pending());
        f=flow();f.startRally(1000,2);
        assertEquals(Kind.PAUSE,f.next(overflow(),1200).kind);assertFalse(f.pending());
    }
    @Test public void unknownPopupIsNotDismissed(){MarchFlow f=flow();enter(f,5);f.next(list(),3000);f.complete(true,3100);BearFlow.Frame popup=new BearFlow.Frame();assertEquals(Kind.WAIT,f.next(popup,5000).kind);assertEquals(Kind.PAUSE,f.next(popup,21000).kind);}
    @Test public void uncertainDeployNeverClicksDeployTwice(){MarchFlow f=flow();enter(f,3);f.next(list(),3000);f.complete(true,3100);f.next(deploy(),4400);f.complete(true,4500);f.next(deploy(),5300);f.complete(true,5400);assertEquals(Kind.WAIT,f.next(deploy(),13000).kind);assertEquals(Kind.BACK,f.next(deploy(),14000).kind);assertEquals(1,f.nextPreset);}
    @Test public void recordedFailuresRecoverInOneContinuousSession(){
        MarchFlow f=flow();f.next(hidden(),1000);assertEquals(Kind.NAVIGATE,f.next(hidden(),1600).kind);f.complete(true,1700);
        BearFlow.Frame s=list();s.autoJoin=true;s.rows.clear();s.rows.add(new BearFlow.Row(0,900,700,false,60));s.rows.add(new BearFlow.Row(1,900,1400,true,60));
        assertEquals(1400,f.next(s,3000).y);f.complete(true,3100);
        BearFlow.Frame d=deploy();d.savedPreset[0]=false;assertEquals(Kind.WAIT,f.next(d,4400).kind);
        assertEquals(100,f.next(deploy(),5500).x);f.complete(true,5600);
        assertEquals(Kind.DEPLOY,f.next(deploy(),6400).kind);f.complete(true,6500);
        assertEquals(Kind.NAVIGATE,f.next(overflow(),9800).kind);f.complete(true,9900);
        assertEquals(Kind.WAIT,f.next(overflow(),11000).kind);
        assertEquals(Kind.BACK,f.next(deploy(),12100).kind);f.complete(true,12200);
        assertEquals(Kind.JOIN,f.next(s,13000).kind);f.complete(true,13100);
        assertEquals(100,f.next(deploy(),14400).x);f.complete(true,14500);
        assertEquals(Kind.DEPLOY,f.next(deploy(),15300).kind);f.complete(true,15400);
        assertEquals(Kind.WAIT,f.next(s,16700).kind);assertEquals(MarchFlow.Phase.FIND,f.phase);
        assertEquals(Kind.JOIN,f.next(s,17800).kind);f.complete(true,17900);
        BearFlow.Frame detail=list();detail.rallyList=false;
        assertEquals(Kind.WAIT,f.next(detail,19200).kind);assertEquals(Kind.BACK,f.next(detail,20300).kind);f.complete(true,20400);
        s.rows.add(new BearFlow.Row(2,900,2100,true,60));assertEquals(2100,f.next(s,21700).y);f.complete(true,21800);
        assertEquals(200,f.next(deploy(),23100).x);f.complete(true,23200);
        assertEquals(Kind.DEPLOY,f.next(deploy(1),24000).kind);f.complete(true,24100);
        assertEquals(Kind.WAIT,f.next(s,25400).kind);
        assertTrue(f.running);assertEquals(MarchFlow.Phase.FIND,f.phase);assertEquals(2,f.nextPreset);assertEquals(2,f.submitted);
    }

    @Test public void rejectedLastSlotIsRefundedOnceAndOnlyOnce(){
        MarchFlow f=flow();enter(f,5);f.next(list(),3000);f.complete(true,3100);
        f.next(deploy(),4400);f.complete(true,4500);f.next(deploy(),5300);f.complete(true,5400);
        assertEquals(Kind.NAVIGATE,f.next(overflow(),6700).kind);f.complete(true,6800);
        assertEquals(Kind.WAIT,f.next(overflow(),8100).kind);
        assertEquals(Kind.NAVIGATE,f.next(overflow(),9800).kind);f.complete(true,9900);
        assertEquals(Kind.BACK,f.next(deploy(),11200).kind);f.complete(true,11300);
        sendFromList(f,12600,0);
        assertEquals(1,f.submitted);assertEquals(MarchFlow.Phase.RETURN_MAP,f.phase);
    }
    @Test public void overflowRecoveryUsesFreshGreenButtonAndSkipsGray(){
        MarchFlow f=flow();atVerify(f);f.next(overflow(),6700);f.complete(true,6800);
        assertEquals(Kind.BACK,f.next(deploy(),8100).kind);f.complete(true,8200);
        BearFlow.Frame changed=list();changed.rows.clear();changed.rows.add(new BearFlow.Row(0,900,700,false,60));changed.rows.add(new BearFlow.Row(1,930,1550,true,60));
        BearFlow.Decision join=f.next(changed,9500);assertEquals(Kind.JOIN,join.kind);assertEquals(1550,join.y);assertEquals(930,join.x);
        assertEquals(0,f.nextPreset);assertEquals(0,f.submitted);
    }
    @Test public void dryOverflowNeverDismisses(){MarchFlow f=flow();f.dry=true;assertEquals(Kind.WAIT,f.next(overflow(),3000).kind);assertFalse(f.pending());}
}
