package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import cn.local.automation.VisualLocator;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/** Locates the independent special heading at any row in the left map column. */
final class SpecialMarchVision implements AutoCloseable {
    private final Mat heading=new Mat();
    private final List<Mat> softHeadings=new ArrayList<>();
    SpecialMarchVision(FeedbackVision.Assets assets){
        Mat rgba=new Mat();Bitmap bitmap=null;
        try(InputStream in=assets.open("reference/special_header.png")){
            bitmap=BitmapFactory.decodeStream(in);
            if(bitmap==null)throw new IllegalStateException("特殊队列素材不可用");
            Utils.bitmapToMat(bitmap,rgba);Imgproc.cvtColor(rgba,heading,Imgproc.COLOR_RGBA2GRAY);
            // A translucent panel lets animated troops change pixels around the
            // title. Keep only the two glyphs and model the blur on small screens.
            int step=Math.max(1,(int)Math.round(.055*heading.cols()));
            for(int n:new int[]{0,-1,1,-2,2}){
                int width=heading.cols()+n*step;
                int height=(int)Math.round(width*heading.rows()/(double)heading.cols());
                Mat scaled=new Mat();
                try{
                    Imgproc.resize(heading,scaled,new Size(width,height),0,0,n>0?Imgproc.INTER_CUBIC:Imgproc.INTER_AREA);
                    Imgproc.GaussianBlur(scaled,scaled,new Size(5,5),.8);
                    int pad=Math.max(1,(int)Math.round(height*.08));
                    Mat ink=scaled.submat(pad,height-(int)Math.round(height*.20),pad,width-pad-1);
                    softHeadings.add(ink);
                }finally{scaled.release();}
            }
        }catch(Exception e){close();throw new IllegalStateException("特殊队列素材不可用",e);}
        finally{rgba.release();if(bitmap!=null)bitmap.recycle();}
    }
    SpecialMarchState.Visibility read(Mat normalizedGray,boolean unobstructedMap){
        if(!unobstructedMap)return SpecialMarchState.Visibility.UNKNOWN;
        // A broad column follows changes in ordinary march count and screen ratio;
        // there is no fixed Y position for the special heading.
        Rect area=new Rect(0,0,normalizedGray.cols()*37/100,normalizedGray.rows()*91/100);
        List<VisualLocator.Match> first=VisualLocator.find(normalizedGray,heading,area,.72,2,false);
        List<VisualLocator.Match> strong=new ArrayList<>();
        for(VisualLocator.Match m:first)if(m.confidence>=.86)strong.add(m);
        if(strong.size()>1)return SpecialMarchState.Visibility.UNKNOWN;
        // Never release a special team on a weak border match. The two
        // characters must each match in the same position and scale, so an
        // ordinary march heading or a white timer cannot substitute for them.
        Rect titles=new Rect(0,0,normalizedGray.cols()*22/100,area.height);
        for(Mat ink:softHeadings){
            int matched=0;
            for(VisualLocator.Match m:VisualLocator.find(normalizedGray,ink,titles,.76,2,false)){
                int x=(int)(m.x-m.width*.5),y=(int)(m.y-m.height*.5);
                int mid=m.width/2;
                if(!glyph(normalizedGray,ink,x,y,0,mid)||!glyph(normalizedGray,ink,x,y,mid,m.width))continue;
                if(!strong.isEmpty()&&Math.abs(m.y-strong.get(0).y)>m.height)return SpecialMarchState.Visibility.UNKNOWN;
                matched++;
            }
            if(matched>0)return matched==1?SpecialMarchState.Visibility.PRESENT:SpecialMarchState.Visibility.UNKNOWN;
        }
        // Keep fine proposals for small glyphs. A compact scan can turn a
        // 110% special heading into a false vacancy and trigger another rally.
        List<VisualLocator.Match> found=VisualLocator.findAdaptive(normalizedGray,heading,area,.86,2,true,null,strong);
        if(found.size()==1)return SpecialMarchState.Visibility.PRESENT;
        return found.isEmpty()&&first.isEmpty()?SpecialMarchState.Visibility.ABSENT:SpecialMarchState.Visibility.UNKNOWN;
    }
    private static boolean glyph(Mat gray,Mat ink,int x,int y,int left,int right){
        Rect area=new Rect(x+left,y,right-left,ink.rows());
        Mat part=ink.colRange(left,right),view=gray.submat(area);
        try{
            return Core.minMaxLoc(view).maxVal>=180 && !VisualLocator.find(gray,part,area,.72,1,false).isEmpty();
        }finally{part.release();view.release();}
    }
    public void close(){
        heading.release();
        for(Mat ink:softHeadings)ink.release();
        softHeadings.clear();
    }
}
