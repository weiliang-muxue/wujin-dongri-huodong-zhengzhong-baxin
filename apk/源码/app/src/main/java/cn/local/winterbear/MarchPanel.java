package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.Rect;
import cn.local.automation.VisualAnchor;
import java.util.ArrayList;
import java.util.List;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** Current-frame landmarks, measured in the shared 540-wide map image. */
final class MarchPanel {
    final Point anchor, drawerHandle;
    final int visibleRows;
    final boolean drawer, allIdle;
    /** A complete x/N verified beside this heading in the current frame. */
    final int used, capacity;
    final boolean countConflict;
    MarchPanel(Point anchor,int visibleRows){
        this(anchor,visibleRows,-1,-1,false);
    }
    MarchPanel(Point anchor,int used,int capacity){
        this(anchor,0,used,capacity,false);
    }
    private MarchPanel(Point anchor,int visibleRows,int used,int capacity,boolean conflict){
        this.anchor=anchor;this.visibleRows=visibleRows;drawer=false;allIdle=false;drawerHandle=null;
        this.used=used;this.capacity=capacity;countConflict=conflict;
    }
    MarchPanel(boolean allIdle,Point handle){
        this.allIdle=allIdle;drawerHandle=handle;drawer=true;anchor=null;visibleRows=0;
        used=-1;capacity=-1;countConflict=false;
    }
    static MarchPanel uncertain(){return new MarchPanel(null,0,-1,-1,true);}
    boolean hasCount(){return MarchCount.valid(used,capacity);}
    boolean absent(){return !drawer && !countConflict && anchor==null && visibleRows==0;}
    // Only fromRows infers a heading from a button and timer. A real
    // "行军" title with an unreadable x/N must still wait for a clear reading.
    boolean singleRowWithoutHeading(){
        return !drawer&&!countConflict&&!hasCount()&&anchor!=null&&visibleRows==1;
    }

    // Downsample only to shortlist the dark and light blue tabs. Text and row
    // matching still use the full normalized frame and independently verify the panel.
    static Point drawerTabBand(Mat image){
        Mat sample=new Mat();
        try{
            Imgproc.resize(image,sample,new Size(54,Math.max(1,image.rows()/10)),0,0,Imgproc.INTER_AREA);
            int channels=sample.channels(),w=sample.cols();
            byte[] pixels=new byte[w*sample.rows()*channels];
            sample.get(0,0,pixels);
            for(int y=1;y<sample.rows()-1;y++)for(int x=0;x<w-19;x++){
                int left=(y*w+x)*channels;
                int r=pixels[left]&255,g=pixels[left+1]&255,b=pixels[left+2]&255;
                if(r>91 || g-r<24 || b-g<25 || b-r<72)continue;
                for(int gap=12;gap<=18 && x+gap+7<w;gap+=3){
                    int right=left+gap*channels;
                    int rr=pixels[right]&255,gg=pixels[right+1]&255,bb=pixels[right+2]&255;
                    if(gg-g<50 || bb-b<40 || bb-gg<25 || gg-rr<24 || bb-rr<75)continue;
                    if(flatBand(pixels,left,channels) && flatBand(pixels,right,channels))
                        return new Point((x+gap+4.5)*image.cols()/w,(y+.5)*image.rows()/sample.rows());
                }
            }
            return null;
        }finally{sample.release();}
    }
    private static boolean flatBand(byte[] pixels,int origin,int channels){
        int same=0;
        for(int dx=2;dx<=8;dx+=2){
            int at=origin+Math.min(dx,7)*channels;
            if(Math.abs((pixels[origin]&255)-(pixels[at]&255))<=18 &&
                    Math.abs((pixels[origin+1]&255)-(pixels[at+1]&255))<=18 &&
                    Math.abs((pixels[origin+2]&255)-(pixels[at+2]&255))<=18)same++;
        }
        return same>=3;
    }
    static boolean fieldSelected(Mat image,Point field){
        if(field==null)return false;
        double scale=VisualAnchor.scale(field);
        int y=(int)Math.round(field.y),fieldX=(int)Math.round(field.x+28*scale),townX=(int)Math.round(field.x-110*scale);
        if(townX<0 || fieldX>=image.cols() || y<0 || y>=image.rows())return false;
        double[] active=image.get(y,fieldX),other=image.get(y,townX);
        return active[1]>other[1]+22 && active[2]>other[2]+15;
    }
    Rect counter(Bitmap image,double scale){
        if(anchor==null)return null;
        org.opencv.core.Rect r=VisualAnchor.near(anchor,94,-16,138,16);
        return new Rect(Math.max(0,(int)Math.floor(r.x*scale)),Math.max(0,(int)Math.floor(r.y*scale)),
                Math.min(image.getWidth(),(int)Math.ceil((r.x+r.width)*scale)),Math.min(image.getHeight(),(int)Math.ceil((r.y+r.height)*scale)));
    }
    int checkedCount(int count){return count<visibleRows?-1:count;}

    // When the heading is covered, locate a cyan row action beside its dark/green timer.
    // Repeated aligned buttons corroborate a roster even if the number cannot be read.
    static MarchPanel fromRows(Mat rgba){
        int top=rgba.rows()/12,bottom=rgba.rows()*2/3;
        Mat band=rgba.submat(top,bottom,0,rgba.cols()/2),mask=new Mat(),hierarchy=new Mat();
        List<MatOfPoint> contours=new ArrayList<>();
        List<org.opencv.core.Rect> buttons=new ArrayList<>();
        try{
            Core.inRange(band,new Scalar(18,125,165,0),new Scalar(147,232,255,255),mask);
            Imgproc.findContours(mask,contours,hierarchy,Imgproc.RETR_EXTERNAL,Imgproc.CHAIN_APPROX_SIMPLE);
            for(MatOfPoint contour:contours){
                org.opencv.core.Rect r=Imgproc.boundingRect(contour);
                if(r.width<14 || r.width>44 || r.height<15 || r.height>48 || r.width<r.height*.72 || r.width>r.height*1.18
                        || Imgproc.contourArea(contour)<r.area()*.40)continue;
                r.y+=top;
                if(hasClock(rgba,r))buttons.add(r);
            }
        }finally{for(MatOfPoint c:contours)c.release();band.release();mask.release();hierarchy.release();}
        if(buttons.isEmpty())return new MarchPanel(null,0);
        buttons.sort(java.util.Comparator.comparingInt(r->r.y));
        org.opencv.core.Rect first=buttons.get(0);
        for(org.opencv.core.Rect other:buttons)
            if(Math.abs(other.x-first.x)>first.width*.35 || Math.abs(other.height-first.height)>first.height*.25)
                return new MarchPanel(null,1);
        double q=(first.width/26.0+first.height/28.0)/2;
        double cx=first.x+first.width*.5,cy=first.y+first.height*.5;
        return new MarchPanel(new VisualAnchor(cx-114*q,cy-42*q,q,.035),buttons.size());
    }
    private static boolean hasClock(Mat image,org.opencv.core.Rect button){
        double h=button.height, cx=button.x+button.width*.5,cy=button.y+h*.5;
        int l=(int)(cx-3.85*h),r=(int)(cx-.95*h),t=(int)(cy+.17*h),b=(int)(cy+.43*h);
        if(l<0||t<0||r>=image.cols()||b>=image.rows()||r<=l||b<=t)return false;
        byte[] line=new byte[(r-l)*image.channels()];int ink=0,bar=0,samples=0;
        for(int y=t;y<=b;y+=2){
            image.get(y,l,line);
            for(int x=0;x<line.length;x+=image.channels()*2){
                int red=line[x]&255,green=line[x+1]&255,blue=line[x+2]&255;samples++;
                if(Math.min(red,Math.min(green,blue))>180)ink++;
                if(Math.max(red,Math.max(green,blue))<72 || (green>100 && red<green*.65 && blue<green*.72))bar++;
            }
        }
        return bar>samples*.42 && ink>samples*.035;
    }
}
