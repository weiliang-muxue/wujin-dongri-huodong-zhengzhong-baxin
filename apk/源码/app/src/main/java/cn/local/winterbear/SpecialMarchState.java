package cn.local.winterbear;

/** The separate special march never consumes or releases an ordinary x/N slot. */
final class SpecialMarchState {
    enum Visibility { UNKNOWN, PRESENT, ABSENT }
    /** Diagnostic for a submitted team missing from clear maps. Only leader-only runs pause. */
    static final int UNSEEN_FRAMES=8;
    static final long UNSEEN_MILLIS=30_000;
    private boolean occupied,submitted,seen,known;
    private long absenceAt=-1,lastAt=-1,unseenSince=-1;
    private int unseenFrames;
    void reset(){occupied=submitted=seen=known=false;absenceAt=lastAt=unseenSince=-1;unseenFrames=0;}
    void submitted(){occupied=submitted=true;known=true;seen=false;absenceAt=-1;unseenSince=-1;unseenFrames=0;}
    void observe(Visibility visibility,long capturedAt){
        if(capturedAt<=lastAt)return;
        lastAt=capturedAt;
        if(visibility==Visibility.UNKNOWN){uncertain();return;}
        if(visibility==Visibility.PRESENT){occupied=known=seen=true;absenceAt=-1;unseenSince=-1;unseenFrames=0;return;}
        if(!occupied){known=true;return;}
        // A screenshot before the game displays the new special march is not a return.
        if(submitted&&!seen){
            absenceAt=-1;
            if(unseenSince<0)unseenSince=capturedAt;
            unseenFrames++;
            return;
        }
        if(absenceAt<0||capturedAt-absenceAt>6000){absenceAt=capturedAt;return;}
        if(capturedAt-absenceAt>=500){occupied=submitted=seen=false;known=true;absenceAt=-1;}
    }
    boolean available(){return known&&!occupied;}
    boolean occupied(){return occupied;}
    boolean confirmingReturn(){return absenceAt>=0;}
    void uncertain(){
        absenceAt=-1;
        // Neither an unknown screenshot nor a gap caused by expired recognition
        // proves the submitted march stayed absent. Restart the clear-frame
        // diagnostic window without releasing its reserved team.
        unseenSince=-1;unseenFrames=0;
    }
    /**
     * Submitted, but many clear map frames over a long span never showed the
     * special bar: either the deploy did not happen or the bar is not recognised.
     * Waiting forever would silently stop proactive rallies.
     */
    boolean neverAppeared(){
        return submitted&&!seen&&unseenFrames>=UNSEEN_FRAMES&&lastAt-unseenSince>=UNSEEN_MILLIS;
    }
}
