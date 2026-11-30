package cn.local.winterbear;

/** Both dispatch loops require a fresh observation after the preset tap. */
final class PresetConfirmation {
    enum Result { READY, WAIT, RETRY, STOP }
    private int taps;
    private long lastTap;
    void reset(){taps=0;lastTap=-1;}
    void tapped(long now){taps++;lastTap=now;}
    Result check(int wanted,int visible,long capturedAt){
        if(taps==0 || capturedAt<=lastTap) return Result.WAIT;
        if(visible==wanted && wanted>=0) return Result.READY;
        long elapsed=capturedAt-lastTap;
        if(taps<2 && elapsed>=1600) return Result.RETRY;
        return taps>=2 && elapsed>=3500 ? Result.STOP : Result.WAIT;
    }
    static String waiting(int selected){return "确认第 "+(selected+1)+" 个编队已选中";}
    static String failed(int selected){return "未确认第 "+(selected+1)+" 个编队已选中，请检查旗帜栏";}
}
