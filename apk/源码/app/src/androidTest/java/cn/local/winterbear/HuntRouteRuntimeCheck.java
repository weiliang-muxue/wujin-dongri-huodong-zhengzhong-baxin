package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import java.io.File;
import java.io.InputStream;
import java.util.function.Consumer;
import static cn.local.winterbear.HuntFlow.*;

/** Offline integration test. Draw the search controls with the shipped art,
 * read the actual pixels (including OCR), then use recorded formation frames. */
final class HuntRouteRuntimeCheck {
    private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static void sprite(Config config,Canvas c,String name,int x,int y)throws Exception{
        try(InputStream in=config.openAsset("hunt/"+name+".png")){
            Bitmap b=BitmapFactory.decodeStream(in);
            try{c.drawBitmap(b,x-b.getWidth()/2,y-b.getHeight()/2,null);}
            finally{b.recycle();}
        }
    }
    private static void level(Canvas c,Mode mode,int x,int y){
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xff23528a);p.setTextSize(20);p.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText(mode==Mode.GIANT?"8":"30",x,y+7,p);
    }
    private static Bitmap screen(Config config,Page page,Mode selected)throws Exception{
        Bitmap b=Bitmap.createBitmap(1080,2400,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(b);c.scale(2,2);c.drawColor(0xffd8e9f5);
        Paint fill=new Paint();fill.setColor(0xff4fa5fd);
        if(page==Page.SEARCH){
            c.drawRect(160,1060,380,1120,fill);
            sprite(config,c,"search",270,1090);
            sprite(config,c,"level_minus",58,970);sprite(config,c,"level_plus",362,970);
            sprite(config,c,"tab_beast",124,893);sprite(config,c,"tab_giant",375,893);
            sprite(config,c,"selection",(selected==Mode.GIANT?375:124)-51,827);
            level(c,selected,450,970);
        }else if(page==Page.RALLY){
            c.drawRect(160,693,380,753,fill);
            sprite(config,c,"rally_title",270,405);sprite(config,c,"rally_start",270,723);
        }else{
            fill.setColor(0xffff6600);c.drawRect(200,673,400,727,fill);
            sprite(config,c,selected==Mode.GIANT?"rally_action":"attack_action",300,700);
            sprite(config,c,"level_label",256,535);level(c,selected,278,535);
        }
        return b;
    }
    private static Bitmap withTopInset(Bitmap source){
        Bitmap out=Bitmap.createBitmap(1080,2400,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(out);canvas.drawColor(0xff000000);
        canvas.drawBitmap(source,null,new Rect(0,128,1080,2400),new Paint(Paint.FILTER_BITMAP_FLAG));
        source.recycle();
        return out;
    }
    private static Bitmap recorded(File root,int second){
        Bitmap src=BitmapFactory.decodeFile(new File(root,"f"+second+".png").getAbsolutePath());
        require(src!=null,"Missing local replay frame "+second);
        Bitmap out=Bitmap.createScaledBitmap(src,1080,2400,true);
        if(src!=out)src.recycle();
        return out;
    }
    private static void step(HuntFlowTest test,HuntFlow flow,HuntVision reader,Bitmap image,Kind expected,Consumer<String> report){
        long start=android.os.SystemClock.elapsedRealtime();
        try{
            Frame f=reader.observe(image,flow.options.mode,flow.phase);
            long ms=android.os.SystemClock.elapsedRealtime()-start;
            Action action=test.see(flow,f);
            int[] p=action.kind==Kind.PRESET?f.flags[action.preset]:f.points[action.kind.ordinal()];
            String line=flow.options.mode+" "+flow.phase+" "+f.page+" level="+f.level+" tab="+f.category
                    +" used="+f.used+" flag="+(f.activePreset+1)+" "+action.kind+" at "+p[0]+","+p[1]+" in "+ms+" ms";
            report.accept(line);
            require(action.kind==expected,"Wanted "+expected+" but got "+line+" "+action.message);
            if(expected==Kind.WAIT)return;
            require(f.contains(p[0],p[1]),"Control outside screen "+line);
            if(expected==Kind.CATEGORY)require(Math.abs(p[0]-(flow.options.mode==Mode.GIANT?750:248))<12,"Wrong tab "+line);
            if(expected==Kind.TARGET)require(Math.abs(p[0]-600)<12&&Math.abs(p[1]-1400)<12,"Wrong target "+line);
            if(expected==Kind.DEPLOY)require(f.activePreset==1&&!f.lowEnergy&&p[1]>2100,"Unsafe deploy "+line);
            flow.complete(true,test.now);
        }finally{image.recycle();}
    }
    static void run(Config config,File fixtures,Consumer<String> report)throws Exception{
        require(org.opencv.android.OpenCVLoader.initLocal(),"OpenCV");
        checkLevelChanges();
        try(CounterOcr ocr=new CounterOcr(config.assets());HuntVision reader=new HuntVision(config,ocr::text)){
            for(Mode mode:Mode.values()){
              for(int pass=0;pass<2;pass++){
                HuntFlowTest t=new HuntFlowTest();
                HuntFlow f=new HuntFlow(new Options(mode,mode==Mode.GIANT?8:30,1,0,1<<1));f.start(t.now);
                step(t,f,reader,recorded(fixtures,511),Kind.WAIT,report);
                step(t,f,reader,recorded(fixtures,512),Kind.OPEN,report);
                step(t,f,reader,screen(config,Page.SEARCH,mode==Mode.GIANT?Mode.BEAST:Mode.GIANT),Kind.CATEGORY,report);
                step(t,f,reader,screen(config,Page.SEARCH,mode),Kind.SEARCH,report);
                step(t,f,reader,screen(config,mode==Mode.GIANT?Page.GIANT:Page.BEAST,mode),Kind.TARGET,report);
                if(mode==Mode.GIANT){
                    Bitmap launch=screen(config,Page.RALLY,mode);
                    step(t,f,reader,pass==0?launch:withTopInset(launch),Kind.LAUNCH,report);
                }
                step(t,f,reader,recorded(fixtures,515),Kind.PRESET,report);
                step(t,f,reader,recorded(fixtures,516),Kind.DEPLOY,report);
                require(f.phase==Phase.VERIFY&&f.cansUsed==0&&f.submitted==0,"Unverified deployment charged");
              }
            }
        }
    }
    private static void checkLevelChanges(){
        String[] sequence={"","8","9","10"};
        int[] calls={0};
        HuntVision.LevelReader reader=new HuntVision.LevelReader((b,r)->sequence[calls[0]++]);
        Bitmap b=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        try{
            Rect r=new Rect(0,0,30,20);
            require(reader.text(b,r).isEmpty()&&reader.text(b,r).equals("8"),"Unknown level was cached");
            require(reader.text(b,r).equals("8")&&calls[0]==2,"Unchanged crop re-read");
            b.setPixel(15,10,0xffffffff);
            require(reader.text(b,r).equals("9")&&calls[0]==3,"Changed pixel ignored");
            require(reader.text(b,new Rect(0,0,20,30)).equals("10")&&calls[0]==4,"Changed shape ignored");
        }finally{b.recycle();}
    }
}
