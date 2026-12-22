package cn.local.winterbear;

import cn.local.automation.VisualLocator;
import cn.local.automation.VisualLocator.Match;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.List;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/** Confirm an enclosure by its bear or its own visible activity and clock labels. */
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
    // The 540-wide map retains the Chinese strokes that disappear at 270.
    // In order: 狩猎陷阱, 剩余时间, hour prefix. No player or alliance text.
    private final Feature[] labels=new Feature[3];
    private static final int[] WIDTHS={28,31,34,37,40,43,46,50,54,58,63,68,74,80};
    private final Mat field=new Mat(),coarse=new Mat(),scaled=new Mat();
    private final Mat edges=new Mat(),blurred=new Mat();
    private final Mat[] fences=new Mat[WIDTHS.length],seeds=new Mat[WIDTHS.length];
    private final Mat[] fenceEdges=new Mat[WIDTHS.length];

    private void detail(Mat source,Mat target){
        Imgproc.GaussianBlur(source,blurred,new Size(11,11),2);
        Core.addWeighted(source,1.5,blurred,-1.5,128,target);
    }

    TrapBearVision(FeedbackVision.Assets assets){
        try(DataInputStream in=new DataInputStream(assets.open("reference/trap_features.bin"));
            DataInputStream signs=new DataInputStream(assets.open("reference/trap_labels.bin"))){
            if(in.readInt()!=0x54423105)throw new IOException("bad trap descriptors");
            if(signs.readInt()!=0x544c3103)throw new IOException("bad trap label descriptors");
            for(int i=0;i<labels.length;i++)labels[i]=new Feature(signs);
            for(int i=0;i<patterns.length;i++)patterns[i]=new Feature(in);
            for(int i=0;i<WIDTHS.length;i++){
                patterns[0].resize(fences[i]=new Mat(),WIDTHS[i]/(double)patterns[0].contrast.cols());
                detail(fences[i],fenceEdges[i]=new Mat());
                Imgproc.resize(fenceEdges[i],seeds[i]=new Mat(),new Size(),.5,.5,Imgproc.INTER_AREA);
            }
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

    // The bear can turn away or disappear behind an attack while its fence,
    // name and countdown remain visible. Every cue must come from this frame.
    // A single label, generic countdown or strong fence cannot qualify.
    private double activityScore(Mat gray,Mat fenceTemplate,Match fence,double zoom){
        if(fence.confidence<.60)return 0;
        double scale=Math.abs(zoom-1)<.12?1:zoom;
        double score=1,shiftX=0,shiftY=0;
        for(int i=0;i<labels.length;i++){
            Feature label=labels[i];
            Mat glyphs=label.contrast;
            if(scale!=1){label.resize(scaled,scale);glyphs=scaled;}
            double x=2*fence.x+label.dx*scale,y=2*fence.y+label.dy*scale;
            // The variable-width digits can move the time line horizontally.
            int dx=i==1?10:4,dy=i==0?6:4;
            if(i==2)x+=shiftX;
            if(i>0)y+=shiftY;
            Rect area=new Rect((int)Math.round(x-glyphs.cols()*.5)-dx,
                    (int)Math.round(y-glyphs.rows()*.5)-dy,glyphs.cols()+2*dx,glyphs.rows()+2*dy);
            List<Match> hits=VisualLocator.find(gray,glyphs,area,i==2?.80:.71,1,false);
            if(hits.isEmpty())return 0;
            Match hit=hits.get(0);
            if(i==0)shiftY=hit.y-y;
            if(i==1)shiftX=hit.x-x;
            if(i>0&&Math.abs(hit.y-y)>2)return 0;
            if(i==2&&Math.abs(hit.x-x)>2)return 0;
            score=Math.min(score,hit.confidence);
        }
        if(fence.confidence<.68&&(score<.80||!hasGatepost(fenceTemplate,fence)))return 0;
        return score;
    }

    // When a marching column hides one gatepost, require the other post
    // exactly where the full enclosure match places it, plus all three labels.
    private boolean hasGatepost(Mat fenceTemplate,Match fence){
        int width=fenceTemplate.cols(),height=fenceTemplate.rows();
        int span=width/3;
        int x=(int)Math.round(fence.x-width*.5),y=(int)Math.round(fence.y-height*.5);
        for(int side=0;side<2;side++){
            int start=side==0?0:width-span;
            Mat post=fenceTemplate.colRange(start,start+span);
            try{
                Rect area=new Rect(x+start,y,span,height);
                if(!VisualLocator.find(field,post,area,.83,1,false).isEmpty())return true;
            }finally{post.release();}
        }
        return false;
    }

    void locate(Mat mapGray,BearFlow.Frame frame){
        // Match across the entire width at every scale, including after a drag.
        // Reuse the map detector's grayscale frame. No screen OCR or second capture.
        Imgproc.resize(mapGray,field,new Size(270,Math.round(mapGray.rows()*270./mapGray.cols())),0,0,Imgproc.INTER_AREA);
        detail(field,edges);
        Imgproc.resize(edges,coarse,new Size(),.5,.5,Imgproc.INTER_AREA);
        double best=0,bx=0,by=0,scale=0;
        for(int i=0;i<WIDTHS.length;i++){
            double zoom=WIDTHS[i]/(double)patterns[0].contrast.cols();
            Mat fenceTemplate=fences[i];
            // Propose at half size across the whole playable width. The fence
            // must lie 54*zoom below a valid torso, regardless of map position.
            int top=Math.max(0,(int)Math.floor((field.rows()*.10+54*zoom-fenceTemplate.rows()*.5)/2)-2);
            int bottom=Math.min(coarse.rows(),(int)Math.ceil((field.rows()*.86+54*zoom+fenceTemplate.rows()*.5)/2)+2);
            Rect area=new Rect(0,top,coarse.cols(),bottom-top);
            for(Match seed:VisualLocator.find(coarse,seeds[i],area,.36,8,false)){
                // A coarse peak alone cannot authorize a tap. Recheck the fence
                // and the bear at the original resolution and acceptance scores.
                int l=(int)Math.round(seed.x*2-fenceTemplate.cols()*.5)-4;
                int t=(int)Math.round(seed.y*2-fenceTemplate.rows()*.5)-4;
                Rect near=new Rect(l,t,fenceTemplate.cols()+8,fenceTemplate.rows()+8);
                List<Match> hits=VisualLocator.find(field,fenceTemplate,near,.46,1,false);
                List<Match> outlines=VisualLocator.find(edges,fenceEdges[i],near,.50,1,false);
                if(hits.isEmpty()&&outlines.isEmpty())continue;
                Match fence=outlines.isEmpty()||(!hits.isEmpty()&&hits.get(0).confidence>=outlines.get(0).confidence)
                        ?hits.get(0):outlines.get(0);
                // Aim inside the bear's torso. Its head swings during an attack.
                double x=fence.x,y=fence.y-54*zoom;
                if(y<field.rows()*.10||y>field.rows()*.86)continue;
                double body=bodyScore(fence,zoom);
                boolean byLabel=body<.56||body+fence.confidence<1.31;
                if(byLabel){
                    body=activityScore(mapGray,fenceTemplate,fence,zoom);
                    if(body==0)continue;
                }
                if(best>0&&Math.hypot(bx-x,by-y)>19*Math.max(zoom,scale)){
                    frame.bearAmbiguous=true;
                    frame.trapByLabel=false;
                    return;
                }
                if(body+fence.confidence>best){
                    frame.trapByLabel=byLabel;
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
        field.release();coarse.release();scaled.release();blurred.release();edges.release();
        for(Mat outline:fenceEdges)if(outline!=null)outline.release();
        for(Mat fence:fences)if(fence!=null)fence.release();
        for(Mat seed:seeds)if(seed!=null)seed.release();
        for(Feature pattern:patterns)if(pattern!=null)pattern.contrast.release();
        for(Feature label:labels)if(label!=null)label.contrast.release();
    }
}
