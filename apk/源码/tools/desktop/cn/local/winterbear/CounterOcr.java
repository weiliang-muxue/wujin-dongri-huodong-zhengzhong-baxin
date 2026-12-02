package cn.local.winterbear;
import android.graphics.*;
/** Bundled ML Kit is unavailable here; the optional pixel counter is production code. */
final class CounterOcr implements Matcher.Numbers,AutoCloseable {
 private final MarchCounterVision counter;
 private int lastCapacity=-1;
 CounterOcr(){counter=null;}
 CounterOcr(FeedbackVision.Assets assets){counter=new MarchCounterVision(assets);}
 public int read(Bitmap b,Rect r){int[] pair=counter==null?null:counter.readPair(b,r);lastCapacity=pair==null?-1:pair[1];return pair==null?-1:pair[0];}
 public int capacity(){return lastCapacity;}
 public String text(Bitmap b,Rect r){int value=read(b,r);return value<0?"":MarchCount.format(value,lastCapacity);}
 public void close(){}
}
