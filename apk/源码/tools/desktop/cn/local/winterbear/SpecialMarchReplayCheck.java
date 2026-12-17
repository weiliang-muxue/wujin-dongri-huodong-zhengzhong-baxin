package cn.local.winterbear;

import android.graphics.*;
import java.nio.file.*;
import org.opencv.android.Utils;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** User-supplied special headings versus real maps without a special march. */
public final class SpecialMarchReplayCheck {
    public static void main(String[] args)throws Exception{
        System.load(args[0]);Core.setNumThreads(1);
        Path assets=Path.of(args[1]);int checks=0,failures=0;
        // Optional four-frame replay: two sparse sightings during the return
        // followed by two clear maps after the heading has actually disappeared.
        boolean returning=args.length>2&&args[2].equals("--return");
        if(returning&&args.length!=7)throw new IllegalArgumentException("--return busy1 busy2 clear1 clear2");
        int first=returning?3:2;
        SpecialMarchState[] queues=new SpecialMarchState[9];
        long started=System.nanoTime();
        try(SpecialMarchVision vision=new SpecialMarchVision(p->Files.newInputStream(assets.resolve(p)))){
            for(int n=first;n<args.length;n++){
                Bitmap source=BitmapFactory.decodeFile(args[n]);
                SpecialMarchState.Visibility expected=n<first+2?SpecialMarchState.Visibility.PRESENT:SpecialMarchState.Visibility.ABSENT;
                for(int v=0;v<9;v++){
                    double zoom=v<5?new double[]{.9,.98,1,1.02,1.1}[v]:1;
                    int dx=zoom>1?(int)Math.ceil(source.getWidth()*(zoom-1)/2):0;
                    int width=v<5?source.getWidth():new int[]{720,1080,1152,1344}[v-5];
                    Bitmap image=v<5?PageSweepCheck.changed(source,zoom,dx,0,false):Bitmap.createScaledBitmap(source,width,(int)Math.round(source.getHeight()*width/(double)source.getWidth()),true);
                    Mat rgba=new Mat(),small=new Mat(),gray=new Mat();
                    try{
                        Utils.bitmapToMat(image,rgba);Imgproc.resize(rgba,small,new Size(540,Math.round(image.getHeight()*540f/image.getWidth())),0,0,Imgproc.INTER_AREA);
                        Imgproc.cvtColor(small,gray,Imgproc.COLOR_RGBA2GRAY);
                        long at=System.nanoTime();SpecialMarchState.Visibility actual=vision.read(gray,true);
                        boolean ok=actual==expected;
                        if(returning){
                            if(n==first){
                                queues[v]=new SpecialMarchState();
                                queues[v].submitted();
                                queues[v].observe(SpecialMarchState.Visibility.PRESENT,0);
                            }
                            queues[v].observe(actual,1500L*(n-first+1));
                            ok&=queues[v].available()==(n==first+3);
                        }
                        checks++;if(!ok)failures++;
                        System.out.println((ok?"PASS ":"FAIL ")+Path.of(args[n]).getFileName()+" zoom="+zoom+" width="+width+" expected="+expected+" actual="+actual+" desktopMs="+(System.nanoTime()-at)/1_000_000);
                        if(vision.read(gray,false)!=SpecialMarchState.Visibility.UNKNOWN)throw new AssertionError("Covered map must remain unknown");
                    }finally{rgba.release();small.release();gray.release();if(image!=source)image.recycle();}
                }source.recycle();
            }
        }
        System.out.println("SPECIAL MARCH REPLAY: checks="+checks+" failures="+failures+" desktopTotalMs="+(System.nanoTime()-started)/1_000_000);
        if(failures>0)System.exit(1);
    }
}
