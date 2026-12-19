package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import java.util.ArrayList;
import java.util.List;

/** Reads a complete white x/N (N=1..6) in an anchored crop, without reading scenery behind it. */
final class MarchCounterVision {
    private final CountdownDigits digits;
    MarchCounterVision(FeedbackVision.Assets assets){digits=HuntGlyphs.load(assets,"march_digits");}

    /** Numerator only, kept for existing callers and replays. */
    int read(Bitmap image,Rect region){
        int pair=readPacked(image,region);
        return pair<0?-1:pair/10;
    }
    /** {used, capacity} of one complete x/N counter, or null when unclear. */
    int[] readPair(Bitmap image,Rect region){
        int pair=readPacked(image,region);
        return pair<0?null:new int[]{pair/10,pair%10};
    }
    private int readPacked(Bitmap image,Rect region){
        if(region.left<0||region.top<0||region.right>image.getWidth()||region.bottom>image.getHeight()
                ||region.width()<12||region.height()<12)return -1;
        // Normalize small crops before binarizing. Thresholding a 15 px digit
        // first loses its antialiased strokes on lower resolution displays.
        Bitmap crop=Bitmap.createBitmap(image,region.left,region.top,region.width(),region.height());
        int h=Math.max(96,crop.getHeight()),w=Math.round(crop.getWidth()*h/(float)crop.getHeight());
        Bitmap normalized=Bitmap.createScaledBitmap(crop,w,h,true);int[] pixels=new int[w*h];
        try{normalized.getPixels(pixels,0,w,0,0,w,h);}
        finally{if(normalized!=image)normalized.recycle();if(crop!=normalized&&crop!=image)crop.recycle();}
        // Reuse the pixel array for the neutral-white intensity and allocate
        // the flood-fill workspace once per crop, including contrast recovery.
        for(int i=0;i<pixels.length;i++){
            int r=Color.red(pixels[i]),g=Color.green(pixels[i]),b=Color.blue(pixels[i]);
            int min=Math.min(r,Math.min(g,b));
            pixels[i]=Math.max(r,Math.max(g,b))-min<55?min:0;
        }
        boolean[] ink=new boolean[pixels.length],seen=new boolean[pixels.length];
        int[] queue=new int[pixels.length];
        int value=-1,agreement=0;
        for(int threshold:new int[]{170,190,210}){
            int candidate=read(pixels,w,h,threshold,ink,seen,queue);
            if(candidate<0)continue;
            if(value>=0&&value!=candidate)return -1;
            value=candidate;agreement++;
        }
        // Compression can erase the thin slash at both brighter thresholds.
        // A single reading is insufficient. Recheck both digits and the slash.
        if(agreement<2){
            for(int threshold:new int[]{160,150,140}){
                int candidate=read(pixels,w,h,threshold,ink,seen,queue);
                if(candidate<0)continue;
                if(value>=0&&value!=candidate)return -1;
                value=candidate;agreement++;
            }
        }
        if(agreement>=2)return value;
        // A translucent heading over moving snow can leave just one clear
        // threshold. Re-read the whole x/N, including the diagonal slash.
        if(agreement==1||region.height()<48){
            int narrow=-1;
            for(int threshold:new int[]{165,155,145}){
                int candidate=read(pixels,w,h,threshold,ink,seen,queue);
                if(candidate<0)continue;
                if(value>=0&&value!=candidate)return -1;
                value=candidate;agreement++;narrow=threshold;
            }
            if(agreement>=2)return value;
            // When the original strokes are very small, just a few levels
            // preserve the slash. Require the same whole fraction three times.
            if(agreement==1&&narrow>=0&&region.height()<48){
                for(int delta:new int[]{-2,-1,1,2}){
                    int candidate=read(pixels,w,h,narrow+delta,ink,seen,queue);
                    if(candidate<0)continue;
                    if(value!=candidate)return -1;
                    agreement++;
                }
                if(agreement>=3)return value;
            }
        }
        // Dimmer pixels may only veto a departure. Never derive a spare
        // slot from these readings, even when they happen to agree.
        for(int threshold=135;threshold>=120;threshold-=3){
            int candidate=read(pixels,w,h,threshold,ink,seen,queue);
            if(candidate<0)continue;
            if(candidate/10!=candidate%10||(value>=0&&candidate!=value))return -1;
            value=candidate;agreement++;
        }
        return agreement>=3?value:-1;
    }

    private int read(int[] intensity,int w,int h,int threshold,boolean[] ink,boolean[] seen,int[] queue){
        java.util.Arrays.fill(seen,false);
        for(int i=0;i<ink.length;i++)ink[i]=intensity[i]>=threshold;
        List<CountdownDigits.Glyph> parts=new ArrayList<>();
        for(int start=0;start<ink.length;start++)if(ink[start]&&!seen[start]){
            int l=w,r=0,t=h,b=0,head=0,tail=0;queue[tail++]=start;seen[start]=true;
            while(head<tail){int p=queue[head++],x=p%w,y=p/w;l=Math.min(l,x);r=Math.max(r,x+1);t=Math.min(t,y);b=Math.max(b,y+1);
                for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                    int xx=x+dx,yy=y+dy;if(xx<0||yy<0||xx>=w||yy>=h)continue;
                    int next=yy*w+xx;if(ink[next]&&!seen[next]){seen[next]=true;queue[tail++]=next;}
                }
            }
            if(b-t>=Math.max(7,h*.20)&&r-l>=2)parts.add(new CountdownDigits.Glyph(l,r,t,b));
        }
        parts.sort(java.util.Comparator.comparingInt(g->g.left));
        int answer=-1,matches=0;
        for(int i=0;i+2<parts.size();i++){
            CountdownDigits.Glyph a=parts.get(i),slash=parts.get(i+1),b=parts.get(i+2);
            int height=Math.max(a.height(),b.height());
            if(Math.abs(a.height()-b.height())>height*.22||Math.abs(a.top-b.top)>height*.18
                    ||Math.abs(a.bottom-b.bottom)>height*.18||slash.height()<height*.75||slash.height()>height*1.25
                    ||Math.abs((slash.top+slash.bottom)-(a.top+a.bottom))>height*.30
                    ||slash.left<a.right||b.left<slash.right||slash.left-a.right>height*.35||b.left-slash.right>height*.35
                    ||!slash(slash,ink,w))continue;
            int numerator=digits.digit(digits.normalize(a,ink,w)),denominator=digits.digit(digits.normalize(b,ink,w));
            // The denominator is the account's ordinary queue capacity (e.g. 2/5).
            if(!MarchCount.valid(numerator,denominator))continue;
            // An adjacent digit on the same baseline makes e.g. 13/6 invalid.
            boolean extra=false;
            for(int j=0;j<parts.size();j++)if(j<i||j>i+2){CountdownDigits.Glyph g=parts.get(j);
                if(Math.abs(g.top-a.top)<height*.2&&Math.abs(g.bottom-a.bottom)<height*.2
                        &&((g.right<=a.left&&a.left-g.right<height*.4)||(g.left>=b.right&&g.left-b.right<height*.4)))extra=true;
            }
            if(extra)continue;
            answer=numerator*10+denominator;matches++;
        }
        return matches==1?answer:-1;
    }

    private static boolean slash(CountdownDigits.Glyph g,boolean[] ink,int w){
        if(g.width()<g.height()*.15||g.width()>g.height()*.65)return false;
        double top=0,bottom=0;int nt=0,nb=0;
        for(int y=g.top;y<g.bottom;y++)for(int x=g.left;x<g.right;x++)if(ink[y*w+x]){
            if(y<g.top+g.height()/3){top+=x;nt++;}
            if(y>=g.bottom-g.height()/3){bottom+=x;nb++;}
        }
        return nt>0&&nb>0&&top/nt-bottom/nb>=g.width()*.35;
    }
}
