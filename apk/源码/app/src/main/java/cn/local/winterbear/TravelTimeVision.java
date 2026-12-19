package cn.local.winterbear;

import android.graphics.Bitmap;

/** One small crop above the detected deploy label. No blocking OCR or cached time. */
final class TravelTimeVision {
    // Very bright thresholds erase the curves of compressed 3s and 4s.
    private static final int[] THRESHOLDS={160,170,150,180,140,130};
    private final CountdownDigits digits;
    TravelTimeVision(FeedbackVision.Assets assets){digits=HuntGlyphs.load(assets,"march_digits");}

    int read(Bitmap image,int deployX,int deployY){
        int unit=image.getWidth();
        int left=deployX-Math.round(unit*.15f),top=deployY-Math.round(unit*.13f);
        int w=Math.round(unit*.26f),h=Math.round(unit*.092f);
        if(left<0||top<0||left+w>unit||top+h>image.getHeight()||w<64||h<20)return -1;
        Bitmap crop=Bitmap.createBitmap(image,left,top,w,h);
        try{
            // Slight vertical oversampling keeps the two dots separate even
            // on small compressed video. Never override conflicting reads.
            int value=scaled(crop,226,Math.round(h*226f/w));
            if(value==-1)value=scaled(crop,338,123);
            if(value==-1)value=scaled(crop,316,Math.round(h*316f/w));
            return value>0?value:-1;
        }finally{if(crop!=image)crop.recycle();}
    }
    private int scaled(Bitmap crop,int width,int height){
        Bitmap strip=Bitmap.createScaledBitmap(crop,width,height,true);
        int[] pixels=new int[width*height];
        try{strip.getPixels(pixels,0,width,0,0,width,height);}
        finally{if(strip!=crop)strip.recycle();}
        return readStrip(pixels,width,height);
    }
    private int readStrip(int[] pixels,int w,int h){
        int unit=Math.round(w/.26f);
        int l=w,r=-1,t=h,b=-1,count=0;
        for(int y=0;y<h;y++)for(int x=0;x<w/2;x++){
            int p=pixels[y*w+x],red=(p>>16)&255,green=(p>>8)&255,blue=p&255;
            if(red<170||green<70||red-green<12||red-blue<60)continue;
            count++;l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);
        }
        int diameter=r-l+1,height=b-t+1;
        if(diameter<.022*unit||diameter>.058*unit||height<.67*diameter||height>1.4*diameter
                ||count<diameter*height*.15||t==0||b==h-1)return -1;
        int start=r+Math.max(1,diameter/10),end=Math.min(w,start+diameter*5);
        for(int y=t;y<=b;y++)for(int x=start;x<end;x++){
            int p=pixels[y*w+x];
            pixels[y*w+x]=(77*((p>>16)&255)+150*((p>>8)&255)+29*(p&255))>>8;
        }
        int value=-1,agree=0;
        boolean[] mask=new boolean[pixels.length];
        int[] columns=new int[w];
        for(int threshold:THRESHOLDS){
            int candidate=readAt(pixels,mask,columns,w,start,end,t,b+1,threshold);
            if(candidate<0)continue;
            if(value>=0&&candidate!=value)return -2;
            value=candidate;agree++;
        }
        return agree>=2&&value>0?value:-1;
    }
    private int readAt(int[] p,boolean[] mask,int[] columns,int w,int left,int right,int top,int bottom,int threshold){
        int height=bottom-top;
        java.util.Arrays.fill(columns,0);
        for(int y=top;y<bottom;y++)for(int x=left;x<right;x++){
            int i=y*w+x;
            mask[i]=p[i]>=threshold;
            if(mask[i])columns[x]++;
        }
        int minimum=Math.max(2,Math.round(height*.12f)),n=0;
        CountdownDigits.Glyph[] groups=new CountdownDigits.Glyph[6];
        for(int x=left;x<right;){
            if(columns[x]<minimum){x++;continue;}
            int l=x;
            while(x<right&&columns[x]>=minimum)x++;
            int t=bottom,b=top;
            for(int y=top;y<bottom;y++)for(int j=l;j<x;j++)if(mask[y*w+j]){t=Math.min(t,y);b=Math.max(b,y+1);}
            if(b-t<height*.35||x-l<(b-t)*.21)continue;
            // At larger font weights a colon can be wide enough to resemble
            // a narrow 1. A real digit has no completely blank middle rows.
            if((n==2||n==4)&&b-t<height*.52&&x-l<=height*.20
                    &&splitDots(mask,w,l,x,t,b))continue;
            if(n==6||x-l>(b-t)*1.13||b-t>height*.78||t==top||b==bottom)return -1;
            groups[n++]=new CountdownDigits.Glyph(l,x,t,b);
        }
        if(n!=6)return -1;
        // Video compression may erase one dot. Both separators and all six
        // aligned digits must be present in each independent reading.
        if(colon(p,w,groups[1],groups[2])+colon(p,w,groups[3],groups[4])<3)return -1;
        int[] numbers=new int[6];
        for(int i=0;i<6;i++){
            CountdownDigits.Glyph g=groups[i];
            if(Math.abs(g.top-groups[0].top)>height*.13||Math.abs(g.bottom-groups[0].bottom)>height*.13)return -1;
            numbers[i]=digits.digit(digits.normalize(g,mask,w));
            if(numbers[i]<0)return -1;
        }
        return CountdownDigits.seconds(numbers);
    }
    private static boolean splitDots(boolean[] mask,int w,int left,int right,int top,int bottom){
        int gap=0;
        for(int y=top+(bottom-top)/4;y<bottom-(bottom-top)/4;y++){
            boolean ink=false;
            for(int x=left;x<right;x++)if(mask[y*w+x]){ink=true;break;}
            gap=ink?0:gap+1;
            if(gap>=Math.max(2,(bottom-top)/6))return true;
        }
        return false;
    }
    private static int colon(int[] p,int w,CountdownDigits.Glyph a,CountdownDigits.Glyph b){
        int gap=b.left-a.right,h=a.height();
        if(gap<2||gap>h*1.3)return 0;
        int dots=0;
        for(int x=a.right;x<b.left;x++){
            int upper=0,lower=0,mid=255;
            for(int y=0;y<h;y++){
                int light=p[(a.top+y)*w+x];
                if(y<h*.48)upper=Math.max(upper,light);
                else if(y>=h*.69)lower=Math.max(lower,light);
                else mid=Math.min(mid,light);
            }
            if(upper>=110&&lower>=110&&Math.min(upper,lower)-mid>=8)return 2;
            if(lower>=120&&lower-mid>37)dots=1;
        }
        return dots;
    }
}
