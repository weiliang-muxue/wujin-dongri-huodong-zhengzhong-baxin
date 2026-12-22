package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import cn.local.automation.VisualAnchor;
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
    private byte[] bannerPixels=new byte[0];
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
    /** Keep the location with the verdict. A special heading below an ordinary
     * row is not evidence that the ordinary heading has disappeared. */
    static final class Heading {
        static final Heading UNKNOWN=new Heading(SpecialMarchState.Visibility.UNKNOWN,null);
        static final Heading ABSENT=new Heading(SpecialMarchState.Visibility.ABSENT,null);
        final SpecialMarchState.Visibility visibility;
        final VisualLocator.Match match;
        private Heading(SpecialMarchState.Visibility state,VisualLocator.Match match){
            this.visibility=state;this.match=match;
        }
        Heading(VisualLocator.Match match){this(SpecialMarchState.Visibility.PRESENT,match);}
        boolean ownsOnlyRow(MarchPanel panel){
            if(visibility!=SpecialMarchState.Visibility.PRESENT||match==null||!panel.singleRowWithoutHeading())return false;
            // The cyan row control predicted this title position. Require the
            // two characters here, not just somewhere in the left column.
            return Math.abs(match.x-panel.anchor.x)<=match.width*.60
                    &&Math.abs(match.y-panel.anchor.y)<=match.height*.90;
        }
        int ordinaryBottom(MarchPanel panel,int height){
            // A faint title below x/N can only shorten the timer search.
            // It cannot free a team or establish that a row is special.
            if(match==null||panel.anchor==null||Math.abs(match.x-panel.anchor.x)>match.width)return height;
            int top=(int)Math.floor(match.y-match.height*.5);
            return top>panel.anchor.y+match.height&&top<height?top:height;
        }
    }
    SpecialMarchState.Visibility read(Mat normalizedGray,boolean unobstructedMap){
        return inspect(normalizedGray,unobstructedMap).visibility;
    }

    // A return notification can hide both characters of 特殊. A pair of pale
    // rules enclosing a darker full-width strip invalidates only the absence
    // reading. It neither changes ordinary x/N nor proves a return.
    boolean headingCovered(Mat gray,MarchPanel panel){
        int width=gray.cols(),height=gray.rows();
        double low=0,high=height;
        if(panel.hasCount()&&panel.anchor!=null){
            double scale=VisualAnchor.scale(panel.anchor);
            double center=panel.anchor.y+(42+46*panel.used)*scale;
            low=center-32*scale;
            high=center+32*scale;
        }
        int top=Math.max(height/5,(int)Math.floor(low)-65);
        int bottom=Math.min(height*2/3,(int)Math.ceil(high)+65);
        int rows=bottom-top;
        if(rows<32)return false;
        if(bannerPixels.length<rows*width)bannerPixels=new byte[rows*width];
        byte[] pixels=bannerPixels;
        gray.get(top,0,pixels);
        int lastTop=-100,step=Math.max(1,width/40);
        for(int y=4;y<rows-4;y++){
            int above=0,below=0,count=0;
            // Include both sides of the map. Local panel dividers do not span it.
            for(int x=width/80;x<width;x+=step){
                int i=y*width+x,v=pixels[i]&255;
                count++;
                if(v-(pixels[i-4*width]&255)>44)above++;
                if(v-(pixels[i+4*width]&255)>44)below++;
            }
            // The strip must actually cross the possible title location.
            if(above*4>=count*3&&y-lastTop>=30&&y-lastTop<=60
                    &&top+lastTop<=high&&top+y>=low)return true;
            if(below*4>=count*3)lastTop=y;
        }
        return false;
    }
    Heading inspect(Mat normalizedGray,boolean unobstructedMap){
        if(!unobstructedMap)return Heading.UNKNOWN;
        // A broad column follows changes in ordinary march count and screen ratio;
        // there is no fixed Y position for the special heading.
        Rect area=new Rect(0,0,normalizedGray.cols()*37/100,normalizedGray.rows()*91/100);
        List<VisualLocator.Match> first=VisualLocator.find(normalizedGray,heading,area,.72,2,false);
        List<VisualLocator.Match> strong=new ArrayList<>();
        for(VisualLocator.Match m:first)if(m.confidence>=.86)strong.add(m);
        if(strong.size()>1)return Heading.UNKNOWN;
        // Never release a special team on a weak border match. The two
        // characters must each match in the same position and scale, so an
        // ordinary march heading or a white timer cannot substitute for them.
        Rect titles=new Rect(0,0,normalizedGray.cols()*22/100,area.height);
        for(Mat ink:softHeadings){
            VisualLocator.Match matched=null;
            for(VisualLocator.Match m:VisualLocator.find(normalizedGray,ink,titles,.76,2,false)){
                int x=(int)(m.x-m.width*.5),y=(int)(m.y-m.height*.5);
                int mid=m.width/2;
                if(!glyph(normalizedGray,ink,x,y,0,mid)||!glyph(normalizedGray,ink,x,y,mid,m.width))continue;
                if(matched!=null||(!strong.isEmpty()&&Math.abs(m.y-strong.get(0).y)>m.height))return Heading.UNKNOWN;
                matched=m;
            }
            if(matched!=null)return new Heading(matched);
        }
        // Keep fine proposals for small glyphs. A compact scan can turn a
        // 110% special heading into a false vacancy and trigger another rally.
        List<VisualLocator.Match> found=VisualLocator.findAdaptive(normalizedGray,heading,area,.86,2,true,null,strong);
        if(found.size()==1)return new Heading(found.get(0));
        if(found.isEmpty()&&first.size()==1)return new Heading(SpecialMarchState.Visibility.UNKNOWN,first.get(0));
        return found.isEmpty()&&first.isEmpty()?Heading.ABSENT:Heading.UNKNOWN;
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
