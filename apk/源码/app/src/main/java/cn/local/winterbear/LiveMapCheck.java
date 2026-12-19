package cn.local.winterbear;

/** Confirms two fresh real screenshots from the same foreground app and dimensions. */
final class LiveMapCheck {
    /** Opening a saved game may take time. Do not inspect the launcher or a different app. */
    static final class Launch {
        enum Step { WAIT, READ, CANCEL }
        private final String target;
        private final long until;
        private boolean entered;

        Launch(String target,long now){
            this.target=target;
            until=now+60_000;
        }

        Step next(String bound,String foreground,boolean interactive,long now){
            if(!interactive||now>=until||target==null||target.isEmpty()||!target.equals(bound))return Step.CANCEL;
            if(!target.equals(foreground))return entered?Step.CANCEL:Step.WAIT;
            entered=true;
            return Step.READ;
        }
    }

    private String app="";
    private int width,height,used=-1,capacity=-1;
    private long at;
    static boolean eligible(String foreground, String own) {
        return foreground != null && !foreground.isEmpty() && !foreground.equals(own)
                && !foreground.equals("android") && !foreground.startsWith("com.android.");
    }

    static boolean crossClient(String bound, String foreground) {
        return !bound.isEmpty() && !bound.equals(foreground);
    }
    boolean accept(String foreground,int w,int h,boolean map,int count,long capturedAt,long now){
        return accept(foreground,w,h,map,count,false,capturedAt,now);
    }
    boolean accept(String foreground,int w,int h,boolean map,int count,boolean hidden,long capturedAt,long now){
        return accept(foreground,w,h,map,count,MarchCount.DEFAULT_CAPACITY,hidden,capturedAt,now);
    }
    boolean accept(String foreground,int w,int h,boolean map,int count,int limit,boolean hidden,long capturedAt,long now){
        hidden=hidden&&!MarchCount.valid(count);
        if(hidden){count=-2;limit=-1;}
        if(foreground==null||foreground.isEmpty()||w<=0||h<=0||!map||(!hidden&&!MarchCount.valid(count,limit))||!BearFlow.Frame.fresh(now-capturedAt)){reset();return false;}
        boolean same=foreground.equals(app)&&w==width&&h==height&&count==used&&limit==capacity;
        if(same&&capturedAt-at>=500&&capturedAt-at<=6000){return true;}
        if(!same||capturedAt-at>6000){app=foreground;width=w;height=h;used=count;capacity=limit;at=capturedAt;}
        return false;
    }
    void reset(){app="";used=-1;capacity=-1;at=0;}
}
