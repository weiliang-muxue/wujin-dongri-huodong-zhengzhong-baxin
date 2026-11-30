package cn.local.winterbear;

import android.graphics.*;
import java.io.*;
import static cn.local.winterbear.HuntFlow.*;

/** Read the reported drawer with Android Bitmap/OpenCV, then exercise dispatch reconciliation. */
public final class QueueDrawerRuntimeCheck {
    private static void require(boolean condition,String message){
        if(!condition)throw new AssertionError(message);
    }
    public static void main(String[] args)throws Exception{
        System.load(args[0]+"/libc++_shared.so");System.load(args[0]+"/libopencv_java4.so");
        Bitmap source=BitmapFactory.decodeFile(args[2]);
        require(source!=null && source.getWidth()==1080 && source.getHeight()==2400,"Missing annotated image");
        try(HuntVision reader=new HuntVision(p->new FileInputStream(new File(args[1],p)),(b,r)->"")){
            for(int i=0;i<3;i++){
                Bitmap image;
                if(i==0)image=source;
                else if(i==1)image=Bitmap.createScaledBitmap(source,1152,2376,true);
                else{
                    image=source.copy(Bitmap.Config.ARGB_8888,true);
                    Paint p=new Paint();p.setColor(Color.rgb(55,66,92));
                    new Canvas(image).drawRect(257,1249,411,1305,p);
                }
                try{
                    Frame frame=reader.verifyDispatch(image,Mode.GIANT);
                    require(frame.page==Page.MAP && frame.queueDrawer,"Drawer not found at variant "+i);
                    require(i==2?frame.used==-1 && frame.marches==null:frame.used==0 && frame.marches!=null && frame.marches.length==0,"Unexpected occupancy at variant "+i);
                    if(i<2){
                        HuntFlow flow=new HuntFlow(new Options(Mode.GIANT,8,1,4));flow.start(0);flow.phase=Phase.VERIFY;
                        require(flow.next(frame,2000).kind==Kind.WAIT && flow.phase==Phase.VERIFY,"Retried early");
                        require(flow.next(frame,5100).kind==Kind.WAIT && flow.phase==Phase.MAP && flow.submitted==0 && flow.cansUsed==0 && flow.nextPreset==0,"Empty confirmation");
                        flow.next(frame,6200);require(flow.next(frame,7300).kind==Kind.HIDE_QUEUE,"Drawer did not close before search");
                    }
                    System.out.println("QUEUE DRAWER variant="+i+" used="+frame.used);System.out.flush();
                }finally{if(image!=source)image.recycle();}
            }
        }finally{source.recycle();}
        System.out.println("ANDROID QUEUE DRAWER PASS");
    }
}
