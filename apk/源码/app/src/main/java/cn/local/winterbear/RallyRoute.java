package cn.local.winterbear;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Navigate by the world coordinate shown at map centre, independent of screen density
 * and map zoom. Learn the two drag axes from observed motion, never from a phone model. */
final class RallyRoute {
    private static final Pattern PAIR = Pattern.compile(
            "(?<![0-9])(?:X\\s*:?\\s*)?([0-9]{1,4})(?:\\s*[,，]\\s*(?:Y\\s*:?\\s*)?|\\s*Y\\s*:?\\s*)([0-9]{1,4})(?![0-9])",
            Pattern.CASE_INSENSITIVE);
    static final class Coord {
        final int x,y;
        Coord(int x,int y){this.x=x;this.y=y;}
        boolean same(Coord other){return other!=null && x==other.x && y==other.y;}
        @Override public String toString(){return x+","+y;}
    }
    static Coord parse(String s){
        if(s==null)return null;
        Matcher m=PAIR.matcher(s.replace('：',':'));
        Coord result=null;
        while(m.find()){
            if((m.start()>0 && ",，".indexOf(s.charAt(m.start()-1))>=0)
                    ||(m.end()<s.length() && ",，".indexOf(s.charAt(m.end()))>=0))return null;
            Coord pair=new Coord(Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)));
            if(result!=null&&!pair.same(result))return null;
            result=pair;
        }
        return result;
    }

    enum Action { READ, PAN, OPEN, FAILED }
    private Coord previous,from;
    private long sample=-1;
    private int moves,stalls,dx,dy;
    private double ax,ay,bx,by;
    private boolean horizontal,vertical;
    void reset(){
        previous=from=null;sample=-1;moves=stalls=dx=dy=0;
        horizontal=vertical=false;
    }
    int dx(){return dx;}
    int dy(){return dy;}
    void moved(){moves++;from=previous;previous=null;}

    Action next(Coord here,Coord goal,int width,long capturedAt) {
        if(here==null||goal==null||width<320){previous=null;return Action.READ;}
        if(!here.same(previous)||capturedAt-sample>4500||capturedAt<sample){
            previous=here;sample=capturedAt;
            return Action.READ;
        }
        if(capturedAt-sample<300)return Action.READ;
        if(here.same(goal))return Action.OPEN;
        if(moves>=18)return Action.FAILED;
        if(from!=null){
            int mx=here.x-from.x,my=here.y-from.y;
            from=null;
            if(Math.hypot(mx,my)>60)return Action.FAILED; // interrupted by external navigation
            if(mx==0&&my==0){
                if(++stalls>=2)return Action.FAILED;
            }else{
                stalls=0;
                if(!horizontal){
                    ax=mx/(double)dx;ay=my/(double)dx;horizontal=true;
                }else if(!vertical){
                    bx=mx/(double)dy;by=my/(double)dy;vertical=true;
                }
            }
        }
        if(!horizontal){dx=(int)Math.round(width*(stalls==0?.34:.40));dy=0;}
        else if(!vertical){dy=(int)Math.round(width*(stalls==0?.36:.45));dx=0;}
        else{
            double det=ax*by-ay*bx;
            if(Math.abs(det)<.35*Math.hypot(ax,ay)*Math.hypot(bx,by))return Action.FAILED;
            int x=goal.x-here.x,y=goal.y-here.y;
            double u=(by*x-bx*y)/det,v=(ax*y-ay*x)/det;
            double distance=Math.hypot(u,v);
            if(!Double.isFinite(distance)||distance<1)return Action.FAILED;
            double factor=Math.min(width*.40/distance,stalls==0?.90:1.15);
            factor=Math.max(factor,width*.035/distance);
            dx=(int)Math.round(u*factor);dy=(int)Math.round(v*factor);
        }
        return Action.PAN;
    }
}
