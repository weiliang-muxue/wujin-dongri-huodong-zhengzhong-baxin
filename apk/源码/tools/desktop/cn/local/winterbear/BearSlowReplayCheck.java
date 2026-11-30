package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.awt.Color;
import java.nio.file.*;
import static cn.local.winterbear.MarchFlow.Phase;
import static cn.local.winterbear.BearFlow.Kind;

/** Replay different real images across a simulated delayed result and a five-minute return. */
public final class BearSlowReplayCheck {
    private static Bitmap read(Path image,boolean mask){
        Bitmap bitmap=BitmapFactory.decodeFile(image.toString());
        if(mask){var g=bitmap.image.createGraphics();g.setColor(Color.BLACK);g.fillRect(420,180,bitmap.getWidth()-420,305);g.dispose();}
        return bitmap;
    }
    private static BearFlow.Frame observe(Matcher matcher,Bitmap image,Phase phase,BearFlow.Frame hint){
        matcher.frame(image);return matcher.observe(phase,hint);
    }
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        System.load(args[0]);org.opencv.core.Core.setNumThreads(1);
        Path assets=Path.of(args[1]),layout=Path.of(args[2]),input=Path.of(args[3]),fixtures=Path.of(args[4]);
        Bitmap first=read(input.resolve("b33e44063a680a2ed21f5331f6ae9d95.jpg"),true);
        Bitmap later=read(input.resolve("bbe16df1965b84e0e0e986b54260659e.jpg"),true);
        Bitmap xiaomi=read(input.resolve("b838f1d7160bacfede3edadd55c0b487.jpg"),true);
        Bitmap huawei=read(fixtures.resolve("huawei-map.png"),false);
        try{
            try(Matcher matcher=new Matcher(new Config(assets,layout,huawei.getWidth(),huawei.getHeight()),new CounterOcr(p->Files.newInputStream(assets.resolve(p))))){
                BearFlow.Frame full=observe(matcher,huawei,Phase.MAP,null);
                require(full.map && full.marchUsed==6 && full.shortcutX==0 && full.allianceX==0,"Full map should only poll capacity");
            }
            try(Matcher matcher=new Matcher(new Config(assets,layout,xiaomi.getWidth(),xiaomi.getHeight()),new CounterOcr(p->Files.newInputStream(assets.resolve(p))))){
                Bitmap triple=read(Path.of(args[5]),false);
                try{
                    matcher.frame(triple);BearFlow.Frame queues=matcher.observe(Phase.MAP,null,3);
                    int[] times={6,32,76};
                    require(queues.queueClockSample && queues.queueRows!=null && queues.queueRows.length==3,"Three actual bear marches missing");
                    for(int i=0;i<3;i++)require(queues.queueRows[i].type==HuntMarches.Type.RALLY && queues.queueRows[i].seconds==times[i],"Wrong bear queue "+i+" clock="+queues.queueRows[i].seconds);
                    System.out.println("BEAR QUEUE CLOCK three concurrent rallies: 6/32/76 seconds");
                }finally{triple.recycle();}
                String[] samples={"xiaomi-rally","xiaomi-returning","xiaomi-returned"};
                int[] used={5,4,4},returns={66,31,-1},rallies={143,-1,-1};
                HuntMarches owned=new HuntMarches();
                long[] captureTimes={0,101000,145000};int[] expectedOwner={1<<4,1<<3,0};
                for(int i=0;i<samples.length;i++){
                    Bitmap bitmap=read(fixtures.resolve(samples[i]+".jpg"),false);
                    try{
                        matcher.frame(bitmap);BearFlow.Frame clock=matcher.observe(Phase.MAP,null,used[i]);
                        require(clock.queueClockSample && clock.queueRows!=null && clock.queueRows.length==used[i],"Queue rows missing "+samples[i]+" used="+clock.marchUsed);
                        int returning=-1,rally=-1;
                        for(HuntMarches.Row row:clock.queueRows){
                            if(row.type==HuntMarches.Type.RETURN)returning=row.seconds;
                            if(row.type==HuntMarches.Type.RALLY)rally=row.seconds;
                        }
                        require(returning==returns[i] && rally==rallies[i],samples[i]+" return="+returning+" rally="+rally);
                        boolean tracked=i==0?owned.locateRally(clock.queueRows,0,143000)
                                :owned.observe(clock.queueRows,captureTimes[i],false);
                        require(tracked && owned.possibleRows()==expectedOwner[i],"Wrong owner after row change in "+samples[i]);
                        require(clock.shortcutX==0 && clock.allianceX==0,"Clock sample can only schedule a check");
                        System.out.println("BEAR QUEUE CLOCK "+samples[i]+" return="+returning+" rally="+rally);
                    }finally{bitmap.recycle();}
                }
                MarchFlow flow=new MarchFlow();flow.dry=false;flow.setPresets(1);flow.presetX[0]=120;flow.presetY[0]=350;flow.start(0);
                BearFlow.Frame occupied=new BearFlow.Frame();occupied.map=true;occupied.marchUsed=6;
                for(long t=1000;t<300000;t+=5000)require(flow.next(occupied,t).kind==Kind.WAIT && flow.running,"Left full map prematurely");
                BearFlow.Frame free=observe(matcher,xiaomi,Phase.MAP,occupied);
                require(free.map && free.marchUsed==1 && (free.shortcutX>0||free.allianceX>0),"Xiaomi returned slot or entrance missing");
                free.ageMillis=5100;require(flow.next(free,310000).kind==Kind.WAIT && !flow.pending(),"Stale free slot generated a tap");
                BearFlow.Frame current=observe(matcher,xiaomi,Phase.MAP,free);
                require(flow.next(current,311000).kind==Kind.WAIT,"Need a second fresh count");
                require(flow.next(observe(matcher,xiaomi,Phase.MAP,null),312000).kind==Kind.NAVIGATE,"Navigation did not resume");
                flow.complete(true,312100);
                BearFlow.Frame stale=observe(matcher,first,flow.phase,null);
                require(stale.rallyList && stale.rows.get(0).secondsLeft==17,"Initial 17s rally missing");
                stale.ageMillis=5000;require(flow.next(stale,318000).kind==Kind.WAIT && flow.running && !flow.pending(),"Stale list was actionable");
                BearFlow.Frame fresh=observe(matcher,later,flow.phase,stale);
                require(fresh.rows.size()>=3 && fresh.rows.get(0).secondsLeft==128 && fresh.rows.get(1).secondsLeft==129 && fresh.rows.get(2).secondsLeft==130,"Did not re-read three current timers");
                require(flow.next(fresh,319000).kind==Kind.JOIN,"No join on fresh list");
                BearFlow.Frame verify=observe(matcher,later,Phase.VERIFY,stale);
                require(verify.header && verify.rallyList && verify.rows.isEmpty(),"Verification ran row matching");
                BearFlow.Frame changed=observe(matcher,xiaomi,Phase.FIND,stale);
                require(changed.map && changed.rows.isEmpty() && !changed.rallyList,"Old rows survived a page change");
            }
        }finally{first.recycle();later.recycle();xiaomi.recycle();huawei.recycle();}
        System.out.println("BEAR SLOW REPLAY PASS: Huawei full, Xiaomi vacancy, simulated five minutes, stale map and list discarded, new 128/129/130s timers, one JOIN decision");
    }
}
