package cn.local.winterbear;

import android.graphics.Bitmap;
import java.util.Arrays;
import java.util.function.IntUnaryOperator;

/** The selected flag has a gold tile on both sides of its white symbol. */
final class PresetHighlight {
    final int slot, x, y;
    private PresetHighlight(int slot, int x, int y) { this.slot=slot; this.x=x; this.y=y; }
    static final PresetHighlight NONE=new PresetHighlight(-1,0,0);

    // The selected tile can hide one of the opening flag templates.
    static boolean hasLeadingPair(java.util.function.IntPredicate visible) {
        boolean first=visible.test(0), second=visible.test(1);
        return (first && second) || ((first || second) && visible.test(2));
    }

    static PresetHighlight read(Bitmap image, boolean[] visible, IntUnaryOperator x, IntUnaryOperator y) {
        double[] pitches=new double[visible.length];
        int[] centers=new int[visible.length];
        int count=0, intervals=0, previous=-1;
        for(int i=0;i<visible.length;i++) {
            if(!visible[i]) continue;
            if(previous>=0) pitches[intervals++]=(x.applyAsInt(i)-x.applyAsInt(previous))/(double)(i-previous);
            centers[count++]=y.applyAsInt(i);
            previous=i;
        }
        if(intervals==0) return NONE;
        Arrays.sort(pitches,0,intervals);
        Arrays.sort(centers,0,count);
        double pitch=pitches[intervals/2];
        if(pitch<=0 || pitches[0]<pitch*.85 || pitches[intervals-1]>pitch*1.15
                || centers[count-1]-centers[0]>pitch*.18) return NONE;
        PresetHighlight found=NONE;
        for(int i=0;i<visible.length;i++) {
            int cx=visible[i]?x.applyAsInt(i):(int)Math.round(x.applyAsInt(previous)+(i-previous)*pitch);
            int cy=visible[i]?y.applyAsInt(i):centers[count/2];
            if(!selectedTile(image,cx,cy,pitch)) continue;
            if(found!=NONE) return NONE;
            found=new PresetHighlight(i,cx,cy);
        }
        return found;
    }

    private static boolean selectedTile(Bitmap image,int x,int y,double pitch) {
        int radius=(int)Math.ceil(.35*pitch), halfHeight=(int)Math.ceil(.14*pitch);
        int w=radius*2+1,h=halfHeight*2+1;
        if(radius<3 || halfHeight<1 || x-radius<0 || x+radius>=image.getWidth()
                || y-halfHeight<0 || y+halfHeight>=image.getHeight()) return false;
        int[] pixels=new int[w*h];
        image.getPixels(pixels,0,w,x-radius,y-halfHeight,w,h);
        int left=0,right=0,sideSamples=0,white=0,middleSamples=0;
        for(int dy=0;dy<h;dy+=2) for(int dx=0;dx<w;dx++) {
            int rgb=pixels[dy*w+dx],r=(rgb>>16)&255,g=(rgb>>8)&255,b=rgb&255;
            double offset=(dx-radius)/pitch;
            if(Math.abs(offset)>=.23) {
                if(offset<0) sideSamples++;
                if(r>=165 && g>=110 && r-b>55 && g-b>25 && r>=g*.97) {
                    if(offset<0) left++; else right++;
                }
            } else if(Math.abs(offset)<.16) {
                middleSamples++;
                if(Math.min(r,Math.min(g,b))>=190 && Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<55) white++;
            }
        }
        return left>sideSamples*.39 && right>sideSamples*.39 && white>middleSamples*.12;
    }
}
