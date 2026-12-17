package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.awt.Color;
import java.nio.file.Path;
import org.opencv.core.Core;
import static cn.local.winterbear.BearFlow.*;
import static cn.local.winterbear.MarchFlow.Phase;

/** Replay externally supplied video frames with simulated completed gestures. No device taps. */
public final class BearSessionReplayCheck {
    private final Path frames;
    private final Config config;
    private final Matcher matcher;
    private MarchFlow flow;
    private Frame frame;

    private BearSessionReplayCheck(Path frames,Config config,Matcher matcher){
        this.frames=frames;this.config=config;this.matcher=matcher;
    }
    private void start(boolean leader){
        config.active=leader;
        flow=new MarchFlow();
        flow.dry=false;
        flow.setPresets(127);
        flow.nextPreset=1;
        for(int i=0;i<6;i++){
            flow.presetX[i]=config.p.getInt("presetX"+i,0);
            flow.presetY[i]=config.p.getInt("presetY"+i,0);
        }
        if(leader)flow.startParallel(1000,1);
        else flow.start(1000);
    }
    private Frame read(String sec,Phase phase,boolean maskTitle){
        Bitmap src=BitmapFactory.decodeFile(frames.resolve("f"+sec+".png").toString());
        if(src==null)throw new IllegalArgumentException("Missing frame "+sec);
        if(maskTitle){
            // Obscure only the title in a 432x960 test input, leaving the tab, arrow and rows.
            var g=src.image.createGraphics();
            g.setColor(new Color(8,47,85));
            g.fillRect(54,(sec.equals("15")||sec.equals("20"))?56:108,87,29);
            g.dispose();
        }
        Bitmap b=Bitmap.createScaledBitmap(src,config.width(),config.height(),true);
        try{
            matcher.frame(b);
            return matcher.observe(phase,null,flow.queueClockCount(),flow.needsMapEntry()?Matcher.Scan.FULL:Matcher.Scan.NO_ENTRY);
        }finally{
            b.recycle();src.recycle();
        }
    }
    private void step(String sec,int now,Kind expected){
        Phase before=flow.phase;
        frame=read(sec,before,sec.equals("98"));
        Decision decision=flow.next(frame,now);
        if(flow.pending())flow.complete(true,now+70);
        System.out.printf("%s %s -> %s %d,%d %s [%s] %d/%d %s%n",sec,before,decision.kind,decision.x,decision.y,flow.phase,
                decision.message,frame.marchUsed,frame.marchCapacity,frame.specialMarch);
        require(flow.running && expected==decision.kind,"Unexpected decision at "+sec+", expected "+expected);
    }
    private static void require(boolean condition,String message){
        if(!condition)throw new AssertionError(message);
    }
    private void verifyLists(){
        for(String sec:new String[]{"15","20","105","155","520","670"}){
            for(Phase phase:new Phase[]{Phase.ENTER_LIST,Phase.VERIFY,Phase.RALLY_VERIFY,Phase.RETURN_MAP}){
                Frame f=read(sec,phase,true);
                require(f.header&&f.rallyList&&f.backX>0&&f.backY>0,sec+" missing list in "+phase);
                if(phase!=Phase.ENTER_LIST)require(f.rows.isEmpty(),sec+" scanned rows on the verification frame");
            }
        }
        for(String sec:new String[]{"15","20"}){
            Frame f=read(sec,Phase.ENTER_LIST,false);
            int first=sec.equals("15")?257:252;
            require(f.rows.size()==3&&f.rows.get(0).secondsLeft==first&&f.rows.get(1).secondsLeft==first+1
                    &&f.rows.get(2).secondsLeft==first+1,"Unexpected timer at "+sec);
        }
        Frame overview=read("260",Phase.MAP,false);
        require(!overview.map&&!overview.rallyList,"Overview cannot authorize navigation");
    }
    private void replay(){
        start(true);
        step("194",1000,Kind.WAIT);
        step("195",2000,Kind.WAIT);
        step("196",3000,Kind.WAIT);
        step("196h",3500,Kind.NAVIGATE);
        step("200",7000,Kind.JOIN);
        step("202",9000,Kind.NAVIGATE);
        step("203",10000,Kind.PRESET);
        step("205",12000,Kind.DEPLOY);
        step("206",13000,Kind.WAIT);
        require(frame.specialMarch==SpecialMarchState.Visibility.PRESENT&&!flow.enabled[0],"Leader must stay reserved");
        step("209",16000,Kind.WAIT);
        step("210",17000,Kind.NAVIGATE);
        step("220",18000,Kind.JOIN);
        require(flow.selectedPreset()==1,"Must follow with team 2 while team 1 leads");
        start(false);
        step("92",1000,Kind.WAIT);
        step("93",2000,Kind.NAVIGATE);
        step("95",3000,Kind.JOIN);
        step("96",4000,Kind.PRESET);
        step("96h",4800,Kind.DEPLOY);
        step("98",6000,Kind.WAIT);
        require(flow.phase==Phase.FIND&&frame.rows.isEmpty(),"Dispatch should return to the list without joining");
        step("105",13000,Kind.JOIN);
        require(flow.selectedPreset()==2,"Move on to team 3");
        // Splice an independent obstruction sequence onto the open join attempt.
        step("233",14000,Kind.WAIT);
        require(frame.rallyBanner&&flow.phase==Phase.RETURN_MAP,"Discard remaining capacity after banner");
        step("520",15000,Kind.BACK);
        step("524",16000,Kind.WAIT);
        step("525",17000,Kind.WAIT);
        step("526",18000,Kind.WAIT);
        require(flow.phase==Phase.MAP&&frame.marchUsed==6,"Full queue must not open the list");
        verifyLists();
        System.out.println("Bear session replay passed");
    }
    public static void main(String[] args)throws Exception{
        System.load(args[0]);
        Core.setNumThreads(1);
        Config c=new Config(Path.of(args[1]),Path.of(args[2]),1080,2400);
        try(Matcher m=new Matcher(c,new CounterOcr())){
            new BearSessionReplayCheck(Path.of(args[3]),c,m).replay();
        }
    }
}
