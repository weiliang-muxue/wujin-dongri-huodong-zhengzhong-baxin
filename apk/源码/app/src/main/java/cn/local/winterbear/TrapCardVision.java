package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import cn.local.automation.VisualAnchor;
import cn.local.automation.VisualLocator;
import cn.local.automation.VisualLocator.Match;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/** Pixel route for the bear card and its time dialog, only after a verified bear tap.
 * Work on the same 540-wide frame and the same control glyphs as HuntVision. */
final class TrapCardVision {
    private TrapCardVision(){}

    // The list has white outlined type on red. The card has dark type on
    // white. Keep only 变异巨熊, excluding the variable level to its left.
    private static Mat name(FeedbackVision.Assets assets){
        Mat rgba=new Mat(),gray=new Mat(),label=new Mat();
        try(InputStream in=assets.open("reference/bear_label.png")){
            Bitmap b=BitmapFactory.decodeStream(in);
            if(b==null)throw new IOException("bear_label");
            try{Utils.bitmapToMat(b,rgba);}finally{b.recycle();}
            Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY);
            Mat words=gray.colRange((int)Math.round(gray.cols()*.38),gray.cols());
            try{Imgproc.resize(words,label,new Size(),.5,.5,Imgproc.INTER_AREA);}
            finally{words.release();}
            Imgproc.threshold(label,label,180,255,Imgproc.THRESH_BINARY_INV);
            Imgproc.GaussianBlur(label,label,new Size(3,3),1);
            return label;
        }catch(IOException e){
            label.release();
            return new Mat(); // Fall back to the existing text recognizer.
        }finally{rgba.release();gray.release();}
    }

    private static boolean blueSides(Mat rgba,double x,double y,double dx){
        if(x-dx<0||x+dx>=rgba.cols()-1||y<0||y>=rgba.rows()-1)return false;
        for(int side:new int[]{-1,1}){
            double[] p=rgba.get((int)Math.round(y),(int)Math.round(x+side*dx));
            if(p==null||p[2]<175||p[1]<90||p[2]-p[0]<70)return false;
        }
        return true;
    }

    // Text recognition can only succeed if checkTextButton could find a live
    // orange control on this same frame. Reuse the contour scan done here.
    static boolean card(Mat rgba,Mat gray,Map<String,Mat> templates,FeedbackVision.Assets assets,BearFlow.Frame f){
        Match target=null;
        List<Rect> buttons=HuntVision.orangeButtons(rgba);
        for(Rect area:buttons){
            // The blue damage ranking button lies next to, and is the same
            // width as, the orange action. Its location follows the moving card.
            double unit=area.width/148.;
            double cx=area.x+area.width*.5,cy=area.y+area.height*.5;
            if(!blueSides(rgba,cx-153*unit,cy,54*unit))continue;
            Match action=VisualLocator.uniqueAdaptive(gray,templates.get("rally_action"),area,.84,true);
            if(action==null||Math.abs(action.x-cx)>area.width*.12||Math.abs(action.y-cy)>area.height*.22)continue;
            Mat bear=templates.computeIfAbsent("trap_name",key->name(assets));
            VisualAnchor anchor=new VisualAnchor(cx,cy,unit);
            Match label=VisualLocator.uniqueAdaptive(gray,bear,VisualAnchor.near(anchor,-119,-184,12,-105),.78,false);
            if(label==null||Math.abs(label.width/(double)bear.cols()-unit)>.18*unit)continue;
            if(target!=null)return false;
            target=action;
        }
        if(target!=null){
            f.trapCard=true;
            f.rallyButtonX=(int)Math.round(target.x*f.screenWidth/rgba.cols());
            f.rallyButtonY=(int)Math.round(target.y*f.screenHeight/rgba.rows());
        }
        return !buttons.isEmpty();
    }

    // OCR also sees text in the map and chat behind the card. A text-only
    // result must still land on a live button, never a disabled gray control.
    static void checkTextButton(Mat rgba,BearFlow.Frame f){
        double sx=rgba.cols()/(double)f.screenWidth,sy=rgba.rows()/(double)f.screenHeight;
        if(f.trapCard){
            int hits=0;
            for(Rect area:HuntVision.orangeButtons(rgba)){
                if(Math.abs(f.rallyButtonX*sx-area.x-area.width*.5)<=area.width*.20
                        &&Math.abs(f.rallyButtonY*sy-area.y-area.height*.5)<=area.height*.30)hits++;
            }
            if(hits!=1){f.trapCard=false;f.rallyButtonX=f.rallyButtonY=0;}
        }
        if(f.rallyStartX>0&&!blueSides(rgba,f.rallyStartX*sx,f.rallyStartY*sy,rgba.cols()*.13)){
            f.rallyStartX=f.rallyStartY=0;
        }
    }

    static void dialog(Mat rgba,Mat gray,Map<String,Mat> templates,BearFlow.Frame f){
        Mat title=templates.get("rally_title"),button=templates.get("rally_start");
        int w=gray.cols(),h=gray.rows();
        // The same text appears twice. Only the lower one may be pressed.
        List<Match> titles=VisualLocator.findCompact(gray,title,new Rect(w/5,h/5,3*w/5,2*h/5),.85,4,true,null,null);
        Match target=null;
        for(Match t:titles){
            VisualAnchor anchor=VisualAnchor.from(t,title);
            Match start=VisualLocator.uniqueAdaptive(gray,button,VisualAnchor.near(anchor,-120,225,120,400),.84,true);
            if(start==null||Math.abs(start.x-t.x)>36*anchor.scale
                    ||Math.abs(start.width/(double)button.cols()-anchor.scale)>.18*anchor.scale
                    ||!blueSides(rgba,start.x,start.y,start.width*.68))continue;
            if(target!=null)return;
            target=start;
        }
        if(target!=null){
            f.rallyStartX=(int)Math.round(target.x*f.screenWidth/rgba.cols());
            f.rallyStartY=(int)Math.round(target.y*f.screenHeight/rgba.rows());
        }
    }
}
