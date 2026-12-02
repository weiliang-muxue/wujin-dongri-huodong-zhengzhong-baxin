package cn.local.winterbear;

import android.graphics.*;
import java.nio.file.*;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** Private full screenshots supplied on the command line; no fixture pixels committed. */
public final class MarchPanelPairReplayCheck {
    static int checks,failures;
    static void check(Path assets,Path layout,Bitmap image,int used,int capacity,String name,boolean conflict,Path output)throws Exception{
        BearFlow.Frame bear;HuntFlow.Frame hunt;MarchPanel panel;long at=System.nanoTime();
        try(Matcher matcher=new Matcher(new Config(assets,layout,image.getWidth(),image.getHeight()),new CounterOcr(p->Files.newInputStream(assets.resolve(p))))){matcher.frame(image);bear=matcher.observe();}
        try(CounterOcr numbers=new CounterOcr(p->Files.newInputStream(assets.resolve(p)));HuntVision vision=new HuntVision(p->Files.newInputStream(assets.resolve(p)),numbers::text)){
            hunt=vision.observe(image,HuntFlow.Mode.GIANT);panel=vision.mapPanel(image);
        }
        boolean ok=bear.map && hunt.page==HuntFlow.Page.MAP && bear.marchUsed==used && hunt.used==used;
        if(conflict)ok&=panel!=null && panel.countConflict && !bear.marchHidden;
        else ok&=bear.marchCapacity==capacity && hunt.capacity==capacity && panel!=null && panel.hasCount();
        checks++;if(!ok){failures++;Files.createDirectories(output);javax.imageio.ImageIO.write(image.image,"png",output.resolve(name+".png").toFile());}
        System.out.println((ok?"PASS ":"FAIL ")+name+" expected="+used+"/"+capacity+" bear="+bear.map+":"+bear.marchUsed+"/"+bear.marchCapacity+" hunt="+hunt.page+":"+hunt.used+"/"+hunt.capacity+" conflict="+(panel!=null&&panel.countConflict)+" desktopMs="+(System.nanoTime()-at)/1000000);
    }
    public static void main(String[] a)throws Exception{
        if(a.length!=6)throw new IllegalArgumentException("native-library assets layout six-of-six-image two-of-five-image output-directory");
        System.load(a[0]);org.opencv.core.Core.setNumThreads(1);Path assets=Path.of(a[1]),layout=Path.of(a[2]),output=Path.of(a[5]);
        int[] counts={6,2},capacities={6,5};
        for(int n=0;n<2;n++){
            Bitmap source=BitmapFactory.decodeFile(a[3+n]);
            for(int v=0;v<9;v++){
                double zoom=v<5?new double[]{.9,.98,1,1.02,1.1}[v]:1;
                int dx=zoom>1?(int)Math.ceil(source.getWidth()*(zoom-1)/2):0;
                int width=v<5?source.getWidth():new int[]{720,1080,1152,1344}[v-5];
                Bitmap image=v<5?PageSweepCheck.changed(source,zoom,dx,0,false):Bitmap.createScaledBitmap(source,width,(int)Math.round(source.getHeight()*width/(double)source.getWidth()),true);
                check(assets,layout,image,counts[n],capacities[n],"real-"+n+"-zoom-"+zoom+"-width-"+width,false,output);
                if(image!=source)image.recycle();
            }source.recycle();
        }
        // Negative fixture: preserve original title/digit pixels, but place both
        // legal pairs on one map. Conflicting evidence must not silently win by score.
        Bitmap first=BitmapFactory.decodeFile(a[3]),second=BitmapFactory.decodeFile(a[4]);
        BufferedImage composite=new BufferedImage(first.getWidth(),first.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=composite.createGraphics();g.drawImage(first.image,0,0,null);
        g.drawImage(second.image,0,560,380,636,0,300,380,376,null);g.dispose();
        Bitmap ambiguous=new Bitmap(composite);check(assets,layout,ambiguous,-1,-1,"two-conflicting-valid-counters",true,output);
        // Simulate a missing cached template without changing any shipped asset.
        try(CounterOcr numbers=new CounterOcr(p->Files.newInputStream(assets.resolve(p)));HuntVision vision=new HuntVision(p->Files.newInputStream(assets.resolve(p)),numbers::text)){
            java.lang.reflect.Field cache=HuntVision.class.getDeclaredField("templates");cache.setAccessible(true);
            @SuppressWarnings("unchecked") java.util.Map<String,org.opencv.core.Mat> templates=(java.util.Map<String,org.opencv.core.Mat>)cache.get(vision);
            org.opencv.core.Mat removed=templates.remove("march");if(removed!=null)removed.release();
            MarchPanel panel=vision.mapPanel(first);HuntFlow.Frame frame=vision.observe(first,HuntFlow.Mode.GIANT);
            boolean ok=(panel==null || (panel.countConflict && !panel.absent())) && frame.used<0;
            checks++;if(!ok)failures++;System.out.println((ok?"PASS ":"FAIL ")+"missing-march-template stays unknown without crash");
        }
        first.recycle();second.recycle();ambiguous.recycle();
        System.out.println("MARCH PANEL PAIRS checks="+checks+" failures="+failures+"; original pixels plus explicitly synthetic ambiguity case, no Android runtime claim");
        if(failures>0)System.exit(1);
    }
}
