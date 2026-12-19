package cn.local.winterbear;
import org.junit.Test;
import static org.junit.Assert.*;
import static cn.local.winterbear.HuntFlow.*;

public class HuntFlowTest {
    @Test public void switchingFromBearReturnsFromAllianceBeforeStartingHunt(){
        for(Mode mode:Mode.values()){
            HuntFlow flow=new HuntFlow(new Options(mode,8,1,100));flow.start(0);
            Frame f=new Frame();f.page=Page.ALLIANCE;
            assertEquals(Kind.BACK,flow.next(f,1000).kind);flow.complete(true,1000);
            assertEquals(Phase.MAP,flow.phase);assertEquals(0,flow.submitted);assertEquals(0,flow.cansUsed);
        }
    }
    @Test public void switchingClosesOldEnergyWindowWithoutSpendingNewBudget(){
        HuntFlow flow=new HuntFlow(new Options(Mode.GIANT,8,1,100));flow.start(0);
        Frame f=new Frame();f.page=Page.ENERGY;f.point(Kind.CLOSE,900,500);f.stock=100;f.energy=0;
        assertEquals(Kind.BACK,flow.next(f,1000).kind);flow.complete(true,1000);
        assertEquals(Phase.MAP,flow.phase);assertEquals(0,flow.cansUsed);assertEquals(900,f.points[Kind.BACK.ordinal()][0]);
    }
    @Test public void switchingDoesNotKeepClickingAnUnresponsiveBackButton(){
        HuntFlow flow=new HuntFlow(new Options(Mode.GIANT,8,1,0));flow.start(0);
        Frame f=new Frame();f.page=Page.ALLIANCE;
        for(int i=1;i<=6;i++){assertEquals(Kind.BACK,flow.next(f,i*2000).kind);flow.complete(true,i*2000);}
        assertEquals(Kind.STOP,flow.next(f,14000).kind);
    }
    @Test public void huntTargetsUseTheirCapturedDisplayBounds(){
        Frame frame=new Frame();frame.width=1152;frame.height=2376;
        // A bottom search button remains on the captured display even when the
        // assistant's own floating Activity is only 900 pixels tall.
        assertTrue(frame.contains(576,2250));
        assertTrue(frame.contains(1,1));
        assertTrue(frame.contains(1151,2375));
        assertFalse(frame.contains(0,2250));
        assertFalse(frame.contains(576,0));
        assertFalse(frame.contains(1152,2250));
        assertFalse(frame.contains(576,2376));
        assertFalse(frame.contains(-1,200));
    }
    @Test public void unknownFrameDimensionsCannotAuthorizeATarget(){
        Frame frame=new Frame();assertFalse(frame.contains(10,10));
        frame.width=620;assertFalse(frame.contains(310,1200));
        frame.height=1280;assertTrue(frame.contains(310,1200));
    }
    @Test public void equalOptionsResumeTheSameTaskOnlyWhenEverySettingMatches(){
        Options original=new Options(Mode.GIANT,8,2,100,18);
        assertTrue(original.sameTask(new Options(Mode.GIANT,8,2,100,18)));
        assertFalse(original.sameTask(null));
        for(Options changed:new Options[]{new Options(Mode.BEAST,8,2,100,18),new Options(Mode.GIANT,7,2,100,18),
                new Options(Mode.GIANT,8,1,100,18),new Options(Mode.GIANT,8,2,99,18),new Options(Mode.GIANT,8,2,100,16)})
            assertFalse(original.sameTask(changed));
    }
    @Test public void submittedDeployInterruptedBeforeCallbackWaitsForMap(){
        for(Mode mode:Mode.values()){
            HuntFlow flow=create(mode,1,100);toFormation(flow);
            assertEquals(Kind.DEPLOY,see(flow,form()).kind);flow.suspend(now,true);
            now+=60000;flow.resume(now);
            assertEquals(Phase.VERIFY,flow.phase);assertEquals(Kind.WAIT,see(flow,form()).kind);
            see(flow,map(1));assertEquals(1,flow.submitted);assertEquals(1,flow.marches.active());
        }
    }
    @Test public void unsentDeployCanBeRetriedAfterPause(){
        HuntFlow flow=create(Mode.BEAST,1,0);toFormation(flow);
        assertEquals(Kind.DEPLOY,see(flow,form()).kind);flow.suspend(now,false);flow.resume(now);
        assertEquals(Kind.DEPLOY,see(flow,form()).kind);assertEquals(0,flow.submitted);
    }
    @Test public void interruptedPresetIsReselectedBeforeDeploy(){
        HuntFlow flow=create(Mode.BEAST,1,0);toFormation(flow);flow.phase=Phase.FORMATION;
        assertEquals(Kind.PRESET,see(flow,form()).kind);flow.suspend(now,true);flow.resume(now);
        click(flow,form(),Kind.PRESET);assertEquals(Kind.DEPLOY,see(flow,form()).kind);
    }
    @Test public void openAndSearchReconcileTheFreshPageAfterInterruption(){
        for(Mode mode:Mode.values())for(boolean moved:new boolean[]{false,true}){
            HuntFlow flow=create(mode,1,0);see(flow,map(0));
            assertEquals(Kind.OPEN,see(flow,map(0)).kind);flow.suspend(now,true);flow.resume(now);
            if(moved)click(flow,search(mode,flow.options.level),Kind.SEARCH);
            else{assertEquals(Kind.WAIT,see(flow,map(0)).kind);click(flow,map(0),Kind.OPEN);}

            flow=create(mode,1,0);enter(flow,0);
            assertEquals(Kind.SEARCH,see(flow,search(mode,flow.options.level)).kind);flow.suspend(now,true);flow.resume(now);
            if(moved)assertEquals(Kind.TARGET,see(flow,page(mode==Mode.GIANT?Page.GIANT:Page.BEAST,flow.options.level)).kind);
            else assertEquals(Kind.SEARCH,see(flow,search(mode,flow.options.level)).kind);
        }
    }
    @Test public void targetAndRallyReconcileBothOriginalAndDestinationPages(){
        for(Mode mode:Mode.values())for(boolean moved:new boolean[]{false,true}){
            HuntFlow flow=create(mode,1,0);enter(flow,0);click(flow,search(mode,flow.options.level),Kind.SEARCH);
            Frame target=page(mode==Mode.GIANT?Page.GIANT:Page.BEAST,flow.options.level);
            assertEquals(Kind.TARGET,see(flow,target).kind);flow.suspend(now,true);flow.resume(now);
            if(!moved)assertEquals(Kind.TARGET,see(flow,target).kind);
            else if(mode==Mode.GIANT)assertEquals(Kind.LAUNCH,see(flow,page(Page.RALLY,-1)).kind);
            else assertEquals(Kind.PRESET,see(flow,form()).kind);
        }
        for(boolean moved:new boolean[]{false,true}){
            HuntFlow flow=create(Mode.GIANT,1,0);enter(flow,0);click(flow,search(Mode.GIANT,8),Kind.SEARCH);click(flow,page(Page.GIANT,8),Kind.TARGET);
            assertEquals(Kind.LAUNCH,see(flow,page(Page.RALLY,-1)).kind);flow.suspend(now,true);flow.resume(now);
            assertEquals(moved?Kind.PRESET:Kind.LAUNCH,see(flow,moved?form():page(Page.RALLY,-1)).kind);
        }
    }
    @Test public void unsentCanClickReturnsItsReservation(){
        HuntFlow flow=create(Mode.GIANT,1,4);toFormation(flow);click(flow,form(),Kind.DEPLOY);
        assertEquals(Kind.USE,see(flow,energy(4,0)).kind);assertEquals(1,flow.cansUsed);
        flow.suspend(now,false);assertEquals(0,flow.cansUsed);now+=60000;flow.resume(now);
        for(int can=0;can<4;can++)click(flow,energy(4-can,can*10),Kind.USE);
        click(flow,energy(0,40),Kind.CLOSE);assertEquals(4,flow.cansUsed);
    }
    @Test public void uncertainCanClickRetainsReservationAndAcceptsDelayedResult(){
        HuntFlow flow=create(Mode.BEAST,1,4);toFormation(flow);click(flow,form(),Kind.DEPLOY);
        assertEquals(Kind.USE,see(flow,energy(4,0)).kind);flow.suspend(now,true);now+=60000;flow.resume(now);
        assertEquals(Kind.WAIT,see(flow,energy(4,0)).kind);assertEquals(1,flow.cansUsed);
        click(flow,energy(3,10),Kind.USE);assertEquals(2,flow.cansUsed);
    }
    @Test public void interruptedEnergyCloseRetriesWithoutSpendingAnotherBatch(){
        for(boolean dispatched:new boolean[]{false,true})for(boolean closed:new boolean[]{false,true}){
            HuntFlow flow=create(Mode.GIANT,1,100);toFormation(flow);click(flow,form(),Kind.DEPLOY);
            for(int can=0;can<4;can++)click(flow,energy(8-can,can*10),Kind.USE);
            assertEquals(Kind.CLOSE,see(flow,energy(4,40)).kind);flow.suspend(now,dispatched);flow.resume(now);
            if(closed)assertEquals(Kind.DEPLOY,see(flow,form()).kind);
            else{click(flow,energy(4,40),Kind.CLOSE);assertEquals(Kind.DEPLOY,see(flow,form()).kind);}
            assertEquals(4,flow.cansUsed);
        }
    }
    @Test public void longPausedDispatchGetsFreshVerificationTime(){
        HuntFlow flow=create(Mode.BEAST,1,0);toFormation(flow);click(flow,form(),Kind.DEPLOY);
        flow.suspend(now,false);now+=60000;flow.resume(now);
        Frame incomplete=map(1);incomplete.marches=null;
        assertEquals(Kind.WAIT,see(flow,incomplete).kind);assertTrue(flow.running);
        see(flow,map(1));assertEquals(1,flow.submitted);
    }
    @Test public void bothHuntsCycleOnlySelectedPresetsAcrossReturns(){
        for(Mode mode:Mode.values())for(int selection=1;selection<=63;selection++){
            now=1000;
            HuntFlow flow=new HuntFlow(new Options(mode,mode==Mode.GIANT?8:30,6,100,selection));
            flow.start(now);
            int expected=0;
            for(int round=0;round<8;round++){
                while((selection&(1<<expected))==0)expected=(expected+1)%6;
                toFormation(flow);
                Action deploy=see(flow,form());
                assertEquals(Kind.DEPLOY,deploy.kind);assertEquals(expected,deploy.preset);
                flow.complete(true,now);see(flow,map(1));
                assertEquals(round+1,flow.submitted);
                expected=(expected+1)%6;
            }
        }
    }
    @Test public void chosenFormationAndMarchLimitAreIndependent(){
        for(Mode mode:Mode.values()){
            HuntFlow flow=new HuntFlow(new Options(mode,mode==Mode.GIANT?8:30,1,0,1<<5));
            flow.start(now);toFormation(flow);
            Action deploy=see(flow,form());assertEquals(5,deploy.preset);assertEquals(Kind.DEPLOY,deploy.kind);
            flow.complete(true,now);see(flow,map(1));see(flow,map(1));
            assertEquals(Kind.WAIT,see(flow,map(1)).kind);assertEquals(1,flow.marches.active());
            assertEquals(5,flow.nextPreset);
        }
    }
    @Test public void pauseAndStaminaRefillKeepTheChosenFormation(){
        for(Mode mode:Mode.values()){
            HuntFlow flow=new HuntFlow(new Options(mode,mode==Mode.GIANT?8:30,1,4,1<<3));
            flow.start(now);toFormation(flow);flow.stop();flow.resume(now);
            assertEquals(3,flow.nextPreset);click(flow,form(),Kind.DEPLOY);
            for(int can=0;can<4;can++)click(flow,energy(8-can,can*10),Kind.USE);
            click(flow,energy(4,40),Kind.CLOSE);
            Action deploy=see(flow,form());assertEquals(Kind.DEPLOY,deploy.kind);assertEquals(3,deploy.preset);
        }
    }
    @Test public void invalidSelectionCannotStartAHunt(){
        int outside=1<<PresetOrder.COUNT;
        for(Mode mode:Mode.values())for(int selection:new int[]{0,-1,outside,outside+1}){
            assertThrows(IllegalArgumentException.class,()->new Options(mode,8,1,0,selection));
        }
    }
    @Test public void switchingTaskFromAnotherHuntPageReturnsBeforeSending(){
        for(Mode mode:Mode.values())for(Page oldPage:new Page[]{Page.SEARCH,Page.GIANT,Page.BEAST,Page.RALLY,Page.FORMATION}){
            HuntFlow flow=create(mode,1,100);
            assertEquals(Kind.BACK,see(flow,page(oldPage,-1)).kind);
            assertEquals(0,flow.submitted);assertEquals(0,flow.cansUsed);
        }
    }
    long now=1000;
    HuntFlow create(Mode m,int cap,int cans){HuntFlow f=new HuntFlow(new Options(m,m==Mode.GIANT?8:30,cap,cans));f.start(now);return f;}
    Frame map(int n){Frame f=new Frame();f.page=Page.MAP;f.used=n;if(n>=0){f.marches=new HuntMarches.Row[n];for(int i=0;i<n;i++)f.marches[i]=new HuntMarches.Row(i*0x9e3779b97f4a7c15L,3600+i*1800-(int)((now+2000)/1000));}return f;}
    static Frame search(Mode m,int n){Frame f=new Frame();f.width=540;f.height=1200;f.page=Page.SEARCH;f.category=m.ordinal();f.level=n;f.point(Kind.CATEGORY,300,950);return f;}
    int selectedInGame;
    Frame form(){Frame f=new Frame();f.activePreset=selectedInGame;f.page=Page.FORMATION;java.util.Arrays.fill(f.presets,true);
        f.width=1080;f.height=2400;f.point(Kind.BACK,65,308);return f;}
    static Frame page(Page p,int level){Frame f=new Frame();f.page=p;f.level=level;return f;}
    static Frame energy(int stock,int stamina){Frame f=page(Page.ENERGY,-1);f.stock=stock;f.energy=stamina;return f;}
    Action see(HuntFlow f,Frame frame){now+=2000;return f.next(frame,now);}
    void click(HuntFlow f,Frame frame,Kind expected){Action a=see(f,frame);assertEquals(expected,a.kind);f.complete(true,now);if(a.kind==Kind.PRESET)selectedInGame=a.preset;}
    void enter(HuntFlow f,int used){assertEquals(Kind.WAIT,see(f,map(used)).kind);click(f,map(used),Kind.OPEN);}
    void toFormation(HuntFlow f){
        enter(f,0);click(f,search(f.options.mode,f.options.level),Kind.SEARCH);
        click(f,page(f.options.mode==Mode.GIANT?Page.GIANT:Page.BEAST,f.options.level),Kind.TARGET);
        if(f.options.mode==Mode.GIANT)click(f,page(Page.RALLY,-1),Kind.LAUNCH);
        click(f,form(),Kind.PRESET);
    }
    @Test public void giantUsesDefaultRallyThenFirstPreset(){HuntFlow f=create(Mode.GIANT,6,0);toFormation(f);assertEquals(0,f.nextPreset);click(f,form(),Kind.DEPLOY);assertEquals(0,f.submitted);see(f,map(1));assertEquals(1,f.submitted);assertEquals(1,f.nextPreset);}
    @Test public void beastBypassesRallyDialog(){HuntFlow f=create(Mode.BEAST,2,0);toFormation(f);assertEquals(Phase.SEND,f.phase);click(f,form(),Kind.DEPLOY);see(f,map(1));assertEquals(1,f.submitted);}
    @Test public void fourGatheringMarchesDoNotUseActivityQuota(){for(Mode mode:Mode.values()){HuntFlow f=create(mode,1,0);enter(f,4);assertEquals(0,f.marches.active());assertEquals(Phase.SEARCH,f.phase);}}
    Frame map(int n,int capacity){Frame f=map(n);f.capacity=capacity;return f;}
    @Test public void smallerCapacityIsFullAtItsDenominator(){for(Mode mode:Mode.values()){HuntFlow f=create(mode,1,0);see(f,map(5,5));assertEquals(Kind.WAIT,see(f,map(5,5)).kind);assertEquals(Kind.WAIT,see(f,map(4,5)).kind);click(f,map(4,5),Kind.OPEN);}}
    @Test public void fullGameSlotsStillWait(){for(Mode mode:Mode.values()){HuntFlow f=create(mode,1,0);see(f,map(6));assertEquals(Kind.WAIT,see(f,map(6)).kind);assertEquals(Kind.WAIT,see(f,map(5)).kind);click(f,map(5),Kind.OPEN);}}
    @Test public void fullCounterAfterRejectionCanWaitWithoutEveryMarchDetail(){
        for(Mode mode:Mode.values())for(int cap:new int[]{5,6}){
            HuntFlow flow=create(mode,1,20);toFormation(flow);click(flow,form(),Kind.DEPLOY);
            click(flow,overflow(),Kind.DISMISS);click(flow,form(),Kind.BACK);
            assertEquals(Kind.WAIT,see(flow,map(cap,cap)).kind);now+=3000;
            Frame full=map(cap,cap);full.marches=null;
            for(int i=0;i<16;i++){
                Action wait=see(flow,full);
                assertEquals(Kind.WAIT,wait.kind);
                if(i>0)assertTrue(wait.message.contains("等待空位"));
            }
            Frame hidden=map(-1);hidden.marchPanelAbsent=true;
            for(int i=0;i<3;i++)assertEquals(Kind.WAIT,see(flow,hidden).kind);
            Frame partial=map(cap-1,cap);partial.marches=map(cap-2).marches;
            for(int i=0;i<3;i++)assertEquals(Kind.WAIT,see(flow,partial).kind);
            assertEquals(0,flow.submitted);assertEquals(0,flow.nextPreset);assertEquals(0,flow.cansUsed);
            click(flow,map(cap-1,cap),Kind.OPEN);
        }
    }
    @Test public void fullCounterWithUnreadableRowsDoesNotProveDispatch(){
        for(Mode mode:Mode.values()){
            HuntFlow flow=create(mode,1,20);toFormation(flow);click(flow,form(),Kind.DEPLOY);
            Frame full=map(6,6);full.marches=null;
            for(int i=0;i<7;i++)assertEquals(Kind.WAIT,see(flow,full).kind);
            assertEquals(Kind.STOP,see(flow,full).kind);
            assertEquals(0,flow.submitted);assertEquals(0,flow.nextPreset);
        }
    }
    @Test public void ownTaskReturnReopensSearch(){HuntFlow f=create(Mode.BEAST,1,0);toFormation(f);click(f,form(),Kind.DEPLOY);see(f,map(1));assertEquals(1,f.marches.active());see(f,map(1));assertEquals(Kind.WAIT,see(f,map(1)).kind);see(f,map(0));click(f,map(0),Kind.OPEN);assertEquals(0,f.marches.active());}
    Frame typedMap(HuntMarches.Type... types){Frame f=map(types.length);for(int i=0;i<types.length;i++)f.marches[i]=new HuntMarches.Row(0,-1,types[i]);return f;}
    @Test public void bothModesKeepRefillingWithGatherersAndUnchangedTotal(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,100);
            Frame resources=typedMap(HuntMarches.Type.MEAT,HuntMarches.Type.COAL,HuntMarches.Type.IRON,HuntMarches.Type.WOOD);
            see(f,resources);click(f,resources,Kind.OPEN);
            for(int round=0;round<8;round++){
                click(f,search(mode,f.options.level),Kind.SEARCH);
                click(f,page(mode==Mode.GIANT?Page.GIANT:Page.BEAST,f.options.level),Kind.TARGET);
                if(mode==Mode.GIANT)click(f,page(Page.RALLY,-1),Kind.LAUNCH);
                Action preset=see(f,form());assertEquals(Kind.PRESET,preset.kind);assertEquals(round%6,preset.preset);f.complete(true,now);selectedInGame=preset.preset;
                click(f,form(),Kind.DEPLOY);
                Frame launched=typedMap(HuntMarches.Type.MEAT,HuntMarches.Type.COAL,HuntMarches.Type.IRON,HuntMarches.Type.WOOD,HuntMarches.Type.RALLY);
                see(f,launched);assertEquals(round+1,f.submitted);assertEquals(1,f.marches.active());
                // A gatherer vanishes first, then this hunt returns while a new
                // resource march takes its place: both later frames remain 4/6.
                Frame returning=typedMap(HuntMarches.Type.MEAT,HuntMarches.Type.COAL,HuntMarches.Type.IRON,HuntMarches.Type.RETURN);
                see(f,returning);assertEquals(Kind.WAIT,see(f,returning).kind);assertEquals(1,f.marches.active());
                now+=60000;click(f,resources,Kind.OPEN);assertEquals(0,f.marches.active());
            }
        }
    }
    @Test public void unrelatedReturnDoesNotFreeTaskQuota(){HuntFlow f=create(Mode.GIANT,1,0);enter(f,4);click(f,search(Mode.GIANT,8),Kind.SEARCH);click(f,page(Page.GIANT,8),Kind.TARGET);click(f,page(Page.RALLY,-1),Kind.LAUNCH);click(f,form(),Kind.PRESET);click(f,form(),Kind.DEPLOY);see(f,map(5));assertEquals(1,f.marches.active());Frame reduced=map(5);reduced.used=4;reduced.marches=java.util.Arrays.copyOfRange(reduced.marches,1,5);see(f,reduced);assertEquals(Kind.WAIT,see(f,reduced).kind);assertEquals(1,f.marches.active());}
    @Test public void invalidMarchCountNeverAssumesFree(){HuntFlow f=create(Mode.BEAST,6,0);assertEquals(Kind.WAIT,see(f,map(-1)).kind);now+=20000;assertEquals(Kind.STOP,see(f,map(-1)).kind);}
    @Test public void staleFrameCannotClick(){HuntFlow f=create(Mode.BEAST,6,0);Frame a=map(0);a.age=4001;assertEquals(Kind.WAIT,see(f,a).kind);assertEquals(Phase.MAP,f.phase);}
    @Test public void levelAdjustmentsAreObserved(){HuntFlow f=create(Mode.GIANT,1,0);enter(f,0);click(f,search(Mode.GIANT,7),Kind.MORE);click(f,search(Mode.GIANT,8),Kind.SEARCH);}
    @Test public void cannotSearchWrongCategory(){HuntFlow f=create(Mode.GIANT,1,0);enter(f,0);click(f,search(Mode.BEAST,8),Kind.CATEGORY);assertEquals(Phase.SEARCH,f.phase);}
    @Test public void hiddenOrAmbiguousCategoryWaitsWithoutClickingAnotherTab(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,100);enter(f,0);
            Frame unknown=search(mode,8);unknown.category=-1;unknown.point(Kind.CATEGORY,0,0);
            for(int i=0;i<4;i++)assertEquals(Kind.WAIT,see(f,unknown).kind);
            unknown.point(Kind.CATEGORY,420,950);click(f,unknown,Kind.CATEGORY);
            click(f,search(mode,f.options.level),Kind.SEARCH);
            assertEquals(0,f.cansUsed);assertEquals(0,f.submitted);
        }
    }
    @Test public void selectingAnEventNeverAuthorizesSearchEvenIfLevelMatches(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,0);enter(f,0);Frame event=search(mode,f.options.level);event.category=-1;
            click(f,event,Kind.CATEGORY);assertEquals(Phase.SEARCH,f.phase);
            click(f,search(mode,f.options.level),Kind.SEARCH);
        }
    }
    @Test public void stuckLevelPausesInsteadOfClickingForever(){HuntFlow f=create(Mode.BEAST,1,0);enter(f,0);for(int i=0;i<3;i++)click(f,search(Mode.BEAST,29),Kind.MORE);assertEquals(Kind.STOP,see(f,search(Mode.BEAST,29)).kind);}
    @Test public void wrongTargetLevelNeverAttacked(){HuntFlow f=create(Mode.BEAST,1,0);enter(f,0);click(f,search(Mode.BEAST,30),Kind.SEARCH);assertEquals(Kind.STOP,see(f,page(Page.BEAST,29)).kind);}
    @Test public void wrongTargetTypeNeverAttacked(){HuntFlow f=create(Mode.BEAST,1,0);enter(f,0);click(f,search(Mode.BEAST,30),Kind.SEARCH);assertEquals(Kind.WAIT,see(f,page(Page.GIANT,30)).kind);}
    @Test public void unreadableLevelEventuallyPauses(){HuntFlow f=create(Mode.BEAST,1,0);enter(f,0);assertEquals(Kind.WAIT,see(f,search(Mode.BEAST,-1)).kind);now+=20000;assertEquals(Kind.STOP,see(f,search(Mode.BEAST,-1)).kind);}
    @Test public void failedGestureDoesNotAdvance(){HuntFlow f=create(Mode.BEAST,1,0);see(f,map(0));assertEquals(Kind.OPEN,see(f,map(0)).kind);f.complete(false,now);assertFalse(f.running);assertEquals(0,f.submitted);}
    @Test public void bothModesDeployAfterPresetWithoutTroopData(){for(Mode mode:Mode.values()){HuntFlow f=create(mode,1,0);toFormation(f);Action a=see(f,form());assertEquals(Kind.DEPLOY,a.kind);assertEquals(0,a.preset);assertEquals(0,f.submitted);assertEquals(Kind.WAIT,see(f,form()).kind);}}
    private Frame overflow(){
        Frame frame=page(Page.ERROR,-1);
        frame.rejection=Rejection.TROOP_LIMIT;
        frame.width=1080;frame.height=2400;frame.point(Kind.DISMISS,540,1540);
        return frame;
    }
    @Test public void errorBeforeDeployIsStillHandledInBothModes(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,0);toFormation(f);
            click(f,overflow(),Kind.DISMISS);
            assertEquals(Phase.RECOVER,f.phase);assertEquals(0,f.submitted);
        }
    }
    @Test public void giantOverflowWaitsBeforeSecondDismissThenStopsWithoutRepeatedBackTaps(){
        HuntFlow flow=create(Mode.GIANT,1,100);toFormation(flow);click(flow,form(),Kind.DEPLOY);
        click(flow,overflow(),Kind.DISMISS);
        long first=now;
        assertEquals(Kind.WAIT,flow.next(overflow(),now=first+1200).kind);
        Frame slow=overflow();slow.age=1700;
        assertEquals(Kind.WAIT,flow.next(slow,now=first+3100).kind);
        assertEquals(Kind.DISMISS,flow.next(overflow(),now=first+3400).kind);flow.complete(true,now);
        assertEquals(Kind.WAIT,flow.next(overflow(),now=first+6300).kind);
        assertEquals(Kind.STOP,flow.next(overflow(),now=first+8100).kind);
        assertEquals(0,flow.cansUsed);assertEquals(0,flow.submitted);assertEquals(0,flow.nextPreset);
    }
    @Test public void giantOverflowNeverUsesMissingOrOutOfBoundsButtons(){
        HuntFlow f=create(Mode.GIANT,1,0);toFormation(f);
        for(int x:new int[]{0,-5,1080,1500}){
            Frame error=overflow();error.point(Kind.DISMISS,x,1500);
            assertEquals(Kind.WAIT,see(f,error).kind);
        }
        click(f,overflow(),Kind.DISMISS);
    }
    @Test public void giantOverflowMustNotCountTheSameRejectedPresetForever(){
        HuntFlow f=new HuntFlow(new Options(Mode.GIANT,8,2,20,18));f.start(now);
        for(int attempt=0;attempt<2;attempt++){
            toFormation(f);assertEquals(1,selectedInGame);click(f,form(),Kind.DEPLOY);
            click(f,overflow(),Kind.DISMISS);click(f,form(),Kind.BACK);
            assertEquals(attempt==0?Kind.WAIT:Kind.STOP,see(f,map(0)).kind);
            assertEquals(0,f.submitted);assertEquals(1,f.nextPreset);assertEquals(0,f.cansUsed);
            now+=3000;
        }
    }
    @Test public void giantRechecksCapacityAndReusesOnlyTheRejectedPreset(){
        HuntFlow flow=new HuntFlow(new Options(Mode.GIANT,8,2,20,18));flow.start(now);
        toFormation(flow);assertEquals(1,selectedInGame);click(flow,form(),Kind.DEPLOY);
        click(flow,overflow(),Kind.DISMISS);
        Frame beforeClose=form();beforeClose.age=2600;
        assertEquals(Kind.WAIT,see(flow,beforeClose).kind);
        Frame unclear=form();unclear.point(Kind.BACK,0,0);
        assertEquals(Kind.WAIT,see(flow,unclear).kind);
        click(flow,form(),Kind.BACK);
        Frame list=page(Page.ALLIANCE,-1);list.width=1080;list.height=2400;list.point(Kind.BACK,65,308);
        click(flow,list,Kind.BACK);
        assertEquals(Kind.WAIT,see(flow,map(5,5)).kind);
        now+=3000;
        for(int i=0;i<4;i++)assertEquals(Kind.WAIT,see(flow,map(5,5)).kind);
        assertEquals(0,flow.marches.active());assertEquals(0,flow.submitted);assertEquals(1,flow.nextPreset);
        toFormation(flow);assertEquals(1,selectedInGame);
        click(flow,form(),Kind.DEPLOY);see(flow,map(1));
        assertEquals(1,flow.submitted);assertEquals(4,flow.nextPreset);assertEquals(0,flow.cansUsed);
    }
    @Test public void interruptedDismissalUsesFreshPageAndDoesNotRepeatDispatch(){
        for(boolean delivered:new boolean[]{true,false}){
            HuntFlow flow=create(Mode.GIANT,1,20);toFormation(flow);click(flow,form(),Kind.DEPLOY);
            assertEquals(Kind.DISMISS,see(flow,overflow()).kind);
            flow.suspend(now,delivered);flow.resume(now);
            if(delivered)assertEquals(Kind.WAIT,see(flow,overflow()).kind);
            else click(flow,overflow(),Kind.DISMISS);
            click(flow,form(),Kind.BACK);
            see(flow,map(0));assertEquals(0,flow.submitted);assertEquals(0,flow.cansUsed);
            assertEquals(Phase.MAP,flow.phase);
        }
    }
    @Test public void giantTimeoutIsNotACapacityRejection(){
        HuntFlow flow=create(Mode.GIANT,1,20);toFormation(flow);
        Frame late=overflow();late.rejection=Rejection.TOO_LATE;late.point(Kind.DISMISS,305,1500);
        Action cancel=see(flow,late);
        assertEquals(Kind.DISMISS,cancel.kind);assertTrue(cancel.message.contains("取消"));flow.complete(true,now);
        assertEquals(Kind.WAIT,see(flow,map(0)).kind);now+=3000;
        toFormation(flow);click(flow,overflow(),Kind.DISMISS);
        assertEquals(Kind.WAIT,see(flow,map(0)).kind);assertTrue(flow.running);
    }
    @Test public void freshFrameReplacesAnUnsentClickWithoutConsumingAnything(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,4);enter(f,0);
            Frame wrong=search(mode==Mode.GIANT?Mode.BEAST:Mode.GIANT,8);
            for(int i=0;i<3;i++){
                assertEquals(Kind.CATEGORY,see(f,wrong).kind);
                f.discardUnsent(now);
                assertFalse(f.pending());assertTrue(f.running);
            }
            click(f,search(mode,f.options.level),Kind.SEARCH);
            click(f,page(mode==Mode.GIANT?Page.GIANT:Page.BEAST,f.options.level),Kind.TARGET);
            if(mode==Mode.GIANT)click(f,page(Page.RALLY,-1),Kind.LAUNCH);
            click(f,form(),Kind.PRESET);
            assertEquals(Kind.DEPLOY,see(f,form()).kind);f.discardUnsent(now);
            assertEquals(0,f.submitted);assertEquals(Phase.SEND,f.phase);
            click(f,form(),Kind.DEPLOY);
            assertEquals(Kind.USE,see(f,energy(4,0)).kind);f.discardUnsent(now);
            assertEquals(0,f.cansUsed);
            click(f,energy(4,0),Kind.USE);
            assertEquals(1,f.cansUsed);
        }
    }
    @Test public void repeatedLateTargetsBackOffWithoutChargingOrAdvancing(){
        for(Mode mode:Mode.values()){
            HuntFlow flow=create(mode,1,20);
            Frame late=overflow();late.rejection=Rejection.TOO_LATE;late.point(Kind.DISMISS,305,1500);
            for(int n=1;n<=2;n++){
                toFormation(flow);
                assertTrue(flow.nextScanDelay(now)<500);
                click(flow,form(),Kind.DEPLOY);
                assertTrue(flow.nextScanDelay(now)<=500);
                click(flow,late,Kind.DISMISS);
                assertTrue(flow.nextScanDelay(now)<500);
                // A second tap on one sticky dialog is still one rejection.
                assertEquals(Kind.WAIT,see(flow,late).kind);
                click(flow,late,Kind.DISMISS);
                click(flow,form(),Kind.BACK);
                assertEquals(Kind.WAIT,see(flow,map(0)).kind);
                assertEquals(Phase.MAP,flow.phase);
                assertEquals(n==1?2540L:8040L,flow.nextScanDelay(now));
                assertEquals(0,flow.cansUsed);assertEquals(0,flow.submitted);assertEquals(0,flow.nextPreset);
                now+=flow.nextScanDelay(now);
            }
            toFormation(flow);click(flow,form(),Kind.DEPLOY);
            see(flow,map(1));assertEquals(1,flow.submitted);assertEquals(1,flow.nextPreset);
        }
    }
    @Test public void rejectionKeepsConfirmedCanBudgetAndDoesNotSpendOnRecovery(){
        HuntFlow flow=create(Mode.GIANT,1,4);toFormation(flow);click(flow,form(),Kind.DEPLOY);
        for(int i=0;i<4;i++)click(flow,energy(8-i,10*i),Kind.USE);
        click(flow,energy(4,40),Kind.CLOSE);
        click(flow,overflow(),Kind.DISMISS);click(flow,form(),Kind.BACK);
        see(flow,map(0));now+=3000;toFormation(flow);click(flow,form(),Kind.DEPLOY);
        assertEquals(Kind.STOP,see(flow,energy(4,0)).kind);
        assertEquals(4,flow.cansUsed);assertEquals(0,flow.submitted);
    }
    @Test public void unknownOrChangedDialogDoesNotAuthorizeAnotherConfirmation(){
        HuntFlow flow=create(Mode.GIANT,1,20);toFormation(flow);
        Frame unknown=overflow();unknown.rejection=null;
        assertEquals(Kind.WAIT,see(flow,unknown).kind);
        click(flow,overflow(),Kind.DISMISS);
        Frame changed=overflow();changed.rejection=Rejection.TOO_LATE;
        assertEquals(Kind.STOP,see(flow,changed).kind);
    }
    @Test public void confirmedEmptyAfterDeployRetriesOnceWithoutChargingOrAdvancing(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,4);
            for(int attempt=0;attempt<2;attempt++){
                toFormation(f);click(f,form(),Kind.DEPLOY);
                assertEquals(Kind.WAIT,see(f,map(0)).kind);assertEquals(Kind.WAIT,see(f,map(0)).kind);
                assertEquals(attempt==0?Kind.WAIT:Kind.STOP,see(f,map(0)).kind);
                assertEquals(0,f.submitted);assertEquals(0,f.cansUsed);assertEquals(0,f.nextPreset);
                if(attempt==0)assertEquals(Phase.MAP,f.phase);
            }
        }
    }
    @Test public void verificationRequiresFreshCapturesAndAcceptsLateDispatch(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,4);toFormation(f);click(f,form(),Kind.DEPLOY);
            Frame previousCapture=map(1);previousCapture.age=2000;
            assertEquals(Kind.WAIT,see(f,previousCapture).kind);assertEquals(0,f.submitted);
            Frame empty=map(0);see(f,empty);empty.age=2000;see(f,empty);assertEquals(Phase.VERIFY,f.phase);
            Frame incomplete=map(0);incomplete.marches=null;see(f,incomplete);assertEquals(Phase.VERIFY,f.phase);
            see(f,map(0));see(f,map(0));assertEquals(Phase.MAP,f.phase);
            see(f,map(1));assertEquals(Kind.WAIT,see(f,map(1)).kind);assertEquals(1,f.submitted);
            assertEquals(1,f.marches.active());assertEquals(1,f.nextPreset);assertEquals(0,f.cansUsed);
        }
    }
    @Test public void unreadableDrawerIsClosedAndCannotBecomeAnEmptyHiddenMap(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,0);toFormation(f);click(f,form(),Kind.DEPLOY);
            Frame folded=map(-1);folded.width=540;folded.height=1200;folded.point(Kind.SHOW_QUEUE,9,596);
            assertEquals(Kind.WAIT,see(f,folded).kind);click(f,folded,Kind.SHOW_QUEUE);
            Frame partial=map(-1);partial.width=540;partial.height=1200;partial.queueDrawer=true;partial.point(Kind.HIDE_QUEUE,349,595);
            click(f,partial,Kind.HIDE_QUEUE);folded.marchPanelAbsent=true;
            for(int i=0;i<6;i++)assertEquals(Kind.WAIT,see(f,folded).kind);
            assertEquals(Phase.VERIFY,f.phase);assertEquals(0,f.submitted);
            see(f,map(1));assertEquals(1,f.submitted);
        }
    }
    @Test public void allTwelveWrapWithConfirmedDispatchesWhenExplicitlySelected(){
        HuntFlow f=new HuntFlow(new Options(Mode.BEAST,30,6,0,PresetOrder.ALL));
        f.start(now);
        for(int i=0;i<13;i++){
            toFormation(f);click(f,form(),Kind.DEPLOY);see(f,map(1));
            assertEquals((i+1)%12,f.nextPreset);
        }
    }
    @Test public void cansDisabledNeverUse(){HuntFlow f=create(Mode.GIANT,1,0);toFormation(f);click(f,form(),Kind.DEPLOY);assertEquals(Kind.STOP,see(f,energy(232,15)).kind);assertEquals(0,f.cansUsed);}
    @Test public void fourCansRequireFourAcknowledgements(){HuntFlow f=create(Mode.GIANT,1,100);toFormation(f);click(f,form(),Kind.DEPLOY);for(int i=0;i<4;i++)click(f,energy(232-i,15+i*10),Kind.USE);click(f,energy(228,55),Kind.CLOSE);assertEquals(4,f.cansUsed);assertEquals(Phase.SEND,f.phase);click(f,form(),Kind.DEPLOY);}
    @Test public void failedEnergyCloseCannotStartAnotherBatch(){HuntFlow f=create(Mode.GIANT,1,100);toFormation(f);click(f,form(),Kind.DEPLOY);for(int i=0;i<4;i++)click(f,energy(232-i,15+i*10),Kind.USE);click(f,energy(228,55),Kind.CLOSE);assertEquals(Kind.WAIT,see(f,energy(228,55)).kind);f.stop();f.resume(now);assertEquals(Kind.WAIT,see(f,energy(228,55)).kind);now+=11000;assertEquals(Kind.STOP,see(f,energy(228,55)).kind);assertEquals(4,f.cansUsed);}
    @Test public void lastTwoCansStopAt100(){HuntFlow f=create(Mode.BEAST,1,100);f.cansUsed=98;toFormation(f);click(f,form(),Kind.DEPLOY);click(f,energy(2,0),Kind.USE);click(f,energy(1,10),Kind.USE);click(f,energy(0,20),Kind.CLOSE);click(f,form(),Kind.DEPLOY);assertEquals(Kind.STOP,see(f,energy(200,0)).kind);assertEquals(100,f.cansUsed);}
    @Test public void stockBelowFourStopsWithoutPartialUse(){HuntFlow f=create(Mode.GIANT,1,100);toFormation(f);click(f,form(),Kind.DEPLOY);assertEquals(Kind.STOP,see(f,energy(3,15)).kind);assertEquals(0,f.cansUsed);}
    @Test public void unknownInventoryNeverUses(){HuntFlow f=create(Mode.BEAST,1,100);toFormation(f);click(f,form(),Kind.DEPLOY);assertEquals(Kind.WAIT,see(f,energy(-1,15)).kind);assertEquals(0,f.cansUsed);}
    @Test public void noRepeatedUseWhenResultUnchanged(){HuntFlow f=create(Mode.GIANT,1,100);toFormation(f);click(f,form(),Kind.DEPLOY);click(f,energy(232,15),Kind.USE);assertEquals(Kind.WAIT,see(f,energy(232,15)).kind);now+=11000;assertEquals(Kind.STOP,see(f,energy(232,15)).kind);assertEquals(1,f.cansUsed);}
    @Test public void pauseResumePreservesCanBudgetAndPendingResult(){HuntFlow f=create(Mode.GIANT,1,100);toFormation(f);click(f,form(),Kind.DEPLOY);click(f,energy(232,15),Kind.USE);f.stop();f.resume(now);assertEquals(Kind.WAIT,see(f,energy(232,15)).kind);assertEquals(1,f.cansUsed);click(f,energy(231,25),Kind.USE);assertEquals(2,f.cansUsed);}
    @Test public void newSessionResetsBudget(){HuntFlow f=create(Mode.GIANT,1,100);f.cansUsed=98;f.stop();assertEquals(0,create(Mode.GIANT,1,100).cansUsed);}
    @Test public void unexpectedEnergyPopupCannotConsume(){
        HuntFlow f=create(Mode.GIANT,1,100);assertEquals(Kind.BACK,see(f,energy(232,15)).kind);assertEquals(0,f.cansUsed);
        HuntFlow selecting=create(Mode.GIANT,1,100);enter(selecting,0);
        assertEquals(Kind.STOP,see(selecting,energy(232,15)).kind);assertEquals(0,selecting.cansUsed);
    }
    @Test public void knownErrorReturnsMapWithoutClaimingSuccess(){HuntFlow f=create(Mode.GIANT,1,100);toFormation(f);click(f,form(),Kind.DEPLOY);click(f,overflow(),Kind.DISMISS);click(f,form(),Kind.BACK);see(f,map(0));assertEquals(0,f.submitted);assertEquals(0,f.nextPreset);}
    @Test public void bothModesContinueBeyondPreviousDurationLimits(){
        for(Mode mode:Mode.values())for(int minutes:new int[]{61,241,2880})for(int cans:new int[]{0,100}){
            HuntFlow f=create(mode,1,cans);now+=minutes*60000L;enter(f,0);assertTrue(f.running);
        }
    }
    @Test public void bothModesCanUseAll100CansAfterMoreThanAnHour(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,100);long started=now;toFormation(f);click(f,form(),Kind.DEPLOY);
            for(int batch=0;batch<25;batch++){
                now+=4*60000L; // Simulated travel/combat consumes the previous batch's stamina.
                for(int can=0;can<4;can++)click(f,energy(200-f.cansUsed,can*10),Kind.USE);
                click(f,energy(200-f.cansUsed,40),Kind.CLOSE);
                assertEquals((batch+1)*4,f.cansUsed);click(f,form(),Kind.DEPLOY);
            }
            assertTrue(now-started>60*60000L);assertTrue(f.running);assertEquals(100,f.cansUsed);
            assertEquals(Kind.STOP,see(f,energy(100,0)).kind);assertEquals(100,f.cansUsed);
        }
    }
    @Test public void longPausePreservesRemainingAllowance(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,100);f.cansUsed=98;f.stop();now+=8*60*60000L;f.resume(now);
            toFormation(f);click(f,form(),Kind.DEPLOY);
            click(f,energy(2,0),Kind.USE);click(f,energy(1,10),Kind.USE);click(f,energy(0,20),Kind.CLOSE);
            assertEquals(100,f.cansUsed);click(f,form(),Kind.DEPLOY);
            assertEquals(Kind.STOP,see(f,energy(200,0)).kind);
        }
    }
    @Test public void longSessionStillStopsForAnUnrecognizedPage(){
        for(Mode mode:Mode.values()){
            HuntFlow f=create(mode,1,100);now+=2*60*60000L;
            assertEquals(Kind.WAIT,see(f,page(Page.UNKNOWN,-1)).kind);now+=20000;
            assertEquals(Kind.STOP,see(f,page(Page.UNKNOWN,-1)).kind);
        }
    }
}
