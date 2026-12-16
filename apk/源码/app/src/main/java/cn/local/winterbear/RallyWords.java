package cn.local.winterbear;

import java.util.List;

/** Read only the game controls for the current step. No saved target/button crops. */
final class RallyWords {
    static final class Line {
        final String text;
        final int x,y;
        Line(String text,int x,int y){
            this.text=text.replaceAll("\\s+","");
            this.x=x;this.y=y;
        }
    }

    static void card(List<Line> lines, BearFlow.Frame f) {
        Line title=null,button=null;
        RallyRoute.Coord coord=null;
        for(Line l:lines){
            if(l.text.contains("狩猎陷阱")||l.text.contains("捕熊陷阱")||l.text.contains("狩猎巨熊")){
                if(title==null||title.y>l.y)title=l;
            }
            if(l.text.equals("集结")||l.text.equals("发起集结")||l.text.equals("集结攻击")){
                if(button!=null)return;
                button=l;
            }
            // Ignore unrelated troop counts with thousands separators.
            if(!l.text.matches(".*[（(Xx坐标].*")&&!l.text.matches("[0-9]{1,4}[,，][0-9]{1,4}"))continue;
            RallyRoute.Coord pair=RallyRoute.parse(l.text);
            if(pair!=null){
                if(coord!=null&&!pair.same(coord))return;
                coord=pair;
            }else if(l.text.matches(".*[0-9][,，][0-9].*"))return;
        }
        if(title==null||button==null||button.y<=title.y)return;
        f.trapCard=true;
        if(coord!=null)f.rallyTargetText=coord.toString();
        f.rallyButtonX=button.x;f.rallyButtonY=button.y;
    }

    static void dialog(List<Line> lines, BearFlow.Frame f) {
        Line title=null,button=null;
        for(Line l:lines){
            if(!l.text.equals("发起集结"))continue;
            if(title==null)title=l;
            else if(button==null)button=l;
            else return;
        }
        if(button==null)return;
        if(title.y>button.y){Line tmp=title;title=button;button=tmp;}
        if(button.y-title.y<f.screenWidth*.25||Math.abs(button.x-title.x)>f.screenWidth*.23)return;
        f.rallyStartX=button.x;f.rallyStartY=button.y;
    }
}
