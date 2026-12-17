package cn.local.winterbear;

import java.nio.file.Path;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/** Replays private recordings locally. A suffix h denotes the half-second frame. */
public final class RallyBannerReplayCheck {
    private static final String[] NOTICE = {"232h", "233", "418h", "419", "444", "444h", "459", "459h", "522h", "523"};
    private static final String[] CLEAR = {"15", "105", "155", "220", "335", "400", "517", "520", "521h", "522", "585", "670"};

    public static void main(String[] args) {
        if (args.length != 4) throw new IllegalArgumentException("OpenCV library, assets, layout.properties, frames");
        System.load(args[0]);
        Core.setNumThreads(1);
        Path frames = Path.of(args[3]);
        for (String label : NOTICE) check(frames, label, true);
        for (String label : CLEAR) check(frames, label, false);
        System.out.println("PASS two-line banner and unobstructed rally lists");
    }

    private static void check(Path frames, String label, boolean expected) {
        Bitmap frame = BitmapFactory.decodeFile(frames.resolve("f" + label + ".png").toString());
        if (frame == null) throw new IllegalArgumentException("Missing frame " + label);
        Mat rgba = new Mat(), rgb = new Mat(), scaled = new Mat();
        try {
            Utils.bitmapToMat(frame, rgba);
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB);
            for (Size size : new Size[]{rgb.size(), new Size(576, 1280), new Size(1080, 2400),
                    new Size(1152, 2376), new Size(1080, 1920)}) {
                Imgproc.resize(rgb, scaled, size);
                if (RallyBanner.visible(scaled) != expected)
                    throw new AssertionError("Unexpected banner result for " + label + " at " + size);
            }
        } finally {
            scaled.release();
            rgb.release();
            rgba.release();
            frame.recycle();
        }
    }
}
