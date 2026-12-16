package cn.local.winterbear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.nio.file.Path;
import org.opencv.core.Core;

/** Private frame inputs from the December client switch. No annotated OCR or device input. */
public final class BearClientReplayCheck {
    private static final int[][] MAPS = {{0,6},{15,5},{25,4},{56,2},{58,2},{82,3}};

    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException("OpenCV library, assets, layout.properties, frames");
        System.load(args[0]);
        Core.setNumThreads(1);
        Path frames = Path.of(args[3]);
        for (int width : new int[]{576,1080,1152}) {
            int height = Math.round(width * 1280f / 576);
            Config config = new Config(Path.of(args[1]), Path.of(args[2]), width, height);
            try (Matcher matcher = new Matcher(config, new CounterOcr())) {
                for (int[] sample : MAPS) {
                    check(matcher, frames, width, height, sample[0], sample[1]);
                }
                for (int second : new int[]{30,59,61,63,69,78,87,96}) {
                    check(matcher, frames, width, height, second, -1);
                }
                System.out.println("PASS client switch frames width=" + width);
            }
        }
    }

    private static void check(Matcher matcher, Path frames, int width, int height, int second, int used) {
        String tag = width + "px at " + second + "s";
        Bitmap original = BitmapFactory.decodeFile(frames.resolve("f" + second + ".png").toString());
        if (original == null) throw new IllegalArgumentException("Missing frame " + tag);
        Bitmap frame = Bitmap.createScaledBitmap(original, width, height, true);
        try {
            matcher.frame(frame);
            if (used >= 0) {
                for (Matcher.Scan scan : Matcher.Scan.values()) {
                    matcher.frame(frame);
                    BearFlow.Frame page = matcher.observe(MarchFlow.Phase.MAP, null, -1, scan);
                    require(page.map && !page.marchHidden && page.marchUsed == used && page.marchCapacity == 6, tag + " " + scan);
                    if (scan != Matcher.Scan.FULL) require(page.shortcutX <= 0 && page.allianceX <= 0, tag);
                    else if(second==58||second==82) require(page.shortcutX>0,tag+" visible shortcut");
                    else if(second==56) require(page.shortcutX<=0,tag+" toast covers shortcut");
                }
            } else if (second == 30) {
                require(!matcher.checkMap().map, tag + " loading screen");
            } else if (second == 69 || second == 87 || second == 96) {
                BearFlow.Frame page = matcher.observe(MarchFlow.Phase.FORMATION, null);
                require(page.formation && page.deploy && !page.map && !page.header, tag);
                for (int slot = 0; slot < 7; slot++) require(page.savedPreset[slot], tag + " flag " + (slot+1));
                require(page.presetX[6] > width*.68 && page.presetX[6] < width*.75, tag + " seventh flag");
                if(second==69){
                    java.awt.Graphics2D mask=frame.image.createGraphics();
                    try{
                        int r=width/25;
                        mask.setColor(java.awt.Color.DARK_GRAY);
                        mask.fillRect(page.presetX[6]-r,page.presetY[6]-r,2*r,2*r);
                    }finally{mask.dispose();}
                    matcher.frame(frame);
                    BearFlow.Frame obscured=matcher.observe(MarchFlow.Phase.FORMATION,null);
                    require(obscured.formation && !obscured.savedPreset[6] && obscured.activePreset!=6,
                            tag+" must not extrapolate a covered seventh flag");
                }
            } else {
                matcher.frame(frame);
                BearFlow.Frame confirmed=matcher.observe(MarchFlow.Phase.RALLY_VERIFY,null);
                require(confirmed.header && confirmed.rows.isEmpty(),tag+" verify must not select a row");
                matcher.frame(frame);
                BearFlow.Frame page = matcher.observe(MarchFlow.Phase.ENTER_LIST, null);
                require(page.header && page.rallyList, tag);
                if (second == 78) {
                    require(page.rows.stream().noneMatch(row -> row.available), tag + " disabled buttons");
                } else {
                    int[] clocks = {71 - second, 91 - second, 121 - second};
                    require(page.rows.size() == clocks.length, tag);
                    for (int i = 0; i < clocks.length; i++) {
                        BearFlow.Row row = page.rows.get(i);
                        require(row.available && row.secondsLeft == clocks[i], tag + " timer " + i);
                    }
                }
            }
        } finally {
            if (original != frame) frame.recycle();
            original.recycle();
        }
    }

    private static void require(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
}
