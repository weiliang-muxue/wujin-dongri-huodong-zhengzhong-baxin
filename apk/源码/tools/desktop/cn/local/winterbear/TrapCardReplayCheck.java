package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.opencv.core.Core;

/** The inputs are local recording frames. No OCR annotations for the pixel checks. */
public final class TrapCardReplayCheck {
    private static int ocrCalls;
    private static List<RallyWords.Line> fallback=List.of();
    private static final Matcher.Numbers NO_OCR=new Matcher.Numbers(){
        public int read(Bitmap b,Rect r){throw new AssertionError("Unexpected march OCR");}
        public List<RallyWords.Line> controls(Bitmap b,Rect r){ocrCalls++;return fallback;}
        public void close(){}
    };

    private static void require(boolean value,String label){
        if(!value)throw new AssertionError(label);
    }
    private static Bitmap load(Path path){return BitmapFactory.decodeFile(path.toString());}
    private static BearFlow.Frame observe(Matcher m,Bitmap source,int w,int h,boolean card){
        Bitmap screen=Bitmap.createScaledBitmap(source,w,h,true);
        try{
            m.frame(screen);
            return m.observe(card?MarchFlow.Phase.RALLY_CARD:MarchFlow.Phase.RALLY_DIALOG,null);
        }finally{if(screen!=source)screen.recycle();}
    }
    private static void checkTitle(){
        RallyWords.Line button=new RallyWords.Line("集 结",783,1108);
        BearFlow.Frame f=new BearFlow.Frame();f.screenWidth=1080;
        RallyWords.card(Arrays.asList(new RallyWords.Line("等级1 变异巨熊",629,820),button),f);
        require(f.trapCard&&f.rallyButtonX==783,"Valid event title");
        for(String text:new String[]{"巨兽","等级1 巨兽","快来集结一起击败变异巨熊！","[001]狩猎陷阱"}){
            f=new BearFlow.Frame();f.screenWidth=1080;
            RallyWords.card(Arrays.asList(new RallyWords.Line(text,629,820),button),f);
            require(!f.trapCard,"Wrong target "+text);
        }
        f=new BearFlow.Frame();f.screenWidth=1080;
        RallyWords.card(Arrays.asList(new RallyWords.Line("等级1 变异巨熊",629,1050),button),f);
        require(!f.trapCard,"Unrelated button");
    }
    private static Bitmap change(Bitmap card,int x,int y,double zoom){
        BufferedImage output=new BufferedImage(card.getWidth(),card.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=output.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            int size=(int)Math.round(268*zoom);
            g.drawImage(card.image,x,y,x+size,y+size,118,219,386,487,null);
        }finally{g.dispose();}
        return new Bitmap(output);
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=5)throw new IllegalArgumentException("OpenCV, assets, layout, recording frames, fixtures");
        System.load(args[0]);Core.setNumThreads(1);checkTitle();
        Path frames=Path.of(args[3]),fx=Path.of(args[4]);
        Bitmap card=load(frames.resolve("f85.png")),dialog=load(frames.resolve("f202.png"));
        int total=0,failed=0;
        for(int[] display:new int[][]{{432,960},{576,1280},{1080,2400},{1152,2376}}){
            int w=display[0],h=display[1];
            Config c=new Config(Path.of(args[1]),Path.of(args[2]),w,h);
            c.active=true;
            try(Matcher matcher=new Matcher(c,NO_OCR)){
                for(int second:new int[]{85,200,565,570,202}){
                    Bitmap source=load(frames.resolve("f"+second+".png"));
                    boolean trap=second!=202;
                    int calls=ocrCalls;
                    long start=System.nanoTime();
                    BearFlow.Frame f=observe(matcher,source,w,h,trap);
                    double x=trap?f.rallyButtonX:f.rallyStartX,y=trap?f.rallyButtonY:f.rallyStartY;
                    int tx=trap?(second<500?313:308):218,ty=trap?(second<500?443:437):632;
                    boolean ok=calls==ocrCalls&&Math.abs(x/w-tx/432.)<.025&&Math.abs(y/h-ty/960.)<.012&&trap==f.trapCard;
                    System.out.printf("width %d sec %d => %.0f,%.0f (%.1f ms) %s%n",w,second,x,y,(System.nanoTime()-start)/1e6,ok?"OK":"MISS");
                    if(!ok)failed++;
                    total++;source.recycle();
                }
                for(double z:new double[]{.85,.98,1,1.02,1.1}){
                    int x=z<1?170:18,y=z<1?370:480;
                    Bitmap moved=change(card,x,y,z);
                    BearFlow.Frame f=observe(matcher,moved,w,h,true);
                    boolean ok=f.trapCard&&Math.abs(f.rallyButtonX*432./w-(x+195*z))<10&&Math.abs(f.rallyButtonY*960./h-(y+224*z))<9;
                    if(!ok){failed++;System.out.println("MISS card zoom "+w+" "+z);}
                    total++;moved.recycle();
                }
                for(double z:new double[]{.86,.94,.98,1.02,1.10}){
                    BufferedImage scaled=new BufferedImage(432,960,BufferedImage.TYPE_INT_RGB);
                    Graphics2D g=scaled.createGraphics();
                    try{
                        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                        int left=216-(int)Math.round(216*z);
                        int top=480-(int)Math.round(480*z);
                        g.drawImage(dialog.image,left,top,(int)Math.round(432*z),(int)Math.round(960*z),null);
                    }finally{g.dispose();}
                    BearFlow.Frame f=observe(matcher,new Bitmap(scaled),w,h,false);
                    boolean ok=f.rallyStartX>0&&Math.abs(f.rallyStartX*432./w-218)<8&&Math.abs(f.rallyStartY*960./h-(480+152*z))<8;
                    if(!ok){failed++;System.out.println("MISS dialog zoom "+w+" "+z);}
                    total++;
                }
                Bitmap two=change(card,30,150,1);
                Graphics2D duplicate=two.image.createGraphics();
                try{duplicate.drawImage(card.image,110,520,378,788,118,219,386,487,null);}finally{duplicate.dispose();}
                require(!observe(matcher,two,w,h,true).trapCard,"Multiple separate cards");
                two.recycle();
                for(String name:new String[]{"giant_detail","beast_detail"}){
                    Bitmap other=load(fx.resolve(name+".png"));
                    require(!observe(matcher,other,w,h,true).trapCard,"Wrong monster "+name);
                    other.recycle();
                }
                require(!observe(matcher,dialog,w,h,true).trapCard,"Time dialog as monster card");
                require(observe(matcher,card,w,h,false).rallyStartX==0,"Monster card as time dialog");
                // Even plausible fallback text is insufficient if the actual
                // button is disabled. Use a copy and erase only the button fill.
                for(boolean trap:new boolean[]{true,false}){
                    Bitmap src=trap?card:dialog;
                    BufferedImage a=new BufferedImage(432,960,BufferedImage.TYPE_INT_RGB);
                    Graphics2D g=a.createGraphics();
                    try{
                        g.drawImage(src.image,0,0,null);
                        g.setColor(java.awt.Color.GRAY);
                        if(trap)g.fillRect(257,425,112,37);else g.fillRect(132,606,172,54);
                    }finally{g.dispose();}
                    fallback=trap?List.of(new RallyWords.Line("等级1 变异巨熊",252*w/432,328*h/960),
                            new RallyWords.Line("集结",313*w/432,443*h/960)):
                            List.of(new RallyWords.Line("发起集结",218*w/432,403*h/960),
                                    new RallyWords.Line("发起集结",218*w/432,632*h/960));
                    try{
                        BearFlow.Frame f=observe(matcher,new Bitmap(a),w,h,trap);
                        require(!f.trapCard&&f.rallyStartX==0,"Disabled fallback action");
                    }finally{fallback=List.of();}
                }
                for(int y:new int[]{98,210}){
                    Bitmap masked=change(card,90,220,1);
                    Graphics2D g=masked.image.createGraphics();
                    try{g.fillRect(100,220+y,233,30);}finally{g.dispose();}
                    require(!observe(matcher,masked,w,h,true).trapCard,"Missing title or action");
                    masked.recycle();
                }
            }
        }
        System.out.println("card/dialog cases="+total+", missed="+failed);
        require(failed==0,"Missed "+failed+" of "+total);
    }
}
