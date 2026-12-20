package cn.local.winterbear;

import android.graphics.Bitmap;
import cn.local.automation.VisualLocator;
import cn.local.automation.VisualAnchor;
import android.graphics.BitmapFactory;
import org.opencv.android.Utils;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Related map, bear and error landmarks from the recording; no arbitrary confirmation. */
final class FeedbackVision implements AutoCloseable {
    private final Mat body,title,button,city,search,bear,plus,plusColor,bearTop,plusTop,plusTopColor;
    private final Mat deploy,deployColor;
    private final Mat bodyV2,buttonV2;
    private final Mat formationLabel;
    private final Mat lateBody,cancel;
    private final Mat[] preset=new Mat[6];
    // Cache only negative dialog checks. Both inputs used by the matcher
    // must be identical, including the colour that selects the button area.
    private static final class NoDialog {
        final Mat gray=new Mat(),colour=new Mat();
        boolean same(Mat page,Mat thumb){
            return gray.rows()==page.rows()&&Core.norm(gray,page,Core.NORM_INF)==0
                    &&colour.rows()==thumb.rows()&&colour.type()==thumb.type()
                    &&(thumb.empty()||Core.norm(colour,thumb,Core.NORM_INF)==0);
        }
        void remember(Mat page,Mat thumb){
            page.copyTo(gray);
            if(thumb.empty())colour.release();else thumb.copyTo(colour);
        }
        void release(){gray.release();colour.release();}
    }
    private final NoDialog clearFrame=new NoDialog(),clearLegacy=new NoDialog();
    interface Assets { InputStream open(String path) throws IOException; }
    FeedbackVision(Config config){this(config::openAsset);}
    FeedbackVision(Assets assets){body=load(assets,"troop_overflow");title=load(assets,"confirm_title");button=load(assets,"confirm_ok");bodyV2=load(assets,"troop_overflow_v2");buttonV2=load(assets,"confirm_ok_v2");formationLabel=load(assets,"formation");lateBody=load(assets,"rally_too_late");cancel=load(assets,"rally_cancel");city=load(assets,"map_city");search=load(assets,"map_search");bear=load(assets,"bear_label");plus=load(assets,"green_plus");plusColor=load(assets,"green_plus",true);bearTop=load(assets,"bear_label_top");plusTop=load(assets,"green_plus_top");plusTopColor=load(assets,"green_plus_top",true);deploy=load(assets,"deploy");deployColor=load(assets,"deploy",true);for(int i=0;i<6;i++)preset[i]=load(assets,"preset"+i);}
    private Mat load(Assets assets,String key){
        return load(assets,key,false);
    }
    private Mat load(Assets assets,String key,boolean color){
        try(InputStream in=assets.open("feedback/"+key+".png")){
            Bitmap image=BitmapFactory.decodeStream(in);Mat rgba=new Mat(),result=new Mat();
            try{Utils.bitmapToMat(image,rgba);Imgproc.cvtColor(rgba,result,color?Imgproc.COLOR_RGBA2RGB:Imgproc.COLOR_RGBA2GRAY);return result;}
            finally{image.recycle();rgba.release();}
        }catch(Exception e){return new Mat();}
    }
    private Point hit(Mat screen,Mat template,Rect region){
        boolean dialogButton=template==cancel||template==button||template==buttonV2;
        List<VisualLocator.Match> found=dialogButton
                ?VisualLocator.findCompact(screen,template,region,.88,1,true,null,null)
                :VisualLocator.findAdaptive(screen,template,region,.88,1,true);
        return found.isEmpty()?null:VisualAnchor.from(found.get(0),template);
    }
    private Point near(Mat screen,Mat template,Point anchor,double l,double t,double r,double b){return hit(screen,template,VisualAnchor.near(anchor,l,t,r,b));}
    void observe(Mat fullGray,BearFlow.Frame frame,int width,int height){
        observe(fullGray,null,frame,width,height,false);
    }
    void observeErrors(Mat fullGray,BearFlow.Frame frame,int width,int height){
        observe(fullGray,null,frame,width,height,true);
    }
    void observeErrors(Mat fullGray,Mat rgb,BearFlow.Frame frame,int width,int height){
        observe(fullGray,rgb,frame,width,height,true);
    }
    // Only narrow the multi-scale pass. The reference size is still checked
    // over the entire page, including colour-filtered or partially covered UI.
    private static Rect buttonBand(Mat thumb,Rect area,boolean orange){
        if(thumb.empty())return area;
        Mat mask=new Mat(),hierarchy=new Mat();
        List<MatOfPoint> contours=new ArrayList<>();
        try{
            int rows=area.y+area.height;
            if(orange)Core.inRange(thumb,new Scalar(165,28,0,0),new Scalar(255,186,116,255),mask);
            else Core.inRange(thumb,new Scalar(24,94,166,0),new Scalar(154,208,255,255),mask);
            Imgproc.findContours(mask,contours,hierarchy,Imgproc.RETR_EXTERNAL,Imgproc.CHAIN_APPROX_SIMPLE);
            int top=rows,bottom=0,left=area.width,right=0;
            for(MatOfPoint contour:contours){
                Rect r=Imgproc.boundingRect(contour);
                if(r.width<20||r.height<6||r.width<r.height*1.5||r.width>r.height*7
                        ||(r.y+r.height)*2<area.y||Imgproc.contourArea(contour)<r.area()*.40)continue;
                // Only the additional, scaled search uses these proposals. A
                // confirmation button is below the dialog text near the centre.
                // Exclude hero tiles near the top and the fixed bottom toolbar,
                // which otherwise expand the search across the entire page.
                // Allow the full 0.5x–2x range plus a shifted game viewport.
                int centreY=2*r.y+r.height;
                if(centreY<rows/2-64||centreY>rows/2+260)continue;
                int pad=Math.max(12,r.height);
                left=Math.min(left,2*r.x-2*pad);
                right=Math.max(right,2*(r.x+r.width)+2*pad);
                top=Math.min(top,2*r.y-pad);
                bottom=Math.max(bottom,2*(r.y+r.height)+pad);
            }
            if(top>=bottom)return null;
            top=Math.max(area.y,top);
            left=Math.max(0,left);
            return new Rect(left,top,Math.min(area.width,right)-left,Math.min(rows,bottom)-top);
        }finally{for(MatOfPoint c:contours)c.release();mask.release();hierarchy.release();}
    }
    private Point dialogButton(Mat gray,Mat template,Rect area,Rect band){
        if(band==area)return hit(gray,template,area);
        List<VisualLocator.Match> nativeSize=VisualLocator.find(gray,template,area,.88,1,true);
        if(!nativeSize.isEmpty())return VisualAnchor.from(nativeSize.get(0),template);
        if(band==null)return null;
        List<VisualLocator.Match> scaled=VisualLocator.findCompact(gray,template,band,.88,1,true,null,nativeSize);
        return scaled.isEmpty()?null:VisualAnchor.from(scaled.get(0),template);
    }
    private void observe(Mat fullGray,Mat rgb,BearFlow.Frame frame,int width,int height,boolean errorsOnly){
        if(!ReferenceLayout.supported(width,height))return;
        int rows=Math.round(height*324f/width);
        observeAt(fullGray,rgb,frame,width,height,rows,errorsOnly);
        int legacy=new ReferenceLayout(width,height).feedbackHeight();
        if(rows!=legacy&&!frame.troopOverflow&&!frame.rallyTooLate)observeAt(fullGray,rgb,frame,width,height,legacy,errorsOnly);
    }
    private void observeAt(Mat fullGray,Mat rgb,BearFlow.Frame frame,int width,int height,int rows,boolean errorsOnly){
        Mat small=new Mat(),thumb=new Mat();
        try{
            Imgproc.resize(fullGray,small,new Size(324,rows),0,0,Imgproc.INTER_AREA);
            if(rgb!=null&&!rgb.empty()&&rgb.channels()>=3)
                Imgproc.resize(rgb,thumb,new Size(162,rows/2),0,0,Imgproc.INTER_AREA);
            // Only skip a negative dialog search for a byte-identical input.
            // Always locate all actionable controls again on the new screenshot.
            NoDialog previous=rows==Math.round(height*324f/width)?clearFrame:clearLegacy;
            if(errorsOnly&&previous.same(small,thumb))return;
            // Find the short button first. Exhaustively matching long error
            // sentences on every normal map frame consumed most of the scan.
            Rect area=new Rect(0,rows/4,324,rows-rows/4);
            Point cancelButton=dialogButton(small,cancel,area,buttonBand(thumb,area,true));
            Point warning=cancelButton==null?null:near(small,lateBody,cancelButton,
                    -10-lateBody.cols()/2.,-135-lateBody.rows()/2.,140+lateBody.cols()/2.,-35+lateBody.rows()/2.);
            double warningScale=VisualAnchor.scale(warning);
            if(warning!=null&&cancelButton!=null&&warning.x-cancelButton.x>20*warningScale&&warning.x-cancelButton.x<110*warningScale&&cancelButton.y-warning.y>40*warningScale&&cancelButton.y-warning.y<125*warningScale){
                frame.rallyTooLate=true;frame.cancelX=(int)Math.round(cancelButton.x*width/324);frame.cancelY=(int)Math.round(cancelButton.y*height/rows);return;
            }
            if(!errorsOnly){
                frame.worldMapChrome|=hit(small,city,new Rect(220,rows*2/3,104,rows-rows*2/3))!=null&&hit(small,search,new Rect(55,rows*2/3,150,rows-rows*2/3))!=null;
                frame.formation|=formationAnchor(small,rows)!=null;
            }
            Mat[] bodies={body,bodyV2},buttons={button,buttonV2};
            Rect blue=buttonBand(thumb,area,false);
            for(int i=0;i<bodies.length;i++){
                Point ok=dialogButton(small,buttons[i],area,blue);
                Point text=ok==null?null:near(small,bodies[i],ok,-35-bodies[i].cols()/2.,-130-bodies[i].rows()/2.,35+bodies[i].cols()/2.,-35+bodies[i].rows()/2.);
                // Specific error + aligned button; the title may be covered by a floating control.
                double q=VisualAnchor.scale(text);
                if(text!=null&&ok!=null&&Math.abs(text.x-ok.x)<30*q&&ok.y-text.y>40*q&&ok.y-text.y<125*q){
                    frame.troopOverflow=true;frame.dialogOkX=(int)Math.round(ok.x*width/324);frame.dialogOkY=(int)Math.round(ok.y*height/rows);break;
                }
            }
            if(errorsOnly&&!frame.troopOverflow&&!frame.rallyTooLate)previous.remember(small,thumb);
        }finally{thumb.release();small.release();}
    }
    List<RallyOrder.Detection> rallies(Mat fullGray,Mat fullColor,int width,int height){
        return rallies(fullGray,fullColor,width,height,java.util.Collections.emptyList());
    }
    List<RallyOrder.Detection> rallies(Mat fullGray,Mat fullColor,int width,int height,List<RallyOrder.Detection> known){
        if(!ReferenceLayout.supported(width,height))return new ArrayList<>();
        int rows=Math.round(height*324f/width);
        List<RallyOrder.Detection> found=ralliesAt(fullGray,fullColor,width,height,rows,known);
        int legacy=new ReferenceLayout(width,height).feedbackHeight();
        return found.isEmpty()&&legacy!=rows?ralliesAt(fullGray,fullColor,width,height,legacy,known):found;
    }
    private List<RallyOrder.Detection> ralliesAt(Mat fullGray,Mat fullColor,int width,int height,int rows,List<RallyOrder.Detection> known){
        List<RallyOrder.Detection> result=new ArrayList<>();
        if(!ReferenceLayout.supported(width,height)||plusColor.empty())return result;
        Mat gray=new Mat(),color=new Mat();
        try{
            Imgproc.resize(fullGray,gray,new Size(324,rows),0,0,Imgproc.INTER_AREA);
            Imgproc.resize(fullColor,color,new Size(324,rows),0,0,Imgproc.INTER_AREA);
            Rect buttons=new Rect(227,144,97,rows-170);
            List<Point> green=greenHits(gray,color,plus,plusColor,buttons);
            for(Point p:greenHits(gray,color,plusTop,plusTopColor,buttons))if(green.stream().noneMatch(q->Math.abs(p.x-q.x)<=6&&Math.abs(p.y-q.y)<=6))green.add(p);
            for(Point join:green){
                if(known.stream().anyMatch(r->Math.hypot(r.joinX-join.x*width/324,r.joinY-join.y*height/rows)<width*.04))continue;
                int top=Math.max(144,(int)join.y-94),bottom=Math.min(rows-26,(int)join.y+94);
                if(bottom<=top)continue;
                Rect band=new Rect(0,top,120,bottom-top);
                Point target=hit(gray,bear,band);
                if(target==null)target=hit(gray,bearTop,band);
                if(target==null)continue;
                // A target between two buttons is not enough evidence for a row.
                if(green.stream().filter(p->Math.abs(p.y-join.y)<94).count()!=1)continue;
                result.add(new RallyOrder.Detection((int)Math.round(target.x*width/324),(int)Math.round(target.y*height/rows),(int)Math.round(join.x*width/324),(int)Math.round(join.y*height/rows),true,.88));
            }
        }finally{gray.release();color.release();}
        return result;
    }
    private List<Point> greenHits(Mat gray,Mat color,Mat shape,Mat expected,Rect region){
        List<Point> result=new ArrayList<>();if(expected.empty())return result;
        for(VisualLocator.Match match:VisualLocator.findRepeated(gray,shape,region,.88,8,true,
                candidate->VisualLocator.sameColor(color,expected,candidate,35)))result.add(new Point(match.x,match.y));
        return result;
    }
    private List<Point> repeated(Mat screen,Mat template,Rect region){
        List<Point> result=new ArrayList<>();
        for(VisualLocator.Match m:VisualLocator.findRepeated(screen,template,region,.88,8,true,null))result.add(VisualAnchor.from(m,template));
        return result;
    }
    private Point formationAnchor(Mat gray,int rows){
        Rect area=new Rect(0,80,200,Math.max(0,rows*2/3-80));
        // Normal layouts need a verified label and two leading flags, not
        // eight label matches at every possible render scale.
        List<VisualLocator.Match> nativeSize=VisualLocator.find(gray,formationLabel,area,.88,8,true);
        Point anchor=confirmedFormation(gray,nativeSize);
        if(anchor!=null)return anchor;
        return confirmedFormation(gray,VisualLocator.findAdaptive(gray,formationLabel,area,.88,8,true,null,nativeSize));
    }
    private Point confirmedFormation(Mat gray,List<VisualLocator.Match> labels){
        labels.sort(java.util.Comparator.comparingDouble(p->p.x));
        for(VisualLocator.Match match:labels){
            Point label=VisualAnchor.from(match,formationLabel);
            if(PresetHighlight.hasLeadingPair(i->near(gray,preset[i],label,-35+33.5*i,-73.5,-15+33.5*i,-52.5)!=null))return label;
        }return null;
    }
    // Used only when an enabled deploy button is already visible. Downsample
    // once and confirm the label together with two leading flags on this frame.
    boolean readFormation(Mat fullGray,int width,int height,BearFlow.Frame frame,Config config,boolean readPresets){
        if(!ReferenceLayout.supported(width,height))return false;
        int rows=Math.round(height*324f/width);
        Mat small=new Mat();
        try{
            Imgproc.resize(fullGray,small,new Size(324,rows),0,0,Imgproc.INTER_AREA);
            Point anchor=formationAnchor(small,rows);
            if(anchor==null)return false;
            if(readPresets)readFlags(small,anchor,frame,width,height,config,rows);
            return true;
        }finally{small.release();}
    }
    void formation(Mat fullGray,Mat fullColor,BearFlow.Frame frame,int width,int height,Config config,boolean readFlags){
        if(!frame.formation||frame.header||!ReferenceLayout.supported(width,height))return;
        if(frame.deploy){
            boolean complete=true;
            // This fallback only has templates for the first six slots.
            for(int i=0;i<preset.length;i++)complete&=frame.savedPreset[i];
            if(complete)return;
        }
        int rows=Math.round(height*324f/width);
        if(!readFlags||!frame.deploy)formationAt(fullGray,fullColor,frame,width,height,config,rows);
        int legacy=new ReferenceLayout(width,height).feedbackHeight();
        if(rows!=legacy)formationAt(fullGray,fullColor,frame,width,height,config,legacy);
    }
    private void formationAt(Mat fullGray,Mat fullColor,BearFlow.Frame frame,int width,int height,Config config,int rows){
        Mat gray=new Mat(),color=new Mat();
        try{
            Imgproc.resize(fullGray,gray,new Size(324,rows),0,0,Imgproc.INTER_AREA);
            Imgproc.resize(fullColor,color,new Size(324,rows),0,0,Imgproc.INTER_AREA);
            if(!frame.deploy){
                List<Point> buttons=greenHits(gray,color,deploy,deployColor,new Rect(180,rows/2,144,rows-rows/2));
                if(buttons.size()==1){Point p=buttons.get(0);frame.deploy=true;frame.deployX=(int)Math.round(p.x*width/324);frame.deployY=(int)Math.round(p.y*height/rows);}
            }
            Point anchor=formationAnchor(gray,rows);if(anchor==null)return;
            readFlags(gray,anchor,frame,width,height,config,rows);
        }finally{gray.release();color.release();}
    }
    private void readFlags(Mat gray,Point anchor,BearFlow.Frame frame,int width,int height,Config config,int rows){
            int[] x={29,63,96,129,163,196};
            boolean automatic=config.p.getBoolean("referenceLayout",false)&&!config.p.getBoolean("manualCalibration",false);
            for(int i=0;i<6;i++)if(!frame.savedPreset[i]&&(automatic||(Math.abs(config.p.getInt("presetX"+i,0)*324.0/width-x[i])<6&&Math.abs(config.p.getInt("presetY"+i,0)*rows/(double)height-128)<6))){
                Point p=near(gray,preset[i],anchor,x[i]-64,-73.5,x[i]-44,-52.5);
                if(p!=null){frame.savedPreset[i]=true;frame.presetX[i]=(int)Math.round(p.x*width/324);frame.presetY[i]=(int)Math.round(p.y*height/rows);}
            }
    }
    public void close(){clearFrame.release();clearLegacy.release();body.release();title.release();button.release();bodyV2.release();buttonV2.release();formationLabel.release();lateBody.release();cancel.release();city.release();search.release();bear.release();plus.release();plusColor.release();bearTop.release();plusTop.release();plusTopColor.release();deploy.release();deployColor.release();for(Mat p:preset)p.release();}
}
