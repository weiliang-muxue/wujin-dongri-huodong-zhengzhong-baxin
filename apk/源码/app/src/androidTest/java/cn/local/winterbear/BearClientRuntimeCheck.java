package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import cn.local.bullseye.FloatingGuard;
import cn.local.bullseye.FloatingGuard.Box;
import java.io.File;
import java.util.function.Consumer;
import static cn.local.winterbear.BearFlow.*;
import static cn.local.winterbear.MarchFlow.Phase;

/**
 * Optional offline 1080x2400 replay. Supply private, unscaled PNGs in
 * files/runtime-regression/clients. f60_7.png means 60.7 seconds.
 * No footage in the APK, no game input. Time for decisions is simulated.
 */
final class BearClientRuntimeCheck {
    private final Config config;
    private final File fixtures;
    private final Consumer<String> report;
    private final Paint mask=new Paint();
    private MarchFlow flow;
    private long now;
    private boolean fits;
    private Box panel;
    private BearClientRuntimeCheck(Config config,File fixtures,Consumer<String> report){
        this.config=config;this.fixtures=fixtures;this.report=report;mask.setColor(Color.BLACK);
    }
    static void run(Config config,File fixtures,Consumer<String> report){
        new BearClientRuntimeCheck(config,fixtures,report).replay();
    }
    private static void check(boolean valid,String message){
        if(!valid)throw new AssertionError(message);
    }
    private Matcher start(boolean active,int nextTeam){
        config.p.edit().putBoolean("activeRally",active).putBoolean("rallyParallel",active)
                .putBoolean("dry",false).putInt("rallyTeam",1).apply();
        flow=new MarchFlow();flow.dry=false;flow.setPresets(active?127:63);
        flow.nextPreset=nextTeam-1;
        for(int i=0;i<Config.SLOTS;i++){
            flow.presetX[i]=config.p.getInt("presetX"+i,0);
            flow.presetY[i]=config.p.getInt("presetY"+i,0);
        }
        now=1000;fits=false;panel=new Box(464,125,1080,335);
        if(active)flow.startParallel(now,1);else flow.start(now);
        Matcher matcher=new Matcher(config);matcher.recoverToMap(true);return matcher;
    }
    private Frame read(Matcher m,String time,Phase phase,Matcher.Scan scan,boolean oldMask){
        return read(m,time,phase,scan,oldMask,flow.queueClockCount());
    }
    private Frame read(Matcher m,String time,Phase phase,Matcher.Scan scan,boolean oldMask,int clockCount){
        File file=new File(fixtures,"f"+time.replace('.','_')+".png");
        BitmapFactory.Options options=new BitmapFactory.Options();options.inMutable=true;
        Bitmap b=BitmapFactory.decodeFile(file.getAbsolutePath(),options);
        check(b!=null&&b.getWidth()==1080&&b.getHeight()==2400,"Missing full resolution frame "+time);
        try{
            boolean move=!oldMask&&!fits&&BearOverlayGuard.choosingTeam(phase);
            panel=FloatingGuard.place(panel,new Box(0,125,1080,2350),BearOverlayGuard.areas(1080,2400,move),22);
            check(panel!=null,"Panel failed to fit at "+time);
            Box hidden=panel.padded(22);
            new Canvas(b).drawRect(hidden.left,hidden.top,hidden.right,hidden.bottom,mask);
            long start=SystemClock.elapsedRealtime();
            m.frame(b);
            Frame f=m.observe(phase,null,clockCount,scan);
            long duration=SystemClock.elapsedRealtime()-start;
            if(f.formation&&f.deploy&&!oldMask)
                fits=BearOverlayGuard.fitsAboveFlags(f.screenWidth,f.presetY[0],f.presetY[1]);
            report.accept(time+" "+phase+" "+duration+" ms, used="+f.marchUsed+" hidden="+f.marchHidden+
                    " special="+f.specialMarch+" flag="+(1+f.activePreset)+" travel="+f.travelSeconds);
            return f;
        }finally{b.recycle();}
    }
    private Frame step(Matcher m,String time,Kind expected){
        Frame f=read(m,time,flow.phase,Matcher.scanFor(flow,now+1100),false);
        now+=1100;
        Decision d=flow.next(f,now);
        check(d.kind==expected&&flow.running,time+" expected "+expected+" got "+d.kind+" "+d.message);
        if(flow.pending())flow.complete(true,now+70);
        return f;
    }
    private void replay(){
        // Special is independent of ordinary x/N, including the connection check.
        try(Matcher m=start(false,1)){
            m.recoverToMap(false);
            for(String time:new String[]{"7","367","413","414"}){
                Frame f=read(m,time,Phase.MAP,Matcher.Scan.MAP_CHECK,false);
                check(f.map&&f.marchHidden&&f.marchUsed<0&&f.shortcutX==0,"Connection failed at "+time);
            }
            for(int first:new int[]{20,429})for(int offset=0;offset<3;offset++){
                String time=Integer.toString(first+offset);
                Frame f=read(m,time,Phase.MAP,Matcher.Scan.NO_ENTRY,false,1);
                check(f.queueClockSample&&f.queueRows!=null&&f.queueRows.length==1&&f.queueRows[0].seconds==9-offset,
                        "Special march contaminated the ordinary timer at "+time);
            }
            Frame five=read(m,"1629",Phase.MAP,Matcher.Scan.NO_ENTRY,false,5);
            check(five.queueRows!=null&&five.queueRows.length==5&&five.queueRows[0].seconds==4
                    &&five.queueRows[4].seconds==6,"Lost five ordinary clocks");
            Frame six=read(m,"80",Phase.MAP,Matcher.Scan.NO_ENTRY,false,6);
            int[] expected={218,219,219,221,235,2};
            check(six.marchUsed==6&&six.queueRows!=null&&six.queueRows.length==6,"Lost full queue");
            for(int i=0;i<expected.length;i++)check(six.queueRows[i].seconds==expected[i],"Clock mismatch at row "+i);
        }
        for(String[] pair:new String[][]{{"0","1"},{"7","8"},{"20","21"},{"367","368"},{"413","414"},{"1629","1630"}}){
            try(Matcher m=start(false,1)){
                Frame first=step(m,pair[0],Kind.WAIT);
                Frame second=step(m,pair[1],Kind.NAVIGATE);
                check(first.map&&second.map&&second.shortcutX>0&&flow.selectedPreset()==0,"No follow at "+pair[0]);
                if(pair[0].equals("20"))check(second.marchUsed==1,"Lost 1/6");
                else if(pair[0].equals("1629"))check(second.marchUsed==5,"Lost 5/6");
                else check(second.marchHidden&&second.marchUsed<0,"Invented an ordinary reading");
            }
        }
        for(boolean active:new boolean[]{false,true})try(Matcher m=start(active,1)){
            check(step(m,"78",Kind.WAIT).marchUsed==6,"Full count lost");
            step(m,"80",Kind.WAIT);
            check(flow.queueClockCount()==6&&!flow.pending(),"Acted on full ordinary marches");
        }
        try(Matcher m=start(true,1)){
            step(m,"0",Kind.WAIT);step(m,"1",Kind.NAVIGATE);
            step(m,"1.2",Kind.WAIT);step(m,"1.6",Kind.WAIT);
            step(m,"2.5",Kind.JOIN);
            check(step(m,"2.5",Kind.WAIT).rallySwitchPending&&flow.phase==Phase.RALLY_DIALOG,"Old card was reused");
            step(m,"3.5",Kind.NAVIGATE);
            check(step(m,"3.5",Kind.WAIT).rallySwitchPending&&flow.phase==Phase.RALLY_FORMATION,"Old dialog was reused");
            step(m,"4",Kind.PRESET);step(m,"4.5",Kind.DEPLOY);
            Frame receipt=step(m,"5.5",Kind.WAIT);
            check(receipt.marchHidden&&receipt.specialMarch==SpecialMarchState.Visibility.PRESENT,"Special row lost");
            step(m,"7",Kind.NAVIGATE);
            check(flow.selectedPreset()==1&&!flow.enabled[0],"Leader reused");
            Frame first=step(m,"17",Kind.JOIN);
            check(first.rows.size()==3&&Math.abs(first.rows.get(0).y-709)<20,"Opening rows");
            step(m,"23",Kind.PRESET);step(m,"24",Kind.DEPLOY);
            Frame second=step(m,"25",Kind.JOIN);
            check(second.rows.size()==2&&Math.abs(second.rows.get(0).y-1320)<20,"First grey + reused");
            step(m,"26.1",Kind.PRESET);step(m,"27.3",Kind.DEPLOY);
            Frame third=step(m,"28",Kind.JOIN);
            check(third.rows.size()==1&&Math.abs(third.rows.get(0).y-1931)<20,"Second grey + reused");
            step(m,"30",Kind.PRESET);
            Frame fourth=step(m,"31",Kind.DEPLOY);
            check(fourth.activePreset==3&&fourth.travelSeconds==14&&flow.selectedPreset()==3,"Fourth preset not verified");
        }
        try(Matcher m=start(true,1)){
            flow.phase=Phase.RETURN_MAP;
            check(step(m,"703.5",Kind.WAIT).mapBearProbe,"No bear probe on return");
            Frame next=step(m,"704",Kind.NAVIGATE);
            check(next.bearSize>0&&next.marchUsed==6&&flow.phase==Phase.RALLY_CARD,"Missed clear bear while full");
        }
        try(Matcher m=start(true,1)){
            m.recoverToMap(false);
            for(String time:new String[]{"693","695","708","732.5","1081.5","1442"}){
                Frame f=read(m,time,Phase.MAP,Matcher.Scan.NO_ENTRY,false);
                check(f.bearSize==0,"Obscured target at "+time);
                if(time.equals("732.5")||time.equals("1081.5")||time.equals("1442"))
                    check(!f.map&&!f.mapBearProbe&&!f.marchHidden&&f.marchUsed<0,"Card was treated as empty map at "+time);
            }
        }
        try(Matcher m=start(true,4)){
            step(m,"413",Kind.WAIT);step(m,"414",Kind.NAVIGATE);
            step(m,"432.5",Kind.JOIN);step(m,"433",Kind.PRESET);
            Frame fourth=step(m,"434",Kind.DEPLOY);
            check(fourth.activePreset==3&&fourth.travelSeconds==12&&fits,"Mini program strip");
            step(m,"435",Kind.JOIN);
            check(flow.selectedPreset()==4,"Mini program missed next preset");
            step(m,"433",Kind.PRESET);step(m,"436.5",Kind.DEPLOY);
            step(m,"435",Kind.WAIT);
            check(flow.submitted==2&&flow.phase==Phase.FIND&&!flow.pending(),"Same row repeated during transition");
            step(m,"435",Kind.JOIN);
            check(flow.selectedPreset()==5,"Same row did not get a fresh check");
        }
        try(Matcher m=start(false,4)){
            m.recoverToMap(false);
            Frame old=read(m,"31",Phase.SEND,Matcher.Scan.NO_ENTRY,true);
            check(old.activePreset!=3,"Expected old mask to hide selected flag");
            for(String time:new String[]{"31","52.5","73","331","60.7","61","436.5","439","443"}){
                Frame f=read(m,time,Phase.SEND,Matcher.Scan.NO_ENTRY,false);
                int team=time.equals("443")?7:time.equals("439")?6:
                        time.equals("61")||time.equals("436.5")?5:4;
                check(f.activePreset+1==team&&f.travelSeconds>0,"Wrong selected flag at "+time);
                if(time.equals("60.7")||time.equals("61"))
                    for(int i=0;i<7;i++)check(f.savedPreset[i],"Missing exposed flag "+(i+1));
            }
        }
        try(Matcher m=start(false,4)){
            Frame page=step(m,"345",Kind.BACK);
            check(page.navigationBack&&page.backX>0&&page.backY>0,"Formation recovery");
        }
        try(Matcher m=start(false,6)){
            step(m,"1299",Kind.WAIT);step(m,"1300",Kind.NAVIGATE);
            Frame list=step(m,"1301",Kind.JOIN);
            check(list.rows.get(0).secondsLeft==11,"Short rally not read");
            step(m,"1302",Kind.WAIT);
            check(flow.phase==Phase.RETURN_LIST,"Less than 10 seconds remaining");
            step(m,"1302.8",Kind.BACK);step(m,"1304",Kind.JOIN);
            check(flow.submitted==0&&flow.selectedPreset()==5,"Skipped row consumed a preset");
        }
        try(Matcher m=start(false,6)){
            step(m,"1629",Kind.WAIT);step(m,"1630",Kind.NAVIGATE);
            step(m,"1631.5",Kind.JOIN);step(m,"1632",Kind.PRESET);step(m,"1632.5",Kind.DEPLOY);
            Frame error=step(m,"1633.5",Kind.NAVIGATE);
            check(error.troopOverflow&&flow.phase==Phase.DISMISS_OVERFLOW,"Troop limit dialog");
            step(m,"1634.5",Kind.BACK);step(m,"1635.5",Kind.JOIN);
            check(flow.submitted==0&&flow.selectedPreset()==5,"Overflow consumed a slot or changed team");
            step(m,"1636.5",Kind.PRESET);step(m,"1637.5",Kind.DEPLOY);step(m,"1638.5",Kind.WAIT);
            check(flow.submitted==1,"Missing confirmed follow after overflow");
        }
    }
}
