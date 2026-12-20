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
        return read(sec,phase,maskTitle?1:0);
    }
    private Frame read(String sec,Phase phase,int mask){
        return read(sec,phase,mask,0);
    }
    private Frame read(String sec,Phase phase,int mask,int inset){
        Bitmap src=BitmapFactory.decodeFile(frames.resolve("f"+sec+".png").toString());
        if(src==null)throw new IllegalArgumentException("Missing frame "+sec);
        if(mask>0){
            // Add progressively more obstruction to a 432x960 test input.
            var g=src.image.createGraphics();
            g.setColor(new Color(8,47,85));
            int top=sec.equals("15")||sec.equals("20")?56:108;
            g.fillRect(54,top,87,29);
            if(mask>=2)g.fillRect(42,top+48,80,33);
            if(mask>=3)g.fillRect(0,top-8,46,44);
            g.dispose();
        }
        Bitmap b=Bitmap.createScaledBitmap(src,config.width(),config.height()-inset,true);
        if(inset>0){
            var screen=new java.awt.image.BufferedImage(config.width(),config.height(),java.awt.image.BufferedImage.TYPE_INT_RGB);
            var g=screen.createGraphics();
            g.drawImage(b.image,0,inset,null);g.dispose();
            b.recycle();b=new Bitmap(screen);
        }
        try{
            matcher.frame(b);
            boolean inspectEntry=flow.needsMapEntry()||(inset>0&&phase==Phase.MAP);
            return matcher.observe(phase,null,flow.queueClockCount(),inspectEntry?Matcher.Scan.FULL:Matcher.Scan.NO_ENTRY);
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
    private void verifyLayout(int inset){
        start(true);
        String size=config.width()+"x"+config.height()+" +"+inset;
        Frame list=read("514",Phase.ENTER_LIST,0,inset);
        require(list.rallyList&&list.rows.size()==3,"Missing rally "+size);
        int[] expected={142,212,222};
        for(int i=0;i<expected.length;i++)
            require(list.rows.get(i).secondsLeft==expected[i],"Wrong timer "+i+" at "+size);
        Frame grey=read("155",Phase.FIND,0,inset);
        require(grey.rallyList&&grey.rows.isEmpty(),"Grey plus selected "+size);
        if(inset>0){
            Frame before=read("511",Phase.MAP,0,inset);
            Frame after=read("512",Phase.MAP,0,inset);
            require(before.shortcutX==0&&after.shortcutX>0,"Covered shortcut "+size);
            Frame leader=read("205",Phase.RALLY_FORMATION,0,inset);
            require(leader.formation&&leader.deploy&&leader.activePreset==0,"Active team "+size);
            Frame back=read("520",Phase.RETURN_MAP,0,inset);
            require(back.rallyList&&back.backX>0&&back.rows.isEmpty(),"Post-dispatch return "+size);
        }
        Frame follower=read("516",Phase.SEND,0,inset);
        require(follower.formation&&follower.deploy&&follower.activePreset==1,"Follow team "+size);
        require(follower.travelSeconds==14,"Follow time "+size+" got "+follower.travelSeconds);
        System.out.println("Layout passed "+size);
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
        for(String sec:new String[]{"15","98","116","155","183","514","581","601","650"}){
            Frame confirm=read(sec,Phase.VERIFY,2);
            require(confirm.rallyList&&confirm.backX>0&&confirm.rows.isEmpty(),"Lost covered list at "+sec);
        }
        for(String sec:new String[]{"98","514"}){
            Frame obscured=read(sec,Phase.VERIFY,3);
            require(!obscured.rallyList&&obscured.backX==0&&obscured.rows.isEmpty(),"Missing arrow ignored at "+sec);
        }
        Frame clocks=read("514",Phase.ENTER_LIST,2);
        require(clocks.rows.size()==3&&clocks.rows.get(0).secondsLeft==142&&clocks.rows.get(1).secondsLeft==212
                &&clocks.rows.get(2).secondsLeft==222,"Compressed clocks from 08:34");
        Frame grey=read("155",Phase.FIND,2);
        require(grey.rallyCards&&grey.rows.isEmpty(),"Grey button should not allow a join");
        for(String sec:new String[]{"330","537","545","546"}){
            Frame map=read(sec,Phase.MAP,false);
            require(map.map&&map.marchUsed==(sec.equals("330")?4:6)&&map.marchCapacity==6,"Counter at "+sec);
        }
        for(String sec:new String[]{"572","573","574"}){
            Frame hidden=read(sec,Phase.MAP,false);
            require(!hidden.marchHidden&&hidden.marchUsed<0&&hidden.shortcutX==0,"Card covering march count at "+sec);
        }
    }
    private void replay(){
        start(true);
        step("194",1000,Kind.WAIT);
        step("195",2000,Kind.NAVIGATE);
        require(frame.mapBearProbe&&frame.bearSize>0&&!frame.bearAmbiguous,"Unconfirmed bear on second map");
        step("196",3000,Kind.WAIT);
        step("196h",3500,Kind.WAIT);
        step("200",7000,Kind.JOIN);
        step("202",9000,Kind.NAVIGATE);
        step("203",10000,Kind.PRESET);
        step("205",12000,Kind.DEPLOY);
        step("206",13000,Kind.WAIT);
        require(frame.specialMarch==SpecialMarchState.Visibility.PRESENT&&!flow.enabled[0],"Leader must stay reserved");
        step("209",16000,Kind.NAVIGATE);
        step("210",17000,Kind.WAIT); // same map, never tap the shortcut twice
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
        for(int width:new int[]{432,540,576,600,640,720,900,960,1080,1152,1344}){
            int height=width==1080?2340:Math.round(width*960f/432);
            Config layout=new Config(Path.of(args[1]),Path.of(args[2]),width,height);
            try(Matcher m=new Matcher(layout,new CounterOcr())){
                new BearSessionReplayCheck(Path.of(args[3]),layout,m).verifyLayout(width==1080?136:0);
            }
        }
    }
}
