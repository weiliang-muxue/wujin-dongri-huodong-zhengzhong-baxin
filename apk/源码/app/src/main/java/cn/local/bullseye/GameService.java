package cn.local.bullseye;
import android.accessibilityservice.*;
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback;
import android.accessibilityservice.AccessibilityService.ScreenshotResult;
import android.accessibilityservice.AccessibilityService.GestureResultCallback;
import cn.local.winterbear.BearService;
import cn.local.winterbear.ForegroundGate;
import cn.local.winterbear.R;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;
import android.text.TextUtils;
import com.google.mlkit.vision.text.Text;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class GameService extends ContextWrapper {
    public static volatile GameService instance;
    final BearService host;volatile long generation;String targetPackage="";
    public GameService(BearService host){super(host);this.host=host;onServiceConnected();}
    void takeScreenshot(int display,Executor executor,TakeScreenshotCallback callback){host.takeScreenshot(display,executor,callback);}
    boolean dispatchGesture(GestureDescription gesture,GestureResultCallback callback,Handler handler){return host.dispatchGesture(gesture,callback,handler);}
    public volatile boolean running=false,paused=false;volatile boolean busy=false,captureInFlight=false,gestureInFlight=false;
    final ForegroundGate foregroundGate=new ForegroundGate();
    private long captureId,gestureId;
    private boolean waitingForCapture;
    volatile long frameCapturedAt=-1;
    final Handler main=new Handler(Looper.getMainLooper());final ExecutorService worker=Executors.newSingleThreadExecutor();final Object tapLock=new Object();
    final Runnable tickTask=this::tick;
    Config config,referenceConfig;LiveLayout liveLayout;Vision vision;Bitmap home,board;WindowManager wm;LinearLayout floating;TextView status;Button pauseButton;
    Vision.TargetReference[] targetReferences;
    int remaining,rounds,pending=-1,retries=0,failures=0;boolean starting=false,inRound=false;long lastAction=0,lastKnown=0;Set<Integer> visited=new HashSet<>();
    boolean allowInitialBoard=true;final TicketPolicy tickets=new TicketPolicy();
    int exitSeen=0,exitAttempts=0;
    WindowManager.LayoutParams floatingParams;
    cn.local.winterbear.OverlayFold floatingFold;
    volatile FloatingGuard.Box floatingBounds;
    volatile long overlayRevision;long frameRevision=-1,moveId;
    volatile boolean dragging;
    volatile List<FloatingGuard.Box> protectedAreas=Collections.emptyList();
    protected void onServiceConnected(){instance=this;vision=new Vision();wm=(WindowManager)getSystemService(WINDOW_SERVICE);}
    public void onAccessibilityEvent(AccessibilityEvent e){}
    public void onInterrupt(){pause("系统中断，已暂停");}
    public void onDestroy(){stopRun("服务已关闭");instance=null;worker.execute(()->{if(liveLayout!=null){liveLayout.close();liveLayout=null;}if(vision!=null)vision.close();});worker.shutdown();}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    public void begin(Config c){if(running||busy){Toast.makeText(this,"上次运行尚未结束，请稍后再开始",Toast.LENGTH_LONG).show();return;}host.activateBullseye();generation++;targetPackage="";config=c;referenceConfig=c;if(liveLayout!=null){liveLayout.close();liveLayout=null;}if(home!=null)home.recycle();if(board!=null)board.recycle();home=BitmapFactory.decodeFile(new File(getFilesDir(),"home.png").toString());board=BitmapFactory.decodeFile(new File(getFilesDir(),"board.png").toString());if(!c.matchesReferences(home,board)){if(home!=null)home.recycle();if(board!=null)board.recycle();home=null;board=null;Toast.makeText(this,"参考截图与保存的设置不一致，请重新保存两张截图",Toast.LENGTH_LONG).show();return;}
        // The reference board is fixed for the whole run. Precompute each target's
        // 32x32 gray once instead of cropping + scaling all 12 patches every frame.
        targetReferences=new Vision.TargetReference[c.targets.size()];
        for(int i=0;i<targetReferences.length;i++){
            Bitmap patch=Vision.patch(board,c.targets.get(i),.018f);
            try{targetReferences[i]=new Vision.TargetReference(patch);}finally{patch.recycle();}
        }
        float[] xs=new float[c.targets.size()],ys=new float[c.targets.size()];
        for(int i=0;i<xs.length;i++){xs[i]=c.targets.get(i).x;ys[i]=c.targets.get(i).y;}
        Rect screen=wm.getCurrentWindowMetrics().getBounds();
        protectedAreas=FloatingGuard.protectedAreas(screen.width(),screen.height(),c.countRect,c.exitRect,c.start.x,c.start.y,xs,ys);
        floatingBounds=null;dragging=true;overlayRevision++;frameRevision=-1;moveId++;
        remaining=c.count;tickets.reset();foregroundGate.reset();rounds=0;pending=-1;starting=false;inRound=false;allowInitialBoard=true;exitSeen=0;exitAttempts=0;visited.clear();retries=0;failures=0;running=true;paused=false;lastKnown=SystemClock.uptimeMillis();lastAction=lastKnown;showFloating();update("5 秒后开始");main.postDelayed(tickTask,5000);
    }
    void showFloating(){
        WindowMetrics metrics=wm.getCurrentWindowMetrics();
        Insets insets=metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
        cn.local.winterbear.OverlayFold.Controls ui=new cn.local.winterbear.OverlayFold.Controls(
                this,metrics.getBounds().width(),insets.top,"靶心",this::togglePause,()->stopRun("已结束"));
        floating=ui.panel;status=ui.status;pauseButton=ui.run;TextView version=ui.title;
        pauseButton.setText("暂停");
        int width=ui.width;
        floatingParams=new WindowManager.LayoutParams(width,-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        floatingParams.gravity=Gravity.TOP|Gravity.LEFT;floatingParams.x=dp(12);floatingParams.y=dp(48);
        final long token=generation,initialMove=moveId;
        floating.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(token==generation)publishFloatingBounds();});
        version.setOnTouchListener(new View.OnTouchListener(){float sx,sy;int x,y;long move;boolean moved;public boolean onTouch(View v,MotionEvent e){
            if(token!=generation||floating==null)return true;
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){synchronized(tapLock){dragging=true;overlayRevision++;move=++moveId;}moved=false;sx=e.getRawX();sy=e.getRawY();x=floatingParams.x;y=floatingParams.y;return true;}
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE){moved|=Math.hypot(e.getRawX()-sx,e.getRawY()-sy)>ViewConfiguration.get(GameService.this).getScaledTouchSlop();Rect r=wm.getCurrentWindowMetrics().getBounds();floatingParams.x=Math.max(0,Math.min(r.width()-floating.getWidth(),x+(int)(e.getRawX()-sx)));floatingParams.y=Math.max(0,Math.min(r.height()-floating.getHeight(),y+(int)(e.getRawY()-sy)));wm.updateViewLayout(floating,floatingParams);return true;}
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){final long finishedMove=move;floating.post(()->settleFloating(token,finishedMove));if(!moved&&e.getActionMasked()==MotionEvent.ACTION_UP)v.performClick();return true;}return true;}});
        floatingFold=new cn.local.winterbear.OverlayFold(this,floating,version,"靶心",width,ui.compactWidth,ui.titleHeight,newWidth->{
            final long resizedMove;synchronized(tapLock){overlayRevision++;dragging=true;resizedMove=++moveId;}
            floatingParams.width=newWidth;floatingParams.x=Math.min(floatingParams.x,wm.getCurrentWindowMetrics().getBounds().width()-newWidth);
            final View resized=floating;
            resized.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){public boolean onPreDraw(){resized.getViewTreeObserver().removeOnPreDrawListener(this);if(floating==resized)settleFloating(token,resizedMove);return true;}});
            wm.updateViewLayout(floating,floatingParams);
        },host::showTaskPicker);
        wm.addView(floating,floatingParams);floating.post(()->settleFloating(token,initialMove));
    }
    private void togglePause(){
        if(!paused){pause("已暂停");return;}
        final long resumeToken=generation;
        worker.execute(()->{
            synchronized(tapLock){
                if(!SessionGuard.canResume(resumeToken,generation,running,paused,host.modes.is(cn.local.winterbear.ModeGate.Mode.BULLSEYE)))return;
                tickets.reset();foregroundGate.reset();lastKnown=SystemClock.uptimeMillis();lastAction=lastKnown;
                paused=false;update("继续识别");next();
            }
        });
    }
    // Only the main thread reads Views. Workers consume immutable screen-pixel bounds.
    void publishFloatingBounds(){
        if(floating==null||floating.getWidth()==0||floating.getHeight()==0)return;
        int[] xy=new int[2];floating.getLocationOnScreen(xy);
        FloatingGuard.Box next=new FloatingGuard.Box(xy[0],xy[1],xy[0]+floating.getWidth(),xy[1]+floating.getHeight());
        synchronized(tapLock){if(!next.same(floatingBounds)){floatingBounds=next;overlayRevision++;}}
    }
    void settleFloating(long token,long move){
        if(token!=generation||!FloatingGuard.current(move,moveId,false)||floating==null)return;
        publishFloatingBounds();if(floatingBounds==null){floating.postOnAnimation(()->settleFloating(token,move));return;}
        WindowMetrics metrics=wm.getCurrentWindowMetrics();Rect r=metrics.getBounds();
        Insets insets=metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
        FloatingGuard.Box clear=FloatingGuard.place(floatingBounds,new FloatingGuard.Box(r.left+insets.left,r.top+insets.top,r.right-insets.right,r.bottom-insets.bottom),protectedAreas,dp(8));
        if(clear==null&&floatingFold!=null&&floatingFold.collapseAutomatically())return;
        if(clear!=null&&!clear.same(floatingBounds)){
            floatingParams.x+=clear.left-floatingBounds.left;floatingParams.y+=clear.top-floatingBounds.top;
            final View moved=floating;
            moved.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
                @Override public boolean onPreDraw(){moved.getViewTreeObserver().removeOnPreDrawListener(this);finishFloatingMove(token,move);return true;}
            });
            wm.updateViewLayout(floating,floatingParams);return;
        }
        finishFloatingMove(token,move);
    }
    void finishFloatingMove(long token,long move){
        if(token!=generation||!FloatingGuard.current(move,moveId,false)||floating==null)return;
        publishFloatingBounds();synchronized(tapLock){dragging=false;}
        if(FloatingGuard.blocked(floatingBounds,protectedAreas,dp(8)))pause("悬浮条挡住游戏，请拖到空白处后继续");
    }
    boolean frameCurrent(){return running&&!paused&&SessionGuard.freshFrame(frameCapturedAt,SystemClock.elapsedRealtime())&&FloatingGuard.current(frameRevision,overlayRevision,dragging);}
    void update(String message){
        getSharedPreferences("progress",0).edit().putInt("remaining",remaining).putInt("rounds",rounds).putString("state",message).apply();
        final long token=generation;
        main.post(()->{
            if(token!=generation)return;
            if(status!=null){
                String text="首页余券 "+remaining+" · "+message;
                if(!text.contentEquals(status.getText()))status.setText(text);
                status.setContentDescription(text);
            }
            if(pauseButton!=null){
                String label=paused?"继续":"暂停";
                if(!label.contentEquals(pauseButton.getText()))pauseButton.setText(label);
            }
            if(floatingFold!=null)floatingFold.updateStatus(running&&!paused,paused?"已暂停":"待开始",message);
        });
    }
    void pause(String message){synchronized(tapLock){paused=true;overlayRevision++;cancelCaptureWait();gestureId++;gestureInFlight=false;}update(message);}
    public void pauseForTaskSelection(){if(running)pause("选择任务");}
    public boolean awaitingCapture(){return busy||captureInFlight;}
    public String startSavedTask(){
        try{
            File file=new File(getFilesDir(),"config.json");
            if(!file.isFile())return "请先在助手中上传靶心首页和 12 个靶子的截图。";
            Config saved=Config.read(new String(java.nio.file.Files.readAllBytes(file.toPath()),java.nio.charset.StandardCharsets.UTF_8));
            if(saved.width<=0||saved.height<=0||saved.targets.size()!=12)
                return "靶心设置不完整，请在助手中重新保存截图。";
            if(!new File(getFilesDir(),"home.png").isFile()||!new File(getFilesDir(),"board.png").isFile())
                return "靶心截图缺失，请在助手中重新上传。";
            if(busy||captureInFlight)return "上一项截图尚未结束，请稍后再切换。";
            begin(saved);return running?null:"靶心截图未能读取，请在助手中重新保存截图。";
        }catch(Exception error){return "靶心设置读取失败，请在助手中重新保存截图。";}
    }
    public void stopRun(String message){boolean wasRunning;synchronized(tapLock){wasRunning=running;generation++;running=false;paused=false;dragging=false;floatingBounds=null;targetReferences=null;overlayRevision++;cancelCaptureWait();gestureId++;gestureInFlight=false;}main.removeCallbacksAndMessages(null);if(!captureInFlight)busy=false;if(floating!=null){try{wm.removeView(floating);}catch(Exception ignored){}floating=null;status=null;pauseButton=null;}getSharedPreferences("progress",0).edit().putInt("remaining",remaining).putInt("rounds",rounds).putString("state",message).apply();if(wasRunning)Toast.makeText(this,message+"，剩余 "+remaining+" 张",Toast.LENGTH_LONG).show();}
    long beginCapture(){
        synchronized(tapLock){busy=true;captureInFlight=true;waitingForCapture=true;return ++captureId;}
    }
    boolean captureArrived(long request,long session){
        synchronized(tapLock){
            if(request!=captureId||session!=generation||!waitingForCapture)return false;
            waitingForCapture=false;return true;
        }
    }
    boolean finishCapture(long request){
        synchronized(tapLock){
            if(request!=captureId)return false;
            waitingForCapture=false;captureInFlight=false;busy=false;return true;
        }
    }
    boolean expireCapture(long request,long session){
        synchronized(tapLock){
            if(request!=captureId||session!=generation||!waitingForCapture)return false;
            cancelCaptureWait();return true;
        }
    }
    void cancelCaptureWait(){
        synchronized(tapLock){
            // Processing keeps its busy ownership until the worker releases the
            // frame. Cancelling a callback wait may safely allow a new session.
            if(!waitingForCapture)return;
            captureId++;waitingForCapture=false;captureInFlight=false;busy=false;
        }
    }
    long beginGesture(){synchronized(tapLock){gestureInFlight=true;return ++gestureId;}}
    boolean finishGesture(long request,long session){
        synchronized(tapLock){
            if(request!=gestureId||session!=generation||!gestureInFlight)return false;
            gestureInFlight=false;return true;
        }
    }
    void next(){
        synchronized(tapLock){main.removeCallbacks(tickTask);if(running)main.postDelayed(tickTask,700);}
    }
    void tick(){
        if(!running||!host.modes.is(cn.local.winterbear.ModeGate.Mode.BULLSEYE))return;if(paused||busy||gestureInFlight||dragging||floatingBounds==null||SystemClock.uptimeMillis()-lastAction<2400){next();return;}
        if(!getSystemService(PowerManager.class).isInteractive()){pause("屏幕关闭，任务暂停");next();return;}
        String foreground=host.foregroundPackage();
        if(targetPackage.isEmpty()){
            if(foreground.isEmpty()||foreground.equals(getPackageName())||foreground.startsWith("com.android.")||foreground.equals("android")){update("等待游戏窗口恢复");next();return;}
            targetPackage=foreground;
        }
        if(foregroundGate.timedOut(targetPackage,foreground,SystemClock.uptimeMillis())){pause("已离开游戏，请回游戏后继续");next();return;}
        if(!targetPackage.equals(foreground)){update("等待游戏窗口恢复");next();return;}
        publishFloatingBounds();
        final long request=beginCapture();
        final long token=generation,captureRevision=overlayRevision;
        final long capturedAt=SystemClock.elapsedRealtime();
        final FloatingGuard.Box mask=floatingBounds.padded(dp(8));
        // Keep controls visible. Only the private analysis bitmap is masked; never the screen.
        try{takeScreenshot(Display.DEFAULT_DISPLAY,worker,new TakeScreenshotCallback(){
            @Override public void onSuccess(ScreenshotResult s){
                if(!captureArrived(request,token)){s.getHardwareBuffer().close();return;}
                Bitmap hw=null,frame=null;try{
                hw=Bitmap.wrapHardwareBuffer(s.getHardwareBuffer(),s.getColorSpace());if(hw==null)throw new Exception("无法读取屏幕");
                if(token==generation&&running&&FloatingGuard.current(captureRevision,overlayRevision,dragging)){
                    frame=hw.copy(Bitmap.Config.ARGB_8888,true);Paint paint=new Paint();paint.setColor(Color.BLACK);
                    new Canvas(frame).drawRect(mask.left,mask.top,mask.right,mask.bottom,paint);
                    frameRevision=captureRevision;frameCapturedAt=capturedAt;process(frame);failures=0;
                    if(token==generation&&running&&!paused&&!SessionGuard.freshFrame(capturedAt,SystemClock.elapsedRealtime()))update("画面已更新，重新识别");
                }
            }catch(Exception e){if(token==generation)pause("识别异常："+e.getMessage());}finally{
                if(frame!=null)frame.recycle();if(hw!=null)hw.recycle();s.getHardwareBuffer().close();finishCapture(request);if(token==generation&&running)next();
            }}
            @Override public void onFailure(int error){if(!finishCapture(request)||token!=generation)return;if(++failures>=3)pause("无法读取屏幕，请检查权限");if(running)next();}
        });}catch(Exception e){if(finishCapture(request)&&token==generation){pause("无法读取屏幕："+e.getMessage());next();}}
        main.postDelayed(()->{if(expireCapture(request,token)){pause("截图响应超时，点继续重试");if(running)next();}},5000);
    }
    boolean tap(PointF point){synchronized(tapLock){if(!frameCurrent()||gestureInFlight||!host.modes.is(cn.local.winterbear.ModeGate.Mode.BULLSEYE)||!getSystemService(PowerManager.class).isInteractive()||!host.foregroundPackage().equals(targetPackage))return false;if(floatingBounds==null||floatingBounds.padded(dp(8)).contains(point.x*config.width,point.y*config.height)){pause("悬浮条挡住点击位置，请拖开后继续");return false;}Path p=new Path();p.moveTo(point.x*config.width,point.y*config.height);GestureDescription g=new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,70)).build();lastAction=SystemClock.uptimeMillis();final long token=generation,request=beginGesture();
        boolean accepted=dispatchGesture(g,new GestureResultCallback(){
          @Override public void onCompleted(GestureDescription d){finishGesture(request,token);}
          @Override public void onCancelled(GestureDescription d){if(finishGesture(request,token)&&running)pause("点击被中断，请确认后继续");}
        },main);if(!accepted){finishGesture(request,token);pause("点击未被系统接受");}
        else main.postDelayed(()->{if(finishGesture(request,token)&&running)pause("点击响应超时，点继续确认画面");},3000);
        return accepted;}}
    double match(Bitmap frame,Bitmap ref,PointF actual,PointF original,float radius,double layoutScale){
        float radiusX=(float)(radius*layoutScale);
        float radiusY=radiusX*ref.getHeight()/ref.getWidth()*frame.getWidth()/frame.getHeight();
        Bitmap a=Vision.patch(frame,actual,radiusX,radiusY),b=Vision.patch(ref,original,radius);
        try{return Vision.similarity(a,b);}finally{a.recycle();b.recycle();}
    }
    /** Reuses the board target's precomputed 32x32 gray; only the live patch is scaled per frame. */
    double match(Bitmap frame,PointF actual,Vision.TargetReference reference,float radius,double layoutScale){
        float radiusX=(float)(radius*layoutScale);
        float radiusY=radiusX*(float)board.getHeight()/board.getWidth()*frame.getWidth()/frame.getHeight();
        Bitmap a=Vision.patch(frame,actual,radiusX,radiusY);
        try{return Vision.similarityTo(a,reference);}finally{a.recycle();}
    }
    boolean protectLayout(Config c){
        float[] xs=new float[c.targets.size()],ys=new float[c.targets.size()];
        for(int i=0;i<xs.length;i++){xs[i]=c.targets.get(i).x;ys[i]=c.targets.get(i).y;}
        protectedAreas=FloatingGuard.protectedAreas(c.width,c.height,c.countRect,c.exitRect,c.start.x,c.start.y,xs,ys);
        synchronized(tapLock){
            if(!frameCurrent())return false;
            if(!FloatingGuard.blocked(floatingBounds,protectedAreas,dp(8)))return true;
            dragging=true;overlayRevision++;final long token=generation,move=++moveId;
            main.post(()->settleFloating(token,move));return false;
        }
    }
    void process(Bitmap frame)throws Exception {
        if(!frameCurrent())return;
        if(liveLayout==null){
            if(!org.opencv.android.OpenCVLoader.initLocal())throw new IllegalStateException("图像组件未就绪");
            liveLayout=new LiveLayout(referenceConfig,home,board);
        }
        LiveLayout.Result layout=liveLayout.observe(frame);
        if(!frameCurrent())return;
        if(layout==null){if(SystemClock.uptimeMillis()-lastKnown>18000)pause("活动标记暂未识别，请保持活动页面可见后继续");return;}
        config=layout.config;
        if(!protectLayout(config))return;
        PointF exit=vision.dismissPoint(frame,config.exitRect);if(!frameCurrent())return;
        if(exit!=null){lastKnown=SystemClock.uptimeMillis();if(++exitSeen<2)return;if(exitAttempts>=3){exitAttempts=0;pause("结算退出没有响应，请检查画面后继续");return;}if(tap(exit)){exitSeen=0;exitAttempts++;update("结算完成，自动返回首页");}return;}exitSeen=0;
        Bitmap roi=Vision.crop(frame,config.region);List<Text.Line> lines;try{lines=vision.text(roi);}finally{roi.recycle();}if(!frameCurrent())return;
        for(Text.Line line:lines){String t=line.getText().replace(" ","");if(t.contains("点击任意位置")||t.contains("点击屏幕退出")){Rect r=line.getBoundingBox();tap(new PointF(config.region[0]+r.exactCenterX()/config.width,config.region[1]+r.exactCenterY()/config.height));lastKnown=SystemClock.uptimeMillis();return;}}
        if(layout.home){
            exitAttempts=0;
            allowInitialBoard=false;
            lastKnown=SystemClock.uptimeMillis();if(inRound){inRound=false;rounds++;pending=-1;visited.clear();tickets.reset();}
            Bitmap countImage=Vision.crop(frame,config.countRect);Integer actual;try{actual=vision.number(countImage);}finally{countImage.recycle();}
            if(!frameCurrent())return;
            TicketPolicy.Action action=tickets.read(actual);
            if(action==TicketPolicy.Action.WAIT){update("正在核对首页实际券数");return;}
            if(action==TicketPolicy.Action.READ_ERROR){pause("首页券数暂时读不清，请保持右上角券数可见后继续");return;}
            remaining=tickets.remaining;
            if(action==TicketPolicy.Action.DONE){final long doneToken=generation;main.post(()->{if(doneToken==generation&&running)stopRun("首页确认余券为 0，已全部用完");});return;}
            if(action==TicketPolicy.Action.CHECK_BUTTON){
                Vision.MultiplierButton button=Vision.lowBalanceButton(frame,config);
                action=tickets.button(button==null?0:button.value);
                if(action==TicketPolicy.Action.WAIT){update("余券不足 5 张，正在确认右下角按钮");return;}
                if(action==TicketPolicy.Action.BUTTON_ERROR){pause("右下角倍率按钮被遮挡或样式不匹配，请保持按钮可见后继续");return;}
                if(action==TicketPolicy.Action.SWITCH_ERROR){pause("切换 1 倍没有响应，请检查游戏后继续");return;}
                if(action==TicketPolicy.Action.SWITCH){if(tap(button.point)){tickets.switched();update("正在切换 1 倍，等待画面确认");}return;}
            }
            if(starting&&++retries>3){retries=0;pause("开始按钮没有响应，请检查游戏");return;}
            if(tap(config.start)){starting=true;tickets.started();update("按游戏当前倍率开始，回首页后更新余券");}return;
        }
        List<Integer> available=new ArrayList<>();for(int i=0;i<config.targets.size();i++)if(match(frame,config.targets.get(i),targetReferences[i],.018f,layout.scale)>.72)available.add(i);
        if(!available.isEmpty()){
            lastKnown=SystemClock.uptimeMillis();if(starting){starting=false;inRound=true;retries=0;}
            if(!inRound){if(allowInitialBoard&&available.size()==12){inRound=true;allowInitialBoard=false;update("继续已开启的一轮，结束后读取券数");}else{pause("请回到首页或完整的 12 靶子页再运行");return;}}
            if(pending>=0){if(!available.contains(pending)){visited.add(pending);pending=-1;retries=0;}else if(retries++<2){tap(config.targets.get(pending));return;}else{pause("靶子没有响应，请检查画面");return;}}
            available.removeAll(visited);if(!available.isEmpty()){int i=available.get(new Random().nextInt(available.size()));if(tap(config.targets.get(i))){pending=i;update("第 "+(rounds+1)+" 轮 · 靶子 "+(i+1));}}
        }else if(SystemClock.uptimeMillis()-lastKnown>18000)pause("画面不匹配，已暂停");
    }
}
