package cn.local.winterbear;

import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/** A transient notice can cover the rally rows even though their green buttons are visible.
 * This is an obstruction signal only. It neither reads a capacity nor confirms a dispatch.
 */
final class RallyBanner {
    private static final int WIDTH = 216;

    private RallyBanner() {}

    static boolean visible(Mat rgb) {
        if (rgb == null || rgb.empty() || rgb.type() != CvType.CV_8UC3 || rgb.rows() < rgb.cols()) return false;
        // Search the part of the list the toast slides through, preserving the aspect ratio.
        Mat band = rgb.rowRange(rgb.rows() / 4, rgb.rows() * 3 / 5);
        Mat small = new Mat();
        try {
            int rows = Math.round(band.rows() * (float) WIDTH / band.cols());
            Imgproc.resize(band, small, new Size(WIDTH, rows), 0, 0, Imgproc.INTER_AREA);
            byte[] pixels = new byte[rows * WIDTH * 3];
            small.get(0, 0, pixels);
            int top = 0, area = 0;
            for (int y = 0; y <= rows; y++) {
                int blue = 0;
                if (y < rows) {
                    for (int i = y * WIDTH * 3; i < (y + 1) * WIDTH * 3; i += 3) {
                        int r = pixels[i] & 255, g = pixels[i + 1] & 255, b = pixels[i + 2] & 255;
                        if (r < 130 && g < 135 && b > r + 12 && b > g + 10) blue++;
                    }
                }
                // Allow gaps for the white strokes within a broad dark blue band.
                if (blue * 5 >= WIDTH * 2) {
                    area += blue;
                    continue;
                }
                int height = y - top;
                if (height >= WIDTH / 16 && height <= WIDTH / 6 && area * 5 >= WIDTH * height * 3
                        && twoLines(pixels, top, height)) return true;
                top = y + 1;
                area = 0;
            }
            return false;
        } finally {
            small.release();
            band.release();
        }
    }

    // The capacity warning wraps to two lines. Exclude the pale edge rules, then
    // look for a wide first line and a shorter, centered continuation below it.
    private static boolean twoLines(byte[] pixels, int top, int height) {
        int left = 0, right = 0, center = 0, sides = 0;
        for (int y = 2; y < height - 2; y++) {
            for (int x = 0, i = (top + y) * WIDTH * 3; x < WIDTH; x++, i += 3) {
                if ((pixels[i] & 255) <= 145 || (pixels[i + 1] & 255) <= 145 || (pixels[i + 2] & 255) <= 145) continue;
                if (y < height / 2) {
                    if (x < WIDTH / 3) left++;
                    if (x >= WIDTH * 2 / 3) right++;
                } else if (x >= WIDTH / 3 && x < WIDTH * 2 / 3) {
                    center++;
                } else {
                    sides++;
                }
            }
        }
        return left >= height && right >= height && center >= height && sides <= height;
    }
}
