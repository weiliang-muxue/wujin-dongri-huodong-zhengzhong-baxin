package cn.local.winterbear;

import android.graphics.Bitmap;
import cn.local.automation.VisualLocator;
import cn.local.automation.VisualAnchor;
import android.graphics.Rect;
import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class Matcher implements AutoCloseable {
    static final class Hit {
        final int x,y,width,height; final double confidence;
        Hit(int x,int y,int width,int height,double confidence) { this.x=x;this.y=y;this.width=width;this.height=height;this.confidence=confidence; }
    }
    private final Config config;
    private final Map<String,Mat> templates=new HashMap<>();
    private final Map<String,Mat> colorTemplates=new HashMap<>();
    private final java.util.Set<String> missingTemplates=new java.util.HashSet<>();
    private Mat gray,color;
    private double scale;
    interface Numbers {
        int read(Bitmap screenshot,Rect region);
        default String text(Bitmap screenshot,Rect region){return "";}
        default List<RallyWords.Line> controls(Bitmap screenshot,Rect region){return java.util.Collections.emptyList();}
        /** Denominator of the last complete read(); annotated replays keep the historical 6. */
        default int capacity(){return MarchCount.DEFAULT_CAPACITY;}
        void close();
    }
    private final Numbers counter;
    private Bitmap currentBitmap;
    private String stage="初始化";
    String stage(){return stage;}
    private FeedbackVision feedback;
    private CountdownVision countdown;
    private HuntVision navigation;
    private SpecialMarchVision specialVision;
    private TrapBearVision trapVision;
    private boolean recoverToMap;
    void recoverToMap(boolean value){recoverToMap=value;}
    Matcher(Config config) {
        this(config,new CounterOcr(config::openAsset));
    }
    Matcher(Config config,Numbers counter) {
        this.config=config;
        this.counter=counter;
        if(!OpenCVLoader.initLocal()) throw new IllegalStateException("图像识别组件初始化失败");
        rgba=new Mat();
    }
    // Map-only checks need no list, alert or clock assets.
    private FeedbackVision feedback(){
        if(feedback==null)feedback=new FeedbackVision(config);
        return feedback;
    }
    private boolean manualMarch(){
        return config.p.getBoolean("manualMarch",config.p.getBoolean("manualCalibration",false));
    }
    private boolean pixelsReady,rgbaReady;
    private final Mat rgba;
    // Normalized 540-wide maps shared by the map-panel detector and the march-timer
    // reader. Both previously decoded the same bitmap from scratch on a clock frame.
    private Mat mapSmall,mapGray;
    private int mapRows;
    private boolean mapReady;
    void frame(Bitmap bitmap) {
        stage="读取截图";
        currentBitmap=bitmap;
        scale=Math.min(1.0,1080.0/bitmap.getWidth());
        pixelsReady=false;
        mapReady=false;
        rgbaReady=false;
    }
    private void prepareRgba(){
        // Android may reuse a Bitmap object. Never carry its old contents into a new frame.
        if(!rgbaReady){
            Utils.bitmapToMat(currentBitmap,rgba);
            rgbaReady=true;
        }
    }
    private void preparePixels(){
        if(pixelsReady || currentBitmap==null)return;
        prepareRgba();
        if(gray==null)gray=new Mat();
        if(color==null)color=new Mat();
        Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY);
        Imgproc.cvtColor(rgba,color,Imgproc.COLOR_RGBA2RGB);
        if(scale!=1.0){
            Imgproc.resize(gray,gray,new Size(),scale,scale,Imgproc.INTER_AREA);
            Imgproc.resize(color,color,new Size(),scale,scale,Imgproc.INTER_AREA);
        }
        pixelsReady=true;
    }
    private void prepareMap(){
        if(mapReady || currentBitmap==null)return;
        mapRows=(int)Math.round(currentBitmap.getHeight()*540.0/currentBitmap.getWidth());
        prepareRgba();
        if(mapSmall==null)mapSmall=new Mat();
        if(mapGray==null)mapGray=new Mat();
        Imgproc.resize(rgba,mapSmall,new Size(540,mapRows),0,0,Imgproc.INTER_AREA);
        Imgproc.cvtColor(mapSmall,mapGray,Imgproc.COLOR_RGBA2GRAY);
        mapReady=true;
    }
    private Mat template(String key) {
        if(templates.containsKey(key)) return templates.get(key);
        // Unsampled slots (e.g. presets 7-12) used to hit the disk on every
        // formation frame. A Matcher lives for one run; pause closes it.
        if(missingTemplates.contains(key))return null;
        boolean referenceScale=key.equals("bear_label");
        boolean marchCore=key.equals("march_anchor_core");
        String sourceKey=marchCore?"march_anchor":key;
        double factor=referenceScale?config.width()/1080.0:config.p.getFloat(sourceKey+"Scale",1f);
        Bitmap bitmap=config.image(sourceKey); if(bitmap==null){missingTemplates.add(key);return null;}
        Mat rgba=new Mat(), original=new Mat(), result=new Mat(),rgb=new Mat();
        try {
            Utils.bitmapToMat(bitmap,rgba); Imgproc.cvtColor(rgba,original,Imgproc.COLOR_RGBA2GRAY);
            Mat detail=original;
            if(marchCore){int m=Math.round(Math.min(original.cols(),original.rows())*.15f);detail=original.submat(m,original.rows()-m,m,original.cols()-m);}
            try{Imgproc.resize(detail,result,new Size(),scale*factor,scale*factor,referenceScale?Imgproc.INTER_CUBIC:Imgproc.INTER_AREA);}
            finally{if(detail!=original)detail.release();}
            if(key.startsWith("join")||key.equals("deploy")) {
                Imgproc.cvtColor(rgba,rgb,Imgproc.COLOR_RGBA2RGB);Mat small=new Mat();
                Imgproc.resize(rgb,small,new Size(),scale*factor,scale*factor,Imgproc.INTER_AREA);colorTemplates.put(key,small);
            }
            templates.put(key,result); return result;
        } finally { bitmap.recycle(); rgba.release(); original.release();rgb.release(); }
    }
    List<Hit> find(String key,Rect region,int limit) {
        return find(key,region,limit,true);
    }
    private List<Hit> find(String key,Rect region,int limit,boolean adaptive) {
        preparePixels();
        List<Hit> hits=new ArrayList<>(); Mat tpl=template(key);
        if(tpl==null || gray==null) return hits;
        int left=0,top=0,right=gray.cols(),bottom=gray.rows();
        if(region!=null) {
            left=Math.max(0,(int)(region.left*scale)); top=Math.max(0,(int)(region.top*scale));
            right=Math.min(right,(int)Math.ceil(region.right*scale)); bottom=Math.min(bottom,(int)Math.ceil(region.bottom*scale));
        }
        if(right<=left || bottom<=top) return hits;
        Mat expected=colorTemplates.get(key);
        org.opencv.core.Rect area=new org.opencv.core.Rect(left,top,right-left,bottom-top);
        java.util.function.Predicate<VisualLocator.Match> accepted=expected==null?null:candidate->VisualLocator.sameColor(color,expected,candidate,35);
        List<VisualLocator.Match> matches;
        if(!adaptive)matches=VisualLocator.find(gray,tpl,area,config.threshold(),limit,false);
        else if(key.equals("join_reference")&&limit>2)matches=VisualLocator.findRepeated(gray,tpl,area,config.threshold(),limit,false,accepted);
        else{
            // Safety-first scale lock: try the size this template matched at in an
            // earlier frame of this run. It is accepted only under the same rule
            // findAdaptive already uses for its own early exit (limit reached at
            // one scale, same threshold and colour check). Anything less falls
            // back to the full multi-scale search, so recognition never narrows.
            matches=lockedFind(key,tpl,area,limit,accepted);
            if(matches==null)matches=key.equals("shortcut")&&area.height>tpl.rows()*3
                    ?VisualLocator.findCompact(gray,tpl,area,config.threshold(),limit,false,accepted,null)
                    :VisualLocator.findAdaptive(gray,tpl,area,config.threshold(),limit,false,accepted);
            if(!matches.isEmpty()){VisualLocator.Match best=matches.get(0);lockedSize.put(key,new int[]{best.width,best.height});}
        }
        for(VisualLocator.Match m:matches)
            hits.add(new Hit((int)Math.round(m.x/scale),(int)Math.round(m.y/scale),(int)Math.ceil(m.width/scale),(int)Math.ceil(m.height/scale),m.confidence));
        return hits;
    }
    /** Observed template sizes in this run's normalized frame; cleared on close(). */
    private final Map<String,int[]> lockedSize=new HashMap<>();
    private List<VisualLocator.Match> lockedFind(String key,Mat tpl,org.opencv.core.Rect area,int limit,java.util.function.Predicate<VisualLocator.Match> accepted){
        int[] size=lockedSize.get(key);
        if(size==null||size[0]<8||size[1]<8)return null;
        // Same size as the template: findAdaptive's own first pass is identical.
        if(size[0]==tpl.cols()&&size[1]==tpl.rows())return null;
        Mat scaled=new Mat();
        try{
            Imgproc.resize(tpl,scaled,new Size(size[0],size[1]),0,0,size[0]<tpl.cols()?Imgproc.INTER_AREA:Imgproc.INTER_CUBIC);
            int candidates=accepted==null?limit:Math.max(8,limit*4);
            List<VisualLocator.Match> result=new ArrayList<>();
            for(VisualLocator.Match m:VisualLocator.find(gray,scaled,area,config.threshold(),candidates,false)){
                if(accepted==null||accepted.test(m))result.add(m);
                if(result.size()==limit)break;
            }
            return result.size()>=limit?result:null;
        }finally{scaled.release();}
    }
    Hit near(String key,int x,int y) {
        Mat tpl=template(key); if(tpl==null) return null;
        int w=(int)Math.ceil(tpl.cols()/scale),h=(int)Math.ceil(tpl.rows()/scale);
        int margin=Math.max(12,config.width()/70);
        List<Hit> hits=find(key,new Rect(x-w/2-margin,y-h/2-margin,x+w/2+margin,y+h/2+margin),1);
        if(hits.isEmpty())return null;
        return hits.get(0);
    }
    enum Scan { FULL, NO_ENTRY, MAP_CHECK }
    BearFlow.Frame observe(){return observe(null,null);}
    BearFlow.Frame observe(MarchFlow.Phase phase,BearFlow.Frame expired){return observe(phase,expired,-1);}
    BearFlow.Frame observe(MarchFlow.Phase phase,BearFlow.Frame expired,int clockCount) {
        return observe(phase,expired,clockCount,Scan.FULL);
    }
    BearFlow.Frame checkMap(){
        return observe(MarchFlow.Phase.MAP,null,-1,Scan.MAP_CHECK);
    }
    BearFlow.Frame observe(MarchFlow.Phase phase,BearFlow.Frame expired,int clockCount,Scan scan) {
        boolean mapOnly=scan==Scan.MAP_CHECK;
        stage="识别页面";
        BearFlow.Frame f=new BearFlow.Frame();
        if(recoverToMap){
            if(navigation==null)navigation=new HuntVision(config::openAsset,(b,r)->"");
            HuntFlow.Frame page=navigation.navigation(currentBitmap);
            if(page.page==HuntFlow.Page.MAP)recoverToMap=false;
            else if(page.page!=HuntFlow.Page.UNKNOWN){
                HuntFlow.Kind action=page.page==HuntFlow.Page.ENERGY?HuntFlow.Kind.CLOSE:page.page==HuntFlow.Page.ERROR?HuntFlow.Kind.DISMISS:HuntFlow.Kind.BACK;
                int[] point=page.points[action.ordinal()];
                // Never enter a new activity through the previous activity's modal.
                f.navigationBack=true;f.backX=point[0];f.backY=point[1];return f;
            }
        }
        int w=config.width(),height=config.height();
        // Prove the map using its independent controls before searching for a
        // missing alliance title over half of a full-resolution map.
        f.screenWidth=w;f.screenHeight=height;
        if(config.activeRally() && (phase==MarchFlow.Phase.RALLY_CARD||phase==MarchFlow.Phase.RALLY_DIALOG)){
            stage=phase==MarchFlow.Phase.RALLY_CARD?"核对陷阱和集结按钮":"确认发起集结窗口";
            prepareMap();
            if(navigation==null)navigation=new HuntVision(config::openAsset,(b,r)->"");
            navigation.bearControls(mapSmall,mapGray,config::openAsset,phase==MarchFlow.Phase.RALLY_CARD,f);
            if(f.trapCard||f.rallyStartX>0)return f;
            List<RallyWords.Line> text=counter.controls(currentBitmap,new Rect(w/20,height/6,w*19/20,height*5/6));
            if(phase==MarchFlow.Phase.RALLY_CARD)RallyWords.card(text,f);
            else RallyWords.dialog(text,f);
            TrapCardVision.checkTextButton(mapSmall,f);
            if(f.trapCard||f.rallyStartX>0)return f;
            // If the card did not open, a clean map is needed to resume following.
            f.map=mapPanel()!=null;
            return f;
        }
        boolean expectMap=phase==MarchFlow.Phase.MAP || phase==MarchFlow.Phase.RETURN_MAP || phase==MarchFlow.Phase.RALLY_TARGET;
        Hit header=null,formation=null,deploy=null;
        boolean expectFormation=phase==MarchFlow.Phase.FORMATION||phase==MarchFlow.Phase.SEND
                ||phase==MarchFlow.Phase.RETURN_MAP||phase==MarchFlow.Phase.RETURN_LIST
                ||phase==MarchFlow.Phase.RALLY_FORMATION||phase==MarchFlow.Phase.RALLY_VERIFY
                ||phase==MarchFlow.Phase.VERIFY;
        boolean targetOnly=!mapOnly&&config.activeRally()&&(phase==MarchFlow.Phase.RALLY_TARGET
                ||(config.dry()&&phase==MarchFlow.Phase.MAP));
        MarchPanel panel=expectMap?mapPanel(targetOnly):null;
        if(mapOnly&&panel==null)return f;
        if(panel==null){
            header=nearConfigured("header");
            // Two independent controls and the leading flags must agree on this
            // frame before skipping the map and wide alliance-title searches.
            if(header==null&&expectFormation){
                deploy=nearConfigured("deploy");
                if(deploy!=null)formation=localFormation();
            }
            // The standalone client and the Mini Program put the same strip at
            // different heights. The title may be the only unavailable sample.
            if(header==null && formation==null && !mapOnly && !targetOnly)
                readListStrip(f);
            if(header==null&&formation==null&&!f.rallyList){
                if(!expectMap)panel=mapPanel();
                if(panel==null)header=unique("header",new Rect(0,0,w*3/4,height/2));
            }
        }
        f.map=panel!=null;
        if(!mapOnly&&config.activeRally()&&f.map){
            if(specialVision==null)specialVision=new SpecialMarchVision(config::openAsset);
            f.specialMarch=specialVision.read(mapGray,!panel.drawer);
        }
        if(!mapOnly&&phase==MarchFlow.Phase.RALLY_VERIFY&&f.map)return f;
        if(targetOnly&&f.map){
            if(!panel.drawer&&(config.dry()||f.specialMarch==SpecialMarchState.Visibility.ABSENT)){
                stage="在地图中寻找白熊";
                if(trapVision==null)trapVision=new TrapBearVision(config::openAsset);
                trapVision.locate(mapGray,f);
            }
            return f;
        }
        f.header=header!=null||f.rallyList;
        // A recognised rally page has no map counters or preset flags. Avoid
        // searching every absent template over this large screenshot.
        if(header!=null){
            Hit tab=locate("rally_tab",new Rect(0,header.y,w/2,Math.min(height,header.y+w/3)));
            if(tab!=null){f.rallyX=tab.x;f.rallyY=tab.y;f.rallyList=true;}
            Hit back=locate("back",new Rect(0,0,w/3,height/2));
            if(back!=null){f.backX=back.x;f.backY=back.y;}
        }else if(!f.rallyList){
            if(!f.map){
                if(formation!=null)feedback().observeErrors(gray,f,w,height);
                else feedback().observe(gray,f,w,height);
                if(f.troopOverflow||f.rallyTooLate)return f;
                if(deploy==null)deploy=locate("deploy",new Rect(w/2,height/2,w,height));
                f.deploy=deploy!=null;
                if(deploy!=null){f.deployX=deploy.x;f.deployY=deploy.y;}
                if(formation==null)formation=locateFormation(new Rect(0,height/12,w*2/3,height*2/3));
                f.formation|=formation!=null;
                Hit back=locate("back",new Rect(0,0,w/3,height/2));
                if(back!=null){f.backX=back.x;f.backY=back.y;}
                if(!f.formation||!f.deploy){
                    Hit world=locate("world",new Rect(w*2/3,height*2/3,w,height));
                    if(world!=null){f.worldX=world.x;f.worldY=world.y;}
                    Hit war=nearConfigured("war");if(war!=null){f.warX=war.x;f.warY=war.y;}
                }
            }
        }
        if(f.map){
            Rect count=panel.counter(currentBitmap,w/540.);
            boolean manualCounter=manualMarch();
            if(!panel.drawer && !panel.countConflict && (count==null || manualCounter)){
                Rect calibrated=calibratedMarchCounter(w,height);
                if(calibrated!=null)count=calibrated;
            }
            if(panel.hasCount() && !manualCounter){
                f.marchUsed=panel.used;f.marchCapacity=panel.capacity;
            }else if(!panel.countConflict && count!=null && config.marchReady()){
                stage="读取行军数量";f.marchUsed=panel.checkedCount(counter.read(currentBitmap,count));
                int capacity=counter.capacity();
                if(MarchCount.valid(f.marchUsed)){
                    if(MarchCount.valid(f.marchUsed,capacity))f.marchCapacity=capacity;
                    else f.marchUsed=-1;
                }
            }
            if(panel.allIdle)f.marchUsed=0;
            f.worldMapChrome=true;f.marchHidden=count==null && panel.absent();
            if(mapOnly)return f;
            if(phase==MarchFlow.Phase.MAP && clockCount>0 && f.marchUsed==clockCount){
                stage="读取行军队列倒计时";
                f.queueClockSample=true;
                f.queueRows=navigation.queueClocks(currentBitmap,mapGray,panel,clockCount);
                return f;
            }
            if(scan==Scan.NO_ENTRY)return f;
            if(phase!=null && (f.marchUsed>=f.marchCapacity ||(f.marchUsed<0 && !f.marchHidden)
                    || phase==MarchFlow.Phase.VERIFY || phase==MarchFlow.Phase.RETURN_MAP))return f;
            stage="识别地图入口";
            if(expired!=null && expired.map && expired.shortcutX<=0 && expired.allianceX>0 && config.has("war") && config.has("rally_tab")){
                Hit alliance=near("alliance",expired.allianceX,expired.allianceY);
                if(alliance!=null){f.allianceX=alliance.x;f.allianceY=alliance.y;return f;}
            }
            Hit shortcut=expired!=null && expired.map && expired.shortcutX>0?near("shortcut",expired.shortcutX,expired.shortcutY):nearConfigured("shortcut");
            if(shortcut==null){
                List<Hit> hits=find("shortcut",new Rect((int)(w*.8),(int)(height*.15),w,(int)(height*.8)),1);
                if(!hits.isEmpty())shortcut=hits.get(0);
            }
            if(shortcut!=null){
                f.shortcutX=shortcut.x;f.shortcutY=shortcut.y;
                if(phase!=null)return f;
            }
            Hit alliance=nearConfigured("alliance");if(alliance!=null&&config.has("war")&&config.has("rally_tab")){f.allianceX=alliance.x;f.allianceY=alliance.y;}
            return f;
        }
        if(f.rallyList && RallyBanner.visible(color)){
            f.rallyBanner=true;
            return f;
        }
        // Verification only needs the page/dispatch controls. Picking rows or
        // reading their clocks here can make the map-return confirmation itself stale.
        if(f.rallyList && (phase==MarchFlow.Phase.MAP || phase==MarchFlow.Phase.RETURN_MAP
                || phase==MarchFlow.Phase.VERIFY || phase==MarchFlow.Phase.FORMATION || phase==MarchFlow.Phase.SEND))return f;
        if(phase==MarchFlow.Phase.RALLY_VERIFY || phase==MarchFlow.Phase.RETURN_MAP
                || (phase==MarchFlow.Phase.RETURN_LIST && !f.rallyList) || phase==MarchFlow.Phase.VERIFY)return f;
        if(f.formation||f.deploy){
            stage="识别预设编队";
            for(int i=0;i<f.savedPreset.length;i++){
                Hit flag=presetNear(i,formation);
                f.savedPreset[i]=flag!=null;
                if(flag!=null){f.presetX[i]=flag.x;f.presetY[i]=flag.y;}
            }
            feedback().formation(gray,color,f,config.width(),config.height(),config);
            if(f.formation && f.deploy && !f.savedPreset[PresetOrder.SEVENTH_SLOT]) locateSeventhFlag(f);
            PresetHighlight active=PresetHighlight.read(currentBitmap,f.savedPreset,i->f.presetX[i],i->f.presetY[i]);
            f.activePreset=active.slot;
            if(active.slot>=0){f.savedPreset[active.slot]=true;f.presetX[active.slot]=active.x;f.presetY[active.slot]=active.y;}
        }
        if(f.rallyList && !f.deploy && config.rallyReady() && !config.customRallyReady()) {
            stage="识别巨熊集结";
            List<RallyOrder.Detection> detections=null;
            if(detections==null && expired!=null && expired.rallyList && !expired.rows.isEmpty()){
                // The small matcher verifies both the bear and its green button on
                // this image. Old positions only tell us whether it covered the rows.
                List<RallyOrder.Detection> fresh=feedback().rallies(gray,color,w,height);
                if(!fresh.isEmpty() && expired.rows.stream().filter(r->r.available).allMatch(r->
                        fresh.stream().anyMatch(d->Math.hypot(d.joinX-r.x,d.joinY-r.y)<w*.04)))detections=fresh;
            }
            if(detections==null)detections=standardRallies(w,height);
            f.rows.addAll(RallyOrder.rows(detections,rowDistance()));
        }else if(f.rallyList && !f.deploy && config.customRallyReady()) {
            stage="识别取样的巨熊集结";
            List<RallyOrder.Detection> detections=new ArrayList<>();
            for(Hit bear:find("bear_row",null,20)) {
                Hit join=customJoin(bear);
                detections.add(new RallyOrder.Detection(bear.x,bear.y,join==null?0:join.x,join==null?0:join.y,join!=null,bear.confidence));
            }
            Mat bearTemplate=template("bear_row");
            if(bearTemplate==null)throw new IllegalStateException("巨熊模板损坏，请重新取样");
            int duplicateDistance=Math.max(12,(int)Math.round(Math.min(bearTemplate.rows(),bearTemplate.cols())/scale*.75));
            f.rows.addAll(RallyOrder.rows(detections,duplicateDistance));
        }
        if(!f.rows.isEmpty()){
            stage="读取每条集结倒计时";
            // Every green + in one rally list is rendered at the same size, so the
            // button scale is shared by all rows. The old code ran a template match
            // per row only to recover this one number; match once and reuse it.
            Mat sample=template("join_reference");
            double q=1;
            for(BearFlow.Row row:f.rows){
                if(!row.available||row.x<=0||row.y<=0)continue;
                Hit join=near("join_reference",row.x,row.y);
                if(join!=null&&sample!=null&&sample.cols()>0){q=join.width*scale/sample.cols();break;}
            }
            int scaledWidth=(int)Math.round(config.width()*q);
            for(int i=0;i<f.rows.size();i++){
                BearFlow.Row row=f.rows.get(i);
                int seconds=-1;
                if(row.available&&row.x>0&&row.y>0){
                    if(countdown==null)countdown=new CountdownVision(config::openAsset);
                    seconds=countdown.read(gray,scaledWidth,row.x,row.y,scale);
                }
                f.rows.set(i,new BearFlow.Row(row.order,row.x,row.y,row.available,seconds));
            }
        }
        return f;
    }
    // A return arrow and selected tab must move together. Confirm the body
    // independently, even when all the plus buttons are grey. This only
    // identifies the page. A join still needs a bear, green + and live timer.
    private void readListStrip(BearFlow.Frame f){
        preparePixels();
        if(!config.rallyReady()||!hasRallyBands())return;
        int width=gray.cols();
        Mat arrow=template("back"),tab=template("rally_tab");
        if(arrow==null||tab==null)return;
        VisualLocator.Match back=VisualLocator.uniqueAdaptive(gray,arrow,
                new org.opencv.core.Rect(0,0,width/4,Math.min(gray.rows(),width*2/3)),config.threshold(),true);
        if(back==null)return;
        double unit=back.width/102.;
        VisualAnchor anchor=new VisualAnchor(back.x,back.y,unit);
        VisualLocator.Match selected=VisualLocator.uniqueAdaptive(gray,tab,
                VisualAnchor.near(anchor,45,65,225,200),config.threshold(),true);
        if(selected==null || Math.abs(selected.width/(double)tab.cols()-back.width/(double)arrow.cols())>.20
                || Math.abs(selected.x-back.x-132*unit)>45*unit
                || Math.abs(selected.y-back.y-130*unit)>35*unit)return;
        f.header=true;f.rallyList=true;
        f.backX=(int)Math.round(back.x/scale);f.backY=(int)Math.round(back.y/scale);
        f.rallyX=(int)Math.round(selected.x/scale);f.rallyY=(int)Math.round(selected.y/scale);
    }

    // A rally row has a wide brick-red timer band above a light panel.
    // Detect the pattern on a tiny copy, without assuming a row index or offset.
    private boolean hasRallyBands(){
        int width=48,height=(int)Math.round(width*(double)color.rows()/color.cols());
        Mat small=new Mat();
        try{
            Imgproc.resize(color,small,new Size(width,height),0,0,Imgproc.INTER_AREA);
            byte[] rgb=new byte[height*width*3];
            small.get(0,0,rgb);
            int lastBand=-1;
            for(int y=0;y<height;y++){
                int red=0,pale=0;
                for(int x=3;x<width-3;x++){
                    int pos=(width*y+x)*3;
                    int r=rgb[pos]&255,g=rgb[pos+1]&255,b=rgb[pos+2]&255;
                    if(r>115&&r<216&&r>g+42&&Math.abs(g-b)<32)red++;
                    if(r>208&&g>181&&b>170)pale++;
                }
                if(red>=26)lastBand=y;
                if(pale>=20&&lastBand>=0&&y>lastBand&&y-lastBand<=5)return true;
            }
            return false;
        }finally{small.release();}
    }
    private int rowDistance(){return Math.max(24,config.height()/12);}
    // A disabled grey plus has the same shape as an enabled one. Only reject
    // a standard list if even a tiny patch of green is missing in the button
    // column. Any possible colour still needs the normal shape, bear and timer.
    private boolean possibleGreenButton(){
        int top=gray.rows()/6;
        Mat strip=color.submat(top,gray.rows()*96/100,color.cols()*69/100,color.cols());
        Mat small=new Mat();
        try{
            final int width=100, bandBytes=width*3*10;
            int rows=Math.max(1,(int)Math.round(strip.rows()*(double)width/strip.cols()));
            Imgproc.resize(strip,small,new Size(width,rows),0,0,Imgproc.INTER_AREA);
            byte[] rgb=new byte[rows*width*3];
            small.get(0,0,rgb);
            // Sparse avatar colours far apart do not form a button. Count in
            // overlapping bands so a small button crossing a band edge survives.
            int previous=0;
            for(int at=0;at<rgb.length;at+=bandBytes){
                int count=0;
                for(int i=at;i<Math.min(rgb.length,at+bandBytes);i+=3){
                    int green=rgb[i+1]&255;
                    if(green>=100 && green-(rgb[i]&255)>=45 && green-(rgb[i+2]&255)>=35){
                        if(++count+previous>=10)return true;
                    }
                }
                previous=count;
            }
            return false;
        }finally{strip.release();small.release();}
    }
    private List<RallyOrder.Detection> standardRallies(int w,int height){
        List<RallyOrder.Detection> detections=new ArrayList<>();
        if(config.p.getBoolean("referenceLayout",false)&&!config.p.getBoolean("manualCalibration",false)
                && !possibleGreenButton())return detections;
        // Start from available green buttons, then verify the bear beside
        // each one. Do not run two full-column bear pyramids plus another
        // duplicate scan for every frame of the same list.
        List<Hit> joins=find("join_reference",new Rect((int)(w*.70),height/6,w,(int)(height*.94)),8);
        // All rows of one list share a render scale. Once the label matched at
        // the template scale in this frame, a multi-scale pyramid for the same
        // label on another (non-bear) row cannot find a different size.
        boolean labelScaleConfirmed=false;
        for(Hit join:joins){
            int band=(int)(w*.23);
            Rect targetArea=new Rect(0,Math.max(0,join.y-band),(int)(w*.45),Math.min(height,join.y+band));
            List<Hit> targets=find("bear_label",targetArea,1,false);
            if(!targets.isEmpty())labelScaleConfirmed=true;
            if(targets.isEmpty())targets=find("bear_reference",targetArea,1);
            if(targets.isEmpty()&&!labelScaleConfirmed)targets=find("bear_label",targetArea,1);
            if(!targets.isEmpty()){
                Hit target=targets.get(0);
                detections.add(new RallyOrder.Detection(target.x,target.y,join.x,join.y,true,target.confidence));
            }
        }
        // Alternate button artwork can expose another row even when the
        // primary template already found one. Check those candidates too,
        // without reading the targets that are already confirmed above.
        List<RallyOrder.Detection> recorded=feedback().rallies(gray,color,w,height,detections);
        detections.removeIf(d->!d.available&&recorded.stream().anyMatch(r->Math.abs(d.x-r.x)<=rowDistance()&&Math.abs(d.y-r.y)<=rowDistance()));
        detections.addAll(recorded);
        return detections;
    }
    private MarchPanel mapPanel(){return mapPanel(false);}
    private MarchPanel mapPanel(boolean targetOnly){
        if(navigation==null)navigation=new HuntVision(config::openAsset,(b,r)->"");
        prepareMap();
        return targetOnly?navigation.trapMap(currentBitmap,mapSmall,mapGray,mapRows)
                :navigation.mapPanel(currentBitmap,mapSmall,mapGray,mapRows);
    }
    private Hit nearConfigured(String key){return near(key,config.p.getInt(key+"X",0),config.p.getInt(key+"Y",0));}
    private Hit customJoin(Hit bear){
        Mat sample=template("bear_row"),join=template("join_row");
        if(sample==null||sample.empty()||join==null||join.empty())return null;
        // Manual crops and rowJoinDx/Dy are saved in screenshot pixels. The
        // detected bear supplies the new content scale for their relative geometry.
        double q=bear.width*scale/sample.cols();
        VisualAnchor anchor=new VisualAnchor(bear.x,bear.y,q,1.0/sample.cols());
        int dx=config.p.getInt("rowJoinDx",0),dy=config.p.getInt("rowJoinDy",0);
        double halfWidth=join.cols()/(2*scale),halfHeight=join.rows()/(2*scale);
        org.opencv.core.Rect related=VisualAnchor.near(anchor,dx-halfWidth,dy-halfHeight,dx+halfWidth,dy+halfHeight);
        int margin=Math.max(12,config.width()/70);
        Rect area=new Rect(related.x-margin,related.y-margin,related.x+related.width+margin,related.y+related.height+margin);
        // A larger search envelope never substitutes for a unique, color-checked button.
        List<Hit> hits=find("join_row",area,2);
        return hits.size()==1?hits.get(0):null;
    }
    private Rect calibratedMarchCounter(int w,int height){
        Hit near=nearConfigured("march_anchor");
        if(near!=null)return marchCounter(near,"march_anchor");
        if(!manualMarch())return null;
        Rect area=new Rect(0,0,(int)(w*.45),height/2);
        for(String key:new String[]{"march_anchor","march_anchor_core"}){
            List<Hit> hits=find(key,area,2);
            if(hits.size()==1)return marchCounter(hits.get(0),key);
        }
        return null;
    }
    private Rect marchCounter(Hit march,String key){
        Rect count=config.counterRect();if(march==null)return count;
        Mat label=template(key);if(label==null||label.empty())return count;
        double q=march.width*scale/label.cols();
        double centerError=1.0/scale;
        int x=config.p.getInt("march_anchorX",0),y=config.p.getInt("march_anchorY",0);
        // Carry the observed label scale to both the number's offset and size.
        // Core-only matching uses its own cropped template width, not the full label.
        // A one-pixel template-width/center rounding error is amplified by the
        // distant counter, so include its geometric envelope before OCR.
        org.opencv.core.Rect area=VisualAnchor.near(new VisualAnchor(march.x,march.y,q,1.0/label.cols()),count.left-x,count.top-y,count.right-x,count.bottom-y);
        return new Rect((int)Math.floor(area.x-centerError),(int)Math.floor(area.y-centerError),
                (int)Math.ceil(area.x+area.width+centerError),(int)Math.ceil(area.y+area.height+centerError));
    }
    // The seventh slot has the same flag icon, but its name can be anything.
    // Use the measured row only to narrow the search. Never tap an extrapolated point.
    private void locateSeventhFlag(BearFlow.Frame frame) {
        int index=PresetOrder.SEVENTH_SLOT,first=-1,last=-1,visible=0;
        for(int i=0;i<index;i++) if(frame.savedPreset[i]){
            if(first<0)first=i;
            last=i;visible++;
        }
        if(visible<4||first>1||last<4)return;
        double pitch=(frame.presetX[last]-frame.presetX[first])/(double)(last-first);
        if(pitch<config.width()*.07 || pitch>config.width()*.14)return;
        int x=(int)Math.round(frame.presetX[first]+pitch*(index-first)),y=frame.presetY[last];
        for(int i=first;i<=last;i++)if(frame.savedPreset[i]
                && (Math.abs(frame.presetX[i]-x+(index-i)*pitch)>.12*pitch
                || Math.abs(frame.presetY[i]-y)>.12*pitch))return;
        // Compare just the upper white symbols from the same screenshot. The
        // lower part of the tile contains user-defined text and can differ.
        int half=(int)Math.round(.23*pitch*scale),up=(int)Math.round(.21*pitch*scale);
        int down=(int)Math.round(.06*pitch*scale),margin=(int)Math.ceil(.12*pitch*scale);
        int cx=(int)Math.round(x*scale),cy=(int)Math.round(y*scale);
        if(cx+half+margin>=gray.cols() || cy-up-margin<0 || cy+down+margin>=gray.rows())return;
        org.opencv.core.Rect area=new org.opencv.core.Rect(cx-half-margin,cy-up-margin,
                2*(half+margin),up+down+2*margin);
        int matches=0;
        for(int i=last;i>=first;i--)if(frame.savedPreset[i]){
            int px=(int)Math.round(frame.presetX[i]*scale),py=(int)Math.round(frame.presetY[i]*scale);
            if(px<half||px+half>gray.cols()||py<up||py+down>gray.rows())continue;
            Mat symbol=gray.submat(py-up,py+down,px-half,px+half);
            try{
                List<VisualLocator.Match> hits=VisualLocator.find(gray,symbol,area,.88,1,false);
                if(hits.isEmpty()||++matches<2)continue;
                VisualLocator.Match flag=hits.get(0);
                frame.savedPreset[index]=true;
                frame.presetX[index]=(int)Math.round(flag.x/scale);
                frame.presetY[index]=(int)Math.round((flag.y+(up-down)/2.)/scale);
                return;
            }finally{symbol.release();}
        }
    }
    private Hit presetNear(int i,Hit formation){
        int x=config.p.getInt("presetX"+i,0),y=config.p.getInt("presetY"+i,0);
        if(formation==null)return near("preset_marker"+i,x,y);
        Mat label=template("formation"),flag=template("preset_marker"+i);if(label==null||flag==null)return null;
        double q=formation.width*scale/label.cols();
        x=(int)Math.round(formation.x+(x-config.p.getInt("formationX",0))*q);
        y=(int)Math.round(formation.y+(y-config.p.getInt("formationY",0))*q);
        int halfWidth=(int)Math.ceil(flag.cols()*q/scale/2),halfHeight=(int)Math.ceil(flag.rows()*q/scale/2);
        int margin=Math.max(12,config.width()/70);
        List<Hit> hits=find("preset_marker"+i,new Rect(x-halfWidth-margin,y-halfHeight-margin,x+halfWidth+margin,y+halfHeight+margin),1);
        return hits.isEmpty()?null:hits.get(0);
    }
    private Hit localFormation(){
        Hit local=nearConfigured("formation");
        return local!=null&&PresetHighlight.hasLeadingPair(i->presetNear(i,local)!=null)?local:null;
    }
    private Hit locateFormation(Rect region){
        Hit local=localFormation();
        if(local!=null)return local;
        List<Hit> candidates=find("formation",region,4);candidates.sort(java.util.Comparator.comparingInt(h->h.x));
        for(Hit candidate:candidates){
            if(PresetHighlight.hasLeadingPair(i->presetNear(i,candidate)!=null))return candidate;
        }
        return null;
    }
    Hit locate(String key,Rect region){
        Hit fixed=nearConfigured(key);if(fixed!=null)return fixed;
        return unique(key,region);
    }
    private Hit unique(String key,Rect region){
        // Search the page region only after the quick local match misses. Multiple
        // lookalikes are ambiguous; never select an arbitrary one to click.
        // Manual calibration changes the saved template, not the relocation rules.
        List<Hit> matches=find(key,region,2);
        return matches.size()==1?matches.get(0):null;
    }
    Hit joinBeside(Rect target){
        if(!config.has("join_reference"))return null;
        int band=(int)(config.height()*.13);
        Rect area=new Rect(Math.max(target.right,(int)(config.width()*.70)),Math.max(0,target.centerY()-band),config.width(),Math.min(config.height(),target.centerY()+band));
        Hit result=null;
        for(Hit hit:find("join_reference",area,4)){
            if(result!=null&&Math.hypot(result.x-hit.x,result.y-hit.y)>config.width()*.025)return null;
            if(result==null||hit.confidence>result.confidence)result=hit;
        }
        return result;
    }
    @Override public void close() {
        if(trapVision!=null)trapVision.close();
        if(specialVision!=null)specialVision.close();
        if(navigation!=null)navigation.close();
        counter.close();currentBitmap=null;rgba.release();rgbaReady=false;
        if(feedback!=null)feedback.close();
        if(gray!=null) { gray.release();gray=null; }
        if(color!=null){color.release();color=null;}
        if(mapSmall!=null){mapSmall.release();mapSmall=null;}
        if(mapGray!=null){mapGray.release();mapGray=null;}
        mapReady=false;
        for(Mat mat:templates.values()) mat.release(); templates.clear();
        for(Mat mat:colorTemplates.values())mat.release();colorTemplates.clear();
        lockedSize.clear();missingTemplates.clear();
    }
}
