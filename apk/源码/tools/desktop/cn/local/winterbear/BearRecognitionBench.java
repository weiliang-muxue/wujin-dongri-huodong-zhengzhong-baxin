package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import org.opencv.core.Core;

/** Desktop comparison on identical frames. No device capture, ML Kit or gesture time. */
public final class BearRecognitionBench {
    private static final int WARMUP = 2, RUNS = 9;

    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException("OpenCV library, assets, layout.properties, frames");
        System.load(args[0]);
        Core.setNumThreads(1);
        Path frames = Path.of(args[3]);
        Config config = new Config(Path.of(args[1]), Path.of(args[2]), 1080, 2400);
        try (Matcher matcher = new Matcher(config, new CounterOcr())) {
            measure(matcher, frames, 0, MarchFlow.Phase.MAP);
            measure(matcher, frames, 56, MarchFlow.Phase.MAP);
            measure(matcher, frames, 58, MarchFlow.Phase.MAP);
            measure(matcher, frames, 59, MarchFlow.Phase.ENTER_LIST);
            measure(matcher, frames, 78, MarchFlow.Phase.ENTER_LIST);
            measure(matcher, frames, 69, MarchFlow.Phase.FORMATION);
            config.active = true;
            measure(matcher, frames, 0, MarchFlow.Phase.RALLY_TARGET);
            measure(matcher, frames, 56, MarchFlow.Phase.RALLY_TARGET);
            measure(matcher, frames, 59, MarchFlow.Phase.RALLY_VERIFY);
        }
    }

    private static void measure(Matcher matcher, Path frames, int second, MarchFlow.Phase phase) {
        Path file = frames.resolve("f" + second + ".png");
        Bitmap source = BitmapFactory.decodeFile(file.toString());
        if (source == null) throw new IllegalArgumentException("Missing " + file);
        Bitmap bitmap = Bitmap.createScaledBitmap(source, 1080, 2400, true);
        long[] times = new long[RUNS];
        try {
            for (int i = -WARMUP; i < RUNS; i++) {
                long before = System.nanoTime();
                matcher.frame(bitmap);
                BearFlow.Frame frame = matcher.observe(phase, null);
                long elapsed = System.nanoTime() - before;
                if (!expected(frame, second, phase))
                    throw new AssertionError("Unexpected result at " + second + "s " + phase);
                if (i >= 0) times[i] = elapsed;
            }
            Arrays.sort(times);
            System.out.printf(Locale.ROOT, "%s-%d median_ms=%.2f min=%.2f max=%.2f%n",
                    phase, second, times[RUNS/2]/1e6, times[0]/1e6, times[RUNS-1]/1e6);
        } finally {
            if (bitmap != source) bitmap.recycle();
            source.recycle();
        }
    }

    private static boolean expected(BearFlow.Frame frame, int second, MarchFlow.Phase phase) {
        switch (phase) {
            case MAP:
                return frame.map && frame.marchUsed == (second == 0 ? 6 : 2) && frame.marchCapacity == 6
                        && (frame.shortcutX > 0) == (second == 58);
            case ENTER_LIST:
                if (!frame.header || !frame.rallyList) return false;
                if (second == 78) return frame.rows.isEmpty();
                int[] clocks = {12, 32, 62};
                if (frame.rows.size() != clocks.length) return false;
                for (int i = 0; i < clocks.length; i++) {
                    BearFlow.Row row = frame.rows.get(i);
                    if (!row.available || row.secondsLeft != clocks[i]) return false;
                }
                return true;
            case FORMATION:
                return frame.formation && frame.deploy && frame.savedPreset[6];
            case RALLY_TARGET:
                return frame.map && frame.specialMarch == SpecialMarchState.Visibility.ABSENT
                        && !frame.bearAmbiguous && (frame.bearSize > 0) == (second == 0);
            case RALLY_VERIFY:
                return frame.header && frame.rallyList;
            default:
                throw new IllegalArgumentException(phase.name());
        }
    }
}
