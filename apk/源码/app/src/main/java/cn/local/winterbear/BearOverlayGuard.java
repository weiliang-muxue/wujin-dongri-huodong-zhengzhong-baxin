package cn.local.winterbear;

import cn.local.bullseye.FloatingGuard;
import cn.local.bullseye.FloatingGuard.Box;
import java.util.ArrayList;
import java.util.List;

/** Critical bear cues and gesture paths in screen pixels, independent of Android Views. */
final class BearOverlayGuard {
    // Keep the existing size when it fits. Wider phones need a shorter panel, not
    // a different placement rule or repeated hide/show around every screenshot.
    static float panelScale(int w,int h,float density){
        float scale=Math.min(density,w/360f);
        int lane=(int)Math.floor(h*.91f)-(int)Math.ceil(h*.721f);
        while(panelHeight(scale)+2*Math.round(8*scale)>lane-2&&scale>.1f)scale-=.01f;
        return scale;
    }
    static int panelHeight(float scale){
        return 2*Math.round(6*scale)+Math.round(40*scale)+Math.round(32*scale)+Math.round(48*scale)+Math.round(2*scale);
    }
    static List<Box> areas(int w,int h){
        return areas(w,h,false);
    }
    static boolean choosingTeam(MarchFlow.Phase phase){
        return phase==MarchFlow.Phase.FORMATION||phase==MarchFlow.Phase.SEND||
                phase==MarchFlow.Phase.RALLY_FORMATION;
    }
    // Placement hint only. Keep the panel still on a lower strip once two
    // leading flags agree. Never use a previous flag as a tap coordinate.
    static boolean fitsAboveFlags(int width,int firstY,int secondY){
        return width>0&&Math.min(firstY,secondY)>=width*.385f&&Math.abs(firstY-secondY)<=width*.018f;
    }
    static List<Box> areas(int w,int h,boolean choosingTeam){
        List<Box> a=new ArrayList<>();
        a.add(FloatingGuard.normalized(w,h,0,0,.38f,.29f)); // back and page title
        // At 1080 wide the standalone client puts flags at y=295 while
        // the mini program puts them at y=425. Protect the entire gold
        // border, including the screenshot mask halo, before selecting.
        int flagTop=choosingTeam?(int)Math.floor(w*.20f):(int)Math.ceil(w*.33f);
        a.add(new Box(0,flagTop,w,(int)Math.ceil(h*.29f)));
        a.add(FloatingGuard.normalized(w,h,0,.18f,.37f,.91f)); // march and bear targets
        // No list or map action can be sent during team selection. Leave room
        // for the expanded panel over the portraits, above all dialog actions.
        if(choosingTeam){
            a.add(FloatingGuard.normalized(w,h,0,.455f,1,1));
            return a;
        }
        // Share the width-scaled top control lane with the hunt modes. A fixed
        // fraction of height truncates that lane on shorter Huawei displays.
        a.add(new Box((int)Math.floor(w*.80f),Math.max((int)Math.floor(h*.15f),(int)Math.ceil(w*.33f)),w,(int)Math.ceil(h*.91f))); // red entry and green +
        a.add(FloatingGuard.normalized(w,h,0,.455f,1,.695f)); // overflow text and confirmation
        a.add(FloatingGuard.normalized(w,h,0,.91f,1,1)); // deploy, world and alliance
        a.add(FloatingGuard.normalized(w,h,.28f,.83f,.405f,.905f)); // map search anchor
        a.add(FloatingGuard.normalized(w,h,.49f,.36f,.51f,.721f)); // list swipe
        return a;
    }
    static boolean current(long captured,long revision,boolean dragging){return FloatingGuard.current(captured,revision,dragging);}
    static float[] nextPagePath(int width,int height,Box overlay,int gap){
        float from=height*.78f,to=height*.36f;
        for(float column:new float[]{.5f,.68f,.32f,.18f}){
            float x=width*column;
            if(inputClear(overlay,x,from,x,to,gap))return new float[]{x,from,x,to};
        }
        return null;
    }
    static boolean inputClear(Box overlay,float x1,float y1,float x2,float y2,int gap){
        if(overlay==null)return false;
        Box path=new Box((int)Math.floor(Math.min(x1,x2)),(int)Math.floor(Math.min(y1,y2)),
                (int)Math.ceil(Math.max(x1,x2))+1,(int)Math.ceil(Math.max(y1,y2))+1);
        return !overlay.padded(gap).overlaps(path);
    }
}
