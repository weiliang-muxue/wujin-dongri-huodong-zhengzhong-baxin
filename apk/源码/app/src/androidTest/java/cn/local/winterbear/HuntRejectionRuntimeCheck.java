package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import java.io.File;
import java.io.InputStream;
import java.util.function.Consumer;
import static cn.local.winterbear.HuntFlow.*;

/** Exercise the real hunt reader and dispatch logic without recording or controlling a game. */
final class HuntRejectionRuntimeCheck {
    private static void paint(Config config,Canvas canvas,String key,int x,int y) throws Exception {
        try(InputStream in=config.openAsset("feedback/"+key+".png")){
            Bitmap piece=BitmapFactory.decodeStream(in);
            try{canvas.drawBitmap(piece,x-piece.getWidth()/2f,y-piece.getHeight()/2f,
                    new Paint(Paint.FILTER_BITMAP_FLAG));}
            finally{piece.recycle();}
        }
    }
    private static Bitmap dialog(Config config,int w,int h,String suffix,int mask,boolean late)throws Exception{
        Bitmap screen=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(screen);
        canvas.drawColor(0xff364559);
        drawDialog(config,canvas,w,h,suffix,mask,late);
        return screen;
    }
    private static void drawDialog(Config config,Canvas canvas,int w,int h,String suffix,int mask,boolean late)throws Exception{
        canvas.translate(w/2f,h/2f);
        canvas.scale(w/324f,w/324f);
        Paint paint=new Paint();paint.setColor(0xffc6d7ea);
        canvas.drawRect(-144,-92,144,122,paint);
        if(mask!=1)paint(config,canvas,late?"rally_too_late":"troop_overflow"+suffix,0,20);
        if(mask!=2)paint(config,canvas,late?"rally_cancel":"confirm_ok"+suffix,late?-64:mask==3?75:0,96);
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void checkBearReturn(Config config,Bitmap source,Bitmap image,Consumer<String> report)throws Exception{
        // Reuse the very same Bitmap as the screenshot provider can. A changed
        // dialog or a missing arrow must invalidate any earlier result.
        Canvas c=new Canvas(image);
        Paint filter=new Paint(Paint.FILTER_BITMAP_FLAG);
        android.graphics.Rect screen=new android.graphics.Rect(0,128,1080,2400);
        try(Matcher matcher=new Matcher(config)){
            for(int n=0;n<6;n++){
                c.drawColor(0xff000000);
                c.drawBitmap(source,null,screen,filter);
                if(n==2||n==3){
                    c.drawColor(0x65000000);
                    c.save();
                    drawDialog(config,c,1080,2400,"_v2",0,n==3);
                    if(n==3)paint(config,c,"confirm_ok_v2",64,96);
                    c.restore();
                }
                if(n==5)c.drawRect(0,346,131,482,new Paint());
                matcher.frame(image);
                long start=android.os.SystemClock.elapsedRealtime();
                BearFlow.Frame f=matcher.observe(n==0?MarchFlow.Phase.DISMISS_OVERFLOW:MarchFlow.Phase.RETURN_LIST,null);
                long elapsed=android.os.SystemClock.elapsedRealtime()-start;
                if(n==2)require(f.troopOverflow&&!f.rallyTooLate&&f.dialogOkX>0,"New cap warning after clear page");
                else if(n==3)require(f.rallyTooLate&&!f.troopOverflow&&Math.abs(f.cancelX-327)<20,"Changed to time warning");
                else if(n==5)require(f.backX==0&&f.backY==0,"Reused missing return arrow");
                else require(!f.rallyTooLate&&!f.troopOverflow&&f.formation&&f.deploy&&Math.abs(f.backX-66)<20
                        &&Math.abs(f.backY-419)<20,"Unverified bear return "+n);
                report.accept("f516 inset return "+n+" in "+elapsed+" ms, arrow="+f.backX+","+f.backY);
            }
        }
    }
    private static void recordedPages(Config config,HuntVision reader,File fixtures,Consumer<String> report)throws Exception{
        File mapFile=new File(fixtures,"f524.png");
        if(mapFile.isFile()){
            Bitmap source=BitmapFactory.decodeFile(mapFile.getAbsolutePath());
            try{
                Frame full=reader.observe(source,Mode.GIANT,Phase.MAP);
                require(full.page==Page.MAP&&full.used==6&&full.capacity==6,"Full counter f524");
                HuntFlowTest test=new HuntFlowTest();
                HuntFlow flow=test.create(Mode.GIANT,1,20);
                for(int i=0;i<16;i++)require(test.see(flow,full).kind==Kind.WAIT,"Stopped or clicked on full map");
                require(flow.running&&flow.submitted==0&&flow.nextPreset==0,"Wrong waiting state f524");
                report.accept("f524 6/6 waited 32 simulated seconds without a dispatch");
            }finally{source.recycle();}
        }
        for(int second:new int[]{203,516,514}){
            File file=new File(fixtures,"f"+second+".png");
            if(!file.isFile())continue;
            Bitmap source=BitmapFactory.decodeFile(file.getAbsolutePath());
            Bitmap image=Bitmap.createBitmap(1080,2400,Bitmap.Config.ARGB_8888);
            try{
                if(second==516)checkBearReturn(config,source,image,report);
                Canvas canvas=new Canvas(image);
                canvas.drawBitmap(source,null,new android.graphics.Rect(0,0,1080,2400),new Paint(Paint.FILTER_BITMAP_FLAG));
                Frame clean=reader.observe(image,Mode.GIANT,Phase.RECOVER);
                int[] back=clean.points[Kind.BACK.ordinal()];
                report.accept("f"+second+" clean="+clean.page+" back="+back[0]+","+back[1]);
                require(clean.page==(second==514?Page.ALLIANCE:Page.FORMATION)
                        &&back[0]>25&&back[0]<110&&back[1]>245&&back[1]<375,"Return target f"+second);
                if(second!=514){
                    Paint hidden=new Paint();hidden.setColor(0xff142b45);
                    canvas.drawRect(540,2050,1080,2400,hidden);
                    Frame disabled=reader.observe(image,Mode.GIANT,Phase.RECOVER);
                    require(disabled.page==Page.FORMATION&&disabled.points[Kind.BACK.ordinal()][0]==back[0]
                            &&disabled.points[Kind.DEPLOY.ordinal()][0]==0,"Disabled deploy f"+second);
                }
                for(boolean late:new boolean[]{false,true}){
                    canvas.drawBitmap(source,null,new android.graphics.Rect(0,0,1080,2400),new Paint(Paint.FILTER_BITMAP_FLAG));
                    canvas.drawColor(0x65000000);
                    canvas.save();
                    drawDialog(config,canvas,1080,2400,"_v2",0,late);
                    if(late)paint(config,canvas,"confirm_ok_v2",64,96);
                    canvas.restore();
                    for(Mode mode:Mode.values()){
                        Frame alert=reader.verifyDispatch(image,mode);
                        require(alert.page==Page.ERROR&&alert.rejection==(late?Rejection.TOO_LATE:Rejection.TROOP_LIMIT),
                                mode+" background "+alert.page+" hid rejection f"+second);
                        if(late)require(Math.abs(alert.points[Kind.DISMISS.ordinal()][0]-327)<20,"Wrong cancel f"+second);
                    }
                    try(Matcher bear=new Matcher(config)){
                        for(MarchFlow.Phase phase:new MarchFlow.Phase[]{MarchFlow.Phase.VERIFY,MarchFlow.Phase.RALLY_VERIFY}){
                            bear.frame(image);
                            BearFlow.Frame f=bear.observe(phase,null);
                            require(late?f.rallyTooLate&&!f.troopOverflow&&Math.abs(f.cancelX-327)<20&&Math.abs(f.cancelY-1520)<20
                                    :f.troopOverflow&&!f.rallyTooLate&&f.dialogOkX>0,
                                    "Bear "+phase+" counted a rejected dispatch, late="+late+" f"+second);
                        }
                    }
                }
                report.accept("f"+second+" foreground dialog and return target passed");
            }finally{source.recycle();image.recycle();}
        }
    }
    static int run(Config config,File fixtures,Consumer<String> report)throws Exception{
        require(org.opencv.android.OpenCVLoader.initLocal(),"OpenCV");
        int checks=0;
        try(HuntVision reader=new HuntVision(config,(bitmap,region)->"")){
            recordedPages(config,reader,fixtures,report);
            for(float scale:new float[]{.70f,.85f,1.10f,1.20f}){
                for(int variant=0;variant<3;variant++){
                    boolean late=variant==2;
                    Bitmap image=Bitmap.createBitmap(1080,2400,Bitmap.Config.ARGB_8888);
                    try{
                        Canvas canvas=new Canvas(image);
                        canvas.drawColor(0xff304765);
                        canvas.scale(scale,scale,540,1200);
                        drawDialog(config,canvas,1080,2400,variant==1?"_v2":"",0,late);
                        Frame f=reader.verifyDispatch(image,Mode.GIANT);
                        String label="Scale "+scale+", dialog "+variant;
                        require(f.rejection==(late?Rejection.TOO_LATE:Rejection.TROOP_LIMIT),label+" got "+f.page);
                        int[] tap=f.points[Kind.DISMISS.ordinal()];
                        require(Math.abs(tap[0]-(540-(late?213:0)*scale))<24&&Math.abs(tap[1]-(1200+320*scale))<24,label+" button");
                        checks++;
                    }finally{image.recycle();}
                }
            }
            report.accept("Scaled alerts passed");
            // The game may be inset inside a mini program, and an overlay
            // can shift the view. Check both sides of the centred dialog.
            for(int offset:new int[]{-220,220})for(float scale:new float[]{.7f,1.1f}){
                for(int variant=0;variant<3;variant++){
                    boolean late=variant==2;
                    Bitmap image=Bitmap.createBitmap(1080,2400,Bitmap.Config.ARGB_8888);
                    try{
                        Canvas canvas=new Canvas(image);
                        canvas.drawColor(0xff304765);
                        canvas.translate(0,offset);
                        canvas.scale(scale,scale,540,1200);
                        drawDialog(config,canvas,1080,2400,variant==1?"_v2":"",0,late);
                        Frame f=reader.verifyDispatch(image,Mode.BEAST);
                        require(f.rejection==(late?Rejection.TOO_LATE:Rejection.TROOP_LIMIT),
                                "Shifted alert "+offset+" "+scale+" "+variant);
                        int[] tap=f.points[Kind.DISMISS.ordinal()];
                        require(Math.abs(tap[0]-(540-(late?213:0)*scale))<24
                                &&Math.abs(tap[1]-(1200+offset+320*scale))<24,"Shifted dismissal");
                        checks++;
                    }finally{image.recycle();}
                }
            }
            report.accept("Shifted alerts passed");
            for(int[] size:new int[][]{{540,1200},{720,1600},{1080,2340},{1152,2376}}){
                int w=size[0],h=size[1];
                for(int variant=0;variant<3;variant++)for(int mask=0;mask<4;mask++){
                    boolean late=variant==2;
                    if(late&&mask==3)continue;
                    Bitmap screen=dialog(config,w,h,variant==1?"_v2":"",mask,late);
                    try{
                      for(Mode mode:Mode.values()){
                        String label=mode+" "+w+"x"+h+" variant="+variant+" mask="+mask;
                        Frame frame=reader.verifyDispatch(screen,mode);
                        checks++;
                        if(mask!=0){
                            require(frame.page!=Page.ERROR&&frame.rejection==null,"Partial dialog accepted "+label);
                            continue;
                        }
                        require(frame.page==Page.ERROR,"Missed "+label+" got "+frame.page);
                        require(frame.rejection==(late?Rejection.TOO_LATE:Rejection.TROOP_LIMIT),"Wrong dialog "+label);
                        int[] point=frame.points[Kind.DISMISS.ordinal()];
                        require(Math.abs(point[0]-(w/2f-(late?64:0)*w/324f))<w*.025f
                                &&Math.abs(point[1]-(h/2f+96*w/324f))<w*.025f,"Wrong button "+label);
                        HuntFlowTest test=new HuntFlowTest();
                        HuntFlow flow=test.create(mode,1,20);
                        test.toFormation(flow);test.click(flow,test.form(),Kind.DEPLOY);
                        test.click(flow,frame,Kind.DISMISS);
                        require(test.see(flow,frame).kind==Kind.WAIT,"Repeated click "+label);
                        test.click(flow,test.form(),Kind.BACK);
                        require(test.see(flow,test.map(0)).kind==Kind.WAIT&&flow.nextPreset==0
                                &&flow.submitted==0&&flow.cansUsed==0,"Wrong retry accounting "+label);
                      }
                    }finally{screen.recycle();}
                }
                report.accept("Hunt dialog checks at "+w+"x"+h+" passed");
            }
        }
        return checks;
    }
}
