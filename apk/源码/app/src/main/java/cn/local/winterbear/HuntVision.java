package cn.local.winterbear;

import android.graphics.Bitmap;
import cn.local.automation.VisualLocator;
import cn.local.automation.VisualAnchor;
import cn.local.automation.VisualTabStrip;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.opencv.android.Utils;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import static cn.local.winterbear.HuntFlow.*;

/** Normalizes icon size, then locates each page by related visual anchors. */
final class HuntVision implements AutoCloseable {
    interface Numbers { String text(Bitmap image,Rect region); }
    private final Map<String,Mat> templates=new HashMap<>();
    private final Map<String,Mat> mapColors=new HashMap<>();
    private final Map<String,Mat> tabLabels=new java.util.LinkedHashMap<>();
    private final Numbers numbers;
    // Only static level fields may reuse OCR. A new tab, target, dialog and
    // all timers/counters still need live evidence on every frame.
    static final class LevelReader implements Numbers {
        private final Numbers ocr;
        private int[] previous;
        private int width;
        private String result;
        LevelReader(Numbers ocr){this.ocr=ocr;}
        @Override public String text(Bitmap image,Rect region){
            int w=region.width(),h=region.height();
            if(w<=0||h<=0||region.left<0||region.top<0||region.right>image.getWidth()||region.bottom>image.getHeight())return "";
            if(w>512||h>192)return ocr.text(image,region);
            int[] pixels=new int[w*h];
            image.getPixels(pixels,0,w,region.left,region.top,w,h);
            if(width==w&&java.util.Arrays.equals(previous,pixels))return result;
            String text=ocr.text(image,region);
            int level=number(text);
            if(level>=1&&level<=99){previous=pixels;width=w;result=text;}
            return text;
        }
    }
    private final LevelReader searchLevel,targetLevel;
    private final FeedbackVision feedback;
    private final HuntGlyphs glyphs;
    private final MarchCounterVision marchDigits;
    private final Config config;
    private static final Pattern INTEGER=Pattern.compile("^[0-9]{1,5}$");
    HuntVision(FeedbackVision.Assets assets,Numbers numbers){this(assets,numbers,null);}
    HuntVision(Config config,Numbers numbers){this(config.assets(),numbers,config);}
    private HuntVision(FeedbackVision.Assets assets,Numbers numbers,Config config){
        this.numbers=numbers;this.config=config;feedback=new FeedbackVision(assets);glyphs=new HuntGlyphs(assets);marchDigits=new MarchCounterVision(assets);
        searchLevel=new LevelReader(numbers);targetLevel=new LevelReader(numbers);
        String[] names={"back","level_label","map_search","map_city","search","tab_beast","tab_giant","selection","level_minus","level_plus","rally_action","attack_action","rally_title","rally_start","formation","deploy","deploy_button","march","queue_title","queue_idle","queue_field","queue_hide","queue_show","energy_title","energy_label","energy_can","energy_use","energy_close","flag0","flag1","flag2","flag3","flag4","flag5"};
        for(String name:names)try(InputStream in=assets.open(name.equals("deploy_button")?"reference/deploy.png":(name.equals("back")?"reference/":"hunt/")+name+".png")){
            Bitmap b=BitmapFactory.decodeStream(in);Mat rgba=new Mat(),gray=new Mat();
            try{
                Utils.bitmapToMat(b,rgba);Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY);
                if(name.equals("map_city")||name.equals("map_search")){
                    Mat rgb=new Mat();Imgproc.cvtColor(rgba,rgb,Imgproc.COLOR_RGBA2RGB);mapColors.put(name,rgb);
                }
                // Built-in flag art contains an editable name; match only its
                // white symbol. Manual tab crops already isolate the named team.
                if(name.startsWith("flag")){
                    int slot=Integer.parseInt(name.substring(4));
                    if(config==null||!config.has("preset_marker"+slot)){
                        Mat symbol=gray.rowRange(0,15).clone();gray.release();gray=symbol;
                    }
                }
                if(name.equals("back")||name.equals("deploy_button")){Mat half=new Mat();Imgproc.resize(gray,half,new Size(),.5,.5,Imgproc.INTER_AREA);gray.release();gray=half;}
                templates.put(name,gray);
            }finally{b.recycle();rgba.release();}
        }catch(Exception e){throw new IllegalStateException("狩猎识别素材不完整："+name,e);}
        // Teams 7-12 have no bundled art; they are identified by the manual
        // tab crops saved in order from the advanced settings.
        for(int slot=6;slot<PresetOrder.COUNT;slot++){
            String name="flag"+slot;
            templates.put(name,new Mat());
            if(config==null||!config.has("preset_marker"+slot))continue;
            try(InputStream in=assets.open("hunt/"+name+".png")){
                Bitmap b=BitmapFactory.decodeStream(in);Mat rgba=new Mat(),gray=new Mat();
                try{Utils.bitmapToMat(b,rgba);Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY);templates.put(name,gray);}
                finally{b.recycle();rgba.release();}
            }catch(Exception ignored){}
        }
        for(String key:new String[]{"header"})try(InputStream in=assets.open("reference/"+key+".png")){
            Bitmap b=BitmapFactory.decodeStream(in);Mat rgba=new Mat(),gray=new Mat(),half=new Mat();
            try{Utils.bitmapToMat(b,rgba);Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY);Imgproc.resize(gray,half,new Size(),.5,.5,Imgproc.INTER_AREA);templates.put(key,half);}
            finally{b.recycle();rgba.release();gray.release();}
        }catch(Exception e){throw new IllegalStateException("页面返回素材不完整："+key,e);}
        Mat right=new Mat();Core.flip(templates.get("selection"),right,1);templates.put("selection_right",right);
        tabLabels.put("beast",templates.get("tab_beast"));tabLabels.put("giant",templates.get("tab_giant"));
    }
    static int number(String text){String s=text==null?"":text.replaceAll("\\s","");return INTEGER.matcher(s).matches()?Integer.parseInt(s):-1;}
    static int level(String text){
        java.util.regex.Matcher m=Pattern.compile("(?<![0-9])([0-9]{1,2})(?![0-9])").matcher(text==null?"":text);
        if(!m.find())return -1;int n=Integer.parseInt(m.group(1));return m.find()?-1:n;
    }
    private Point hit(Mat image,String key,int l,int t,int r,int b){
        return hit(image,key,l,t,r,b,.88);
    }
    private Point hit(Mat image,String key,int l,int t,int r,int b,double threshold){
        return hit(image,key,l,t,r,b,threshold,false);
    }
    private Point unique(Mat image,String key,int l,int t,int r,int b){
        return hit(image,key,l,t,r,b,.88,true);
    }
    private Point hit(Mat image,String key,int l,int t,int r,int b,double threshold,boolean unique){
        Mat template=templates.get(key);
        if(template==null||template.empty())return null;
        java.util.List<VisualLocator.Match> matches=VisualLocator.findAdaptive(image,template,new org.opencv.core.Rect(l,t,Math.max(0,r-l),Math.max(0,b-t)),threshold,unique?2:1,true);
        if(matches.isEmpty()||(unique&&matches.size()!=1))return null;
        return VisualAnchor.from(matches.get(0),template);
    }
    private Point near(Mat image,String key,Point anchor,double l,double t,double r,double b,boolean unique){
        org.opencv.core.Rect area=VisualAnchor.near(anchor,l,t,r,b);
        return hit(image,key,area.x,area.y,area.x+area.width,area.y+area.height,.88,unique);
    }
    private Point flagNear(Mat gray,Point formation,int slot,double scale){
        Mat template=templates.get("flag"+slot);
        if(template==null||template.empty())return null;
        double x,y;
        if(config!=null){
            int px=config.p.getInt("presetX"+slot,0),py=config.p.getInt("presetY"+slot,0);
            int fx=config.p.getInt("formationX",0),fy=config.p.getInt("formationY",0);
            if(px>0&&py>0&&fx>0&&fy>0){
                x=(px-fx)/scale;y=(py-fy)/scale;
                return near(gray,"flag"+slot,formation,x-22,y-27,x+22,y+27,false);
            }
        }
        x=-42+55.5*slot;y=-104;
        return near(gray,"flag"+slot,formation,x-22,y-27,x+22,y+27,false);
    }
    private Point formation(Mat gray,int rows,double scale){
        // “暂无战争增益” also contains this label. The left label owns the preset
        // row; the right caption cannot be used as its coordinate origin.
        java.util.List<VisualLocator.Match> candidates=VisualLocator.findAdaptive(gray,templates.get("formation"),new org.opencv.core.Rect(0,100,300,Math.max(0,rows*2/3-100)),.88,4,true);
        candidates.sort(java.util.Comparator.comparingDouble(m->m.x));
        for(VisualLocator.Match m:candidates){
            Point anchor=VisualAnchor.from(m,templates.get("formation"));
            if(PresetHighlight.hasLeadingPair(i->flagNear(gray,anchor,i,scale)!=null))return anchor;
        }
        return null;
    }
    private String read(Bitmap image,double scale,int l,int t,int r,int b){
        return read(image,scale,l,t,r,b,numbers);
    }
    private String read(Bitmap image,double scale,int l,int t,int r,int b,Numbers reader){
        Rect region=new Rect(Math.max(0,(int)Math.floor(l*scale)),Math.max(0,(int)Math.floor(t*scale)),Math.min(image.getWidth(),(int)Math.ceil(r*scale)),Math.min(image.getHeight(),(int)Math.ceil(b*scale)));
        return region.width()>0&&region.height()>0?reader.text(image,region):"";
    }
    private void point(Frame f,Kind k,Point p,double s){if(p!=null)f.point(k,(int)Math.round(p.x*s),(int)Math.round(p.y*s));}
    private boolean green(Mat color,Point p){if(p==null)return false;int x=(int)Math.round(p.x-28*VisualAnchor.scale(p)),y=(int)Math.round(p.y);if(x<0||y<0||x>=color.cols()||y>=color.rows())return false;double[] v=color.get(y,x);return v!=null&&v[1]>v[0]*1.25&&v[1]>v[2]*1.1;}
    private boolean orangeAction(Mat color,Point p){
        if(p==null)return false;
        int orange=0,total=0;
        // Sample the button fill on both sides of its text, not the white label.
        for(int dx:new int[]{-65,-55,55,65})for(int dy:new int[]{-4,0,4}){
            int x=(int)Math.round(p.x+dx*VisualAnchor.scale(p)),y=(int)Math.round(p.y+dy*VisualAnchor.scale(p));
            if(x<0||y<0||x>=color.cols()||y>=color.rows())continue;
            double[] v=color.get(y,x);total++;
            if(v[0]>180&&v[1]>40&&v[1]<180&&v[0]>v[1]*1.4&&v[2]<80)orange++;
        }
        return total==12&&orange>=9;
    }
    Frame navigation(Bitmap image){return observe(image,Mode.GIANT,true,Phase.MAP);}
    // Recovery must check for the previous task's deployment page first.
    // On a clear field, consume the ordinary panel from this same capture.
    MarchPanel initialBearMap(Bitmap image,Mat small,Mat gray,int rows){
        if(!ReferenceLayout.supported(image.getWidth(),image.getHeight())||blueDeploy(gray,small)!=null)return null;
        return mapPanel(image,small,gray,rows);
    }
    MarchPanel mapPanel(Bitmap image){
        if(!ReferenceLayout.supported(image.getWidth(),image.getHeight()))return null;
        int rows=(int)Math.round(image.getHeight()*540.0/image.getWidth());
        Mat rgba=new Mat(),small=new Mat(),gray=new Mat();
        try{Utils.bitmapToMat(image,rgba);Imgproc.resize(rgba,small,new Size(540,rows),0,0,Imgproc.INTER_AREA);Imgproc.cvtColor(small,gray,Imgproc.COLOR_RGBA2GRAY);
            FieldMap map=fieldMap(image,gray,small,rows,true);
            return map==null?null:map.panel;}
        finally{rgba.release();small.release();gray.release();}
    }
    /** Reuses the frame's already-normalized 540-wide maps; no second bitmap decode. */
    MarchPanel mapPanel(Bitmap image,Mat small,Mat gray,int rows){
        if(nativeBearMap(small,gray,rows))return locateMarchPanel(image,gray,small);
        FieldMap map=fieldMap(image,gray,small,rows,true);
        return map==null?null:map.panel;
    }
    // Two distinct controls at the reference scale can establish the map.
    // Never carry their positions between screenshots. Ambiguous, covered
    // or scaled controls still go through the full field/drawer checks.
    private boolean nativeBearMap(Mat small,Mat gray,int rows){
        Mat city=templates.get("map_city"),search=templates.get("map_search");
        if(city==null||search==null)return false;
        VisualLocator.Match c=VisualLocator.unique(gray,city,
                new org.opencv.core.Rect(390,rows*2/3,150,rows-rows*2/3),.88,true);
        if(c==null)return false;
        VisualLocator.Match s=VisualLocator.unique(gray,search,
                new org.opencv.core.Rect(0,rows/2,120,rows-100-rows/2),.88,true);
        if(s==null||c.x-s.x<=300||c.y-s.y<=150||c.y-s.y>=450)return false;
        Mat rgb=new Mat();
        try{
            Imgproc.cvtColor(small,rgb,Imgproc.COLOR_RGBA2RGB);
            return VisualLocator.sameColor(rgb,mapColors.get("map_city"),c,25);
        }finally{rgb.release();}
    }
    // The target check consumes only map identity and drawer visibility. Keep
    // the normal map controls, including the march fallback if city is hidden.
    MarchPanel trapMap(Bitmap image,Mat small,Mat gray,int rows){
        if(nativeBearMap(small,gray,rows))
            return MarchPanel.drawerTabBand(small)==null?MarchPanel.uncertain():locateMarchPanel(image,gray,small);
        FieldMap map=fieldMap(image,gray,small,rows,false);
        if(map==null)return null;
        if(map.panel!=null)return map.panel;
        if(MarchPanel.drawerTabBand(small)!=null)return locateMarchPanel(image,gray,small);
        return MarchPanel.uncertain();
    }
    Frame observe(Bitmap image,Mode mode){return observe(image,mode,Phase.MAP);}
    Frame verifyDispatch(Bitmap image,Mode mode){return observe(image,mode,Phase.VERIFY);}
    Frame observe(Bitmap image,Mode mode,Phase phase){return observe(image,mode,false,phase);}
    private boolean readRejection(Mat gray,Mat rgba,Frame frame){
        BearFlow.Frame error=new BearFlow.Frame();
        feedback.observeErrors(gray,rgba,error,frame.width,frame.height);
        if(!error.troopOverflow&&!error.rallyTooLate)return false;
        frame.page=Page.ERROR;
        frame.rejection=error.rallyTooLate?Rejection.TOO_LATE:Rejection.TROOP_LIMIT;
        frame.point(Kind.DISMISS,error.rallyTooLate?error.cancelX:error.dialogOkX,error.rallyTooLate?error.cancelY:error.dialogOkY);
        return true;
    }
    /** After a confirmed rejection, a fresh, verified Back target is all the
     * controller can use. Avoid searching for every possible modal first. */
    private boolean returnPage(Mat gray,Frame f,double scale){
        Point back=unique(gray,"back",0,0,150,gray.rows()/2);
        if(back==null)return false;
        if(near(gray,"header",back,12,-32,170,32,false)!=null){
            f.page=Page.ALLIANCE;
        }else{
            Point form=near(gray,"formation",back,10,123,145,201,false);
            if(form==null||!PresetHighlight.hasLeadingPair(i->flagNear(gray,form,i,scale)!=null))return false;
            f.page=Page.FORMATION;
        }
        point(f,Kind.BACK,back,scale);
        return true;
    }
    private Point blueDeploy(Mat gray,Mat color){
        Point found=null;
        for(org.opencv.core.Rect area:buttonSurfaces(color,true)){
            int x=Math.max(area.x,220),y=Math.max(area.y,gray.rows()/2);
            int right=area.x+area.width,bottom=area.y+area.height;
            if(right<=x||bottom<=y)continue;
            Point p=unique(gray,"deploy_button",x,y,right,bottom);
            if(p==null)p=unique(gray,"deploy",x,y,right,bottom);
            if(p==null||!blueButtonFill(color,p))continue;
            if(found!=null)return null;
            found=p;
        }
        return found;
    }
    private boolean readFormation(Bitmap image,Mat gray,Mat color,Frame f,double s,Point form,Point back,boolean fast){
        int rows=gray.rows();
        Point deploy=fast?blueDeploy(gray,color):unique(gray,"deploy",220,rows/2,540,rows);
        // The larger sample retains context when scaling has blurred the text.
        if(!fast&&deploy==null)deploy=unique(gray,"deploy_button",220,rows/2,540,rows);
        if(deploy==null)return false;
        int flags=0;
        for(int i=0;i<f.presets.length;i++){
            Point flag=flagNear(gray,form,i,s);
            if(flag!=null){flags++;f.presets[i]=true;f.flags[i]=new int[]{(int)Math.round(flag.x*s),(int)Math.round(flag.y*s)};}
        }
        if(flags<2)return false;
        PresetHighlight active=PresetHighlight.read(image,f.presets,i->f.flags[i][0],i->f.flags[i][1]);
        f.activePreset=active.slot;
        if(active.slot>=0){f.presets[active.slot]=true;f.flags[active.slot]=new int[]{active.x,active.y};}
        f.page=Page.FORMATION;point(f,Kind.DEPLOY,deploy,s);
        point(f,Kind.BACK,back,s);
        int redY=(int)Math.round(deploy.y+27*VisualAnchor.scale(deploy)),redX=(int)Math.round(deploy.x+8*VisualAnchor.scale(deploy));
        double[] red=redY>=0&&redX>=0&&redY<rows&&redX<540?color.get(redY,redX):null;
        f.lowEnergy=red!=null&&red[0]>red[1]*1.4;
        return true;
    }
    private Frame observe(Bitmap image,Mode mode,boolean navigation,Phase phase){
        Frame f=new Frame();int w=image.getWidth(),h=image.getHeight();f.width=w;f.height=h;if(!ReferenceLayout.supported(w,h))return f;
        double s=w/540.;int rows=(int)Math.round(h/s);
        Mat rgba=new Mat(),small=new Mat(),gray=new Mat();
        try{
            Utils.bitmapToMat(image,rgba);Imgproc.resize(rgba,small,new Size(540,rows),0,0,Imgproc.INTER_AREA);Imgproc.cvtColor(small,gray,Imgproc.COLOR_RGBA2GRAY);
            // The map and the alliance header can still match behind a dimmed dialog.
            boolean searching=phase==Phase.SEARCH||phase==Phase.RESULT;
            boolean checkFirst=searching||phase==Phase.RALLY||phase==Phase.FORMATION||phase==Phase.SEND
                    ||phase==Phase.VERIFY||phase==Phase.RECOVER;
            if(checkFirst&&readRejection(gray,small,f))return f;
            // A bear run can restart on the formation left by the previous
            // task. Do not exhaust all map, energy and hunt templates while
            // the one-second lifetime of the return arrow is running out.
            if(navigation&&blueDeploy(gray,small)!=null&&returnPage(gray,f,s)){
                // A matching modal supersedes the page behind it.
                readRejection(gray,small,f);
                return f;
            }
            if(searching){
                // An open target can leave the entire search drawer visible.
                if(observeTarget(image,s,gray,small,f))return f;
                if(phase==Phase.SEARCH&&observeSearch(image,s,gray,small,f,mode))return f;
            }
            if(phase==Phase.RECOVER&&returnPage(gray,f,s))return f;
            // The pending giant launch has only one legal target. Check the
            // title/button pair before searching for unrelated pages. The
            // button must be undimmed to take this shortcut.
            if(phase==Phase.RALLY&&launchWindow(gray,small,f,s))return f;
            if(phase==Phase.FORMATION||phase==Phase.SEND){
                // An undimmed deploy button, Back, formation label and two
                // flags must agree before skipping the map and modal searches.
                Point arrow=unique(gray,"back",0,0,150,rows/2);
                Point anchor=arrow==null?null:near(gray,"formation",arrow,10,123,145,201,false);
                if(anchor!=null&&PresetHighlight.hasLeadingPair(i->flagNear(gray,anchor,i,s)!=null)
                        &&readFormation(image,gray,small,f,s,anchor,arrow,true))return f;
            }
            // Most loop frames are the map. Identify its two independent controls
            // before searching every modal/page pyramid. The opaque bottom bar's
            // color rejects dimmed dialog backdrops. The translucent search icon
            // uses shape, since the moving terrain changes its background color.
            // On return only confirm the map. The next two MAP frames must
            // independently establish capacity before another hunt can start.
            boolean readQueue=!navigation&&phase!=Phase.RECOVER;
            FieldMap map=fieldMap(image,gray,small,rows,readQueue);
            if(map!=null){
                f.page=Page.MAP;point(f,Kind.OPEN,map.search,s);
                if(readQueue){
                    readMarchPanel(image,s,gray,map.panel,f);
                    if(phase==Phase.VERIFY && !f.queueDrawer && f.used<0)
                        point(f,Kind.SHOW_QUEUE,unique(gray,"queue_show",0,rows/4,70,rows*3/4),s);
                }
                return f;
            }
            if(!checkFirst&&readRejection(gray,small,f))return f;
            Point back=hit(gray,"back",0,0,150,rows/2);
            if(back!=null&&hit(gray,"header",0,0,420,rows/2)!=null){
                f.page=Page.ALLIANCE;point(f,Kind.BACK,back,s);return f;
            }
            // A clear search drawer has three independent, unobscured controls.
            // Check it before unrelated modal pyramids, without treating the
            // dimmed/covered drawer behind a target card as the foreground page.
            if(!searching&&observeTarget(image,s,gray,small,f))return f;
            if(phase!=Phase.SEARCH&&observeSearch(image,s,gray,small,f,mode))return f;
            Point title=unique(gray,"energy_title",50,60,510,rows-250);
            Point label=title==null?null:near(gray,"energy_label",title,-160,30,-25,105,false);
            if(title!=null&&label!=null&&label.y-title.y>35*VisualAnchor.scale(title)&&label.y-title.y<100*VisualAnchor.scale(title)){
                f.page=Page.ENERGY;
                Point use=near(gray,"energy_use",VisualAnchor.at(title,title.x,label.y),79.5,140,239.5,320,true);
                Point can=use==null?null:near(gray,"energy_can",use,-410,-50,-310,40,false);
                Point close=near(gray,"energy_close",title,190,-25,255,25,false);
                if(use!=null&&can!=null&&green(small,use)){
                    point(f,Kind.USE,use,s);
                    org.opencv.core.Rect stock=VisualAnchor.near(VisualAnchor.at(title,can.x,use.y),6,15,38,35);
                    f.stock=number(read(image,s,stock.x,stock.y,stock.x+stock.width,stock.y+stock.height));
                }
                org.opencv.core.Rect value=VisualAnchor.near(VisualAnchor.at(title,title.x,label.y),-18.5,27,63.5,52);
                String energy=read(image,s,value.x,value.y,value.x+value.width,value.y+value.height).replaceAll("\\s","");
                java.util.regex.Matcher m=Pattern.compile("^([0-9]{1,4})[/／]200$").matcher(energy);if(m.matches())f.energy=Integer.parseInt(m.group(1));
                point(f,Kind.CLOSE,close,s);return f;
            }
            if(observeRally(gray,small,f,s,phase==Phase.RALLY))return f;
            Point form=formation(gray,rows,s);
            // After rejection the deploy control may be disabled. The formation
            // label + leading flags identify this page, but authorize only Back.
            if(phase==Phase.RECOVER&&form!=null){
                f.page=Page.FORMATION;
                point(f,Kind.BACK,unique(gray,"back",0,0,150,(int)form.y-110),s);
                return f;
            }
            if(form!=null)readFormation(image,gray,small,f,s,form,unique(gray,"back",0,0,150,(int)form.y-110),false);
            return f;
        }finally{rgba.release();small.release();gray.release();}
    }
    private boolean launchWindow(Mat gray,Mat color,Frame f,double s){
        Point launch=null;
        for(org.opencv.core.Rect area:buttonSurfaces(color,true)){
            Point button=unique(gray,"rally_start",area.x,area.y,area.x+area.width,area.y+area.height);
            if(button==null||!blueButtonFill(color,button))continue;
            Point title=near(gray,"rally_title",button,-125,-430,125,-215,true);
            if(title==null||Math.abs(button.x-title.x)>55*VisualAnchor.scale(title)
                    ||button.y-title.y<=240*VisualAnchor.scale(title)
                    ||button.y-title.y>=400*VisualAnchor.scale(title))continue;
            if(launch!=null)return false;
            launch=button;
        }
        if(launch==null)return false;
        f.page=Page.RALLY;point(f,Kind.LAUNCH,launch,s);
        return true;
    }
    private boolean observeRally(Mat gray,Mat color,Frame f,double s,boolean launching){
        // Both labels say 发起集结. Only a unique pair in the expected vertical
        // order is usable. A title on its own is never a tap target.
        Point title=null,launch=null;
        org.opencv.core.Rect area=new org.opencv.core.Rect(40,100,480,Math.max(0,gray.rows()-350));
        Mat heading=templates.get("rally_title");
        for(VisualLocator.Match m:VisualLocator.findAdaptive(gray,heading,area,.88,4,true)){
            Point candidate=VisualAnchor.from(m,heading);
            Point button=near(gray,"rally_start",candidate,-120,230,120,410,true);
            if(button==null)continue;
            if(launch!=null)return false;
            title=candidate;launch=button;
        }
        if(title==null||launch.y-title.y<=240*VisualAnchor.scale(title)
                ||launch.y-title.y>=400*VisualAnchor.scale(title))return false;
        if(launching&&!blueButtonFill(color,launch))return false;
        f.page=Page.RALLY;point(f,Kind.LAUNCH,launch,s);
        if(!launching)point(f,Kind.BACK,near(gray,"energy_close",title,180,-30,250,30,false),s);
        return true;
    }
    private boolean observeTarget(Bitmap image,double scale,Mat gray,Mat rgba,Frame f){
        // Target cards can leave all search controls visible behind them.
        // Their own action + level pair always takes precedence over the drawer.
        Point rally=null,attack=null;
        // Locate candidate button surfaces from this frame, then read their
        // labels. No full-screen multi-scale search for two absent words on
        // every search-drawer or formation frame.
        for(org.opencv.core.Rect area:orangeButtons(rgba)){
            Point r=unique(gray,"rally_action",area.x,area.y,area.x+area.width,area.y+area.height);
            Point a=unique(gray,"attack_action",area.x,area.y,area.x+area.width,area.y+area.height);
            if(r!=null){if(rally!=null)return false;rally=r;}
            if(a!=null){if(attack!=null)return false;attack=a;}
        }
        Point action=rally!=null&&attack==null?rally:attack!=null&&rally==null?attack:null;
        Point prefix=action==null?null:near(gray,"level_label",action,-105,-205,30,-125,false);
        if(prefix==null||!orangeAction(rgba,action))return false;
        f.page=rally!=null?Page.GIANT:Page.BEAST;point(f,Kind.TARGET,action,scale);
        double q=VisualAnchor.scale(prefix);
        f.level=glyphs.level(image,scale,(int)Math.round(prefix.x+templates.get("level_label").cols()*q/2.),(int)Math.round(prefix.y),q,targetLevel);
        f.point(Kind.BACK,(int)(Math.max(8,action.x-250*q)*scale),(int)((prefix.y-70*q)*scale));return true;
    }
    private Point searchButton(Mat gray,Mat rgba){
        Point found=null;
        for(org.opencv.core.Rect area:buttonSurfaces(rgba,true)){
            if(area.y+area.height<gray.rows()/2)continue;
            Point p=unique(gray,"search",area.x,Math.max(area.y,gray.rows()/2),area.x+area.width,area.y+area.height);
            if(p==null||!blueButtonFill(rgba,p))continue;
            if(found!=null)return null;
            found=p;
        }
        if(found!=null)return found;
        // Keep the wide scan for patterned buttons without a solid contour.
        Mat label=templates.get("search");
        java.util.List<VisualLocator.Match> hits=VisualLocator.findAdaptive(gray,label,
                new org.opencv.core.Rect(0,gray.rows()/2,gray.cols(),gray.rows()-gray.rows()/2),.88,2,true,
                m->blueButtonFill(rgba,VisualAnchor.from(m,label)));
        return hits.size()==1?VisualAnchor.from(hits.get(0),label):null;
    }
    private boolean observeSearch(Bitmap image,double scale,Mat gray,Mat rgba,Frame f,Mode mode){
        Point search=searchButton(gray,rgba);
        if(search==null)return false;
        // Plus/minus change between blue and grey at the level limits.
        // Match their shape; the search button already confirms foreground colour.
        Point less=near(gray,"level_minus",search,-270,-165,-155,-75,false);
        Point more=near(gray,"level_plus",search,35,-165,145,-75,false);
        double q=VisualAnchor.scale(search);
        if(less==null||more==null||Math.abs(less.y-more.y)>12*q)return false;
        org.opencv.core.Rect band=VisualAnchor.near(search,0,-255,1,-150);
        // The row's vertical relationship is retained, but its entire visible
        // width is searched. Seasonal entries may appear/disappear/reorder.
        band.x=0;band.width=gray.cols();
        Map<String,VisualTabStrip.Tab> tabs=VisualTabStrip.find(gray,tabLabels,band,
                templates.get("selection"),templates.get("selection_right"),.88);
        if(tabs.isEmpty())return false;
        VisualTabStrip.Tab beast=tabs.get("beast"),giant=tabs.get("giant");
        if(beast!=null&&giant!=null&&Math.abs(beast.label.y-giant.label.y)>20*q)return false;
        f.page=Page.SEARCH;point(f,Kind.SEARCH,search,scale);
        VisualTabStrip.Tab desired=mode==Mode.GIANT?giant:beast;
        if(desired!=null)point(f,Kind.CATEGORY,desired.label,scale);
        boolean b=beast!=null&&beast.selected,g=giant!=null&&giant.selected;
        if(b!=g)f.category=b?Mode.BEAST.ordinal():Mode.GIANT.ordinal();
        org.opencv.core.Rect value=VisualAnchor.near(VisualAnchor.at(search,less.x,less.y),373,-19,436,13);
        // Only read the level after the requested tab is confirmed selected.
        // Otherwise this could read the previous category's level needlessly.
        if(f.category==mode.ordinal())f.level=number(read(image,scale,value.x,value.y,value.x+value.width,value.y+value.height,searchLevel));
        point(f,Kind.LESS,less,scale);point(f,Kind.MORE,more,scale);
        double tabY=tabs.values().iterator().next().label.y;
        f.point(Kind.BACK,(int)(search.x*scale),(int)(Math.max(30,tabY-200*q)*scale));
        return true;
    }
    private boolean blueButtonFill(Mat rgb,Point label){
        // Validate the solid button fill away from glyph edges. Comparing each
        // text pixel's RGB would reintroduce sensitivity to 1 px raster changes.
        double q=VisualAnchor.scale(label);int clear=0;
        for(int dx:new int[]{-80,-60,60,80})for(int dy:new int[]{-6,0,6}){
            int x=(int)Math.round(label.x+dx*q),y=(int)Math.round(label.y+dy*q);
            if(x<0||y<0||x>=rgb.cols()||y>=rgb.rows())return false;
            double[] color=rgb.get(y,x);
            if(color[2]>185&&color[1]>110&&color[2]>color[0]*1.25)clear++;
        }
        return clear>=10;
    }
    boolean bearControls(Mat rgba,Mat gray,FeedbackVision.Assets assets,boolean card,BearFlow.Frame f){
        if(card)return TrapCardVision.card(rgba,gray,templates,assets,f);
        TrapCardVision.dialog(rgba,gray,templates,f);
        return true;
    }
    static java.util.List<org.opencv.core.Rect> orangeButtons(Mat rgba){
        return buttonSurfaces(rgba,false);
    }
    private static java.util.List<org.opencv.core.Rect> buttonSurfaces(Mat rgba,boolean blue){
        java.util.List<org.opencv.core.Rect> result=new java.util.ArrayList<>();
        java.util.List<MatOfPoint> contours=new java.util.ArrayList<>();Mat mask=new Mat(),hierarchy=new Mat();
        try{
            if(blue)Core.inRange(rgba,new Scalar(24,100,178,0),new Scalar(142,208,255,255),mask);
            else Core.inRange(rgba,new Scalar(180,40,0,0),new Scalar(255,180,80,255),mask);
            Imgproc.findContours(mask,contours,hierarchy,Imgproc.RETR_EXTERNAL,Imgproc.CHAIN_APPROX_SIMPLE);
            for(MatOfPoint contour:contours){
                org.opencv.core.Rect r=Imgproc.boundingRect(contour);
                double aspect=r.width/(double)Math.max(1,r.height);
                if(r.width<rgba.cols()*.12||r.height<rgba.cols()*.02||aspect<1.8||aspect>12||Imgproc.contourArea(contour)<r.area()*.65)continue;
                int pad=Math.max(3,r.height/6),l=Math.max(0,r.x-pad),t=Math.max(0,r.y-pad);
                result.add(new org.opencv.core.Rect(l,t,Math.min(rgba.cols(),r.x+r.width+pad)-l,Math.min(rgba.rows(),r.y+r.height+pad)-t));
            }
            return result;
        }finally{for(MatOfPoint c:contours)c.release();mask.release();hierarchy.release();}
    }
    private static final class FieldMap {
        final Point search;final MarchPanel panel;
        FieldMap(Point search,MarchPanel panel){this.search=search;this.panel=panel;}
    }
    private FieldMap fieldMap(Bitmap image,Mat gray,Mat rgba,int rows,boolean needPanel){
        Mat rgb=new Mat();
        try{
            Imgproc.cvtColor(rgba,rgb,Imgproc.COLOR_RGBA2RGB);
            Point city=mapControl(gray,rgb,"map_city",new org.opencv.core.Rect(390,rows*2/3,150,rows-rows*2/3));
            Point entry;MarchPanel panel=null;
            if(city==null){
                entry=mapControl(gray,rgb,"map_search",new org.opencv.core.Rect(0,rows/2,120,rows/2-100));
                if(entry==null)return null;
                panel=locateMarchPanel(image,gray,rgba);
                if(!panel.hasCount() && hit(gray,"march",0,0,gray.cols()/3,rows*2/3,.88)==null)return null;
            }else{
                entry=unique(gray,"map_search",0,rows/2,120,rows-100);
                if(entry==null){
                    // A large open roster can cover search. Its own title and close handle
                    // plus the undimmed city button identify the map. Close it before search.
                    MarchPanel drawer=locateMarchPanel(image,gray,rgba);
                    return drawer.drawer && drawer.drawerHandle!=null?new FieldMap(null,drawer):null;
                }
                if(city.x-entry.x<=300 || city.y-entry.y<=150 || city.y-entry.y>=450)return null;
            }
            return new FieldMap(entry,needPanel?(panel==null?locateMarchPanel(image,gray,rgba):panel):null);
        }finally{rgb.release();}
    }
    private Point mapControl(Mat gray,Mat rgb,String name,org.opencv.core.Rect area){
        java.util.List<VisualLocator.Match> found=VisualLocator.findAdaptive(gray,templates.get(name),area,.88,2,true,
                m->VisualLocator.sameColor(rgb,mapColors.get(name),m,25));
        return found.size()==1?VisualAnchor.from(found.get(0),templates.get(name)):null;
    }
    private MarchPanel locateMarchPanel(Bitmap image,Mat gray,Mat rgba){
        Mat label=templates.get("march");
        if(label==null || label.empty())return MarchPanel.uncertain();
        org.opencv.core.Rect area=new org.opencv.core.Rect(0,0,gray.cols()/3,gray.rows()*2/3);
        // "增加行军队列" contains the same word as the heading. Rank complete
        // heading + x/N pairs, never just the strongest occurrence of that word.
        // Compression can soften the heading over a moving map. Weak candidates
        // may nominate a digit crop, never a standalone heading or an OCR guess.
        java.util.List<VisualLocator.Match> proposals=VisualLocator.find(gray,label,area,.64,8,true);
        java.util.List<VisualLocator.Match> initial=new java.util.ArrayList<>();
        for(VisualLocator.Match m:proposals)if(m.confidence>=.72)initial.add(m);
        Point heading=initial.isEmpty()?null:VisualAnchor.from(initial.get(0),label);
        MarchPanel drawer=locateDrawer(gray,rgba,heading);
        if(drawer!=null)return drawer;
        java.util.Map<String,MarchPanel> checked=new HashMap<>();
        Point[] fallbackHeading={heading};
        java.util.function.Function<VisualLocator.Match,MarchPanel> verify=m->{
            Point anchor=VisualAnchor.from(m,label);MarchPanel candidate=new MarchPanel(anchor,0);
            if(fallbackHeading[0]==null&&m.confidence>=.72)fallbackHeading[0]=anchor;
            Rect region=candidate.counter(image,image.getWidth()/540.0);
            String key=region.left+","+region.top+","+region.right+","+region.bottom;
            if(checked.containsKey(key))return checked.get(key);
            if(checked.size()>=24)return null;
            // Only the lightweight pixel counter runs per candidate. ML Kit is
            // reserved for a single unambiguous heading after this search.
            int[] count=marchDigits.readPair(image,region);
            MarchPanel result=count==null?null:new MarchPanel(anchor,count[0],count[1]);
            checked.put(key,result);return result;
        };
        MarchPanel selected=null;
        for(VisualLocator.Match m:proposals){
            MarchPanel candidate=verify.apply(m);if(candidate==null)continue;
            if(selected!=null && (selected.used!=candidate.used || selected.capacity!=candidate.capacity))return MarchPanel.uncertain();
            if(selected==null)selected=candidate;
        }
        if(selected!=null)return selected;
        // Discover a changed render size only when the original-size candidates
        // did not yield a complete counter. The callback does no OCR/network work.
        java.util.List<VisualLocator.Match> adaptive=VisualLocator.findAdaptive(gray,label,area,.72,1,true,
                m->verify.apply(m)!=null,initial);
        if(!adaptive.isEmpty()){
            VisualLocator.Match seed=adaptive.get(0);selected=verify.apply(seed);
            Mat scaled=new Mat();
            try{
                Imgproc.resize(label,scaled,new Size(seed.width,seed.height),0,0,seed.width<label.cols()?Imgproc.INTER_AREA:Imgproc.INTER_CUBIC);
                for(VisualLocator.Match m:VisualLocator.find(gray,scaled,area,.72,8,true)){
                    MarchPanel candidate=verify.apply(m);if(candidate==null)continue;
                    if(selected.used!=candidate.used || selected.capacity!=candidate.capacity)return MarchPanel.uncertain();
                }
            }finally{scaled.release();}
            return selected;
        }
        // Preserve one OCR fallback for genuinely unclear digits. Multiple
        // headings without a valid pair are ambiguous, not an empty march list.
        if(initial.size()>1)return MarchPanel.uncertain();
        heading=fallbackHeading[0];
        if(heading!=null)return new MarchPanel(heading,0);
        MarchPanel rows=MarchPanel.fromRows(rgba);
        // A possible heading without a reliable counter is not proof of zero.
        return rows.absent()&&!proposals.isEmpty()?MarchPanel.uncertain():rows;
    }

    private MarchPanel locateDrawer(Mat gray,Mat rgba,Point heading){
        Point tab=MarchPanel.drawerTabBand(rgba);
        if(tab==null)return null;
        // Limit title matching to the header above the first row. Each numbered
        // queue below also contains the title, so a full-screen match is ambiguous.
        Point title=heading==null?null:near(gray,"queue_title",heading,-80,-35,106,35,true);
        if(title==null)title=near(gray,"queue_title",tab,-280,8,-85,78,true);
        if(title==null)return null;
        Point field=near(gray,"queue_field",title,80,-82,295,-7,true);
        Point handle=near(gray,"queue_hide",title,180,65,355,280,true);
        return new MarchPanel(MarchPanel.fieldSelected(rgba,field) && sixIdleRows(gray,title),handle);
    }

    private boolean sixIdleRows(Mat gray,Point title){
        Mat label=templates.get("queue_idle");
        java.util.List<VisualLocator.Match> hits=VisualLocator.findRepeated(gray,label,
                VisualAnchor.near(title,15,22,190,400),.88,7,true,null);
        if(hits.size()!=6)return false;
        hits.sort(java.util.Comparator.comparingDouble(m->m.y));
        double pitch=(hits.get(5).y-hits.get(0).y)/5.0;
        double scale=VisualAnchor.scale(title);
        if(pitch<39*scale || pitch>72*scale)return false;
        for(int i=1;i<6;i++){
            if(Math.abs(hits.get(i).x-hits.get(0).x)>pitch*.22 ||
                    Math.abs(hits.get(i).y-hits.get(i-1).y-pitch)>pitch*.22)return false;
        }
        return true;
    }
    // Entry for isolated panel replays with a pre-normalized grayscale frame.
    void observeMarchPanel(Bitmap image,double scale,Mat gray,Frame f){
        Mat rgba=new Mat(),small=new Mat();
        try{
            Utils.bitmapToMat(image,rgba);Imgproc.resize(rgba,small,gray.size(),0,0,Imgproc.INTER_AREA);
            readMarchPanel(image,scale,gray,locateMarchPanel(image,gray,small),f);
        }finally{rgba.release();small.release();}
    }
    private void readMarchPanel(Bitmap image,double scale,Mat gray,MarchPanel panel,Frame f){
        if(panel.countConflict)return;
        if(panel.drawer){
            f.queueDrawer=true;
            point(f,Kind.HIDE_QUEUE,panel.drawerHandle,scale);
            if(panel.allIdle){f.used=0;f.marches=new HuntMarches.Row[0];}
            return;
        }
        Point march=panel.anchor;
        if(march!=null){
            int[] count=panel.hasCount()?new int[]{panel.used,panel.capacity}:MarchCount.pairFromLines(numbers.text(image,panel.counter(image,scale)));
            f.used=panel.checkedCount(count==null?-1:count[0]);
            if(f.used>=0)f.capacity=count[1];
            f.marches=compactRows(image,scale,gray,march,f.used);
        }
        else{
            // A hidden/missed heading cannot turn an existing team into zero teams.
            f.marchPanelAbsent=panel.absent();
        }
    }
    private HuntMarches.Row[] compactRows(Bitmap image,double scale,Mat gray,Point march,int used){
        double q=VisualAnchor.scale(march);
        Mat canonical=gray;
        try{
            if(Math.abs(q-1)>.001){canonical=new Mat();Imgproc.resize(gray,canonical,new Size(),1/q,1/q,Imgproc.INTER_AREA);}
            return glyphs.marches(image,scale*q,(int)Math.round(march.y/q),used,(int)Math.round(march.x/q-52),canonical,numbers);
        }finally{if(canonical!=gray)canonical.release();}
    }
    HuntMarches.Row[] queueClocks(Bitmap image,MarchPanel panel,int count){
        if(panel.anchor==null || count<1 || count>6)return null;
        double scale=image.getWidth()/540.0;
        int rows=(int)Math.round(image.getHeight()/scale);
        Mat rgba=new Mat(),small=new Mat(),gray=new Mat();
        try{
            Utils.bitmapToMat(image,rgba);
            Imgproc.resize(rgba,small,new Size(540,rows),0,0,Imgproc.INTER_AREA);
            Imgproc.cvtColor(small,gray,Imgproc.COLOR_RGBA2GRAY);
            return compactRows(image,scale,gray,panel.anchor,count);
        }finally{rgba.release();small.release();gray.release();}
    }
    /** Reuses the frame's already-normalized gray map for march-timer sampling. */
    HuntMarches.Row[] queueClocks(Bitmap image,Mat gray,MarchPanel panel,int count){
        if(panel.anchor==null || count<1 || count>6)return null;
        return compactRows(image,image.getWidth()/540.0,gray,panel.anchor,count);
    }
    public void close(){for(Mat m:templates.values())m.release();for(Mat m:mapColors.values())m.release();feedback.close();glyphs.close();}
}
