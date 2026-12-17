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
        for(Line l:lines){
            // A map marker or a chat invitation behind a different monster is
            // not a card title. The active event displays 等级1 变异巨熊.
            if(l.text.equals("狩猎陷阱")||l.text.equals("捕熊陷阱")||l.text.equals("狩猎巨熊")
                    ||l.text.matches("(等级[0-9]{1,2})?变异巨熊")){
                if(title!=null)return;
                title=l;
            }
            if(l.text.equals("集结")||l.text.equals("发起集结")||l.text.equals("集结攻击")){
                if(button!=null)return;
                button=l;
            }
        }
        if(title==null||button==null||button.y<=title.y)return;
        if(f.screenWidth>0){
            double dy=(button.y-title.y)/(double)f.screenWidth;
            double dx=(button.x-title.x)/(double)f.screenWidth;
            if(dy<.12||dy>.55||Math.abs(dx)>.30)return;
            if(title.text.endsWith("变异巨熊")&&(dx<.03||dy>.41))return;
        }
        f.trapCard=true;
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
