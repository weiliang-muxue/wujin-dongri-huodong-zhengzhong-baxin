package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import cn.local.automation.VisualLocator;
import java.io.InputStream;
import java.util.List;
import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.core.Rect;
import org.opencv.imgproc.Imgproc;

/** Locates the independent special heading at any row in the left map column. */
final class SpecialMarchVision implements AutoCloseable {
    private final Mat heading=new Mat();
    SpecialMarchVision(FeedbackVision.Assets assets){
        Mat rgba=new Mat();Bitmap bitmap=null;
        try(InputStream in=assets.open("reference/special_header.png")){
            bitmap=BitmapFactory.decodeStream(in);
            if(bitmap==null)throw new IllegalStateException("特殊队列素材不可用");
            Utils.bitmapToMat(bitmap,rgba);Imgproc.cvtColor(rgba,heading,Imgproc.COLOR_RGBA2GRAY);
        }catch(Exception e){heading.release();throw new IllegalStateException("特殊队列素材不可用",e);}
        finally{rgba.release();if(bitmap!=null)bitmap.recycle();}
    }
    SpecialMarchState.Visibility read(Mat normalizedGray,boolean unobstructedMap){
        if(!unobstructedMap)return SpecialMarchState.Visibility.UNKNOWN;
        // A broad column follows changes in ordinary march count and screen ratio;
        // there is no fixed Y position for the special heading.
        Rect area=new Rect(0,0,normalizedGray.cols()*37/100,normalizedGray.rows()*91/100);
        List<VisualLocator.Match> first=VisualLocator.find(normalizedGray,heading,area,.72,2,false);
        java.util.ArrayList<VisualLocator.Match> strong=new java.util.ArrayList<>();
        for(VisualLocator.Match m:first)if(m.confidence>=.86)strong.add(m);
        // Keep fine proposals for small glyphs. A compact scan can turn a
        // 110% special heading into a false vacancy and trigger another rally.
        List<VisualLocator.Match> found=VisualLocator.findAdaptive(normalizedGray,heading,area,.86,2,true,null,strong);
        if(found.size()==1)return SpecialMarchState.Visibility.PRESENT;
        return found.isEmpty()&&first.isEmpty()?SpecialMarchState.Visibility.ABSENT:SpecialMarchState.Visibility.UNKNOWN;
    }
    public void close(){heading.release();}
}
