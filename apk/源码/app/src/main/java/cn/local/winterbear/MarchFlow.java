package cn.local.winterbear;

import java.util.Comparator;
import static cn.local.winterbear.BearFlow.*;

/** Reserves a bounded batch of march slots, then follows rallies without a map round trip per tap. */
final class MarchFlow {
    enum Phase { MAP, ENTER_LIST, FIND, FORMATION, SEND, VERIFY, DISMISS_OVERFLOW, DISMISS_LATE, RETURN_LIST, RETURN_MAP,
        RALLY_TARGET, RALLY_CARD, RALLY_DIALOG, RALLY_FORMATION, RALLY_VERIFY }
    static final long CAPACITY_MAX_AGE=90_000;
    private static final long SPECIAL_RECHECK_MS=20_000;
    private static final long ARRIVAL_MARGIN_MS=2_000;
    private static final int SHORTCUT=0, WAR=1, RALLY_TAB=2, ALLIANCE=3;
    final int[] presetX=new int[PresetOrder.COUNT],presetY=new int[PresetOrder.COUNT];
    final boolean[] enabled=new boolean[PresetOrder.COUNT];
    boolean dry=true,running;
    int maxMinutes=30,nextPreset,submitted;
    boolean activeRally;
    /** The rally team is reserved and the same loop keeps joining other rallies. */
    boolean parallel;
    int rallyTeam=1;
    private boolean rallyPresetChosen;
    private final SpecialMarchState specialMarch=new SpecialMarchState();
    private long nextSearchAt,bearAt=-1,openedAt=-1,clearMapAt=-1;
    private long targetGraceUntil=-1;
    private boolean retryOnSight;
    private int bearX,bearY,bearSize;
    Phase phase=Phase.MAP;
    private Phase afterAction;
    private Kind pending;
    private long deadline,waitUntil,phaseSince,lastScroll,checkedAt=-1,stableSince,unknownSince=-1,returnSince,retryAt;
    private int stableUsed=-9,stableReads,selected=-1,lastNav=-1,backAttempts,remaining,attemptedMask,failedRowY=-1,lastJoinY=-1,dialogAttempts;
    private long avoidRowUntil;
    private long dialogSince,markerMissingSince=-1;
    private long rallyDeadline=-1;
    private long travelUnclearAt=-1,latestDeployAt=-1;
    private boolean leaderDialog;
    private boolean charged;
    private boolean session,seenMap;
    private boolean singleDispatched,singleObserved;
    private HuntMarches bearMarch;
    private int baselineUsed,clockCount=-1,forecastCount=-1;
    private int rateLimitRetries;
    private int entryAttempts;
    private long firstBlockedList=-1;
    private boolean shortcutFailed;
    boolean preferAlliance(){return shortcutFailed&&entryAttempts==1;}
    /** Last confirmed ordinary capacity (x/N). Bounds a batch when the counter is hidden. */
    private int knownCapacity=MarchCount.DEFAULT_CAPACITY,forecastCapacity=MarchCount.DEFAULT_CAPACITY,stableCapacity=-1;
    private long stageEnd,reviewAt;
    private HuntMarches.Type stageType;
    int queueClockCount(){return clockCount;}
    // The first sample is only evidence. Controls must be located on the later
    // screenshot that can actually authorize navigation, never cached from it.
    boolean needsMapEntry(){
        return !dry&&(phase==Phase.ENTER_LIST||
                (phase==Phase.MAP&&stableReads>0&&clockCount<=0&&(!activeRally||parallel)));
    }
    // Only look for another rally if this follow actually went out, and a
    // different preset and a recently checked ordinary slot are still free.
    boolean canScanNextRally(long now){
        return !dry&&phase==Phase.VERIFY&&charged&&remaining>0&&checkedAt>=0
                &&now-checkedAt<CAPACITY_MAX_AGE&&now-phaseSince<7000
                &&remainingMillis(now)>=8000&&choosePreset()>=0;
    }
    int selectedPreset(){return selected;}
    private final PresetConfirmation confirmation=new PresetConfirmation();
    void start(long now){
        leaderDialog=false;travelUnclearAt=latestDeployAt=-1;
        rateLimitRetries=0;
        clearEntryAttempts();firstBlockedList=-1;
        specialMarch.reset();
        clearMapAt=bearAt=openedAt=-1;nextSearchAt=0;
        targetGraceUntil=-1;retryOnSight=false;
        seenMap=false;session=true;running=true;pending=null;phase=Phase.MAP;phaseSince=now;waitUntil=now;lastScroll=now;
        singleDispatched=singleObserved=false;bearMarch=null;baselineUsed=-1;clearClock();knownCapacity=MarchCount.DEFAULT_CAPACITY;
        deadline=now+Math.max(1,Math.min(30,maxMinutes))*60_000L;
        checkedAt=-1;unknownSince=-1;lastNav=-1;remaining=0;charged=false;attemptedMask=0;retryAt=0;
        failedRowY=-1;lastJoinY=-1;dialogAttempts=0;avoidRowUntil=0;markerMissingSince=-1;rallyDeadline=-1;resetEvidence();nextPreset=Math.floorMod(nextPreset,PresetOrder.COUNT);
    }
    /** Proactive rally only, from the bear visible on the map. */
    void startRally(long now,int team){
        leaderDialog=false;nextSearchAt=0;
        targetGraceUntil=bearAt=-1;retryOnSight=false;
        session=true;running=true;pending=null;activeRally=true;parallel=false;
        rallyTeam=team;rallyPresetChosen=false;confirmation.reset();
        phase=Phase.RALLY_TARGET;phaseSince=now;waitUntil=now;unknownSince=-1;
    }
    /** Rally one reserved team, then keep following other rallies with the remaining teams. */
    void startParallel(long now,int team){
        start(now);
        activeRally=true;parallel=true;
        rallyTeam=team;rallyPresetChosen=false;confirmation.reset();
        reserveForRally(team);
    }
    /** The active team must never be offered to the auto-join rotation. */
    void reserveForRally(int team){
        if(team>=1&&team<=PresetOrder.COUNT)enabled[team-1]=false;
    }
    private boolean rallyPhase(){
        Phase p=phase;
        return p==Phase.RALLY_TARGET||p==Phase.RALLY_CARD||p==Phase.RALLY_DIALOG||p==Phase.RALLY_FORMATION||p==Phase.RALLY_VERIFY;
    }
    private boolean rallyTeamAvailable(int slot){
        return slot>=0&&slot<enabled.length&&(enabled[slot]||(parallel&&slot==rallyTeam-1));
    }
    /** Clearing a join batch must not free the team already used for the active rally. */
    private void resetJoinBatch(){
        attemptedMask=0;
        if(parallel&&rallyTeam>=1&&rallyTeam<=PresetOrder.COUNT)attemptedMask|=1<<(rallyTeam-1);
    }
    void stop(){session=false;running=false;pending=null;checkedAt=-1;remaining=0;resetEvidence();clearClock();singleDispatched=false;activeRally=false;parallel=false;}
    boolean canResume(long now){return session&&!expired(now);}
    boolean canResumeTask(long now,boolean rally,boolean together,int team){
        return canResume(now)&&activeRally==rally&&parallel==together
                &&(!rally||rallyTeam==team);
    }
    void setPresets(int selection){
        if(!PresetOrder.valid(selection))throw new IllegalArgumentException("请至少选择一个有效编队");
        boolean changed=false;
        for(int preset=0;preset<enabled.length;preset++){
            boolean selected=(selection&(1<<preset))!=0;
            changed|=enabled[preset]!=selected;
            enabled[preset]=selected;
        }
        if(changed)stop();
    }
    void deferPending(){
        if(pending==Kind.SCROLL)lastScroll=0;
        if(pending==Kind.NAVIGATE)lastNav=-1;
        if(pending==Kind.BACK&&backAttempts>0)backAttempts--;
        pending=null;
    }
    void suspend(long now,boolean gestureStarted){
        // A submitted deploy may have reached the game even if its callback is
        // interrupted. Reserve that attempt before discarding the callback.
        if(gestureStarted&&pending!=null&&pending!=Kind.PRESET)complete(true,now);
        else deferPending();
        specialMarch.uncertain();
        running=false;
    }
    void resume(long now){
        if(!canResume(now))return;
        rateLimitRetries=0;
        clearMapAt=bearAt=openedAt=targetGraceUntil=-1;
        running=true;pending=null;waitUntil=now;phaseSince=now;lastNav=-1;
        firstBlockedList=-1;
        // Paused time is not continuous evidence of absence or failed dispatch.
        specialMarch.uncertain();
        clearClock();
        returnSince=now;dialogSince=now;unknownSince=-1;markerMissingSince=-1;
    }
    boolean pending(){return pending!=null;}
    // Recognition and gesture dispatch run at different times. A stalled UI
    // must not send a march after the latest safe departure.
    boolean pendingInTime(long now){
        if(pending==Kind.DEPLOY&&phase==Phase.SEND)return latestDeployAt>=now;
        if((pending==Kind.JOIN&&phase==Phase.FIND)||(pending==Kind.PRESET&&(phase==Phase.FORMATION||phase==Phase.SEND)))
            return rallyDeadline-now>=10_000;
        return true;
    }
    /** Time left in the post-click settle window set by complete(). */
    long settleMillis(long now){return Math.max(0,waitUntil-now);}
    boolean expired(long now){return now>=deadline;}
    long remainingMillis(long now){return Math.max(0,deadline-now);}
    private void resetEvidence(){stableUsed=-9;stableCapacity=-1;stableReads=0;}
    private void firstReading(int used,int capacity,long capturedAt){
        stableUsed=used;stableCapacity=capacity;stableSince=capturedAt;stableReads=1;
    }
    // Confirmation intervals compare capture times, not the completion
    // times of recognition. Do not pay the analysis time twice. Leave time
    // between screenshots and keep every age/position check on the next frame.
    private static long nextReading(Frame f,long interval){
        return Math.max(100,Math.min(interval,Math.max(420,interval)-f.ageMillis));
    }
    private void clearEntryAttempts(){entryAttempts=0;shortcutFailed=false;}
    private boolean secondBlockedList(Frame f,long now){
        if(!f.rallyCards){firstBlockedList=-1;return false;}
        long capture=now-f.ageMillis;
        if(firstBlockedList<0||capture<firstBlockedList||capture-firstBlockedList>4000)
            firstBlockedList=capture;
        return capture-firstBlockedList>=500;
    }
    private Decision waitFor(String message){return new Decision(Kind.WAIT,0,0,message);}
    private void clearClock(){clockCount=forecastCount=-1;stageType=null;}
    private Decision queueWait(Frame f,long now){
        clockCount=-1;
        HuntMarches.Row earliest=null;
        boolean rolesUnclear=f.queueRows==null || f.queueRows.length!=f.marchUsed;
        int combat=0;
        if(f.queueRows!=null)for(int i=0;i<f.queueRows.length;i++){
            HuntMarches.Row row=f.queueRows[i];
            if(row.type==HuntMarches.Type.UNKNOWN)rolesUnclear=true;
            else if(!row.type.resource())combat|=1<<i;
        }
        int eligible=combat;
        if(singleDispatched && !rolesUnclear){
            long capturedAt=now-f.ageMillis;
            if(bearMarch==null)bearMarch=new HuntMarches();
            boolean located=singleObserved?bearMarch.observe(f.queueRows,capturedAt,false)
                    :bearMarch.locateRally(f.queueRows,capturedAt,rallyDeadline);
            if(located){singleObserved=true;eligible=bearMarch.possibleRows();}
            if(combat==0 || (located && eligible==0)){
                singleDispatched=false;singleObserved=false;bearMarch=null;eligible=combat;
                if(f.marchUsed<f.marchCapacity){
                    clearClock();resetEvidence();
                    return waitFor("本次队伍已离开行军列表，重新确认空位");
                }
            }else if(!located)rolesUnclear=true;
        }
        boolean missingTime=false;
        if(f.queueRows!=null)for(int i=0;i<f.queueRows.length;i++){
            if((eligible&(1<<i))==0)continue;
            HuntMarches.Row row=f.queueRows[i];
            if(row.seconds<0){missingTime=true;continue;}
            if(earliest==null || row.seconds<earliest.seconds)earliest=row;
        }
        forecastCount=f.marchUsed;forecastCapacity=f.marchCapacity;
        stageType=earliest==null?null:earliest.type;
        stageEnd=earliest==null?now:now-f.ageMillis+earliest.seconds*1000L;
        // A timer forecasts a stage transition. A fresh map count authorizes navigation.
        // The total can stay unchanged when another march replaces a recalled team.
        reviewAt=earliest==null?now+1800:Math.min(now+20000,Math.max(now+350,stageEnd-600));
        if(rolesUnclear || missingTime)reviewAt=Math.min(reviewAt,now+2500);
        return forecast(now);
    }
    private Decision forecast(long now){
        long seconds=Math.max(0,(stageEnd-now+999)/1000);
        String stage=stageType==null?"倒计时未读清":(stageType==HuntMarches.Type.RETURN?"返回中 ":"集结中 ")+
                String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
        long delay=Math.max(250,Math.min(8000,reviewAt-now));
        // Ordinary queue forecasts may sleep for eight seconds. A special
        // disappearance needs its second frame before that evidence expires.
        // Only the pending second frame of a disappearance needs the short
        // interval; available() is true most of the time and would turn every
        // 8 s forecast into a 750 ms capture loop (heat and battery).
        if(parallel&&specialMarch.confirmingReturn())delay=Math.min(delay,750);
        return new Decision(Kind.WAIT,0,0,"行军 "+MarchCount.format(forecastCount,forecastCapacity)+" · "+stage+" · 复查空位",delay);
    }
    private Decision pause(String message){stop();return new Decision(Kind.PAUSE,0,0,message);}
    private Decision act(Kind kind,int x,int y,Phase next,String message){pending=kind;afterAction=next;return new Decision(kind,x,y,message);}
    private Row firstOpenRally(Frame f,long now){
        return f.rows.stream().filter(r->r.order>=0&&r.available&&r.x>0&&r.y>0
                &&CountdownDigits.canJoin(r.secondsLeft,f.ageMillis)
                &&(now>=avoidRowUntil||Math.abs(r.y-failedRowY)>60))
                .min(Comparator.comparingInt(r->r.order)).orElse(null);
    }
    private Decision join(Row row,Frame f,long now){
        firstBlockedList=-1;
        if(checkedAt<0||now-checkedAt>=CAPACITY_MAX_AGE||remaining<=0){
            returnToMap(now);return waitFor("找到可加入的巨熊，先确认剩余空位");
        }
        if(remainingMillis(now)<8000)return waitFor("本轮即将结束，停止新上车");
        selected=choosePreset();
        if(selected<0){retryAt=now+8000;returnToMap(now);return waitFor("本轮已检查全部预设，稍后重查");}
        lastJoinY=row.y;charged=false;markerMissingSince=travelUnclearAt=latestDeployAt=-1;
        rallyDeadline=now+row.secondsLeft*1000L-f.ageMillis;
        return act(Kind.JOIN,row.x,row.y,Phase.FORMATION,"点击绿色＋ · 预设 "+(selected+1)+" · 本批余 "+remaining+" 次");
    }
    private int choosePreset(){
        int available=0;
        for(int preset=0;preset<enabled.length;preset++){
            if(enabled[preset]&&(preset==PresetOrder.SEVENTH_SLOT||(presetX[preset]>0&&presetY[preset]>0)))available|=1<<preset;
        }
        int followers = PresetOrder.followers(available, parallel ? rallyTeam : 0);
        return PresetOrder.next(followers & ~attemptedMask, nextPreset);
    }
    private void returnToMap(long now){phase=Phase.RETURN_MAP;returnSince=now;backAttempts=0;checkedAt=-1;remaining=0;resetEvidence();}
    private void returnToList(long now){phase=Phase.RETURN_LIST;returnSince=now;backAttempts=0;unknownSince=-1;}
    private void avoidLastRow(long now){failedRowY=lastJoinY;avoidRowUntil=now+12000;}
    private Decision skipDeparture(long now,String reason){
        avoidLastRow(now);returnToList(now);
        travelUnclearAt=latestDeployAt=rallyDeadline=-1;
        return new Decision(Kind.WAIT,0,0,reason+"，返回列表换一队",300);
    }
    private Decision unrecognized(long now,String message){
        if(unknownSince<0)unknownSince=now;
        if(now-phaseSince<1800&&(phase==Phase.FORMATION||phase==Phase.ENTER_LIST
                ||phase==Phase.RALLY_CARD||phase==Phase.RALLY_DIALOG||phase==Phase.RALLY_FORMATION))
            return new Decision(Kind.WAIT,0,0,message+" · 正在重新识别",260);
        if(now-unknownSince<15000)return waitFor(message+" · 正在重新识别");
        if(seenMap&&(phase==Phase.ENTER_LIST||phase==Phase.FIND))
            return new Decision(Kind.WAIT,0,0,"请显示集结列表或野外地图 · 自动复查",1500);
        if(seenMap && (phase==Phase.MAP||phase==Phase.RALLY_TARGET))
            return new Decision(Kind.WAIT,0,0,"请显示野外地图和行军栏 · 自动复查",1800);
        return pause("已停止 · "+message);
    }
    // A missing page after a delivered tap is not a failure or evidence of
    // success. Keep both reservations and the original deadline. Do not send
    // another gesture until we see this step's outcome on a fresh screenshot.
    private Decision awaitDispatch(long now){
        long seconds=Math.max(0,now-phaseSince)/1000;
        if(seconds>=7)
            return new Decision(Kind.WAIT,0,0,"出征未确认 · 请回到地图，自动复查",1500);
        return new Decision(Kind.WAIT,0,0,"出征已点击 · 核对页面 "+seconds+" 秒",seconds<2?260:500);
    }
    private Decision navigate(int node,int x,int y,long now,String message){
        if(lastNav==node)return now-phaseSince>8000?
                new Decision(Kind.WAIT,0,0,"入口未切换 · 请打开集结列表，自动接续",1500):waitFor("等待页面切换");
        lastNav=node;phaseSince=now;return act(Kind.NAVIGATE,x,y,Phase.ENTER_LIST,message);
    }
    Decision waitForFreshFrame(long now){
        firstBlockedList=-1;
        specialMarch.uncertain();
        clearMapAt=bearAt=targetGraceUntil=-1;
        // A slow capture supplies no evidence about navigation, missing markers or dialogs.
        // Keep actual event, rally and capacity deadlines and any submitted dispatch.
        phaseSince=returnSince=now;
        unknownSince=markerMissingSince=-1;
        return waitFor("画面已过期，自动重新截图");
    }
    private Decision retryTarget(long now,String reason){
        return retryTarget(now,reason,false);
    }
    private Decision retryTarget(long now,String reason,boolean retryWhenVisible){
        bearAt=openedAt=targetGraceUntil=-1;unknownSince=-1;
        if(parallel){
            nextSearchAt=now+8000;
            retryOnSight=retryWhenVisible;
            phase=Phase.MAP;phaseSince=now;resetEvidence();clearClock();
            return waitFor(reason+" · 检查跟车空位");
        }
        phase=Phase.RALLY_TARGET;phaseSince=now;
        return new Decision(Kind.WAIT,0,0,reason+" · 请让白熊和围栏露出",1000);
    }
    /** The leader depends on the special bar alone. Never use this evidence for a follower. */
    private Decision checkLeader(Frame f,long now){
        // If the bar flickers, give the followers a turn instead of repeatedly
        // interrupting their second reading with an inconclusive leader check.
        if(clearMapAt>=0&&f.map&&f.specialMarch==SpecialMarchState.Visibility.UNKNOWN){
            nextSearchAt=now+2000;
            retryOnSight=false;
        }
        // A lost or moving target may start a fresh pair if no follower can
        // leave. Never shorten a rejected dispatch's cooldown.
        boolean visibleAgain=retryOnSight&&f.mapBearProbe&&hasTrap(f)
                &&MarchCount.valid(f.marchUsed,f.marchCapacity)&&f.marchUsed==f.marchCapacity;
        if(phase!=Phase.MAP||!f.map||f.troopOverflow||f.rallyTooLate
                ||f.specialMarch!=SpecialMarchState.Visibility.ABSENT
                ||rallyTeam<1||rallyTeam>PresetOrder.COUNT
                ||(now<nextSearchAt&&!visibleAgain)||remainingMillis(now)<12000){
            clearMapAt=-1;
            return null;
        }
        long capturedAt=now-f.ageMillis;
        // The first absence after an observed special march also counts
        // towards map confirmation. It cannot release the reservation alone.
        if(!specialMarch.confirmingReturn()&&(!specialMarch.available()||!f.worldMapChrome)){
            clearMapAt=-1;
            return null;
        }
        nextSearchAt=0;
        retryOnSight=false;
        resetEvidence();clearClock();unknownSince=-1;
        if(clearMapAt<0||capturedAt<clearMapAt||capturedAt-clearMapAt>6000){
            clearMapAt=capturedAt;bearAt=-1;
            if(f.mapBearProbe&&hasTrap(f))rememberTrap(f,capturedAt);
        }else if(!f.mapBearProbe||!hasTrap(f)){
            bearAt=-1;
        }
        if(specialMarch.confirmingReturn())
            return new Decision(Kind.WAIT,0,0,"正在确认特殊队列回城",nextReading(f,750));
        if(capturedAt-clearMapAt<200)
            return new Decision(Kind.WAIT,0,0,"正在确认特殊队列空闲",nextReading(f,250));
        clearMapAt=openedAt=markerMissingSince=-1;
        rallyPresetChosen=false;confirmation.reset();
        phase=Phase.RALLY_TARGET;phaseSince=now;waitUntil=now;
        if(f.mapBearProbe&&hasTrap(f))return locateTrap(f,now);
        bearAt=-1;
        return new Decision(Kind.WAIT,0,0,"第 "+rallyTeam+" 队主动发起 · 寻找白熊",200);
    }
    private static boolean hasTrap(Frame f){
        return !f.bearAmbiguous&&f.bearSize>0&&f.bearX>0&&f.bearX<f.screenWidth
                &&f.bearY>0&&f.bearY<f.screenHeight;
    }
    private void rememberTrap(Frame f,long capturedAt){
        bearAt=capturedAt;bearX=f.bearX;bearY=f.bearY;bearSize=f.bearSize;
    }
    private Decision locateTrap(Frame f,long now){
        long capture=now-f.ageMillis;
        if(!hasTrap(f)){
            bearAt=-1;
            String reason=f.bearAmbiguous?"发现多个目标":"未看清白熊";
            // An attack may briefly mask the second reading. Allow a new
            // pair, but never keep coordinates from before a missing frame.
            if(now-phaseSince>=1800&&(f.bearAmbiguous||now>=targetGraceUntil))
                return retryTarget(now,reason,!f.bearAmbiguous);
            return new Decision(Kind.WAIT,0,0,reason+" · 正在重新识别",350);
        }
        targetGraceUntil=Math.min(phaseSince+3500,capture+1350);
        // A moving map can put a different building under the previous position.
        // Require a second, recent capture; always tap the match on that capture.
        boolean same=bearAt>=0&&capture>=bearAt
                &&Math.hypot(f.bearX-bearX,f.bearY-bearY)<=.12*Math.min(bearSize,f.bearSize)
                &&Math.abs(f.bearSize-bearSize)<=.16*bearSize;
        if(!same||capture-bearAt>2000){
            rememberTrap(f,capture);
            // A slow first inference can exhaust a pair even on a stationary
            // map. Discard it and allow a bounded new pair before yielding.
            if(same&&now-phaseSince>=6000)return retryTarget(now,"两次截图间隔过长");
            if(!same&&now-phaseSince>=3500)return retryTarget(now,"白熊位置还在变化",true);
        }
        if(capture-bearAt<200)return new Decision(Kind.WAIT,0,0,
                f.trapByLabel?"已认出狩猎陷阱 · 确认地图停稳":"已找到白熊 · 确认地图停稳",nextReading(f,250));
        bearAt=targetGraceUntil=-1;
        return act(Kind.NAVIGATE,f.bearX,f.bearY,Phase.RALLY_CARD,"打开白熊所在的狩猎陷阱");
    }
    private Decision rallyStep(Frame f,long now){
        if(dry)return waitFor("只识别模式，不主动发起集结");
        if(f.troopOverflow||f.rallyTooLate)return pause("主动集结出征被游戏拒绝，请处理当前提示后继续");
        if(f.rallySwitchPending)
            return new Decision(Kind.WAIT,0,0,"等待集结页面切换",nextReading(f,320));
        if(phase==Phase.RALLY_TARGET){
            if(!f.map){bearAt=-1;return unrecognized(now,"请回到野外地图，保持白熊可见");}
            if(now<nextSearchAt){bearAt=-1;return waitFor("刚取消派兵，稍后重新检查目标");}
            if(nextSearchAt>0){phaseSince=now;nextSearchAt=0;}
            unknownSince=-1;
            if(!specialMarch.available()||f.specialMarch!=SpecialMarchState.Visibility.ABSENT){
                bearAt=targetGraceUntil=-1;
                // A return banner can obscure the special row for one capture.
                // Recheck briefly without carrying the previous tap location.
                if(parallel&&f.specialMarch==SpecialMarchState.Visibility.UNKNOWN
                        &&!specialMarch.occupied()&&now-phaseSince<1800)
                    return new Decision(Kind.WAIT,0,0,"正在确认特殊队列状态",300);
                phaseSince=now;unknownSince=-1;
                if(parallel)return retryTarget(now,"特殊队列暂无空位");
                return waitFor(specialMarch.occupied()?"主动队伍仍在外 · 等待特殊队列回城":"正在确认特殊队列状态");
            }
            return locateTrap(f,now);
        }
        if(phase==Phase.RALLY_CARD){
            if(f.trapCard && f.rallyButtonX>0 && f.rallyButtonY>0){
                if(openedAt<0||now-f.ageMillis<openedAt||now-openedAt>7000)
                    return pause("陷阱页面已变化，请返回野外地图再开始");
                if(!specialMarch.available())return pause("特殊队列状态有变化，请返回地图确认");
                return act(Kind.JOIN,f.rallyButtonX,f.rallyButtonY,Phase.RALLY_DIALOG,"已确认狩猎陷阱 · 点击集结");
            }
            if(f.map&&now-phaseSince>5000)return retryTarget(now,"未确认陷阱的集结按钮");
            return unrecognized(now,"未找到狩猎陷阱或集结按钮，请确认活动已开始");
        }
        if(phase==Phase.RALLY_DIALOG){
            if(f.rallyStartX>0&&f.rallyStartY>0)
                return act(Kind.NAVIGATE,f.rallyStartX,f.rallyStartY,Phase.RALLY_FORMATION,"保持默认时间 · 发起集结");
            // A delivered tap does not prove the game opened the dialog. Bound
            // this wait without blindly repeating the target click.
            if(f.map)return unrecognized(now,"集结时间窗口未出现，请确认目标状态后继续");
            return unrecognized(now,"等待发起集结窗口");
        }
        if(phase==Phase.RALLY_FORMATION){
            selected=rallyTeam-1;
            if(!rallyTeamAvailable(selected))return pause("主动集结队伍未启用，请重新选择");
            if(!f.formation&&!f.deploy)return unrecognized(now,"等待出征编队页");
            if(!f.savedPreset[selected])return unrecognized(now,"读取第 "+(selected+1)+" 个队伍标签");
            int px=f.presetX[selected]>0?f.presetX[selected]:presetX[selected];
            int py=f.presetY[selected]>0?f.presetY[selected]:presetY[selected];
            if(px<=0||py<=0)return unrecognized(now,"第 "+(selected+1)+" 个队伍还未取样");
            if(!rallyPresetChosen)return act(Kind.PRESET,px,py,Phase.RALLY_FORMATION,"选择第 "+(selected+1)+" 个队伍");
            switch(confirmation.check(selected,f.activePreset,now-f.ageMillis)){
                case WAIT:return new Decision(Kind.WAIT,0,0,PresetConfirmation.waiting(selected),300);
                case RETRY:return act(Kind.PRESET,px,py,Phase.RALLY_FORMATION,"重新选择第 "+(selected+1)+" 个队伍");
                case STOP:return pause(PresetConfirmation.failed(selected));
                case READY:break;
            }
            if(!f.deploy||f.deployX<=0||f.deployY<=0)return unrecognized(now,"等待出征按钮");
            return act(Kind.DEPLOY,f.deployX,f.deployY,Phase.RALLY_VERIFY,"提交第 "+(selected+1)+" 个队伍出征");
        }
        if(phase==Phase.RALLY_VERIFY){
            if(f.map||f.header){
                submitted++;
                rallyPresetChosen=false;confirmation.reset();
                if(parallel){
                    // The reserved team is spent for this batch. Hand the screen
                    // back to the normal join loop instead of rallying again.
                    int slot=rallyTeam-1;
                    if(slot>=0&&slot<enabled.length)attemptedMask|=1<<slot;
                    // A fresh, unambiguous map after deployment is already the
                    // first ordinary reading. Never reuse its controls or a
                    // reading from before deployment. The next capture must agree.
                    phase=Phase.MAP;phaseSince=now;waitUntil=now+500;unknownSince=-1;checkedAt=-1;
                    resetEvidence();clearClock();
                    if(f.map&&f.worldMapChrome){
                        if(MarchCount.valid(f.marchUsed,f.marchCapacity))
                            firstReading(f.marchUsed,f.marchCapacity,now-f.ageMillis);
                        else if(f.marchHidden&&!MarchCount.valid(f.marchUsed))
                            firstReading(-2,knownCapacity,now-f.ageMillis);
                    }
                    if(stableReads>0)waitUntil=now-f.ageMillis+500;
                    return new Decision(Kind.WAIT,0,0,"第 "+(slot+1)+" 队已提交 · 独立确认特殊队列，继续跟车",
                            stableReads>0?nextReading(f,550):550);
                }
                phase=Phase.RALLY_TARGET;phaseSince=now;waitUntil=now+3000;unknownSince=-1;checkedAt=-1;
                return new Decision(Kind.WAIT,0,0,"已提交第 "+submitted+" 次主动集结 · 等待特殊队列确认回城",3000);
            }
            return awaitDispatch(now);
        }
        return waitFor("等待画面");
    }
    long captureBackoff(){
        if(!running||pending!=null||rateLimitRetries>=2)return 0;
        return ++rateLimitRetries*500L;
    }
    Decision next(Frame f,long now){
        rateLimitRetries=0;
        if(!running)return waitFor("已暂停");
        if(expired(now))return pause("已达到本次运行时长");
        if(pending!=null)return waitFor("等待界面响应");
        // Recheck right when the settle window ends instead of a fixed 800 ms.
        if(now<waitUntil)return new Decision(Kind.WAIT,0,0,"等待界面响应",Math.max(150,Math.min(800,waitUntil-now+30)));
        if(!Frame.fresh(f.ageMillis)){
            clockCount=-1;
            return waitForFreshFrame(now);
        }
        if(!f.header||!f.rallyList||f.rallyBanner||f.deploy||f.formation)firstBlockedList=-1;
        if(activeRally&&dry&&f.map){
            return waitFor(f.bearAmbiguous?"试识别 · 多个目标，不点击"
                    :f.bearSize>0?"试识别 · 已找到白熊，不点击":"试识别 · 未看清白熊和围栏");
        }
        if(activeRally){
            specialMarch.observe(f.map?f.specialMarch:SpecialMarchState.Visibility.UNKNOWN,now-f.ageMillis);
            // Keep the leader reserved when its status cannot be proven.
            // The ordinary slots do not depend on that confirmation.
            if(!parallel&&specialMarch.neverAppeared())
                return pause("主动集结已提交，但地图上持续未识别到“特殊”行军栏，请确认是否出征成功，或检查特殊栏是否被遮挡");
        }
        if((f.map&&f.header)||(f.map&&f.formation)||(f.header&&f.formation))return pause("页面识别冲突，请重新取样");
        if(f.map && (f.marchHidden || MarchCount.valid(f.marchUsed,f.marchCapacity)))seenMap=true;
        // A two-line warning over a rally list can arrive before formation,
        // after deployment or while selecting the next row. Neither infer a
        // successful send nor spend another estimated slot on the same list.
        if(!dry && f.rallyBanner && f.header && f.rallyList && phase!=Phase.RETURN_MAP){
            charged=false;unknownSince=-1;clearClock();returnToMap(now);
            return new Decision(Kind.WAIT,0,0,"集结列表有提示 · 回地图核对空位",350);
        }
        // Fresh starts can still be on another activity's page. The proactive
        // target phase shares the same bounded recovery as following; do not
        // apply it to a rally dialog/formation opened by this task itself.
        if(!dry&&f.navigationBack&&(phase==Phase.MAP||phase==Phase.RETURN_MAP||phase==Phase.RALLY_TARGET)){
            if(phase!=Phase.RETURN_MAP)returnToMap(now);
            if(now-returnSince>20000||backAttempts>=6)return pause("切换任务未能返回地图，请检查当前页面");
            if(f.backX<=0||f.backY<=0)return waitFor("正在寻找当前页面的返回按钮");
            backAttempts++;return act(Kind.BACK,f.backX,f.backY,Phase.RETURN_MAP,"返回地图，切换打熊");
        }
        // A leader rejection affects only the special march. Followers retain
        // both their ordinary slots and the next selected team.
        boolean dismissing=phase==Phase.DISMISS_OVERFLOW||phase==Phase.DISMISS_LATE;
        if(!dry&&(phase==Phase.RALLY_FORMATION||phase==Phase.RALLY_VERIFY)&&(f.rallyTooLate||f.troopOverflow)){
            return beginDismissal(f,now,true);
        }
        if(!dry&&dismissing){
            Decision result=afterDismissal(f,now);
            if(result!=null)return result;
        }
        // Both rally modes own their screen while inside the rally click chain.
        if(rallyPhase())return rallyStep(f,now);
        if(activeRally&&!parallel&&phase!=Phase.RETURN_MAP)return rallyStep(f,now);
        // A verified map on return is usable as the first reading. No controls
        // were searched on this frame and earlier vacancy evidence is gone.
        if(!dry&&phase==Phase.RETURN_MAP&&(!activeRally||parallel)&&f.map&&f.worldMapChrome
                &&!f.rallyTooLate&&!f.troopOverflow&&(f.marchHidden||MarchCount.valid(f.marchUsed,f.marchCapacity))){
            phase=Phase.MAP;phaseSince=now;unknownSince=-1;resetJoinBatch();resetEvidence();clearClock();
        }
        if(!dry&&parallel){
            Decision leader=checkLeader(f,now);
            if(leader!=null)return leader;
        }
        if(f.queueClockSample){
            if(phase==Phase.MAP && f.map && !f.header && !f.formation && clockCount>0 && f.marchUsed==clockCount)
                return queueWait(f,now);
            clearClock();return waitFor("正在重新确认行军空位");
        }
        clockCount=-1;
        boolean marchHidden=f.marchHidden&&!MarchCount.valid(f.marchUsed);
        if(dry){
            if(f.map)return waitFor(marchHidden?"已识别地图 · 未显示行军栏，可尝试加入 · 只识别":!MarchCount.valid(f.marchUsed,f.marchCapacity)?"行军数字未读清 · 只识别":"行军 "+MarchCount.format(f.marchUsed,f.marchCapacity)+" · "+(f.marchUsed<f.marchCapacity?"有空位":"已满，等待")+" · 只识别");
            if(f.header)return waitFor("已识别集结页 · 绿色＋可尝试加入 · 只识别");
            return waitFor("等待游戏地图或集结列表 · 只识别");
        }
        // Native auto-join is not a stop condition: it handles other activities.
        if(f.rallyTooLate||f.troopOverflow)return beginDismissal(f,now,false);
        if(phase==Phase.RETURN_MAP){
            if(f.map){
                phase=activeRally&&!parallel?Phase.RALLY_TARGET:Phase.MAP;
                phaseSince=now;unknownSince=-1;resetJoinBatch();resetEvidence();
                return waitFor(activeRally&&!parallel?"已回地图，确认主动集结目标":"已回地图，检查新空位");
            }
            if(backAttempts>=6)return pause("未能返回野外地图，请核对当前页面");
            if(now-returnSince>20000){
                if(!seenMap)return pause("未能返回野外地图，请核对当前页面");
                // No more back taps after the navigation deadline. A manual
                // return to the field still resumes the original session.
                return new Decision(Kind.WAIT,0,0,"请返回野外地图 · 自动复查",1800);
            }
            if(f.worldX>0){backAttempts++;return act(Kind.NAVIGATE,f.worldX,f.worldY,Phase.RETURN_MAP,"进入野外检查空位");}
            if((f.header||f.formation||f.deploy||f.warX>0||f.rallyX>0)&&f.backX>0){backAttempts++;return act(Kind.BACK,f.backX,f.backY,Phase.RETURN_MAP,"返回地图检查新的空位");}
            return waitFor("等待可识别的返回页面");
        }
        if(phase==Phase.MAP){
            if(now<retryAt)return waitFor("等待编队恢复，稍后再试");
            if(!f.map){
                if(f.worldX>0)return act(Kind.NAVIGATE,f.worldX,f.worldY,Phase.MAP,"进入野外查看行军状态");
                if(f.header||f.formation||f.warX>0||f.rallyX>0){returnToMap(now);return waitFor("先确认地图状态，再连续跟车");}
                resetEvidence();clearClock();
                return unrecognized(now,"未识别野外地图，请放大地图");
            }
            int reading=marchHidden?-2:f.marchUsed;
            int capacity=marchHidden?knownCapacity:f.marchCapacity;
            if(!marchHidden&&!MarchCount.valid(reading,capacity)){resetEvidence();return unrecognized(now,"未读到行军数量");}
            unknownSince=-1;
            long capturedAt=now-f.ageMillis;
            // A discarded image contributes no reading. Two recent distinct captures
            // can still agree with one slow result between them. Both the used
            // count and the capacity (x/N) must agree.
            if(reading!=stableUsed || capacity!=stableCapacity || capturedAt<stableSince || capturedAt-stableSince>10000){
                firstReading(reading,capacity,capturedAt);
            }else if(capturedAt-stableSince>=500)stableReads++;
            // The second reading only needs a capture at least 500 ms later.
            if(stableReads<2)return new Decision(Kind.WAIT,0,0,marchHidden?"地图未显示行军栏 · 确认后直接尝试加入":"行军 "+MarchCount.format(reading,capacity)+" · 再确认一次",nextReading(f,550));
            if(!marchHidden)knownCapacity=capacity;
            if(forecastCount!=reading)clearClock();
            if(reading<=0 || (!singleObserved && reading<=baselineUsed)){singleDispatched=false;bearMarch=null;}
            if((!marchHidden&&reading>=capacity) || (singleDispatched && reading>0)){
                clearEntryAttempts();
                checkedAt=-1;
                if(forecastCount==reading && forecastCapacity==capacity && now<reviewAt)return forecast(now);
                clockCount=reading;
                return new Decision(Kind.WAIT,0,0,"行军 "+MarchCount.format(reading,capacity)+" · 正在读取队列倒计时",250);
            }
            if(remainingMillis(now)<12000)return waitFor("本轮即将结束，停止新上车");
            remaining=marchHidden?knownCapacity:capacity-reading;resetJoinBatch();
            selected=choosePreset();if(selected<0)return pause("没有已录入并启用的预设编队");
            // Two failed entries block repeated taps on an unchanged map.
            // A smaller confirmed x/N is a new opportunity, not a timeout.
            if(entryAttempts>=2&&!marchHidden&&reading<baselineUsed)clearEntryAttempts();
            baselineUsed=marchHidden?0:reading;
            checkedAt=now;phase=Phase.ENTER_LIST;lastNav=-1;phaseSince=now;
        }
        if(f.map&&(phase==Phase.FIND||phase==Phase.FORMATION||phase==Phase.SEND)){
            phase=Phase.MAP;checkedAt=-1;remaining=0;resetEvidence();unknownSince=-1;
            return waitFor("游戏已回地图，重新检查空位继续");
        }
        if((phase==Phase.FORMATION||phase==Phase.SEND)&&rallyDeadline>=0&&rallyDeadline-now<10000){
            return skipDeparture(now,"集结剩余不足 10 秒");
        }
        if(phase==Phase.ENTER_LIST||phase==Phase.FIND||phase==Phase.FORMATION||phase==Phase.SEND||phase==Phase.RETURN_LIST){
            if(checkedAt<0||remaining<=0||(phase!=Phase.FIND&&now-checkedAt>CAPACITY_MAX_AGE)){returnToMap(now);return waitFor("本批空位已用完或需更新，回地图检查");}
        }
        // No JOIN was recorded. Never send a formation opened outside this batch.
        if((phase==Phase.ENTER_LIST||phase==Phase.FIND)&&!f.map&&!f.header
                &&f.formation&&f.deploy&&f.backX>0&&f.backY>0){
            returnToList(now);backAttempts++;
            return act(Kind.BACK,f.backX,f.backY,Phase.RETURN_LIST,"已到出征页，返回列表重新核对集结");
        }
        if(phase==Phase.ENTER_LIST){
            if(f.header&&f.rallyList){clearEntryAttempts();phase=Phase.FIND;phaseSince=now;lastScroll=now;unknownSince=-1;}
            else if(f.map){
                if(MarchCount.valid(f.marchUsed,f.marchCapacity)&&f.marchUsed>=f.marchCapacity){
                    clearEntryAttempts();phase=Phase.MAP;checkedAt=-1;remaining=0;resetEvidence();
                    return waitFor("行军已变为 "+MarchCount.format(f.marchUsed,f.marchCapacity)+"，等待返回");
                }
                if(lastNav>=0){
                    if(now-f.ageMillis-phaseSince<3000)return new Decision(Kind.WAIT,0,0,"等待集结列表打开",300);
                    shortcutFailed=lastNav==SHORTCUT;
                    lastNav=-1;unknownSince=-1;checkedAt=-1;remaining=0;phase=Phase.MAP;
                    resetEvidence();clearClock();
                    return waitFor("入口后又回到地图 · 重新核对行军空位");
                }
                if(entryAttempts>=2){
                    if(marchHidden?baselineUsed!=0:!MarchCount.valid(f.marchUsed,f.marchCapacity)
                            ||f.marchUsed!=baselineUsed||f.marchCapacity!=knownCapacity){
                        phase=Phase.MAP;checkedAt=-1;remaining=0;resetEvidence();
                        return waitFor("行军状态已变 · 重新核对空位");
                    }
                    return new Decision(Kind.WAIT,0,0,"入口未打开 · 请手动进入集结列表，自动接续",1500);
                }
                if(preferAlliance()&&f.allianceX>0&&f.allianceY>0)
                    return navigate(ALLIANCE,f.allianceX,f.allianceY,now,"快捷入口未打开 · 改走联盟战争");
                if(f.shortcutX>0&&f.shortcutY>0)return navigate(SHORTCUT,f.shortcutX,f.shortcutY,now,"打开红色集结入口");
                if(f.allianceX>0&&f.allianceY>0)return navigate(ALLIANCE,f.allianceX,f.allianceY,now,"打开联盟");
                phase=Phase.MAP;checkedAt=-1;resetEvidence();waitUntil=now+2000;return waitFor("等待红色集结入口出现");
            }else if(f.warX>0&&f.warY>0)return navigate(WAR,f.warX,f.warY,now,"打开联盟战争");
            else if(f.rallyX>0&&f.rallyY>0)return navigate(RALLY_TAB,f.rallyX,f.rallyY,now,"打开集结列表");
            else if(f.header&&f.backX>0){returnToList(now);backAttempts++;return act(Kind.BACK,f.backX,f.backY,Phase.RETURN_LIST,"退出集结详情，返回列表");}
            else return unrecognized(now,"未识别进入集结的中间页面");
        }
        if(phase==Phase.RETURN_LIST){
            if(f.header&&f.rallyList){phase=Phase.FIND;phaseSince=now;unknownSince=-1;}
            else if(f.map){phase=Phase.MAP;checkedAt=-1;resetEvidence();return waitFor("已回地图，继续检查空位");}
            else if(now-returnSince>=20000||backAttempts>=6)return pause("未能返回集结列表，停止重复返回");
            else if((f.header||f.formation||f.deploy)&&f.backX>0){backAttempts++;return act(Kind.BACK,f.backX,f.backY,Phase.RETURN_LIST,"此集结已变化，返回列表继续找");}
            else return unrecognized(now,"等待回到集结列表");
        }
        if(phase==Phase.FIND){
            if(!f.header||!f.rallyList||f.deploy)return unrecognized(now,"等待集结列表");
            unknownSince=-1;
            Row row=firstOpenRally(f,now);
            if(row!=null)return join(row,f,now);
            // A list of empty or expiring rallies can last the entire event.
            // Only the map can tell whether the independent leader has returned.
            if(parallel&&now-checkedAt>=SPECIAL_RECHECK_MS&&remainingMillis(now)>=12000){
                returnToMap(now);
                if(f.backX>0&&f.backY>0){
                    backAttempts++;
                    return act(Kind.BACK,f.backX,f.backY,Phase.RETURN_MAP,"暂无可跟车集结，回地图复查特殊队列");
                }
                return new Decision(Kind.WAIT,0,0,"回地图复查特殊队列",250);
            }
            boolean shortRally=f.rows.stream().anyMatch(r->r.available&&r.secondsLeft>=0&&r.secondsLeft*1000L-f.ageMillis<10000);
            if(shortRally||secondBlockedList(f,now)||now-lastScroll>=5000){
                firstBlockedList=-1;
                lastScroll=now;
                return act(Kind.SCROLL,0,0,Phase.FIND,shortRally?"跳过不足 10 秒的集结，向下查找":"向下查找可加入的巨熊");
            }
            return f.rallyCards?new Decision(Kind.WAIT,0,0,"本页暂无可跟车队伍 · 复查后翻页",520):
                    waitFor("等待倒计时至少 10 秒、可加入的巨熊");
        }
        if(phase==Phase.FORMATION){
            if(selected<0){retryAt=now+8000;returnToMap(now);return waitFor("预设暂时不可用，稍后重查");}
            if((f.formation||f.deploy)&&!f.header){
                if(!f.savedPreset[selected]){
                    if(markerMissingSince<0)markerMissingSince=now;
                    return now-markerMissingSince>=6000?pause("第 "+(selected+1)+" 个预设旗帜持续未匹配，请检查旗帜栏位置"):waitFor("等待第 "+(selected+1)+" 个预设旗帜显示清晰");
                }
                markerMissingSince=-1;confirmation.reset();
                int px=f.presetX[selected]>0?f.presetX[selected]:presetX[selected];
                int py=f.presetY[selected]>0?f.presetY[selected]:presetY[selected];
                return act(Kind.PRESET,px,py,Phase.SEND,"选择顶部第 "+(selected+1)+" 个预设");
            }
            if(f.header&&!f.rallyList){avoidLastRow(now);returnToList(now);return waitFor("集结已发车或进入详情，换下一队");}
            if(f.header&&(now-phaseSince>5000||secondBlockedList(f,now)&&now-f.ageMillis-phaseSince>=1500)){
                firstBlockedList=-1;avoidLastRow(now);phase=Phase.FIND;unknownSince=-1;
                return new Decision(Kind.WAIT,0,0,"未进入出征页，跳过刚才的集结",300);
            }
            return unrecognized(now,"等待出征页面");
        }
        if(phase==Phase.SEND){
            if(f.header){returnToList(now);avoidLastRow(now);return waitFor("集结状态已变化，继续下一队");}
            if(f.deploy&&!f.header&&!f.map){
                switch(confirmation.check(selected,f.activePreset,now-f.ageMillis)){
                    case WAIT:return new Decision(Kind.WAIT,0,0,PresetConfirmation.waiting(selected),300);
                    case STOP:return pause(PresetConfirmation.failed(selected));
                    case RETRY:
                        if(!f.savedPreset[selected]||f.presetX[selected]<=0||f.presetY[selected]<=0)
                            return unrecognized(now,PresetConfirmation.waiting(selected));
                        return act(Kind.PRESET,f.presetX[selected],f.presetY[selected],Phase.SEND,"重新选择第 "+(selected+1)+" 个编队");
                    case READY:break;
                }
                if(f.travelSeconds<=0){
                    long captured=now-f.ageMillis;
                    if(travelUnclearAt<0)travelUnclearAt=captured;
                    if(captured-travelUnclearAt>=350)return skipDeparture(now,"未读清本队行军时间");
                    return new Decision(Kind.WAIT,0,0,"复查本队行军时间",360);
                }
                latestDeployAt=rallyDeadline-Math.max(10_000L,f.travelSeconds*1000L+ARRIVAL_MARGIN_MS);
                if(now>latestDeployAt)return skipDeparture(now,"行军需 "+f.travelSeconds+" 秒，剩余时间不足");
                return act(Kind.DEPLOY,f.deployX,f.deployY,Phase.VERIFY,"提交第 "+(selected+1)+" 个预设出征");
            }
            return unrecognized(now,"等待出征按钮");
        }
        if(phase==Phase.VERIFY){
            if(now-f.ageMillis<=phaseSince)return awaitDispatch(now);
            if((f.header||f.map)&&!f.deploy){
                boolean nextList=canScanNextRally(now)&&f.header&&f.rallyList&&f.rallyCards
                        &&f.backX>0&&f.backY>0&&f.screenWidth>0&&lastJoinY>0
                        &&now-f.ageMillis-phaseSince>=300&&f.ageMillis<=1500;
                submitted++;nextPreset=(selected+1)%PresetOrder.COUNT;attemptedMask|=1<<selected;charged=false;unknownSince=-1;
                int presets=0;for(boolean active:enabled)if(active)presets++;
                singleDispatched=presets==1;singleObserved=false;bearMarch=null;
                if(f.header&&f.rallyList&&now-phaseSince<7000&&remaining>0&&choosePreset()>=0&&now-checkedAt<CAPACITY_MAX_AGE){
                    phase=Phase.FIND;phaseSince=now;
                    // Use only a different row of the newly rendered list. If
                    // the same + is still on screen it may be mid-refresh.
                    Row next=nextList?firstOpenRally(f,now):null;
                    if(next!=null&&Math.abs(next.y-lastJoinY)>Math.max(80,f.screenWidth/5))
                        return join(next,f,now);
                    return new Decision(Kind.WAIT,0,0,"第 "+(selected+1)+" 个预设已提交 · 留在列表继续下一队",nextReading(f,300));
                }
                returnToMap(now);
                return new Decision(Kind.WAIT,0,0,"已离开出征页 · 回地图复查空位",300);
            }
            if(now-phaseSince>7000&&(f.formation||f.deploy)){
                // Never repeat a deploy click while its outcome is ambiguous.
                nextPreset=(selected+1)%PresetOrder.COUNT;attemptedMask|=1<<selected;returnToList(now);avoidLastRow(now);
                return waitFor("未确认出征结果，保留一次空位占用，返回列表继续");
            }
            return awaitDispatch(now);
        }
        return waitFor("等待画面");
    }
    private static boolean validDialogButton(Frame f,int x,int y){
        return x>0&&y>0&&(f.screenWidth<=0||x<f.screenWidth)&&(f.screenHeight<=0||y<f.screenHeight);
    }
    private Decision beginDismissal(Frame f,long now,boolean leader){
        boolean late=f.rallyTooLate;
        int x=late?f.cancelX:f.dialogOkX,y=late?f.cancelY:f.dialogOkY;
        if((late&&f.troopOverflow)||!validDialogButton(f,x,y))return unrecognized(now,"等待确认提示内容和按钮");
        if(now-f.ageMillis<=phaseSince)return waitFor("等待本次操作后的新画面");
        leaderDialog=leader;
        if(!leader){
            if(charged){remaining++;charged=false;}
            if(selected>=0&&(phase==Phase.FORMATION||phase==Phase.SEND||phase==Phase.VERIFY)){
                nextPreset=selected;attemptedMask&=~(1<<selected);
            }
            if(late){avoidLastRow(now);rallyDeadline=-1;}
        }
        markerMissingSince=-1;dialogSince=now;dialogAttempts=1;
        String status=late?"来不及抵达，取消派兵":"士兵超出上限，关闭提示";
        return act(Kind.NAVIGATE,x,y,late?Phase.DISMISS_LATE:Phase.DISMISS_OVERFLOW,
                status+(leader?"后返回地图":"后返回列表重新加入"));
    }
    private Decision afterDismissal(Frame f,long now){
        boolean late=phase==Phase.DISMISS_LATE;
        long captured=now-f.ageMillis;
        if(captured<=phaseSince)return waitFor("等待关闭提示后的新画面");
        if(f.rallyTooLate||f.troopOverflow){
            if(f.rallyTooLate==f.troopOverflow||f.rallyTooLate!=late)return pause("提示内容已改变，请核对后继续");
            if(now-dialogSince>=8000)return pause("提示未关闭，请检查游戏响应");
            int x=late?f.cancelX:f.dialogOkX,y=late?f.cancelY:f.dialogOkY;
            if(captured-dialogSince>=3000&&dialogAttempts<2&&validDialogButton(f,x,y)){
                dialogAttempts++;return act(Kind.NAVIGATE,x,y,phase,late?"再次取消超时派兵":"再次关闭超编提示");
            }
            return waitFor(late?"等待取消派兵":"等待超编提示关闭");
        }
        if(!f.formation&&!f.deploy&&!f.header&&!f.map)
            return now-dialogSince>=8000?pause("未确认提示已关闭，请检查后继续"):waitFor("核对提示关闭后的页面");
        if(leaderDialog){
            specialMarch.reset();rallyPresetChosen=false;confirmation.reset();
            leaderDialog=false;nextSearchAt=now+8000;retryOnSight=false;returnToMap(now);
        }else if(f.map){phase=Phase.MAP;checkedAt=-1;remaining=0;resetEvidence();}
        else{
            if(late)avoidLastRow(now);
            returnToList(now);
        }
        return null;
    }
    // A fast follow-up screenshot is useful only when the next action still
    // requires an independent page/selection check on that new image.
    private static long settle(Kind kind,Phase destination){
        if(kind==Kind.PRESET)return 180;
        if(kind==Kind.JOIN)return 240;
        if(destination==Phase.DISMISS_LATE||destination==Phase.DISMISS_OVERFLOW)return 360;
        if(kind==Kind.DEPLOY)return 320;
        if(destination==Phase.ENTER_LIST||destination==Phase.RALLY_FORMATION||destination==Phase.RALLY_CARD)return 280;
        return 700;
    }
    void complete(boolean success,long now){
        Kind kind=pending;pending=null;if(!running||kind==null)return;
        if(!success||expired(now)){stop();return;}
        // Identify the chain by the phase that issued the click: in parallel mode
        // normal join clicks still need the follow-side countdown bookkeeping.
        if(rallyPhase()){
            if(afterAction==Phase.RALLY_CARD){openedAt=now;bearAt=-1;}
            if(kind==Kind.DEPLOY)specialMarch.submitted();
            if(kind==Kind.PRESET){rallyPresetChosen=true;confirmation.tapped(now);}
            if(afterAction!=null){phase=afterAction;phaseSince=now;unknownSince=-1;}
            waitUntil=now+settle(kind,phase);
            return;
        }
        if(kind==Kind.NAVIGATE&&afterAction==Phase.ENTER_LIST&&(lastNav==SHORTCUT||lastNav==ALLIANCE))entryAttempts++;
        if(kind==Kind.PRESET)confirmation.tapped(now);
        if(kind==Kind.DEPLOY){remaining=Math.max(0,remaining-1);charged=true;nextPreset=(selected+1)%PresetOrder.COUNT;attemptedMask|=1<<selected;}
        if(phase!=afterAction){phase=afterAction;phaseSince=now;unknownSince=-1;}
        waitUntil=now+settle(kind,phase);
    }
}
