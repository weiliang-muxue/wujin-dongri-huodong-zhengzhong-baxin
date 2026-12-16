package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.Rect;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Local reads. The Chinese reader is only loaded for the active rally's two dialogs. */
final class CounterOcr implements AutoCloseable,Matcher.Numbers {
    private final TextRecognizer reader=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
    private final MarchCounterVision counter;
    private TextRecognizer chinese;
    /** Capacity of the last complete read(); -1 when that read was unclear. */
    private int lastCapacity=-1;
    CounterOcr(){this(null);}
    CounterOcr(FeedbackVision.Assets assets){counter=assets==null?null:new MarchCounterVision(assets);}
    public int read(Bitmap screenshot,Rect region){
        int[] pair=counter==null?null:counter.readPair(screenshot,region);
        if(pair==null)pair=MarchCount.pairFromLines(text(screenshot,region));
        lastCapacity=pair==null?-1:pair[1];
        return pair==null?-1:pair[0];
    }
    @Override public int capacity(){return lastCapacity;}
    public String text(Bitmap screenshot,Rect region){
        cn.local.automation.RecognitionWorker.checkCancelled();
        if(region.width()<12||region.height()<12||region.left<0||region.top<0||region.right>screenshot.getWidth()||region.bottom>screenshot.getHeight())return "";
        // Coordinates must never be interpreted as a march fraction.
        Bitmap crop=Bitmap.createBitmap(screenshot,region.left,region.top,region.width(),region.height());
        int w=Math.max(240,crop.getWidth());
        Bitmap scaled=Bitmap.createScaledBitmap(crop,w,Math.max(48,Math.round(crop.getHeight()*w/(float)crop.getWidth())),true);
        if(crop!=scaled&&crop!=screenshot)crop.recycle();
        boolean submitted=false;
        try {
            Task<Text> task=reader.process(InputImage.fromBitmap(scaled,0));
            task.addOnCompleteListener(Runnable::run,t->{if(scaled!=screenshot)scaled.recycle();});
            submitted=true;
            return Tasks.await(task,1600,TimeUnit.MILLISECONDS).getText();
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.util.concurrent.CancellationException("OCR cancelled");}
        catch(Exception e){return "";}
        finally{if(!submitted&&scaled!=screenshot&&!scaled.isRecycled())scaled.recycle();}
    }
    @Override public List<RallyWords.Line> controls(Bitmap screenshot,Rect region) {
        cn.local.automation.RecognitionWorker.checkCancelled();
        if(chinese==null)chinese=TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
        Bitmap crop=Bitmap.createBitmap(screenshot,region.left,region.top,region.width(),region.height());
        boolean submitted=false;
        List<RallyWords.Line> lines=new ArrayList<>();
        try{
            Task<Text> task=chinese.process(InputImage.fromBitmap(crop,0));
            task.addOnCompleteListener(Runnable::run,t->{if(crop!=screenshot)crop.recycle();});
            submitted=true;
            for(Text.TextBlock block:Tasks.await(task,2300,TimeUnit.MILLISECONDS).getTextBlocks()){
                for(Text.Line line:block.getLines()){
                    Rect box=line.getBoundingBox();
                    if(box!=null)lines.add(new RallyWords.Line(line.getText(),region.left+box.centerX(),region.top+box.centerY()));
                }
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.util.concurrent.CancellationException("OCR cancelled");}
        catch(Exception e){return java.util.Collections.emptyList();}
        finally{if(!submitted&&crop!=screenshot)crop.recycle();}
        return lines;
    }
    @Override public void close(){reader.close();if(chinese!=null)chinese.close();}
}
