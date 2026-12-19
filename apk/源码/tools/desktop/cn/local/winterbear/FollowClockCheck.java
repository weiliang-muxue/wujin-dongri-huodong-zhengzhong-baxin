package cn.local.winterbear;

import java.nio.file.Files;
import java.nio.file.Path;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/** Stress the real list-clock reader with the game's digit atlas, without private frames. */
public final class FollowClockCheck {
    private static final int W=194,H=64;
    private static void stamp(byte[] out,int x,byte[] digit){
        for(int y=0;y<CountdownDigits.H;y++)for(int dx=0;dx<CountdownDigits.W;dx++)
            if(digit[y*CountdownDigits.W+dx]!=0)out[(y+16)*W+x+dx]=(byte)248;
    }
    private static void colon(byte[] out,int x){
        for(int top:new int[]{23,38})for(int y=top;y<top+5;y++)
            for(int dx=0;dx<5;dx++)out[y*W+x+dx]=(byte)248;
    }
    public static void main(String[] args)throws Exception{
        System.load(args[0]);Core.setNumThreads(1);
        Path atlas=Path.of(args[1]).resolve("feedback/timer_digits.png");
        CountdownVision vision=new CountdownVision(name->Files.newInputStream(Path.of(args[1]).resolve(name)));
        CountdownDigits digits=HuntGlyphs.load(ignored->Files.newInputStream(atlas),"timer_digits");
        int cases=0,read=0,boundary=0,positive=0;
        Mat input=new Mat(H,W,CvType.CV_8UC1),small=new Mat(),output=new Mat(),test=new Mat();
        try{
            for(int base:new int[]{0,10,60})for(int s=0;s<10;s++)for(int variant=0;variant<16;variant++){
                int[] sequence={0,0,0,base/60,(base%60)/10,s};
                int[] left={8,35,73,100,138,165};
                byte[] pixels=new byte[W*H];
                java.util.Arrays.fill(pixels,(byte)110);
                for(int i=0;i<sequence.length;i++){
                    var samples=digits.samples[sequence[i]];
                    stamp(pixels,left[i],samples.get((variant+i)%samples.size()));
                }
                colon(pixels,62);colon(pixels,127);input.put(0,0,pixels);
                for(int width:new int[]{87,113,145,194}){
                    Imgproc.resize(input,small,new Size(width,Math.round(width*H/(float)W)),0,0,Imgproc.INTER_AREA);
                    for(int method:new int[]{Imgproc.INTER_LINEAR,Imgproc.INTER_CUBIC,Imgproc.INTER_NEAREST}){
                        Imgproc.resize(small,output,input.size(),0,0,method);
                        for(int delta:new int[]{-18,0,12}){
                            output.convertTo(test,CvType.CV_8UC1,1,delta);
                            int result=vision.readTimer(test);
                            if(base==0){
                                cases++;
                                if(result>=0)read++;
                                if(CountdownDigits.canJoin(result,0))
                                    throw new AssertionError("Unsafe timer "+s+" -> "+result+" at "+width+"/"+method+"/"+variant);
                            }else if(base==10){
                                // A readable 10–19s clock can expire between capture and dispatch.
                                if(CountdownDigits.canJoin(result,s*1000L+1))
                                    throw new AssertionError("Expired timer "+(base+s)+" -> "+result+" at "+width+"/"+method+"/"+variant);
                                if(result==base+s&&CountdownDigits.canJoin(result,0))boundary++;
                            }else if(result==60+s)positive++;
                        }
                    }
                }
            }
            if(read<cases*.95||boundary<cases*.95||positive<cases*.95)throw new AssertionError("Too few timers recognized");
            System.out.println("PASS: short="+cases+" read="+read+" allowed=0, exact boundary="+boundary+
                    " expired allowed=0, exact positive controls="+positive);
        }finally{input.release();small.release();output.release();test.release();}
    }
}
