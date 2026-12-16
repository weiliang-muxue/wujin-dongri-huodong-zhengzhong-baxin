package cn.local.winterbear;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;
import static cn.local.winterbear.BearFlow.*;
import static cn.local.winterbear.MarchFlowTest.*;

public class RallyRouteTest {
    private static Frame centre(int used,String coord){
        Frame page=map(used);
        page.screenWidth=1080;page.screenHeight=2400;page.worldMapChrome=true;
        page.mapCentre=coord;
        return page;
    }

    @Test public void coordinateIsNotAClockAMarchFractionOrPartOfALongerNumber(){
        assertEquals("582,704",RallyRoute.parse("#3770 (582, 704)").toString());
        assertEquals("582,704",RallyRoute.parse("X：582 Y：704").toString());
        assertEquals("582,704",RallyRoute.parse("（582，704）").toString());
        for(String s:new String[]{"3/6","00:05:07","15820,704","582,70401","582,704 (581,704)","X:582","1,234,567"})
            assertNull(s,RallyRoute.parse(s));
    }

    @Test public void calibratedRouteConvergesOnRotatedAndScaledGrids(){
        for(int width:new int[]{576,1080,1152,1440})
            for(int sign:new int[]{-1,1})for(int scale:new int[]{6,9,12}){
                RallyRoute route=new RallyRoute();
                RallyRoute.Coord goal=RallyRoute.parse("582,704");
                double x=579,y=697;
                boolean reached=false;
                for(int move=0;move<20;move++){
                    RallyRoute.Coord here=new RallyRoute.Coord((int)Math.round(x),(int)Math.round(y));
                    long t=move*1700;
                    assertEquals(RallyRoute.Action.READ,route.next(here,goal,width,t));
                    RallyRoute.Action action=route.next(here,goal,width,t+500);
                    if(action==RallyRoute.Action.OPEN){
                        assertTrue(here.same(goal));reached=true;break;
                    }
                    assertEquals(RallyRoute.Action.PAN,action);
                    assertTrue(Math.hypot(route.dx(),route.dy())<=width*.47);
                    x+=scale*(sign*route.dx()+2.*route.dy())/width;
                    y+=scale*(-sign*route.dx()+2.*route.dy())/width;
                    route.moved();
                }
                assertTrue("width "+width+" sign "+sign+" scale "+scale,reached);
            }
    }

    @Test public void repeatedOrUnconfirmedCoordinatesCannotOpenCard(){
        RallyRoute r=new RallyRoute();
        RallyRoute.Coord goal=RallyRoute.parse("582,704");
        assertEquals(RallyRoute.Action.READ,r.next(goal,goal,1080,100));
        assertEquals(RallyRoute.Action.READ,r.next(goal,goal,1080,100));
        assertEquals(RallyRoute.Action.READ,r.next(null,goal,1080,500));
        assertEquals(RallyRoute.Action.READ,r.next(goal,goal,1080,1200));
        assertEquals(RallyRoute.Action.READ,r.next(goal,goal,1080,9200));
        assertEquals(RallyRoute.Action.OPEN,r.next(goal,goal,1080,9700));
    }

    private static MarchFlow atTrap(){
        MarchFlow m=flow();
        m.setPresets(127);m.startParallel(1000,"582,704",1);
        Frame map=centre(6,"#3770 (582,704)");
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
    @Test public void cardMustIdentifyATrapAndCannotOverrideOtherCoordinates(){
        Frame notTrap=new Frame();
        RallyWords.card(Arrays.asList(new RallyWords.Line("巨兽",300,400),
                new RallyWords.Line("集结",400,930)),notTrap);
        assertEquals(Kind.WAIT,atTrap().next(notTrap,4000).kind);
        assertEquals(Kind.PAUSE,atTrap().next(card("583,704"),4000).kind);
        assertEquals(Kind.JOIN,atTrap().next(card(""),4000).kind);
        assertEquals(Kind.PAUSE,atTrap().next(card(""),12000).kind);
        Frame duplicate=new Frame();
        RallyWords.card(Arrays.asList(new RallyWords.Line("狩猎陷阱",400,500),
                new RallyWords.Line("集结",200,800),new RallyWords.Line("集结",700,800)),duplicate);
        assertFalse(duplicate.trapCard);
        RallyWords.dialog(Arrays.asList(new RallyWords.Line("发起集结",500,1600)),duplicate);
        assertEquals(0,duplicate.rallyStartX);
    }

    @Test public void noMapReadInParallelHandsControlBackToFollowers(){
        MarchFlow m=flow();m.startParallel(1000,"582,704",1);
        Frame map=centre(2,"");
        m.next(map,1100);m.next(map,1800);m.next(map,2800);
        assertEquals(Kind.WAIT,m.next(map,8500).kind);
        assertEquals(MarchFlow.Phase.MAP,m.phase);
        m.next(map,9400);
        assertEquals(Kind.NAVIGATE,m.next(map,10100).kind);
        assertEquals(1,m.selectedPreset());
    }
    @Test public void seventhCanFollowWithoutASavedTapPoint(){
        MarchFlow m=flow();m.setPresets(127);m.startParallel(1000,"582,704",1);
        m.presetX[6]=m.presetY[6]=0;m.nextPreset=6;
        Frame map=centre(2,"579,697");map.specialMarch=SpecialMarchState.Visibility.PRESENT;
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
        MarchFlow m=flow();m.setPresets(127);m.startParallel(1000,"582,704",1);
        m.presetX[6]=m.presetY[6]=0;
        Frame here=centre(0,"582,704");
        m.next(here,1100);m.next(here,1800);m.next(here,2400);
        assertEquals(Kind.NAVIGATE,m.next(here,3000).kind);m.complete(true,3100);
        assertEquals(Kind.JOIN,m.next(card("582,704"),4000).kind);m.complete(true,4100);
        assertEquals(Kind.NAVIGATE,m.next(rallyDialog(),5000).kind);m.complete(true,5100);
        assertEquals(Kind.PRESET,m.next(deploy(0),6000).kind);m.complete(true,6100);
        assertEquals(0,m.selectedPreset());
        assertEquals(Kind.DEPLOY,m.next(deploy(0),7000).kind);m.complete(true,7100);
        here.specialMarch=SpecialMarchState.Visibility.PRESENT;
        assertEquals(Kind.WAIT,m.next(here,8000).kind);
        assertEquals(Kind.WAIT,m.next(here,11100).kind);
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
    @Test public void noMotionEventuallyYieldsToFollowingAndNeverTapsAtRandom(){
        MarchFlow m=flow();m.startParallel(1000,"582,704",1);
        Frame map=centre(2,"579,697");
        m.next(map,1100);m.next(map,1800);
        for(int i=0;i<3;i++){
            long t=2700+2000*i;
            assertEquals(Kind.WAIT,m.next(map,t).kind);
            Decision d=m.next(map,t+400);
            if(i<2){
                assertEquals(Kind.PAN,d.kind);m.complete(true,t+1000);
                assertEquals(Kind.WAIT,m.next(map,t+1600).kind); // gesture still settling
            }
            else assertEquals(Kind.WAIT,d.kind);
        }
        assertEquals(MarchFlow.Phase.MAP,m.phase);
    }
}
