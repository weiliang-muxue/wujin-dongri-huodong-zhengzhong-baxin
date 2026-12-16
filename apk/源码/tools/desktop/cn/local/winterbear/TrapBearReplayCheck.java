package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import org.opencv.core.Core;

/** Exercise the actual map and bear matchers. Private inputs stay outside the repo. */
public final class TrapBearReplayCheck {
    private static final Matcher.Numbers NO_OCR=new Matcher.Numbers(){
        public int read(Bitmap b,Rect r){throw new AssertionError("Unexpected march OCR");}
        public String text(Bitmap b,Rect r){throw new AssertionError("Unexpected coordinate OCR");}
        public void close(){}
    };
    private static void require(boolean value,String label){
        if(!value)throw new AssertionError(label);
    }
    private static BearFlow.Frame see(Matcher m,Bitmap screen){
        m.frame(screen);
        return m.observe(MarchFlow.Phase.RALLY_TARGET,null);
    }
    private static void paste(Bitmap background,Bitmap reference,int x,int y,double zoom){
        Graphics2D g=background.image.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double ratio=zoom*background.getWidth()/1080.;
            int w=(int)Math.round(190*ratio),h=(int)Math.round(265*ratio);
            // The test object's centre is known in this private input only.
            g.drawImage(reference.image,x-w,y-h,x+w,y+h,530,1013,910,1543,null);
        }finally{g.dispose();}
    }
    private static Bitmap copy(Bitmap input,int w,int h){
        BufferedImage output=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=output.createGraphics();
        try{g.drawImage(input.image,0,0,w,h,null);}finally{g.dispose();}
        return new Bitmap(output);
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=5)throw new IllegalArgumentException("OpenCV, assets, layout, sample, recording frames");
        System.load(args[0]);Core.setNumThreads(1);
        Bitmap reference=BitmapFactory.decodeFile(args[3]);
        Path frames=Path.of(args[4]);
        Bitmap empty=BitmapFactory.decodeFile(frames.resolve("f56.png").toString());
        int count=0,failed=0;
        for(int[] display:new int[][]{{576,1280},{1080,2400},{1152,2376}}){
            int w=display[0],h=display[1];
            Config c=new Config(Path.of(args[1]),Path.of(args[2]),w,h);
            c.active=true;
            try(Matcher matcher=new Matcher(c,NO_OCR)){
                Bitmap source=Bitmap.createScaledBitmap(reference,w,Math.round(w*2400f/1080),true);
                if(h==source.getHeight()){
                    BearFlow.Frame actual=see(matcher,source);
                    require(actual.map&&Math.hypot(actual.bearX-w*2./3,actual.bearY-w*1.183)<.035*w,"Original "+w);
                    c.preview=true;
                    matcher.frame(source);
                    BearFlow.Frame preview=matcher.observe(MarchFlow.Phase.MAP,null);
                    require(preview.bearSize>0&&preview.bearX==actual.bearX&&preview.bearY==actual.bearY,"Preview "+w);
                    c.preview=false;
                }
                // Preserve the top and bottom HUD with their original width-based size.
                Bitmap field=Bitmap.createScaledBitmap(empty,w,Math.round(w*1280f/576),true);
                Bitmap base=copy(field,w,h);
                Graphics2D g=base.image.createGraphics();
                try{
                    g.drawImage(field.image,0,0,null);
                    g.drawImage(field.image,0,h-w, w,h,0,field.getHeight()-w,w,field.getHeight(),null);
                }finally{g.dispose();}
                BearFlow.Frame negative=see(matcher,base);
                require(negative.map && negative.bearSize==0 && !negative.bearAmbiguous,"No bear "+w);
                for(double zoom:new double[]{.65,.82,.98,1.,1.02,1.21,1.40}){
                    for(double nx:new double[]{.245,.5,.755})for(double ny:new double[]{.29,.50,.71}){
                        int x=(int)(w*nx),y=(int)(h*ny);
                        Bitmap moved=copy(base,w,h);
                        paste(moved,reference,x,y,zoom);
                        if(nx==.245&&ny==.71&&zoom>=.98){
                            BearFlow.Frame missingControl=see(matcher,moved);
                            require(!missingControl.map&&missingControl.bearSize==0,"Search control hidden "+w);
                        }
                        // The game's fixed search control sits above the moving terrain.
                        Graphics2D overlay=moved.image.createGraphics();
                        try{
                            int top=h-(int)(w*.63),bottom=h-(int)(w*.495);
                            overlay.drawImage(base.image,0,top,w/8,bottom,0,top,w/8,bottom,null);
                        }finally{overlay.dispose();}
                        BearFlow.Frame result=see(matcher,moved);
                        if(!result.map||result.bearSize<=0||Math.hypot(result.bearX-x,result.bearY-y)>.035*w){
                            System.out.println("MISS "+w+" z="+zoom+" x="+nx+" y="+ny+" hit="+result.bearX+","+result.bearY+" map="+result.map+" amb="+result.bearAmbiguous);
                            failed++;
                        }
                        count++;
                    }
                }
                Bitmap two=copy(base,w,h);
                paste(two,reference,w/4,h/3,1.0);
                paste(two,reference,w*3/4,h*2/3,.82);
                BearFlow.Frame amb=see(matcher,two);
                require(amb.bearAmbiguous&&amb.bearSize==0,"Two bears "+w);
                Bitmap hidden=copy(base,w,h);
                paste(hidden,reference,w/2,h/2,1.0);
                Graphics2D cover=hidden.image.createGraphics();
                try{cover.fillRect(w/3,h/2-w/6,w/3,w/4);}finally{cover.dispose();}
                require(see(matcher,hidden).bearSize==0,"Fence only "+w);
                System.out.println("width="+w+" cumulative="+count+" missed="+failed);
            }
        }
        require(failed==0,"Missed "+failed+" of "+count+" moved targets");
    }
}
