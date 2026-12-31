package ai.imagera.imagej;

import ij.CompositeImage;
import ij.ImagePlus;
import ij.ImageStack;
import ij.gui.Overlay;
import ij.gui.TextRoi;
import ij.measure.Calibration;
import ij.process.ColorProcessor;
import ij.process.ImageProcessor;
import ij.process.LUT;

import java.awt.Font;
import java.awt.Rectangle;
import java.awt.image.ColorModel;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Finds the emptiest corner for a scale bar and the ink that can be read there. Changes nothing in the images. */
public final class CalmCorner {
    private static final String[] CORNERS = {"Lower Right", "Lower Left", "Upper Right", "Upper Left"};
    private static final int MAX_POSITIONS = 400;
    private static final double READABLE = 4.5;
    static final double WEAK = 3;
    private static final double SAME = 2;
    // ImageJ's own Scale Bar command uses this name too, so each of the two replaces the other's bar.
    static final String NAME = "|SB|";
    private static final double[] LINEAR = new double[256];

    static {
        for (int i = 0; i < LINEAR.length; i++) {
            double s = i / 255.0;
            LINEAR[i] = s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
        }
    }

    private CalmCorner() {}

    public static final class Choice {
        /** "Lower Right", "Lower Left", "Upper Right" or "Upper Left". */
        public final String corner;
        /** "White" or "Black". */
        public final String color;
        /** The length of the bar in the unit of the images, and its label. */
        public final double width;
        public final String label;
        /** The contrast ratio that 95% of the pixels under the bar reach in the worst position of all images. */
        public final double contrast;
        /** One bar for each image. */
        public final Bar[] bars;

        private Choice(Layout[] layouts, Score[] scores, int corner, double width, String label) {
            boolean white = scores[corner].white >= READABLE || scores[corner].white >= scores[corner].black;
            this.corner = CORNERS[corner];
            this.color = white ? "White" : "Black";
            this.width = width;
            this.label = label;
            this.contrast = scores[corner].best();
            this.bars = new Bar[layouts.length];
            for (int i = 0; i < bars.length; i++) bars[i] = new Bar(layouts[i], corner, white);
        }
    }

    public static final class Bar {
        public final ImagePlus image;
        /** Where the line and the label go, in pixels. */
        public final Rectangle line, text;
        public final Font font;
        public final double contrast;
        /** A position is one slice at one time, with all its channels. */
        public final int positionsRead, positions;

        private Bar(Layout layout, int corner, boolean white) {
            Rectangle box = layout.boxes[corner];
            image = layout.image;
            font = layout.font;
            line = new Rectangle(box.x + (box.width - layout.length) / 2, box.y, layout.length, layout.thickness);
            text = new Rectangle(box.x + (box.width - layout.text.width) / 2, box.y + layout.thickness,
                    layout.text.width, layout.text.height);
            contrast = white ? layout.scores[corner].white : layout.scores[corner].black;
            positions = layout.positions;
            positionsRead = Math.min(MAX_POSITIONS, positions);
        }
    }

    /** One corner and one ink for all these images. They need the same unit. */
    public static Choice pick(ImagePlus... images) {
        return pick(0, 0, images);
    }

    /** The same with a chosen width in the unit of the images and a font size in pixels. 0 means automatic. */
    public static Choice pick(double width, int fontSize, ImagePlus... images) {
        if (images.length == 0) throw new IllegalArgumentException("Choose at least one image.");
        if (!(width >= 0) || Double.isInfinite(width) || fontSize < 0)
            throw new IllegalArgumentException("Width and font size must be zero or more.");
        String unit = unit(images[0]);
        double field = Double.POSITIVE_INFINITY;
        for (ImagePlus image : images) {
            String reason = skipReason(image, unit);
            if (reason != null) throw new IllegalArgumentException(image.getTitle() + ": " + reason);
            field = Math.min(field, image.getCalibration().pixelWidth * image.getWidth());
        }
        BigDecimal length = width > 0 ? BigDecimal.valueOf(width) : round(field / 5);
        String label = number(length) + " " + unit;

        Layout[] layouts = new Layout[images.length];
        for (int i = 0; i < images.length; i++) layouts[i] = new Layout(images[i], length.doubleValue(), label, fontSize);
        Score[] scores = {new Score(), new Score(), new Score(), new Score()};
        for (Layout layout : layouts) {
            layout.measure();
            for (int i = 0; i < 4; i++) scores[i].include(layout.scores[i]);
        }
        return new Choice(layouts, scores, select(scores), length.doubleValue(), label);
    }

    /** Why this image gets no bar, or null. */
    static String skipReason(ImagePlus image, String unit) {
        if (image.getProcessor() == null) return "it has no pixels.";
        double size = image.getCalibration().pixelWidth;
        String own = unit(image);
        if (own.isEmpty() || own.startsWith("pixel") || !(size > 0) || Double.isInfinite(size))
            return "it has no scale. Use Analyze > Set Scale... first.";
        return own.equals(unit) ? null : "its unit is " + own + ", not " + unit + ".";
    }

    /** The unit as it is printed. Files name the micrometre in five ways, one of them with a Greek mu. */
    static String unit(ImagePlus image) {
        String unit = image.getCalibration().getUnit();
        unit = unit == null ? "" : unit.trim();
        return unit.matches("um|\u03bcm|micron|microns|micrometers?") ? "\u00b5m" : unit;
    }

    static boolean squarePixels(ImagePlus image) {
        Calibration cal = image.getCalibration();
        return Math.abs(cal.pixelHeight - cal.pixelWidth) <= 1e-3 * cal.pixelWidth && cal.getYUnit().equals(cal.getXUnit());
    }

    /** The largest 1, 2 or 5 times a power of ten that is not above the limit. */
    private static BigDecimal round(double limit) {
        BigDecimal exact = BigDecimal.valueOf(limit);
        int exponent = exact.precision() - exact.scale() - 1;
        int digit = exact.movePointLeft(exponent).intValue();
        return BigDecimal.valueOf(digit >= 5 ? 5 : digit >= 2 ? 2 : 1).scaleByPowerOfTen(exponent);
    }

    private static String number(BigDecimal value) {
        double size = value.doubleValue();
        BigDecimal exact = value.stripTrailingZeros();
        if (size >= 1e-4 && size < 1e6) return exact.toPlainString();
        int exponent = exact.precision() - exact.scale() - 1;
        return exact.movePointLeft(exponent).toPlainString() + "e" + exponent;
    }

    private static int select(Score[] scores) {
        // A corner that already has a label or an arrow in it comes last.
        int free = Integer.MAX_VALUE;
        for (Score score : scores) free = Math.min(free, score.taken);
        double calmest = Double.POSITIVE_INFINITY;
        int strongest = -1;
        for (int i = 0; i < 4; i++) {
            if (scores[i].taken > free) continue;
            if (scores[i].best() >= READABLE) calmest = Math.min(calmest, scores[i].spread);
            if (strongest < 0 || scores[i].best() > scores[strongest].best()) strongest = i;
        }
        for (int i = 0; i < 4; i++)
            if (scores[i].taken == free && scores[i].best() >= READABLE && scores[i].spread < calmest + SAME) return i;
        return strongest;
    }

    private static final class Layout {
        final ImagePlus image;
        final Font font;
        final int thickness, length, positions;
        final Rectangle text;
        final Rectangle[] boxes = new Rectangle[4];
        final Score[] scores = {new Score(), new Score(), new Score(), new Score()};

        Layout(ImagePlus image, double width, String label, int fontSize) {
            this.image = image;
            int w = image.getWidth(), h = image.getHeight();
            // Printed 8 cm wide at 300 dpi (945 pixels) this gives 8 point type and a line of 1.5 point.
            int size = fontSize > 0 ? fontSize : Math.max(6, Math.min(Math.round(w / 28.35f), h / 5));
            thickness = Math.max(1, Math.min(Math.round(w / 151.2f), h / 25));
            font = new Font(Font.SANS_SERIF, Font.BOLD, size);
            text = new TextRoi(0, 0, label, font).getBounds();
            length = (int)Math.min(Integer.MAX_VALUE, Math.round(width / image.getCalibration().pixelWidth));
            positions = image.getStackSize() / image.getNChannels();

            int margin = Math.min(w, h) / 50;
            int bw = Math.max(length, text.width), bh = thickness + text.height;
            if (length < 1 || bw > w - 2 * margin || bh > h - 2 * margin)
                throw new IllegalArgumentException(image.getTitle() + ": a bar of " + label
                        + (length < 1 ? " is shorter than a pixel." : " does not fit with its label."));
            for (int i = 0; i < 4; i++)
                boxes[i] = new Rectangle(i % 2 == 0 ? w - margin - bw : margin, i < 2 ? h - margin - bh : margin, bw, bh);
        }

        void measure() {
            View view = new View(image);
            int count = Math.min(MAX_POSITIONS, positions);
            for (int n = 0; n < count; n++) {
                int position = count == 1 ? 0 : (int)Math.round(n * (positions - 1.0) / (count - 1));
                ImageProcessor[] channels = view.channels(position);
                for (int i = 0; i < 4; i++)
                    for (int[] rgb : view.shown(channels, boxes[i])) scores[i].add(rgb);
            }
            Overlay overlay = image.getOverlay();
            for (int n = 0; overlay != null && n < overlay.size(); n++)
                for (int i = 0; i < 4; i++)
                    if (!NAME.equals(overlay.get(n).getName()) && overlay.get(n).getBounds().intersects(boxes[i]))
                        scores[i].taken++;
        }
    }

    /** Small pieces of an image, drawn by ImageJ's own code, so that they look as they do on the screen. */
    private static final class View {
        final ImagePlus image;
        final ImageProcessor current;
        final ImageStack stack;
        final boolean merged;
        final boolean[] active;
        final String projection;
        final ColorModel[] models;
        final double[] min, max;

        View(ImagePlus image) {
            this.image = image;
            current = image.getProcessor();
            stack = image.getStack();
            int count = image.getNChannels();
            CompositeImage composite = image instanceof CompositeImage && current.getBitDepth() != 24 ? (CompositeImage)image : null;
            // In Composite mode ImageJ shows a single channel without the channel's own colours.
            if (composite != null && count == 1 && composite.getMode() == CompositeImage.COMPOSITE) composite = null;
            merged = composite != null && composite.getMode() == CompositeImage.COMPOSITE;
            active = merged ? composite.getActiveChannels() : null;
            String property = image.getProp("CompositeProjection");
            projection = property == null ? "" : property.toLowerCase(Locale.ROOT);
            models = new ColorModel[count];
            min = new double[count];
            max = new double[count];
            LUT[] luts = composite == null ? null : composite.getLuts();
            for (int c = 0; c < count; c++) {
                boolean own = luts != null && composite.getMode() != CompositeImage.GRAYSCALE;
                models[c] = own ? luts[c] : current.getColorModel();
                min[c] = luts == null ? current.getMin() : luts[c].min;
                max[c] = luts == null ? current.getMax() : luts[c].max;
                if (luts != null && min[c] == 0 && max[c] == 0) {
                    // No range was set, so ImageJ takes the darkest and the brightest pixel of the first slice.
                    ImageProcessor first = stack.getProcessor(c + 1);
                    min[c] = first.getMin();
                    max[c] = first.getMax();
                }
            }
        }

        ImageProcessor[] channels(int position) {
            ImageProcessor[] all = new ImageProcessor[models.length];
            for (int c = 0; c < all.length; c++) all[c] = stack.getProcessor(position * all.length + c + 1);
            return all;
        }

        /** One picture for each channel, or a single one if the channels are shown on top of each other. */
        List<int[]> shown(ImageProcessor[] channels, Rectangle box) {
            List<int[]> all = new ArrayList<>();
            for (int c = 0; c < channels.length; c++) {
                if (merged && !active[c]) continue;
                channels[c].setRoi(box);
                ImageProcessor piece = channels[c].crop();
                if (current.getBitDepth() != 24) {
                    piece.setColorModel(models[c]);
                    // A range of 0 to 0 would make ImageJ look for a new one in this small piece.
                    piece.setMinAndMax(min[c], min[c] == 0 && max[c] == 0 ? Double.MIN_VALUE : max[c]);
                    // Only the channel in front can have a threshold.
                    if (!merged && current.getMinThreshold() != ImageProcessor.NO_THRESHOLD
                            && (!(image instanceof CompositeImage) || c == image.getChannel() - 1))
                        piece.setThreshold(current.getMinThreshold(), current.getMaxThreshold(), current.getLutUpdateMode());
                }
                all.add((int[])new ColorProcessor(piece.createImage()).getPixels());
            }
            return merged ? Collections.singletonList(merge(all, box.width * box.height)) : all;
        }

        /** The four ways in which ImageJ puts channels together. */
        private int[] merge(List<int[]> all, int size) {
            int[] result = new int[size];
            for (int i = 0; i < size; i++) {
                for (int shift = 0; shift <= 16; shift += 8) {
                    int sum = 0, low = 255, high = 0;
                    for (int[] rgb : all) {
                        int value = rgb[i] >> shift & 255;
                        sum += value;
                        low = Math.min(low, value);
                        high = Math.max(high, value);
                    }
                    int value = projection.contains("max") ? high : projection.contains("min") ? low
                            : projection.contains("invert") ? Math.max(0, sum - 255 * (all.size() - 1)) : Math.min(255, sum);
                    result[i] |= value << shift;
                }
            }
            return result;
        }
    }

    /** The worst of everything that was looked at in one corner. */
    private static final class Score {
        double white = 21, black = 21, spread;
        int taken;

        double best() {
            return Math.max(white, black);
        }

        void include(Score other) {
            white = Math.min(white, other.white);
            black = Math.min(black, other.black);
            spread = Math.max(spread, other.spread);
            taken += other.taken;
        }

        void add(int[] rgb) {
            double[] light = new double[rgb.length];
            double sum = 0, squares = 0;
            for (int i = 0; i < rgb.length; i++) {
                light[i] = 0.2126 * LINEAR[rgb[i] >> 16 & 255] + 0.7152 * LINEAR[rgb[i] >> 8 & 255] + 0.0722 * LINEAR[rgb[i] & 255];
                double star = light[i] > 216.0 / 24389 ? 116 * Math.cbrt(light[i]) - 16 : 24389.0 / 27 * light[i];
                sum += star;
                squares += star * star;
            }
            Arrays.sort(light);
            int tail = light.length / 20;
            double mean = sum / light.length;
            white = Math.min(white, 1.05 / (0.05 + light[light.length - 1 - tail]));
            black = Math.min(black, (0.05 + light[tail]) / 0.05);
            spread = Math.max(spread, Math.sqrt(Math.max(0, squares / light.length - mean * mean)));
        }
    }
}
