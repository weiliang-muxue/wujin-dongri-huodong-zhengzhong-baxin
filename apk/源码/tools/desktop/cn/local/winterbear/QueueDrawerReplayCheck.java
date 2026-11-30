package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import static cn.local.winterbear.HuntFlow.*;

/** Replay an expanded field queue after dispatch, including ambiguous and compact controls. */
public class QueueDrawerReplayCheck {
    private static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static Bitmap covered(Bitmap original,int x,int y,int w,int h){
        Bitmap out=new Bitmap(new BufferedImage(original.getWidth(),original.getHeight(),BufferedImage.TYPE_INT_RGB));
        var graphics=out.image.createGraphics();
        graphics.drawImage(original.image,0,0,null);graphics.setColor(new Color(55,66,92));
        graphics.fillRect(x,y,w,h);graphics.dispose();return out;
    }
    private static Bitmap zoomPanel(Bitmap source,double zoom){
        int left=0,top=709,w=735,h=985;
        Bitmap image=covered(source,left,top,w,h);
        var g=image.image.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int y=top+24;
        g.drawImage(source.image,0,y,(int)Math.round(w*zoom),y+(int)Math.round(h*zoom),left,top,w,top+h,null);
        g.dispose();return image;
    }
    private static Bitmap inactiveField(Bitmap source){
        Bitmap image=covered(source,550,735,105,69);
        var g=image.image.createGraphics();
        g.drawImage(source.image,545,737,656,801,16,737,127,801,null);
        g.drawImage(source.image,239,737,328,801,540,737,629,801,null);
        g.dispose();return image;
    }
    public static void main(String[] args)throws Exception{
        System.load(args[0]);org.opencv.core.Core.setNumThreads(1);
        Path assets=Path.of(args[1]),fixtures=Path.of(args[3]),layout=Path.of(args[4]);
        Bitmap recorded=BitmapFactory.decodeFile(args[2]);
        try(HuntVision reader=new HuntVision(p->Files.newInputStream(assets.resolve(p)),(b,r)->"")){
            for(int width:new int[]{1080,720,1152,1344}){
                Bitmap image=Bitmap.createScaledBitmap(recorded,width,Math.round(width*recorded.getHeight()/(float)recorded.getWidth()),true);
                for(Mode mode:Mode.values()){
                    Frame f=reader.verifyDispatch(image,mode);
                    require(f.page==Page.MAP && f.queueDrawer && f.used==0 && f.marches!=null && f.marches.length==0,
                            mode+" width="+width+" page="+f.page+" drawer="+f.queueDrawer+" used="+f.used);
                    int[] handle=f.points[Kind.HIDE_QUEUE.ordinal()];
                    require(f.contains(handle[0],handle[1]),"Hide handle not found");
                }
                try(Matcher bear=new Matcher(new Config(assets,layout,image.getWidth(),image.getHeight()),new CounterOcr())){
                    bear.frame(image);BearFlow.Frame b=bear.observe();
                    require(b.map && !b.marchHidden && b.marchUsed==0,"Bear drawer count "+b.marchUsed);
                }
            }
            for(double zoom:new double[]{.90,.98,1.02,1.10}){
                Frame f=reader.verifyDispatch(zoomPanel(recorded,zoom),Mode.GIANT);
                require(f.queueDrawer && f.used==0,"Local panel zoom "+zoom+" drawer="+f.queueDrawer+" used="+f.used);
            }
            Frame huawei=reader.verifyDispatch(Bitmap.createScaledBitmap(recorded,1152,2376,true),Mode.GIANT);
            require(huawei.queueDrawer && huawei.used==0,"1152x2376");
            for(Bitmap changed:new Bitmap[]{inactiveField(recorded),covered(recorded,452,742,90,55)}){
                Frame f=reader.verifyDispatch(changed,Mode.GIANT);
                require(f.used<0 && !f.marchPanelAbsent,"Inactive or obscured field tab released slot");
            }
            for(int row=0;row<6;row++){
                Bitmap image=covered(recorded,258,919+110*row,153,55);
                Frame f=reader.verifyDispatch(image,Mode.GIANT);
                require(f.queueDrawer && f.used==-1 && !f.marchPanelAbsent,"Partial row "+row+" treated as empty");
            }
            Bitmap compact=BitmapFactory.decodeFile(fixtures.resolve("xiaomi-returning.jpg").toString());
            Frame observed=reader.verifyDispatch(compact,Mode.GIANT);
            require(observed.page==Page.MAP && !observed.queueDrawer,"Compact map false positive");
            int[] show=observed.points[Kind.SHOW_QUEUE.ordinal()];
            require(observed.contains(show[0],show[1]),"Open handle not found on unreadable compact map");
            System.out.println("QUEUE DRAWER REPLAY PASS: original, 4 display widths, 1152x2376, 90/98/102/110% panel zoom, inactive/covered tab, 6 incomplete rosters, compact handle");
        }finally{recorded.recycle();}
    }
}
