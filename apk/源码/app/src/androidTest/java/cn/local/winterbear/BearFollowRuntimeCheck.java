package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import java.io.File;
import java.util.function.Consumer;
import static cn.local.winterbear.BearFlow.*;

/** Real Android Bitmap, templates and counter reader. No accessibility or game input. */
final class BearFollowRuntimeCheck {
    private final Config config;
    private final File fixtures;
    private final Consumer<String> report;

    private BearFollowRuntimeCheck(Config config, File fixtures, Consumer<String> report) {
        this.config=config;this.fixtures=fixtures;this.report=report;
    }
    private static void check(boolean valid,String reason){
        if(!valid)throw new AssertionError(reason);
    }
    static void run(Config config,File fixtures,Consumer<String> report){
        config.p.edit().putBoolean("dry",false).putBoolean("activeRally",true).apply();
        new BearFollowRuntimeCheck(config,fixtures,report).replay();
    }
    private Frame read(Matcher matcher,int second,MarchFlow.Phase phase,Matcher.Scan scan){
        return read(matcher,Integer.toString(second),phase,scan);
    }
    private Frame read(Matcher matcher,String label,MarchFlow.Phase phase,Matcher.Scan scan){
        Bitmap src=BitmapFactory.decodeFile(new File(fixtures,"f"+label+".png").getAbsolutePath());
        check(src!=null,"Missing frame "+label);
        Bitmap image=Bitmap.createScaledBitmap(src,config.width(),config.height(),true);
        try{
            long start=SystemClock.elapsedRealtime();
            matcher.frame(image);
            Frame f=matcher.observe(phase,null,-1,scan);
            StringBuilder clocks=new StringBuilder();
            for(Row row:f.rows)clocks.append(' ').append(row.secondsLeft);
            report.accept(label+" "+phase+" "+(SystemClock.elapsedRealtime()-start)+" ms, march="+f.marchUsed+
                    " list="+f.rallyList+" clocks="+clocks+" deploy="+f.deploy+" flag="+(1+f.activePreset)
                    +" travel="+f.travelSeconds+" at="+f.deployX+","+f.deployY);
            return f;
        }finally{image.recycle();if(src!=image)src.recycle();}
    }
    private MarchFlow configuredFlow(int mask,int next){
        MarchFlow flow=new MarchFlow();
        flow.dry=false;flow.setPresets(mask);flow.nextPreset=next;
        for(int i=0;i<Config.SLOTS;i++){
            flow.presetX[i]=config.p.getInt("presetX"+i,0);
            flow.presetY[i]=config.p.getInt("presetY"+i,0);
        }
        return flow;
    }
    private void replay(){
        MarchFlow flow=configuredFlow(127,1);
        flow.startParallel(1000,1);
        int[] seconds={511,512,514,515,516,520,521,524,525,526};
        Kind[] expected={Kind.WAIT,Kind.NAVIGATE,Kind.JOIN,Kind.PRESET,Kind.DEPLOY,
                Kind.WAIT,Kind.BACK,Kind.WAIT,Kind.WAIT,Kind.WAIT};
        try(Matcher matcher=new Matcher(config)){
            matcher.recoverToMap(true);
            for(int i=0;i<seconds.length;i++){
                int sec=seconds[i];
                Frame frame=read(matcher,sec,flow.phase,flow.needsMapEntry()?Matcher.Scan.FULL:Matcher.Scan.NO_ENTRY);
                long now=1000L*(sec-510);
                Decision d=flow.next(frame,now);
                report.accept(sec+" "+d.kind+" "+d.message);
                check(d.kind==expected[i]&&flow.running,"Unexpected action at "+sec+" expected "+expected[i]);
                if(sec==514){
                    check(flow.selectedPreset()==1&&d.x>900&&d.y<1000,"Wrong first eligible rally");
                    check(frame.rows.size()==3&&frame.rows.get(0).secondsLeft==142&&
                            frame.rows.get(1).secondsLeft==212&&frame.rows.get(2).secondsLeft==222,"Incomplete timers");
                }
                if(sec==516)check(frame.activePreset==1&&d.y>2100&&frame.travelSeconds==14,"Wrong deploy, team or travel time");
                if(sec==520)check(frame.rows.isEmpty()&&flow.submitted==1,"Unexpected second send");
                if(sec==526)check(frame.marchUsed==6&&flow.queueClockCount()==6,"Full queue missed");
                if(flow.pending())flow.complete(true,now+70);
            }
            for(int sec:new int[]{15,98,116,220,338,398,520,585,601,649}){
                Frame f=read(matcher,sec,MarchFlow.Phase.VERIFY,Matcher.Scan.NO_ENTRY);
                check(f.rallyList&&f.backX>0&&f.rows.isEmpty(),"Lost verification at "+sec);
            }
            check(read(matcher,233,MarchFlow.Phase.FIND,Matcher.Scan.NO_ENTRY).rallyBanner,"Missed full banner");
            check(read(matcher,155,MarchFlow.Phase.FIND,Matcher.Scan.NO_ENTRY).rows.isEmpty(),"Grey plus accepted");
            for(int sec:new int[]{330,545,546}){
                Frame f=read(matcher,sec,MarchFlow.Phase.MAP,Matcher.Scan.FULL);
                check(f.map&&f.marchUsed==(sec==330?4:6)&&f.marchCapacity==6,"Counter failed at "+sec);
                if(sec!=330)check(f.shortcutX==0&&f.allianceX==0,"Opened full queue");
            }
            for(int sec:new int[]{572,573,574}){
                Frame card=read(matcher,sec,MarchFlow.Phase.RALLY_CARD,Matcher.Scan.NO_ENTRY);
                check(card.trapCard&&card.rallyButtonX>0,"Missed bear card at "+sec);
                Frame map=read(matcher,sec,MarchFlow.Phase.MAP,Matcher.Scan.FULL);
                check(!map.marchHidden&&map.marchUsed<0&&map.shortcutX==0&&map.allianceX==0,"Covered counter treated as vacancy");
            }
            for(int[] sample:new int[][]{{215,3,16},{334,4,14},{395,5,11},{434,6,11},{457,7,11},{516,2,14},{583,3,14}}){
                int sec=sample[0],team=sample[1];
                Frame form=read(matcher,sec,MarchFlow.Phase.SEND,Matcher.Scan.NO_ENTRY);
                check(form.formation&&form.deploy&&form.activePreset==team-1,"Team mismatch at "+sec);
                check(form.travelSeconds==sample[2],"Travel time mismatch at "+sec);
                if(sec==516)verifyDeparture(form);
            }
            verifyActiveRally(matcher);
            verifyContinuousFollowing(matcher);
        }
    }
    private void verifyDeparture(Frame form){
        // The recorded second team needs 14 s. Simulate a 3 s join and
        // preset change. 19 s leaves the margin exactly, 18 s must return.
        for(int remaining:new int[]{18,19}){
            MarchFlow f=MarchFlowTest.flow();f.nextPreset=1;MarchFlowTest.enter(f,5);
            check(f.next(MarchFlowTest.timed(remaining),3000).kind==Kind.JOIN,"Join "+remaining);
            f.complete(true,3100);
            check(f.next(MarchFlowTest.deploy(0),4200).kind==Kind.PRESET,"Select "+remaining);
            f.complete(true,4300);
            Decision d=f.next(form,6000);
            if(remaining==18){
                check(d.kind==Kind.WAIT&&f.phase==MarchFlow.Phase.RETURN_LIST&&f.nextPreset==1
                        &&f.submitted==0&&!f.pending(),"Sent a late march or consumed its preset");
            }else check(d.kind==Kind.DEPLOY&&f.pendingInTime(6000)&&!f.pendingInTime(6001),"Wrong send deadline");
            report.accept("f516 remaining="+remaining+" travel="+form.travelSeconds+" "+d.kind+" "+d.message);
        }
    }
    private void verifyActiveRally(Matcher matcher){
        config.saveTeams(127,1,true);
        MarchFlow flow=configuredFlow(PresetOrder.followers(config.presetSelection(),config.rallyTeam()),
                config.p.getInt("nextPreset",0));
        flow.startParallel(1000,config.rallyTeam());
        String[] frames={"194","195","196","196h","200","202","203","205","206","209","210","220"};
        long[] times={1000,2000,3000,3500,7000,9000,10000,12000,13000,16000,17000,18000};
        Kind[] expected={Kind.WAIT,Kind.NAVIGATE,Kind.WAIT,Kind.WAIT,Kind.JOIN,Kind.NAVIGATE,
                Kind.PRESET,Kind.DEPLOY,Kind.WAIT,Kind.NAVIGATE,Kind.WAIT,Kind.JOIN};
        for(int i=0;i<frames.length;i++){
            Frame f=read(matcher,frames[i],flow.phase,flow.needsMapEntry()?Matcher.Scan.FULL:Matcher.Scan.NO_ENTRY);
            Decision d=flow.next(f,times[i]);
            report.accept(frames[i]+" "+d.kind+" "+d.message);
            check(d.kind==expected[i]&&flow.running&&!flow.enabled[0],"Active rally step "+frames[i]);
            if(i==1)check(f.mapBearProbe&&f.bearSize>0&&!f.bearAmbiguous&&d.x==f.bearX&&d.y==f.bearY,"Wrong bear");
            if(i==4)check(f.trapCard&&d.x==f.rallyButtonX,"Wrong card");
            if(i==7)check(f.activePreset==0,"Wrong active team");
            if(i==11)check(flow.submitted==1&&flow.selectedPreset()==1,"Leader reused after dispatch");
            if(flow.pending())flow.complete(true,times[i]+70);
        }
    }
    private void verifyContinuousFollowing(Matcher matcher){
        config.saveTeams(PresetOrder.FIRST_SIX,0,false);
        MarchFlow flow=configuredFlow(config.presetSelection(),1);
        flow.start(1000);
        String[] seconds={"92","93","95","96","96h","98","105"};
        long[] times={1000,2000,4000,5000,5800,7000,14000};
        Kind[] expected={Kind.WAIT,Kind.NAVIGATE,Kind.JOIN,Kind.PRESET,Kind.DEPLOY,Kind.WAIT,Kind.JOIN};
        for(int i=0;i<seconds.length;i++){
            Frame f=read(matcher,seconds[i],flow.phase,flow.needsMapEntry()?Matcher.Scan.FULL:Matcher.Scan.NO_ENTRY);
            Decision d=flow.next(f,times[i]);
            report.accept(seconds[i]+" "+d.kind+" "+d.message);
            check(d.kind==expected[i]&&flow.running,"Unexpected follow action at step "+i);
            if(i==4)check(f.travelSeconds==10,"Stale travel time after changing team");
            if(i==6)check(flow.submitted==1&&flow.selectedPreset()==2,"Did not continue to team 3");
            if(flow.pending())flow.complete(true,times[i]+70);
        }
    }
}
