package ai.imagera.imagej;

import ij.CompositeImage;
import ij.IJ;
import ij.ImagePlus;
import ij.ImageStack;
import ij.measure.Calibration;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import ij.process.LUT;

import java.awt.Font;
import java.awt.Rectangle;
import java.awt.image.ColorModel;
import java.math.BigDecimal;
import java.util.Arrays;

public final class CalmCorner {
    private static final String[] CORNERS = {"Lower Right", "Lower Left", "Upper Right", "Upper Left"};
    private static final int MAX_PLANES = 400;
    private static final double[] LINEAR = new double[256];

    static {
        for (int i = 0; i < LINEAR.length; i++) {
            double s = i / 255.0;
            LINEAR[i] = s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
        }
    }

    private CalmCorner() {}

    public static final class Choice {
        public final String corner, color, background, unit;
        public final double width, contrast, deviation;
        public final Bar[] bars;
        final String widthOption;

        private Choice(Layout[] layouts, Score[] scores, int cornerIndex, boolean boxed,
                       double width, String widthOption) {
            Score score = scores[cornerIndex];
            boolean white = score.white >= 4.5 || score.white >= score.black;
            this.corner = CORNERS[cornerIndex];
            this.color = white ? "White" : "Black";
            this.background = boxed ? (white ? "Black" : "White") : "None";
            this.width = width;
            this.widthOption = widthOption;
            this.unit = layouts[0].image.getCalibration().getUnit();
            this.contrast = white ? score.white : score.black;
            this.deviation = score.deviation;
            this.bars = new Bar[layouts.length];
            for (int i = 0; i < bars.length; i++)
                bars[i] = new Bar(layouts[i], cornerIndex, white, boxed);
        }
    }

    public static final class Bar {
        public final ImagePlus image;
        public final int thickness, fontSize, planesRead, totalPlanes;
        public final double contrast;
        public final Rectangle bounds;

        private Bar(Layout layout, int index, boolean white, boolean boxed) {
            Box box = (boxed ? layout.padded : layout.plain)[index];
            image = layout.image;
            fontSize = layout.fontSize;
            thickness = layout.thickness;
            bounds = box.bounds;
            contrast = white ? box.score.white : box.score.black;
            totalPlanes = layout.display.planes;
            planesRead = Math.min(MAX_PLANES, totalPlanes);
        }
    }

    public static Choice pick(ImagePlus... images) {
        return pick(0, 0, false, images);
    }

    static Choice pick(double width, int fontSize, boolean allowBackground, ImagePlus... images) {
        if (images == null || images.length == 0)
            throw new IllegalArgumentException("Choose at least one image.");
        if (!Double.isFinite(width) || width < 0 || fontSize < 0)
            throw new IllegalArgumentException("Width and font size must be zero or positive.");

        BigDecimal narrowest = null;
        for (ImagePlus image : images) {
            if (image == null) throw new IllegalArgumentException("Choose an open image.");
            String reason = skipReason(image, images[0]);
            if (reason != null)
                throw new IllegalArgumentException(image.getTitle() + ". " + reason);
            BigDecimal field = BigDecimal.valueOf(image.getCalibration().pixelWidth)
                    .multiply(BigDecimal.valueOf(image.getWidth()));
            narrowest = narrowest == null ? field : narrowest.min(field);
        }
        if (width == 0)
            width = automaticWidth(narrowest.divide(BigDecimal.valueOf(5)));
        if (width <= 0 || !Double.isFinite(width))
            throw new IllegalArgumentException("Check the image scale with Analyze > Set Scale...");

        BigDecimal number = BigDecimal.valueOf(width).stripTrailingZeros();
        String option = number.toPlainString();
        String length = option;
        if (number.scale() > 7) {
            if (number.precision() > 10)
                throw new IllegalArgumentException("Use fewer significant digits for the width.");
            int exponent = number.precision() - number.scale() - 1;
            option = number.movePointLeft(exponent).toPlainString() + "E" + exponent;
            length = IJ.d2s(width, -Math.max(1, number.precision() - 1));
        }

        Layout[] layouts = new Layout[images.length];
        for (int i = 0; i < images.length; i++)
            layouts[i] = new Layout(images[i], width, length, fontSize, allowBackground);
        for (Layout layout : layouts)
            layout.measure();

        Score[] scores = combine(layouts, false);
        int corner = select(scores);
        boolean boxed = allowBackground && scores[corner].bestContrast() < 3;
        if (boxed) {
            scores = combine(layouts, true);
            corner = select(scores);
        }
        return new Choice(layouts, scores, corner, boxed, width, option);
    }

    static String skipReason(ImagePlus image, ImagePlus reference) {
        Calibration cal = image.getCalibration();
        String unit = cal.getUnit();
        if (unit == null || unit.trim().isEmpty() || unit.trim().equalsIgnoreCase("pixel")
                || unit.trim().equalsIgnoreCase("pixels") || !(cal.pixelWidth > 0)
                || !Double.isFinite(cal.pixelWidth))
            return "No physical scale. Use Analyze > Set Scale...";
        if (!unit.equals(reference.getCalibration().getUnit()))
            return "Different unit (" + unit + ").";
        return null;
    }

    private static double automaticWidth(BigDecimal limit) {
        // Keep decimal boundaries exact even for calibrations expressed in metres.
        int exponent = limit.precision() - limit.scale() - 1;
        int digit = limit.movePointLeft(exponent).intValue();
        return BigDecimal.valueOf(digit >= 5 ? 5 : digit >= 2 ? 2 : 1)
                .scaleByPowerOfTen(exponent).doubleValue();
    }

    private static final class Layout {
        final ImagePlus image;
        final Display display;
        final int fontSize, thickness;
        final Box[] plain = new Box[4];
        final Box[] padded = new Box[4];

        Layout(ImagePlus image, double width, String length, int font, boolean background) {
            this.image = image;
            int w = image.getWidth(), h = image.getHeight();
            // At 8 cm and 300 dpi, 945 pixels give about 8 pt type and a 1.5 pt stroke.
            fontSize = font > 0 ? font : Math.max(6, Math.min((int)Math.round(w / 28.35), h / 5));
            thickness = Math.max(1, Math.min((int)Math.round(w / 151.2), h / 25));
            Calibration cal = image.getCalibration();
            double pixels = width / cal.pixelWidth;
            long bar = Math.round(pixels);
            if (bar < 1)
                throw new IllegalArgumentException(image.getTitle() + " needs a wider bar to reach one pixel.");
            if (bar > w || (long)fontSize * 5 / 4 + thickness > h)
                throw tooLarge(image);

            String units = cal.getUnits();
            String label = length + " " + (units.equals("microns") ? IJ.micronSymbol + "m" : units);
            ImageProcessor metrics = new ByteProcessor(1, 1);
            metrics.setFont(new Font("SanSerif", Font.BOLD, fontSize));
            metrics.setAntialiasedText(image.getBitDepth() == 24 || (image.getBitDepth() == 8
                    && image.getDisplayRangeMin() == 0 && image.getDisplayRangeMax() == 255));
            int textWidth = metrics.getStringWidth(label);
            int bw = Math.max((int)bar, textWidth);
            int bh = thickness + fontSize + fontSize / 4;
            int padding = Math.max(2, bw / 20);
            int margin = (w + h) / 100;
            if (bw > w - margin || bh > h - margin)
                throw tooLarge(image);

            for (int i = 0; i < 4; i++) {
                boolean right = i % 2 == 0, lower = i < 2;
                int x = right ? w - margin - bw : margin;
                int y = lower ? h - margin - bh : margin;
                plain[i] = new Box(x, y, bw, bh, w, h);
                if (background) {
                    int px = right ? x - 2 * padding : x;
                    int py = lower ? y - 2 * padding : y;
                    padded[i] = new Box(px, py, bw + 2 * padding, bh + 2 * padding, w, h);
                }
            }
            display = new Display(image);
        }

        void measure() {
            int[][] rgb = new int[4][];
            int largest = 0;
            Rectangle[] crops = new Rectangle[4];
            for (int i = 0; i < 4; i++) {
                Box outer = padded[i] != null && padded[i].fits ? padded[i] : plain[i];
                if (!outer.fits) continue;
                crops[i] = outer.bounds;
                rgb[i] = new int[outer.bounds.width * outer.bounds.height];
                largest = Math.max(largest, rgb[i].length);
            }
            double[] luminance = new double[largest];
            int count = Math.min(MAX_PLANES, display.planes);
            for (int n = 0; n < count; n++) {
                int plane = count == 1 ? 0 : (int)Math.round(n * (display.planes - 1.0) / (count - 1));
                display.read(plane, crops, rgb);
                for (int i = 0; i < 4; i++) {
                    plain[i].measure(crops[i], rgb[i], luminance);
                    if (padded[i] != null) padded[i].measure(crops[i], rgb[i], luminance);
                }
            }
        }
    }

    private static IllegalArgumentException tooLarge(ImagePlus image) {
        return new IllegalArgumentException("The scale bar and label do not fit in " + image.getTitle()
                + ". Reduce the width or font size.");
    }

    private static final class Display {
        final ImageProcessor current;
        final ImageStack stack;
        final Channel[] channels;
        final boolean merged;
        final int planes, stride;

        Display(ImagePlus image) {
            current = image.getProcessor();
            stack = image.getStackSize() == 1 ? null : image.getImageStack();
            CompositeImage composite = image instanceof CompositeImage ? (CompositeImage)image : null;
            merged = composite != null && composite.getMode() == CompositeImage.COMPOSITE;
            stride = image.getNChannels();
            boolean[] active = composite == null ? null : composite.getActiveChannels();
            boolean gray = composite != null && composite.getMode() == CompositeImage.GRAYSCALE;
            Channel[] visible = new Channel[stride];
            int count = 0;
            for (int c = 0; c < stride; c++) {
                if (active != null && c < active.length && !active[c]) continue;
                LUT lut = composite == null ? null : composite.getChannelLut(c + 1);
                visible[count++] = new Channel(c, current, lut, gray);
            }
            channels = Arrays.copyOf(visible, count);
            planes = image.getStackSize() / stride * (merged ? 1 : Math.max(1, count));
        }

        void read(int plane, Rectangle[] crops, int[][] rgb) {
            if (channels.length == 0) return;
            // C varies fastest on disk. Hidden channels still occupy their original stack slots.
            int base = (merged ? plane : plane / channels.length) * stride;
            int first = merged ? 0 : plane % channels.length;
            int end = merged ? channels.length : first + 1;
            for (int c = first; c < end; c++) {
                Channel channel = channels[c];
                ImageProcessor source = stack == null ? current : stack.getProcessor(base + channel.index + 1);
                for (int i = 0; i < crops.length; i++) {
                    Rectangle r = crops[i];
                    if (r == null) continue;
                    int p = 0;
                    for (int y = r.y; y < r.y + r.height; y++) {
                        int offset = y * source.getWidth() + r.x;
                        for (int x = 0; x < r.width; x++, p++) {
                            int pixel = channel.rgb(source, offset + x);
                            rgb[i][p] = c == first ? pixel : sum(rgb[i][p], pixel);
                        }
                    }
                }
            }
        }

        private static int sum(int a, int b) {
            return Math.min(0xff0000, (a & 0xff0000) + (b & 0xff0000))
                    | Math.min(0xff00, (a & 0xff00) + (b & 0xff00))
                    | Math.min(255, (a & 255) + (b & 255));
        }
    }

    private static final class Channel {
        final int index, depth;
        final int[] palette = new int[256];
        final double min, scale;

        Channel(int index, ImageProcessor current, LUT lut, boolean gray) {
            this.index = index;
            depth = current.getBitDepth();
            boolean range = lut != null && (lut.min != 0 || lut.max != 0);
            double lo = range ? lut.min : current.getMin();
            double hi = range ? lut.max : current.getMax();
            min = depth == 16 ? Math.round(lo) : lo;
            // ShortProcessor uses an inclusive integer range. FloatProcessor uses the distance.
            scale = depth == 16 ? 256.0 / (Math.round(hi) - min + 1) : 255.0 / (hi - lo);
            if (depth == 24) return;
            ColorModel model = current.getCurrentColorModel();
            if (lut != null) {
                model = gray ? current.getDefaultColorModel() : lut;
                if (depth == 8) {
                    ByteProcessor mapping = new ByteProcessor(1, 1);
                    mapping.setColorModel(model);
                    mapping.setMinAndMax(lo, hi);
                    model = mapping.getCurrentColorModel();
                }
            }
            for (int i = 0; i < palette.length; i++)
                palette[i] = model.getRGB(i);
        }

        int rgb(ImageProcessor source, int index) {
            if (depth == 24) return source.get(index);
            if (depth == 8) return palette[source.get(index)];
            int value = (int)(Math.max(0, source.getf(index) - min) * scale + 0.5);
            return palette[Math.max(0, Math.min(255, value))];
        }
    }

    private static final class Box {
        final Rectangle bounds;
        final boolean fits;
        final Score score = new Score();

        Box(int x, int y, int w, int h, int imageWidth, int imageHeight) {
            bounds = new Rectangle(x, y, w, h);
            fits = x >= 0 && y >= 0 && x <= imageWidth - w && y <= imageHeight - h;
        }

        void measure(Rectangle crop, int[] rgb, double[] luminance) {
            if (!fits) return;
            double sum = 0, squares = 0;
            int n = 0;
            for (int y = 0; y < bounds.height; y++) {
                int offset = (bounds.y - crop.y + y) * crop.width + bounds.x - crop.x;
                for (int x = 0; x < bounds.width; x++) {
                    int pixel = rgb[offset + x];
                    double light = 0.2126 * LINEAR[(pixel >> 16) & 255]
                            + 0.7152 * LINEAR[(pixel >> 8) & 255] + 0.0722 * LINEAR[pixel & 255];
                    luminance[n++] = light;
                    double star = light > 216.0 / 24389 ? 116 * Math.cbrt(light) - 16 : (24389.0 / 27) * light;
                    sum += star;
                    squares += star * star;
                }
            }
            Arrays.sort(luminance, 0, n);
            // At most floor(n/20) pixels may fall short, including when n is a multiple of 20.
            int tail = n / 20;
            double white = 1.05 / (0.05 + luminance[n - 1 - tail]);
            double black = (0.05 + luminance[tail]) / 0.05;
            double mean = sum / n;
            double deviation = Math.sqrt(Math.max(0, squares / n - mean * mean));
            score.include(white, black, deviation);
        }
    }

    private static final class Score {
        double white = 21, black = 21, deviation;

        void include(double w, double b, double d) {
            white = Math.min(white, w);
            black = Math.min(black, b);
            deviation = Math.max(deviation, d);
        }

        double bestContrast() {
            return Math.max(white, black);
        }
    }

    private static Score[] combine(Layout[] layouts, boolean boxed) {
        Score[] scores = new Score[4];
        for (int i = 0; i < 4; i++) {
            Score group = new Score();
            for (Layout layout : layouts) {
                Box box = (boxed ? layout.padded : layout.plain)[i];
                if (!box.fits) {
                    group = null;
                    break;
                }
                group.include(box.score.white, box.score.black, box.score.deviation);
            }
            scores[i] = group;
        }
        return scores;
    }

    private static int select(Score[] scores) {
        double minDeviation = Double.POSITIVE_INFINITY;
        int strongest = -1;
        for (int i = 0; i < scores.length; i++) {
            Score score = scores[i];
            if (score == null) continue;
            if (score.bestContrast() >= 4.5)
                minDeviation = Math.min(minDeviation, score.deviation);
            if (strongest < 0 || score.bestContrast() > scores[strongest].bestContrast())
                strongest = i;
        }
        if (strongest < 0)
            throw new IllegalArgumentException("The background box does not fit. Reduce the width or font size.");
        // Compare to the global minimum so a chain of near ties cannot change the result.
        for (int i = 0; i < scores.length; i++) {
            Score s = scores[i];
            if (s != null && s.bestContrast() >= 4.5 && s.deviation < minDeviation + 2)
                return i;
        }
        return strongest;
    }
}
