package cn.local.winterbear;

import java.util.ArrayList;
import java.util.List;

/** Shared observation and decision types. Runtime logic lives in MarchFlow. */
public final class BearFlow {
    public static final int SLOTS = PresetOrder.COUNT;
    public enum Kind { WAIT, JOIN, PRESET, DEPLOY, SCROLL, PAUSE, NAVIGATE, BACK }
    public static final class Row {
        public final int order, x, y;
        public final boolean available;
        public final int secondsLeft;
        public Row(int order,int x,int y) {this(order,x,y,true);}
        public Row(int order,int x,int y,boolean available) {this(order,x,y,available,-1);}
        public Row(int order,int x,int y,boolean available,int secondsLeft) {this.order=order;this.x=x;this.y=y;this.available=available;this.secondsLeft=secondsLeft;}
    }
    public static final class Frame {
        public boolean header, deploy, rallyBanner;
        public boolean map, formation, autoJoin, navigationBack;
        public boolean marchHidden, rallyList, rallyCards, troopOverflow, worldMapChrome;
        public SpecialMarchState.Visibility specialMarch=SpecialMarchState.Visibility.UNKNOWN;
        public int dialogOkX,dialogOkY;
        public boolean rallyTooLate;
        public int cancelX,cancelY;
        public boolean queueClockSample;
        public HuntMarches.Row[] queueRows;
        public long ageMillis;
        static boolean fresh(long age){return age>=0 && age<=4000;}
        public int marchUsed=-1,activePreset=-1;
        /** Ordinary march capacity read from the same x/N counter (2/5 → 5). */
        public int marchCapacity=MarchCount.DEFAULT_CAPACITY;
        public int bearX,bearY,bearSize;
        public boolean bearAmbiguous, mapBearProbe, trapByLabel;
        public int screenWidth,screenHeight;
        public boolean trapCard, rallySwitchPending;
        public int rallyButtonX,rallyButtonY,rallyStartX,rallyStartY;
        public int shortcutX,shortcutY,allianceX,allianceY,warX,warY,rallyX,rallyY,worldX,worldY,backX,backY;
        public final boolean[] savedPreset=new boolean[SLOTS];
        public final int[] presetX=new int[SLOTS],presetY=new int[SLOTS];
        public int deployX, deployY;
        public int travelSeconds=-1;
        public final List<Row> rows = new ArrayList<>();
    }
    public static final class Decision {
        public final Kind kind;
        public final int x,y;
        public final String message;
        final long retryMillis;
        Decision(Kind kind,int x,int y,String message){this(kind,x,y,message,800);}
        Decision(Kind kind,int x,int y,String message,long retryMillis){
            this.kind=kind;this.x=x;this.y=y;this.message=message;this.retryMillis=retryMillis;
        }
    }
}
