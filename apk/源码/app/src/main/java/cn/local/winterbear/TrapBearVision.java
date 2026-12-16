package cn.local.winterbear;

import cn.local.automation.VisualLocator;
import cn.local.automation.VisualLocator.Match;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.List;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/** A moving bear and the front of its enclosure must agree on position and zoom. */
final class TrapBearVision implements AutoCloseable {
    // The descriptors contain 0..15 contrast bins. Offsets are relative to the
    // enclosure in the same frame, never to a screen edge or a previous tap.
    private static final class Feature {
        final Mat contrast;
        final int dx,dy;
        Feature(DataInputStream in) throws IOException {
            int w=in.readUnsignedByte(),h=in.readUnsignedByte();
            dx=in.readUnsignedByte()-128;
            dy=-in.readUnsignedByte();
            if(w<8||h<8||w>100||h>100)throw new IOException("bad contrast grid");
            byte[] bins=new byte[w*h];
            in.readFully(bins);
            for(int i=0;i<bins.length;i++)bins[i]*=16;
            contrast=new Mat(h,w,CvType.CV_8U);
            contrast.put(0,0,bins);
        }
        void resize(Mat out,double zoom){
            Imgproc.resize(contrast,out,new Size(),zoom,zoom,zoom<1?Imgproc.INTER_AREA:Imgproc.INTER_LINEAR);
        }
    }

    private final Feature[] patterns=new Feature[5];
    private final Mat field=new Mat(),scaled=new Mat();

    TrapBearVision(FeedbackVision.Assets assets){
        try(DataInputStream in=new DataInputStream(assets.open("reference/trap_features.bin"))){
            if(in.readInt()!=0x54423105)throw new IOException("bad trap descriptors");
            for(int i=0;i<patterns.length;i++)patterns[i]=new Feature(in);
        }catch(IOException e){
            close();
            throw new IllegalStateException("白熊识别数据不可用",e);
        }
    }

    private double bodyScore(Match fence,double zoom){
        int tolerance=(int)Math.ceil(9*zoom);
        double best=0;
        for(int i=1;i<patterns.length;i++){
            Feature pose=patterns[i];
            pose.resize(scaled,zoom);
            int x=(int)Math.round(fence.x+pose.dx*zoom-scaled.cols()*.5);
            int y=(int)Math.round(fence.y+pose.dy*zoom-scaled.rows()*.5);
            Rect around=new Rect(x-tolerance,y-tolerance,scaled.cols()+2*tolerance,scaled.rows()+2*tolerance);
            List<Match> hits=VisualLocator.find(field,scaled,around,.53,1,false);
            if(!hits.isEmpty())best=Math.max(best,hits.get(0).confidence);
        }
        return best;
    }

    void locate(Mat mapGray,BearFlow.Frame frame){
        // Match across the entire width at every scale, including after a drag.
        // Reuse the map detector's grayscale frame. No screen OCR or second capture.
        Imgproc.resize(mapGray,field,new Size(270,Math.round(mapGray.rows()*270./mapGray.cols())),0,0,Imgproc.INTER_AREA);
        Rect area=new Rect(0,0,field.cols(),field.rows());
        double best=0,bx=0,by=0,scale=0;
        for(int width:new int[]{28,31,34,37,40,43,46,50,54,58,63,68,74,80}){
            double zoom=width/(double)patterns[0].contrast.cols();
            patterns[0].resize(scaled,zoom);
            for(Match fence:VisualLocator.find(field,scaled,area,.46,5,false)){
                // Aim inside the bear's torso. Its head swings during an attack.
                double x=fence.x,y=fence.y-54*zoom;
                if(y<field.rows()*.10||y>field.rows()*.86)continue;
                double body=bodyScore(fence,zoom);
                if(body<.56||body+fence.confidence<1.31)continue;
                if(best>0&&Math.hypot(bx-x,by-y)>19*Math.max(zoom,scale)){
                    frame.bearAmbiguous=true;
                    return;
                }
                if(body+fence.confidence>best){
                    best=body+fence.confidence;bx=x;by=y;scale=zoom;
                }
            }
        }
        if(best==0)return;
        frame.bearX=(int)Math.round(bx*frame.screenWidth/field.cols());
        frame.bearY=(int)Math.round(by*frame.screenHeight/field.rows());
        frame.bearSize=(int)Math.round(scale*50*frame.screenWidth/field.cols());
    }
    public void close(){
        field.release();scaled.release();
        for(Feature pattern:patterns)if(pattern!=null)pattern.contrast.release();
    }
}
