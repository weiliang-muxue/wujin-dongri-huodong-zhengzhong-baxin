package cn.local.winterbear;

import android.graphics.Bitmap;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import org.opencv.core.Core;

/** Exercise the deploy-side timer without a game, a device or private images. */
public final class TravelClockCheck {
    private static final int[] LEFT={777,795,821,839,865,883};
    private static void digit(Graphics2D g,byte[] sample,int x){
        BufferedImage tile=new BufferedImage(24,32,BufferedImage.TYPE_INT_ARGB);
        for(int i=0;i<sample.length;i++)if(sample[i]!=0)tile.setRGB(i%24,i/24,0xfffbfbfb);
        g.drawImage(tile,x,133,17,23,null);
    }
    private static Bitmap render(CountdownDigits digits,int seconds,int sample,int weight,
                                 boolean clock,boolean separators,boolean missingDigit){
        BufferedImage view=new BufferedImage(1080,244,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=view.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(new Color(56,76,97));g.fillRect(0,0,1080,244);
            if(clock){g.setColor(new Color(246,163,51));g.fillOval(730,126,38,38);}
            int[] values={seconds/36000,seconds/3600%10,seconds%3600/600,seconds/60%10,seconds%60/10,seconds%10};
            for(int i=0;i<values.length;i++){
                if(missingDigit&&i==4)continue;
                var variants=digits.samples[values[i]];
                digit(g,variants.get((sample+i)%variants.size()),LEFT[i]);
            }
            if(separators){
                g.setColor(Color.WHITE);
                for(int x:new int[]{814,858})for(int y:new int[]{139,146+weight})g.fillRect(x,y,weight,weight);
            }
        }finally{g.dispose();}
        return new Bitmap(view);
    }
    public static void main(String[] args)throws Exception{
        System.load(args[0]);Core.setNumThreads(1);
        FeedbackVision.Assets assets=name->Files.newInputStream(Path.of(args[1]).resolve(name));
        TravelTimeVision reader=new TravelTimeVision(assets);
        CountdownDigits digits=HuntGlyphs.load(assets,"march_digits");
        int passed=0,rejected=0;
        for(int weight:new int[]{3,4}){
            for(int t=1;t<=120;t++)for(int variant=0;variant<3;variant++){
                Bitmap view=render(digits,t,variant,weight,true,true,false);
                int value=reader.read(view,839,238);
                if(value!=t)throw new AssertionError("Travel "+t+" variant "+variant+" weight "+weight+" got "+value);
                passed++;
            }
            for(int t:new int[]{10,13,14,16,30,75,122,3611})for(int fault=0;fault<4;fault++){
                Bitmap view=render(digits,t,1,weight,fault!=0,fault!=1,fault==2);
                if(reader.read(view,fault==3?40:839,238)>=0)throw new AssertionError("Accepted incomplete clock "+fault);
                rejected++;
            }
        }
        System.out.println("PASS travel clocks="+passed+" incomplete rejected="+rejected);
    }
}
