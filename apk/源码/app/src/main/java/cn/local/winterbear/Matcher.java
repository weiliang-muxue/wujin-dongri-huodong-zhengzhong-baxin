package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;
import java.io.InputStream;
import cn.local.automation.VisualLocator;
import cn.local.automation.VisualAnchor;
import android.graphics.Rect;
import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Core;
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
    private TravelTimeVision travel;
    private HuntVision navigation;
    private SpecialMarchVision specialVision;
    private TrapBearVision trapVision;
    private boolean recoverToMap;
    private Mat lastRallyButton;
    private org.opencv.core.Rect lastRallyArea;
    private MarchFlow.Phase openingPage;
    private int transitionChecks;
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
    private int rallyBands,contentTop;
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
        rallyBands=-1;
        contentTop=-1;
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
    // A tap may complete before the game replaces the previous card/dialog.
    // A small comparison can only request another capture, never a gesture.
    private void rememberRallyButton(BearFlow.Frame f){
        boolean card=f.trapCard;
        int px=card?f.rallyButtonX:f.rallyStartX,py=card?f.rallyButtonY:f.rallyStartY;
        int x=(int)Math.round(px*mapSmall.cols()/(double)f.screenWidth);
        int y=(int)Math.round(py*mapRows/(double)f.screenHeight);
        if(x<48||x+48>mapSmall.cols()||y<14||y+14>mapRows)return;
        if(lastRallyButton==null)lastRallyButton=new Mat();
        lastRallyArea=new org.opencv.core.Rect(x-48,y-14,96,28);
        Mat patch=mapSmall.submat(lastRallyArea);
        try{patch.copyTo(lastRallyButton);}finally{patch.release();}
        openingPage=card?MarchFlow.Phase.RALLY_DIALOG:MarchFlow.Phase.RALLY_FORMATION;
        transitionChecks=2;
    }
    private boolean previousRallyButtonVisible(MarchFlow.Phase phase,BearFlow.Frame f){
        if(openingPage==null)return false;
        if(phase==openingPage&&transitionChecks>0){
            transitionChecks--;
            prepareMap();
            if(lastRallyArea.y+lastRallyArea.height<=mapRows){
                Mat patch=mapSmall.submat(lastRallyArea);
                try{
                    if(Core.norm(patch,lastRallyButton,Core.NORM_L1)<=patch.total()*3*5){
                        stage="等待集结页面切换";
                        f.rallySwitchPending=true;
                        return true;
                    }
                }finally{patch.release();}
            }
        }
        openingPage=null;
        return false;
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
    enum Scan { FULL, NO_ENTRY, MAP_CHECK, ALLIANCE_FIRST, NEXT_RALLY }
    static Scan scanFor(MarchFlow flow,long now){
        if(flow.canScanNextRally(now))return Scan.NEXT_RALLY;
        if(!flow.needsMapEntry())return Scan.NO_ENTRY;
        return flow.preferAlliance()?Scan.ALLIANCE_FIRST:Scan.FULL;
    }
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
        MarchPanel initialPanel=null;
        if(recoverToMap&&phase==MarchFlow.Phase.MAP&&!mapOnly&&!config.dry()){
            if(navigation==null)navigation=new HuntVision(config::openAsset,(b,r)->"");
            prepareMap();
            initialPanel=navigation.initialBearMap(currentBitmap,mapSmall,mapGray,mapRows);
            if(initialPanel!=null)recoverToMap=false;
        }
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
            if(previousRallyButtonVisible(phase,f))return f;
            if(navigation==null)navigation=new HuntVision(config::openAsset,(b,r)->"");
            boolean canReadText=navigation.bearControls(mapSmall,mapGray,config::openAsset,phase==MarchFlow.Phase.RALLY_CARD,f);
            if(!f.trapCard&&f.rallyStartX<=0&&canReadText){
                List<RallyWords.Line> text=counter.controls(currentBitmap,new Rect(w/20,height/6,w*19/20,height*5/6));
                if(phase==MarchFlow.Phase.RALLY_CARD)RallyWords.card(text,f);
                else RallyWords.dialog(text,f);
                TrapCardVision.checkTextButton(mapSmall,f);
            }
            if(f.trapCard||f.rallyStartX>0){rememberRallyButton(f);return f;}
            // If the card did not open, a clean map is needed to resume following.
            f.map=mapPanel(true)!=null;
            return f;
        }
        boolean expectMap=phase==MarchFlow.Phase.MAP || phase==MarchFlow.Phase.RETURN_MAP
                ||phase==MarchFlow.Phase.RALLY_TARGET || phase==MarchFlow.Phase.RALLY_VERIFY;
        Hit header=null,formation=null,deploy=null,softDeploy=null;
        boolean checkedStrip=false,readFlags=false;
        boolean choosingTeam=phase==MarchFlow.Phase.FORMATION||phase==MarchFlow.Phase.SEND
                ||phase==MarchFlow.Phase.RALLY_FORMATION;
        boolean dismissing=phase==MarchFlow.Phase.DISMISS_OVERFLOW||phase==MarchFlow.Phase.DISMISS_LATE;
        boolean watchingDialog=!mapOnly&&(choosingTeam||dismissing
                ||phase==MarchFlow.Phase.VERIFY||phase==MarchFlow.Phase.RALLY_VERIFY);
        boolean openingFormation=phase==MarchFlow.Phase.RALLY_FORMATION
                &&openingPage==phase&&transitionChecks>0&&automaticLayout();
        if(watchingDialog){
            // The dimmed page may match its header or hide every other
            // landmark. Resolve a verified rejection before searching it.
            stage="核对超编和时间不足提示";
            preparePixels();
            feedback().observeErrors(gray,color,f,w,height);
            if(f.troopOverflow||f.rallyTooLate)return f;
            if(phase==MarchFlow.Phase.RALLY_FORMATION&&previousRallyButtonVisible(phase,f))return f;
        }
        boolean returning=dismissing||phase==MarchFlow.Phase.RETURN_MAP||phase==MarchFlow.Phase.RETURN_LIST;
        boolean expectFormation=choosingTeam||returning
                ||phase==MarchFlow.Phase.RALLY_VERIFY||phase==MarchFlow.Phase.VERIFY;
        // A return gesture expires after one second. Prove this is still an
        // unobscured formation using its label, first two flags, blue button
        // and a fresh arrow, without decoding all teams or searching the map.
        if(returning&&automaticLayout()&&!mapOnly){
            Hit arrow=nearConfigured("back");
            if(arrow!=null){
                softDeploy=softDeploy();
                if(softDeploy!=null&&feedback().readFormation(gray,w,height,f,config,false)){
                    if(!watchingDialog)feedback().observeErrors(gray,color,f,w,height);
                    if(f.troopOverflow||f.rallyTooLate)return f;
                    f.formation=f.deploy=true;
                    f.backX=arrow.x;f.backY=arrow.y;
                    f.deployX=softDeploy.x;f.deployY=softDeploy.y;
                    return f;
                }
            }
        }
        boolean targetOnly=!mapOnly&&config.activeRally()&&(phase==MarchFlow.Phase.RALLY_TARGET
                ||(config.dry()&&phase==MarchFlow.Phase.MAP));
        MarchPanel panel=initialPanel!=null?initialPanel:expectMap?mapPanel(targetOnly):null;
        if(mapOnly&&panel==null)return f;
        if(panel==null){
            boolean formFirst=choosingTeam||dismissing||phase==MarchFlow.Phase.RETURN_LIST;
            if(!formFirst)header=nearConfigured("header");
            // Two independent controls and the leading flags must agree on this
            // frame before skipping the map and wide alliance-title searches.
            if(header==null&&expectFormation){
                // The built-in blue button gets blurred by scaled clients.
                // Try its colour-checked small search before a full pyramid.
                if(automaticLayout()&&softDeploy==null)softDeploy=softDeploy();
                if(softDeploy==null)deploy=nearConfigured("deploy");
                if(deploy!=null||softDeploy!=null){
                    if(automaticLayout()){
                        readFlags=feedback().readFormation(gray,w,height,f,config,true);
                        f.formation=readFlags;
                    }
                    if(!readFlags)formation=localFormation();
                }
                // The dialog can fade before the flags appear. A search for
                // unrelated pages on this intermediate frame is slow and can
                // never authorize a leader tap. Spend at most the two existing
                // transition checks, then keep the full layout fallback.
                if(openingFormation&&!f.formation&&formation==null){
                    openingPage=phase;
                    stage="等待集结编队加载";
                    f.rallySwitchPending=true;
                    return f;
                }
            }
            if(formFirst&&formation==null&&!f.formation)header=nearConfigured("header");
            // The standalone client and the Mini Program put the same strip at
            // different heights. The title may be the only unavailable sample.
            if(header==null && formation==null && !f.formation && !mapOnly && !targetOnly){
                readListStrip(f);
                checkedStrip=true;
            }
            if(header==null&&formation==null&&!f.formation&&!f.rallyList){
                if(!expectMap)panel=mapPanel();
                if(panel==null)header=unique("header",new Rect(0,0,w*3/4,height/2));
            }
        }
        f.map=panel!=null;
        boolean specialOnly=false;
        int ordinaryBottom=mapRows;
        boolean readingClocks=phase==MarchFlow.Phase.MAP&&clockCount>0;
        if(f.map&&((!mapOnly&&config.activeRally())||readingClocks||panel.singleRowWithoutHeading())){
            if(specialVision==null)specialVision=new SpecialMarchVision(config::openAsset);
            SpecialMarchVision.Heading special=specialVision.inspect(mapGray,!panel.drawer);
            if(!mapOnly&&config.activeRally()&&special.visibility==SpecialMarchState.Visibility.ABSENT
                    &&specialVision.headingCovered(mapGray,panel))
                special=SpecialMarchVision.Heading.UNKNOWN;
            f.specialMarch=special.visibility;
            // Map connection, follow-only and parallel runs share the same
            // ordinary queue. Never send the special "1" to the x/N reader.
            specialOnly=special.ownsOnlyRow(panel);
            if(readingClocks)ordinaryBottom=special.ordinaryBottom(panel,mapRows);
        }
        // The field remains interactive behind a bear card. A clear ordinary
        // count (or a genuinely absent strip) can still allow following. Avoid
        // running OCR on a covered x/N or tapping the bear behind the card.
        boolean unreadable=f.map&&!panel.drawer&&!panel.absent()&&!specialOnly&&!panel.hasCount();
        if(f.map&&!panel.drawer&&(unreadable||(!mapOnly&&config.activeRally()
                &&f.specialMarch==SpecialMarchState.Visibility.ABSENT))){
            BearFlow.Frame cover=new BearFlow.Frame();
            cover.screenWidth=w;cover.screenHeight=height;
            navigation.bearControls(mapSmall,mapGray,config::openAsset,true,cover);
            if(cover.trapCard){
                f.specialMarch=SpecialMarchState.Visibility.UNKNOWN;
                if(unreadable||targetOnly){f.map=false;return f;}
            }
        }
        if(targetOnly&&f.map){
            if(!panel.drawer&&(config.dry()||f.specialMarch==SpecialMarchState.Visibility.ABSENT))findTrap(f);
            return f;
        }
        f.header=header!=null||f.rallyList;
        // A recognised rally page has no map counters or preset flags. Avoid
        // searching every absent template over this large screenshot.
        if(header!=null){
            Hit tab=nearConfigured("rally_tab"),back=nearConfigured("back");
            if(!checkedStrip&&(tab==null||back==null))readListStrip(f);
            if(!f.rallyList){
                if(tab==null)tab=unique("rally_tab",new Rect(0,header.y,w/2,Math.min(height,header.y+w/3)));
                if(tab!=null){f.rallyX=tab.x;f.rallyY=tab.y;f.rallyList=true;}
                if(back==null)back=unique("back",new Rect(0,0,w/3,height/2));
                if(back!=null){f.backX=back.x;f.backY=back.y;}
            }
        }else if(!f.rallyList){
            if(!f.map){
                if(formation==null&&!f.formation)feedback().observe(gray,f,w,height);
                else if(!watchingDialog)feedback().observeErrors(gray,color,f,w,height);
                if(f.troopOverflow||f.rallyTooLate)return f;
                if(formation==null&&(!f.formation||!automaticLayout()))formation=locateFormation(new Rect(0,height/12,w*2/3,height*2/3));
                f.formation|=formation!=null;
                if(deploy==null&&f.formation&&!f.worldMapChrome)deploy=softDeploy;
                if(deploy==null)deploy=locate("deploy",new Rect(w/2,height/2,w,height));
                f.deploy=deploy!=null;
                if(deploy!=null){f.deployX=deploy.x;f.deployY=deploy.y;}
                // Team selection uses only the flags and deploy button. A return
                // action always gets a new frame in its own phase.
                Hit back=choosingTeam&&f.formation&&f.deploy?null:locate("back",new Rect(0,0,w/3,height/2));
                if(back!=null){f.backX=back.x;f.backY=back.y;}
                if(!f.formation||!f.deploy){
                    Hit world=locate("world",new Rect(w*2/3,height*2/3,w,height));
                    if(world!=null){f.worldX=world.x;f.worldY=world.y;}
                    Hit war=nearConfigured("war");if(war!=null){f.warX=war.x;f.warY=war.y;}
                }
            }
        }
        if(f.map){
            Rect count=specialOnly?null:panel.counter(currentBitmap,w/540.);
            boolean manualCounter=manualMarch();
            if(!panel.drawer && !panel.countConflict && (!specialOnly||manualCounter) && (count==null || manualCounter)){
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
            f.worldMapChrome=true;f.marchHidden=count==null&&(panel.absent()||specialOnly);
            if(mapOnly)return f;
            // A clear bear can be visible only briefly between attack effects.
            // Use this very map for the leader's two independent observations.
            // Never pre-scan a card-covered count, drawer or occupied special bar.
            if((phase==MarchFlow.Phase.MAP||phase==MarchFlow.Phase.RETURN_MAP)&&!panel.drawer
                    &&config.activeRally()&&!config.dry()&&f.specialMarch==SpecialMarchState.Visibility.ABSENT
                    &&(f.marchHidden||MarchCount.valid(f.marchUsed,f.marchCapacity))){
                findTrap(f);
                f.mapBearProbe=true;
            }
            if(readingClocks&&f.marchUsed==clockCount){
                stage="读取行军队列倒计时";
                f.queueClockSample=true;
                Mat ordinary=ordinaryBottom<mapRows?mapGray.rowRange(0,ordinaryBottom):mapGray;
                try{f.queueRows=navigation.queueClocks(currentBitmap,ordinary,panel,clockCount);}
                finally{if(ordinary!=mapGray)ordinary.release();}
                return f;
            }
            if(scan==Scan.NO_ENTRY||phase==MarchFlow.Phase.RALLY_VERIFY)return f;
            if(phase!=null && (f.marchUsed>=f.marchCapacity ||(f.marchUsed<0 && !f.marchHidden)
                    || phase==MarchFlow.Phase.VERIFY || phase==MarchFlow.Phase.RETURN_MAP))return f;
            stage="识别地图入口";
            if(scan==Scan.ALLIANCE_FIRST&&config.has("war")&&config.has("rally_tab")){
                Hit alliance=nearConfigured("alliance");
                if(alliance!=null){f.allianceX=alliance.x;f.allianceY=alliance.y;return f;}
            }
            if(expired!=null && expired.map && expired.shortcutX<=0 && expired.allianceX>0 && config.has("war") && config.has("rally_tab")){
                Hit alliance=near("alliance",expired.allianceX,expired.allianceY);
                if(alliance!=null){f.allianceX=alliance.x;f.allianceY=alliance.y;return f;}
            }
            Hit shortcut=expired!=null && expired.map && expired.shortcutX>0?near("shortcut",expired.shortcutX,expired.shortcutY):nearConfigured("shortcut");
            if(shortcut==null&&phase!=null&&config.has("shortcut")&&referenceShortcut(f))return f;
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
        if(dismissing&&!f.rallyList)return f;
        if(f.rallyList && RallyBanner.visible(color)){
            f.rallyBanner=true;
            return f;
        }
        if(f.rallyList)f.rallyCards=rallyBands()>0;
        // Most verification frames need only the page controls. Only a fresh
        // list with free capacity can supply the next join on this same frame.
        if(phase==MarchFlow.Phase.VERIFY&&(scan!=Scan.NEXT_RALLY||!f.rallyList
                ||!f.rallyCards||f.backX<=0||f.backY<=0||!automaticLayout()||config.customRallyReady()))return f;
        if(f.rallyList && (phase==MarchFlow.Phase.MAP || phase==MarchFlow.Phase.RETURN_MAP
                || phase==MarchFlow.Phase.FORMATION || phase==MarchFlow.Phase.SEND))return f;
        if(phase==MarchFlow.Phase.RALLY_VERIFY || phase==MarchFlow.Phase.RETURN_MAP
                || (phase==MarchFlow.Phase.RETURN_LIST && !f.rallyList))return f;
        if(f.formation||f.deploy){
            stage="识别预设编队";
            for(int i=0;i<f.savedPreset.length;i++){
                if(f.savedPreset[i])continue;
                Hit flag=presetNear(i,formation);
                f.savedPreset[i]=flag!=null;
                if(flag!=null){f.presetX[i]=flag.x;f.presetY[i]=flag.y;}
            }
            feedback().formation(gray,color,f,config.width(),config.height(),config,readFlags);
            if(f.formation && f.deploy && !f.savedPreset[PresetOrder.SEVENTH_SLOT]) locateSeventhFlag(f);
            PresetHighlight active=PresetHighlight.read(currentBitmap,f.savedPreset,i->f.presetX[i],i->f.presetY[i]);
            f.activePreset=active.slot;
            if(active.slot>=0){f.savedPreset[active.slot]=true;f.presetX[active.slot]=active.x;f.presetY[active.slot]=active.y;}
            if(phase==MarchFlow.Phase.SEND&&f.deploy&&active.slot>=0){
                if(travel==null)travel=new TravelTimeVision(config::openAsset);
                f.travelSeconds=travel.read(currentBitmap,f.deployX,f.deployY);
            }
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
                    if(seconds<0&&automaticLayout()&&contentTop()>0){
                        // In a vertically fitted view the clock is a little
                        // closer to its own +. Do not widen the crop across rows.
                        double ratio=contentAspect();
                        int offset=(int)Math.round(scaledWidth*.24*(1-ratio));
                        if(Math.abs(offset)>1&&Math.abs(ratio-1)<=.15){
                            int retry=countdown.read(gray,scaledWidth,row.x,row.y+offset,scale);
                            if(retry>=60)seconds=retry;
                        }
                    }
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
        if(!config.rallyReady()||rallyBands()==0)return;
        prepareMap();
        int width=mapGray.cols();
        Mat arrow=normalized("back"),tab=normalized("rally_tab");
        if(arrow==null||tab==null)return;
        VisualLocator.Match back=stripMatch(arrow,
                new org.opencv.core.Rect(0,0,width/4,Math.min(mapGray.rows(),width*2/3)));
        if(back==null)return;
        double unit=back.width/102.;
        VisualAnchor anchor=new VisualAnchor(back.x,back.y,unit);
        VisualLocator.Match selected=stripMatch(tab,VisualAnchor.near(anchor,45,65,225,200));
        if(selected==null){
            // The title and tab can disappear together behind the overlay.
            // The arrow, separate cards and either the bottom label or a
            // column of join buttons must all agree. Never tap the footer.
            if(rallyBands()<2||(!hasAutoJoinLabel(unit)&&!alignedJoinButtons(unit)))return;
        }else{
            if(Math.abs(selected.width/(double)tab.cols()-back.width/(double)arrow.cols())>.20
                    || Math.abs(selected.x-back.x-132*unit)>45*unit
                    || Math.abs(selected.y-back.y-130*unit)>35*unit)return;
            f.rallyX=(int)Math.round(selected.x*config.width()/width);
            f.rallyY=(int)Math.round(selected.y*config.height()/mapGray.rows());
        }
        f.header=true;f.rallyList=true;
        f.backX=(int)Math.round(back.x*config.width()/width);f.backY=(int)Math.round(back.y*config.height()/mapGray.rows());
    }
    private boolean hasAutoJoinLabel(double unit){
        Mat full=normalized("auto_join");
        if(full==null)return false;
        // Only the first four characters are shared by both button states.
        Mat label=full.colRange(0,full.cols()*67/100);
        int w=mapGray.cols(),h=mapGray.rows(),top=h-w/4;
        try{
            VisualLocator.Match match=stripMatch(label,new org.opencv.core.Rect(w/5,top,w*3/5,h-top));
            return match!=null&&Math.abs(match.width/(double)label.cols()-2*unit)<.20;
        }finally{label.release();}
    }
    private boolean alignedJoinButtons(double unit){
        Mat plus=normalized("join_reference");
        if(plus==null)return false;
        int w=mapGray.cols(),h=mapGray.rows();
        org.opencv.core.Rect area=new org.opencv.core.Rect(3*w/4,h/6,w/4,h*3/4);
        List<VisualLocator.Match> buttons=VisualLocator.findRepeated(mapGray,plus,area,.88,6,true,null);
        // Geometry identifies the list, not button availability. Joining
        // still requires a fresh colour check, target and readable clock.
        for(VisualLocator.Match a:buttons)for(VisualLocator.Match b:buttons){
            if(Math.abs(a.width/unit-98)>18||Math.abs(b.width/unit-98)>18)continue;
            if(Math.abs(a.x-b.x)<25*unit&&Math.abs(b.y-a.y-611*unit)<75*unit)return true;
        }
        return false;
    }

    // The bundled 1080-wide artwork and the normalized map share one scale.
    // A custom title crop should not disable the independent list-strip check.
    private Mat normalized(String key){
        String name="normalized/"+key;
        if(templates.containsKey(name))return templates.get(name);
        if(missingTemplates.contains(name))return null;
        Bitmap bitmap;
        try(InputStream in=config.openAsset("reference/"+key+".png")){
            bitmap=BitmapFactory.decodeStream(in);
        }catch(IOException unavailable){missingTemplates.add(name);return null;}
        if(bitmap==null){missingTemplates.add(name);return null;}
        Mat raw=new Mat(),mono=new Mat(),out=new Mat();
        try{
            Utils.bitmapToMat(bitmap,raw);Imgproc.cvtColor(raw,mono,Imgproc.COLOR_RGBA2GRAY);
            Imgproc.resize(mono,out,new Size(),.5,.5,Imgproc.INTER_AREA);
            templates.put(name,out);
            return out;
        }finally{bitmap.recycle();raw.release();mono.release();}
    }
    private VisualLocator.Match stripMatch(Mat tpl,org.opencv.core.Rect area){
        List<VisualLocator.Match> hits=VisualLocator.find(mapGray,tpl,area,.88,2,true);
        if(!hits.isEmpty())return hits.size()==1?hits.get(0):null;
        return VisualLocator.uniqueAdaptive(mapGray,tpl,area,.88,true,hits);
    }
    private boolean referenceShortcut(BearFlow.Frame f){
        Mat icon=normalized("shortcut");
        if(!mapReady||icon==null)return false;
        int w=mapGray.cols(),h=mapGray.rows(),left=w*4/5;
        VisualLocator.Match match=VisualLocator.unique(mapGray,icon,new org.opencv.core.Rect(left,h*15/100,w-left,h*65/100),.81,false);
        if(match==null)return false;
        int x=(int)Math.round(match.x-match.width*.5),y=(int)Math.round(match.y-match.height*.5);
        Mat patch=mapSmall.submat(y,y+match.height,x,x+match.width);
        byte[] expected=new byte[match.width*match.height],rgba=new byte[expected.length*4];
        try{icon.get(0,0,expected);patch.get(0,0,rgba);}finally{patch.release();}
        int white=0,bright=0,red=0,dark=0;
        for(int i=0;i<expected.length;i++){
            int r=rgba[i*4]&255,g=rgba[i*4+1]&255,b=rgba[i*4+2]&255;
            if((expected[i]&255)>=210){bright++;if(r>200&&g>190&&b>170)white++;}
            else if((expected[i]&255)<130){dark++;if(r>110&&r>g+40&&r>b+35)red++;}
        }
        if(bright==0||dark==0||white<bright*.45||red<dark*.55)return false;
        f.shortcutX=(int)Math.round(match.x*config.width()/w);
        f.shortcutY=(int)Math.round(match.y*config.height()/h);
        return true;
    }

    // A rally row has a wide brick-red timer band above a light panel.
    // Detect the pattern on a tiny copy, without assuming a row index or offset.
    private int rallyBands(){
        if(rallyBands>=0)return rallyBands;
        int width=48,height=(int)Math.round(width*(double)color.rows()/color.cols());
        Mat small=new Mat();
        try{
            // The 540-wide copy is also used to find the tab and row buttons.
            prepareMap();
            Imgproc.resize(mapSmall,small,new Size(width,height),0,0,Imgproc.INTER_AREA);
            byte[] rgb=new byte[height*width*4];
            small.get(0,0,rgb);
            int lastBand=-1,lastCard=-100;
            rallyBands=0;
            for(int y=0;y<height;y++){
                int red=0,pale=0;
                for(int x=3;x<width-3;x++){
                    int pos=(width*y+x)*4;
                    int r=rgb[pos]&255,g=rgb[pos+1]&255,b=rgb[pos+2]&255;
                    if(r>115&&r<216&&r>g+42&&Math.abs(g-b)<32)red++;
                    if(r>208&&g>181&&b>170)pale++;
                }
                if(red>=26)lastBand=y;
                if(pale>=20&&lastBand>=0&&y>lastBand&&y-lastBand<=5&&lastBand-lastCard>=12){
                    lastCard=lastBand;
                    rallyBands++;
                }
            }
            return rallyBands;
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
    // In a fitted viewport both the bear icon and the green + have the
    // same vertical compression. Independently check both on this frame.
    private void fittedRallies(List<RallyOrder.Detection> detections){
        Mat join=template("join_reference"),bear=template("bear_reference"),rgb=colorTemplates.get("join_reference");
        if(join==null||bear==null||rgb==null)return;
        Mat button=new Mat(),target=new Mat();
        try{
            double ratio=contentAspect();
            Imgproc.resize(join,button,new Size(join.cols(),Math.round(join.rows()*ratio)),0,0,Imgproc.INTER_AREA);
            Imgproc.resize(bear,target,new Size(bear.cols(),Math.round(bear.rows()*ratio)),0,0,Imgproc.INTER_AREA);
            int w=gray.cols(),h=gray.rows(),left=w*7/10;
            org.opencv.core.Rect side=new org.opencv.core.Rect(left,h/6,w-left,h*94/100-h/6);
            for(VisualLocator.Match m:VisualLocator.find(gray,button,side,config.threshold(),8,false)){
                if(!VisualLocator.sameColor(color,rgb,m,35))continue;
                int band=Math.round(w*.15f);
                org.opencv.core.Rect row=new org.opencv.core.Rect(0,(int)m.y-band,w*45/100,2*band);
                VisualLocator.Match b=VisualLocator.unique(gray,target,row,config.threshold(),false);
                if(b==null)continue;
                detections.add(new RallyOrder.Detection((int)Math.round(b.x/scale),(int)Math.round(b.y/scale),
                        (int)Math.round(m.x/scale),(int)Math.round(m.y/scale),true,Math.min(m.confidence,b.confidence)));
            }
        }finally{button.release();target.release();}
    }
    // On a standard list, first locate the whole column at half reference
    // size. Every card must be accounted for. Only the original templates,
    // colour test and live countdown can authorize a join.
    private List<RallyOrder.Detection> referenceRows(){
        int count=rallyBands();
        if(count<1||count>8)return null;
        Mat icon=normalized("join_reference"),join=template("join_reference");
        Mat rgb=colorTemplates.get("join_reference"),bear=template("bear_reference");
        int bearX=(int)Math.round(config.p.getInt("bear_referenceX",0)*scale);
        if(icon==null||join==null||rgb==null||bear==null||bearX<=0)return null;
        int left=mapGray.cols()*7/10,top=mapRows/6;
        org.opencv.core.Rect area=new org.opencv.core.Rect(left,top,mapGray.cols()-left,mapRows*94/100-top);
        List<VisualLocator.Match> marks=VisualLocator.find(mapGray,icon,area,.74,count+1,false);
        if(marks.size()!=count)return null;
        List<RallyOrder.Detection> rows=new ArrayList<>();
        marks.sort(java.util.Comparator.comparingDouble(m->m.y));
        int last=-1;
        for(VisualLocator.Match mark:marks){
            int x=(int)Math.round(mark.x*gray.cols()/mapGray.cols());
            int y=(int)Math.round(mark.y*gray.rows()/mapRows);
            if(last>=0&&y-last<gray.cols()*.34)return null;
            last=y;
            int pad=Math.max(4,gray.cols()/100);
            org.opencv.core.Rect button=new org.opencv.core.Rect(x-join.cols()/2-pad,y-join.rows()/2-pad,
                    join.cols()+2*pad,join.rows()+2*pad);
            VisualLocator.Match plus=VisualLocator.unique(gray,join,button,.74,false);
            if(plus==null)return null;
            if(!VisualLocator.sameColor(color,rgb,plus,35)){
                // A disabled grey + is common just after a successful join.
                // Other colours or partial buttons need the full search.
                int l=(int)Math.round(plus.x-plus.width/2.),t=(int)Math.round(plus.y-plus.height/2.);
                Mat patch=color.submat(t,t+plus.height,l,l+plus.width);
                try{
                    double[] c=Core.mean(patch).val;
                    if(Math.max(c[0],Math.max(c[1],c[2]))-Math.min(c[0],Math.min(c[1],c[2]))>28)return null;
                }finally{patch.release();}
                continue;
            }
            if(plus.confidence<config.threshold())return null;
            int margin=Math.max(8,gray.cols()/36);
            org.opencv.core.Rect face=new org.opencv.core.Rect(bearX-bear.cols()/2-margin,y-bear.rows()/2-margin,
                    bear.cols()+2*margin,bear.rows()+2*margin);
            VisualLocator.Match target=VisualLocator.unique(gray,bear,face,config.threshold(),false);
            if(target==null)return null;
            rows.add(new RallyOrder.Detection((int)Math.round(target.x/scale),(int)Math.round(target.y/scale),
                    (int)Math.round(plus.x/scale),(int)Math.round(plus.y/scale),true,
                    Math.min(target.confidence,plus.confidence)));
        }
        return rows.isEmpty()?null:rows;
    }
    private List<RallyOrder.Detection> standardRallies(int w,int height){
        List<RallyOrder.Detection> detections=new ArrayList<>();
        if(automaticLayout()){
            List<RallyOrder.Detection> confirmed=referenceRows();
            if(confirmed!=null)return confirmed;
        }
        if(config.p.getBoolean("referenceLayout",false)&&!config.p.getBoolean("manualCalibration",false)
                && !possibleGreenButton())return detections;
        if(automaticLayout()&&contentTop()>0&&Math.abs(contentAspect()-1)<=.15){
            fittedRallies(detections);
        }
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
        int visibleBands=rallyBands();
        if(visibleBands>0&&detections.size()==visibleBands)return detections;
        List<RallyOrder.Detection> recorded=feedback().rallies(gray,color,w,height,detections);
        detections.removeIf(d->!d.available&&recorded.stream().anyMatch(r->Math.abs(d.x-r.x)<=rowDistance()&&Math.abs(d.y-r.y)<=rowDistance()));
        detections.addAll(recorded);
        return detections;
    }
    private void findTrap(BearFlow.Frame f){
        stage="在地图中寻找白熊";
        if(trapVision==null)trapVision=new TrapBearVision(config::openAsset);
        trapVision.locate(mapGray,f);
    }
    private MarchPanel mapPanel(){return mapPanel(false);}
    private MarchPanel mapPanel(boolean targetOnly){
        if(navigation==null)navigation=new HuntVision(config::openAsset,(b,r)->"");
        prepareMap();
        return targetOnly?navigation.trapMap(currentBitmap,mapSmall,mapGray,mapRows)
                :navigation.mapPanel(currentBitmap,mapSmall,mapGray,mapRows);
    }
    private Hit nearConfigured(String key){
        int x=config.p.getInt(key+"X",0),y=config.p.getInt(key+"Y",0);
        if(x>0&&y>0&&automaticLayout()&&(key.equals("back")||key.equals("header")||key.equals("rally_tab"))){
            preparePixels();
            int top=contentTop();
            if(top>0&&Math.abs(contentAspect()-1)<=.15){
                // A camera inset shifts the entire header. This only proposes
                // a small search area. The original template still has to match.
                int fittedY=(int)Math.round((top+(gray.rows()-top)*y/(double)config.height())/scale);
                Hit fitted=near(key,x,fittedY);
                if(fitted!=null)return fitted;
            }
        }
        return near(key,x,y);
    }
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
        if(local!=null&&PresetHighlight.hasLeadingPair(i->presetNear(i,local)!=null))return local;
        if(!automaticLayout())return null;
        int y=config.p.getInt("formationY",0),adjusted=(int)Math.round(y*aspect());
        if(Math.abs(adjusted-y)<config.width()/70)return null;
        Hit other=near("formation",config.p.getInt("formationX",0),adjusted);
        return other!=null&&PresetHighlight.hasLeadingPair(i->presetNear(i,other)!=null)?other:null;
    }
    private boolean automaticLayout(){
        return config.p.getBoolean("referenceLayout",false)&&!config.p.getBoolean("manualCalibration",false);
    }
    private double aspect(){return Math.max(.9,Math.min(1.1,config.height()*1080./(config.width()*2400.)));}
    private double contentAspect(){return (gray.rows()-contentTop())*1080./(gray.cols()*2400.);}
    /** Some full-screen clients reserve a black band for the camera cutout.
     * Propose another template height without moving the tap or changing its threshold. */
    private int contentTop(){
        if(contentTop>=0)return contentTop;
        contentTop=0;
        int limit=gray.rows()/8;
        if(limit<2||gray.get(0,0)[0]>4)return 0;
        Mat strip=gray.rowRange(0,limit),maxima=new Mat();
        try{
            Core.reduce(strip,maxima,1,Core.REDUCE_MAX);
            byte[] values=new byte[limit];maxima.get(0,0,values);
            int y=0;
            while(y<limit&&(values[y]&255)<=4)y++;
            if(y>=gray.rows()/80&&y<limit)contentTop=y;
            return contentTop;
        }finally{strip.release();maxima.release();}
    }
    // The bottom button text loses sharpness after downsampling. Check the
    // original button colour too, and only use this candidate on a formation.
    private Hit softDeploy(){
        if(!automaticLayout())return null;
        preparePixels();
        Mat tpl=template("deploy"),rgb=colorTemplates.get("deploy");
        if(tpl==null||tpl.empty()||rgb==null)return null;
        int left=gray.cols()/2,top=gray.rows()-gray.rows()/8;
        org.opencv.core.Rect area=new org.opencv.core.Rect(left,top,gray.cols()-left,gray.rows()-top);
        Mat soft=new Mat(),adjusted=new Mat();
        try{
            Imgproc.GaussianBlur(tpl,soft,new Size(),1.5*gray.cols()/1080.);
            int w=tpl.cols(),h=tpl.rows();
            int adjustedHeight=(int)Math.round(h*aspect());
            int topBand=contentTop();
            int viewportHeight=(int)Math.round(h*contentAspect());
            VisualLocator.Match best=null;
            List<Size> sizes=new ArrayList<>();
            sizes.add(new Size(w,h));
            if(adjustedHeight!=h)sizes.add(new Size(w,adjustedHeight));
            if(topBand>0&&viewportHeight!=h&&viewportHeight!=adjustedHeight&&Math.abs(viewportHeight-h)<=h*.15)
                sizes.add(new Size(w,viewportHeight));
            int normal=sizes.size();
            if(gray.cols()<720){
                sizes.add(new Size(w+1,h));sizes.add(new Size(w,h+1));sizes.add(new Size(w+1,h+1));
            }
            for(int i=0;i<sizes.size();i++){
                if(i==normal&&best!=null)break;
                Mat candidate=i==0?soft:adjusted;
                if(i!=0)Imgproc.resize(soft,adjusted,sizes.get(i),0,0,Imgproc.INTER_LINEAR);
                if(candidate.empty())continue;
                for(VisualLocator.Match m:VisualLocator.find(gray,candidate,area,Math.max(.88,config.threshold()),2,false)){
                    if(!VisualLocator.sameColor(color,rgb,m,35))continue;
                    if(best!=null&&Math.hypot(m.x-best.x,m.y-best.y)>tpl.rows()/3.)return null;
                    if(best==null||best.confidence<m.confidence)best=m;
                }
            }
            return best==null?null:new Hit((int)Math.round(best.x/scale),(int)Math.round(best.y/scale),
                    (int)Math.ceil(best.width/scale),(int)Math.ceil(best.height/scale),best.confidence);
        }finally{soft.release();adjusted.release();}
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
        if(lastRallyButton!=null){lastRallyButton.release();lastRallyButton=null;}
        openingPage=null;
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
