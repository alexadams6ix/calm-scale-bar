import ai.imagera.imagej.CalmCorner;
import ai.imagera.imagej.CalmCorner.Choice;
import ai.imagera.imagej.Calm_Scale_Bar;
import ij.CompositeImage;
import ij.ImagePlus;
import ij.ImageStack;
import ij.Macro;
import ij.VirtualStack;
import ij.WindowManager;
import ij.gui.Overlay;
import ij.gui.Roi;
import ij.gui.TextRoi;
import ij.macro.Interpreter;
import ij.process.ByteProcessor;
import ij.process.ColorProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import ij.process.LUT;
import ij.process.ShortProcessor;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.Arrays;

public class CalmScaleBarTest {
    private static final int N = 256;
    private static int failures;

    public static void main(String[] args) {
        test("corners", CalmScaleBarTest::corners);
        test("stack", CalmScaleBarTest::stack);
        test("display", CalmScaleBarTest::display);
        test("channels", CalmScaleBarTest::channels);
        test("sizes", CalmScaleBarTest::sizes);
        test("percentile", CalmScaleBarTest::percentile);
        test("shared choice", CalmScaleBarTest::shared);
        test("odd input", CalmScaleBarTest::odd);
        test("virtual stack", CalmScaleBarTest::virtual);
        test("editable overlay", CalmScaleBarTest::editable);
        test("batch macro", CalmScaleBarTest::batch);
        test("fractional label", CalmScaleBarTest::fractional);
        System.out.println(failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void test(String name, Runnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            failures++;
            System.err.println(name + " failed");
            t.printStackTrace();
        }
    }

    private static void check(boolean condition, String description) {
        if (!condition) {
            failures++;
            System.err.println("Failed: " + description);
        }
    }

    private static void expect(Choice choice, String corner, String color, double contrast) {
        check(choice.corner.equals(corner) && choice.color.equals(color)
                && Math.abs(choice.contrast - contrast) < 1e-6,
                "expected " + corner + " " + color + " " + contrast + ", got "
                        + choice.corner + " " + choice.color + " " + choice.contrast);
    }

    private static double gray(int level) {
        return Math.pow((level / 255.0 + 0.055) / 1.055, 2.4);
    }

    private static ImagePlus calibrated(ImagePlus image, double pixelWidth) {
        image.getCalibration().setUnit("µm");
        image.getCalibration().pixelWidth = pixelWidth;
        image.getCalibration().pixelHeight = pixelWidth;
        return image;
    }

    private static ImagePlus image(ImageProcessor ip) {
        return calibrated(new ImagePlus("slide", ip), 1);
    }

    private static ByteProcessor solid(int gray) {
        ByteProcessor ip = new ByteProcessor(N, N);
        Arrays.fill((byte[])ip.getPixels(), (byte)gray);
        return ip;
    }

    private static ByteProcessor cells(int... corners) {
        ByteProcessor ip = solid(0);
        for (int corner : corners) {
            int cx = corner % 2 == 0 ? N - 24 : 24;
            int cy = corner < 2 ? N - 15 : 15;
            for (int y = -10; y <= 10; y++)
                for (int x = -10; x <= 10; x++)
                    if (x * x + y * y <= 100) ip.set(cx + x, cy + y, 255);
        }
        return ip;
    }

    private static ImagePlus stackOf(ImageProcessor... planes) {
        ImageStack stack = new ImageStack(N, N);
        for (ImageProcessor ip : planes) stack.addSlice(null, ip);
        return calibrated(new ImagePlus("series", stack), 1);
    }

    private static void corners() {
        // Only the upper left has no white disk. White on zero gives 1.05/0.05.
        expect(CalmCorner.pick(image(cells(0, 1, 2))), "Upper Left", "White", 21);
        // Four black corners tie, so the first corner gets white.
        expect(CalmCorner.pick(image(solid(0))), "Lower Right", "White", 21);
        // Reversing black and white preserves 21 and swaps the ink.
        expect(CalmCorner.pick(image(solid(255))), "Lower Right", "Black", 21);
    }

    private static void stack() {
        ImagePlus slide = stackOf(cells(0), cells(1), cells(3));
        slide.setSlice(2);
        slide.setRoi(new Roi(30, 40, 60, 50));
        slide.setDisplayRange(25, 195);
        Choice choice = CalmCorner.pick(slide);
        // Across all three visits, only the upper right is always black.
        expect(choice, "Upper Right", "White", 21);
        // Three slices are below the cap, and the second stays selected.
        check(choice.bars[0].positionsRead == 3 && slide.getCurrentSlice() == 2, "three positions, slice 2");
        // Analysis has no reason to add an overlay or change the 60 by 50 selection.
        check(slide.getOverlay() == null && slide.getRoi().getBounds().equals(new Rectangle(30, 40, 60, 50)),
                "analysis leaves selection and overlay alone");
    }

    private static void display() {
        ShortProcessor shorts = new ShortProcessor(N, N);
        Arrays.fill((short[])shorts.getPixels(), (short)1110);
        ImagePlus narrow = image(shorts);
        narrow.setDisplayRange(1000, 1100);
        // 1110 clips to display white even though it is below 2% of 65535.
        expect(CalmCorner.pick(narrow), "Lower Right", "Black", 21);
        FloatProcessor floats = new FloatProcessor(N, N);
        Arrays.fill((float[])floats.getPixels(), 7);
        ImagePlus low = image(floats);
        low.setDisplayRange(7, 9);
        // The low end of the float display range is black.
        expect(CalmCorner.pick(low), "Lower Right", "White", 21);
        ByteProcessor inverted = solid(0);
        inverted.invertLut();
        // An inverted ramp maps zero to white.
        expect(CalmCorner.pick(image(inverted)), "Lower Right", "Black", 21);
        ByteProcessor blue = solid(255);
        blue.setColorModel(LUT.createLutFromColor(Color.BLUE));
        // The blue ramp ends at luminance 0.0722, giving white 1.05/0.1222.
        expect(CalmCorner.pick(image(blue)), "Lower Right", "White", 1.05 / 0.1222);
        ColorProcessor rgb = new ColorProcessor(N, N);
        Arrays.fill((int[])rgb.getPixels(), 0x00ff00);
        // Pure green has luminance 0.7152. Black reaches (0.7152+0.05)/0.05.
        expect(CalmCorner.pick(image(rgb)), "Lower Right", "Black", 15.304);
        Arrays.fill((short[])shorts.getPixels(), (short)1200);
        ImagePlus threshold = image(shorts);
        threshold.setDisplayRange(0, 4095);
        // 1200 of 4095 is dark, until a black and white threshold from 1000 shows it as white.
        expect(CalmCorner.pick(threshold), "Lower Right", "White", 1.05 / (0.05 + gray(1200 * 256 / 4096)));
        shorts.setThreshold(1000, 4095, ImageProcessor.BLACK_AND_WHITE_LUT);
        expect(CalmCorner.pick(threshold), "Lower Right", "Black", 21);
    }

    private static void channels() {
        ImagePlus pair = stackOf(solid(0), solid(255));
        pair.setDimensions(2, 1, 1);
        CompositeImage composite = new CompositeImage(pair, CompositeImage.COMPOSITE);
        composite.getActiveChannels()[1] = false;
        // With green hidden, red at zero leaves black.
        expect(CalmCorner.pick(composite), "Lower Right", "White", 21);
        // The chooser must leave the second channel switched off.
        check(!composite.getActiveChannels()[1], "channel visibility");
        composite.getActiveChannels()[1] = true;
        // Green at full strength adds 0.7152 to zero.
        expect(CalmCorner.pick(composite), "Lower Right", "Black", 15.304);

        ImagePlus overlap = stackOf(solid(128), solid(128));
        overlap.setDimensions(2, 1, 1);
        CompositeImage both = new CompositeImage(overlap, CompositeImage.COMPOSITE);
        both.setChannelLut(LUT.createLutFromColor(Color.WHITE), 1);
        both.setChannelLut(LUT.createLutFromColor(Color.WHITE), 2);
        // 128 + 128 saturates at 255. The largest of the two is still 128.
        expect(CalmCorner.pick(both), "Lower Right", "Black", 21);
        both.setProp("CompositeProjection", "Max");
        expect(CalmCorner.pick(both), "Lower Right", "Black", (gray(128) + 0.05) / 0.05);

        both.setProp("CompositeProjection", "Min");
        Arrays.fill(both.getActiveChannels(), false);
        // With every channel switched off the smallest value leaves white.
        expect(CalmCorner.pick(both), "Lower Right", "Black", 21);

        byte[] falling = new byte[256];
        for (int i = 0; i < 256; i++) falling[i] = (byte)(255 - i);
        ImagePlus stains = stackOf(solid(0), solid(255));
        stains.setDimensions(2, 1, 1);
        CompositeImage inverted = new CompositeImage(stains, CompositeImage.COMPOSITE);
        inverted.setChannelLut(new LUT(falling, falling, falling), 1);
        inverted.setChannelLut(new LUT(falling, falling, falling), 2);
        inverted.setProp("CompositeProjection", "Invert");
        // White and black together: 255 + 0 - 255 is black. Added up they would be white.
        expect(CalmCorner.pick(inverted), "Lower Right", "White", 21);

        ImagePlus dark = stackOf(solid(0).convertToShort(false), solid(100).convertToShort(false));
        dark.getProcessor().resetMinAndMax();
        // The first slice is black and sets the range to 0 to 0, so the second one is shown white.
        expect(CalmCorner.pick(dark), "Lower Right", "White", 1);

        CompositeImage nuclei = new CompositeImage(image(solid(255)), CompositeImage.COLOR);
        nuclei.setChannelLut(LUT.createLutFromColor(Color.BLUE), 1);
        // In Color mode a single channel keeps its colour.
        expect(CalmCorner.pick(nuclei), "Lower Right", "White", 1.05 / 0.1222);

        ImagePlus deep = stackOf(solid(0).convertToShort(false), solid(200).convertToShort(false));
        deep.setDimensions(2, 1, 1);
        CompositeImage twoRanges = new CompositeImage(deep, CompositeImage.GRAYSCALE);
        twoRanges.setDisplayRange(0, 255);
        twoRanges.getProcessor().setThreshold(1000, 4095, ImageProcessor.BLACK_AND_WHITE_LUT);
        // The threshold of the first channel would show the second one black.
        check(CalmCorner.pick(twoRanges).contrast < 3, "a threshold belongs to one channel");

        CompositeImage single = new CompositeImage(image(solid(128)), CompositeImage.COMPOSITE);
        // ImageJ shows a single channel in gray, not in the red of a first channel.
        expect(CalmCorner.pick(single), "Lower Right", "Black", (gray(128) + 0.05) / 0.05);

        ImagePlus multi = stackOf(solid(0), cells(0), solid(0), cells(1),
                solid(0), solid(0), solid(0), cells(2));
        multi.setDimensions(2, 2, 2);
        CompositeImage gray = new CompositeImage(multi, CompositeImage.GRAYSCALE);
        gray.setPosition(1, 2, 2);
        Choice choice = CalmCorner.pick(gray);
        // The first channel is shown, and the second one has cells in three corners.
        expect(choice, "Upper Left", "White", 21);
        // Two slices times two frames give four positions. C1 Z2 T2 is index 7.
        check(choice.bars[0].positionsRead == 4 && gray.getCurrentSlice() == 7 && gray.getChannel() == 1,
                "grayscale C, Z and T");
        // In Grayscale mode the second channel is white, not green, so neither colour can be read on both.
        expect(CalmCorner.pick(new CompositeImage(pair, CompositeImage.GRAYSCALE)), "Lower Right", "White", 1);
        // Black and green in separate views give black 1 and white 1.05/0.7652 at worst.
        expect(CalmCorner.pick(new CompositeImage(pair, CompositeImage.COLOR)), "Lower Right", "White", 1.05 / 0.7652);
    }

    private static boolean inside(ImagePlus image, CalmCorner.Bar bar) {
        return new Rectangle(image.getWidth(), image.getHeight()).contains(bar.line.union(bar.text)) && bar.text.width > 4;
    }

    private static void sizes() {
        ImagePlus tiny = image(new ByteProcessor(40, 40));
        Choice choice = CalmCorner.pick(tiny);
        // A fifth is 8 µm, so 5 is the largest allowed width.
        check(choice.width == 5 && inside(tiny, choice.bars[0]), "tiny image");
        ImagePlus wide = image(new ByteProcessor(4096, 256));
        choice = CalmCorner.pick(wide);
        // A fifth is 819.2 µm. The 500 µm bar needs 500 pixels.
        check(choice.width == 500 && choice.bars[0].line.width == 500 && inside(wide, choice.bars[0]), "wide image");
        // A 5-pixel height cannot hold even the 6-pixel minimum type.
        reject(image(new ByteProcessor(100, 5)), "does not fit");
        // ImageJ's default unit is pixel, so a physical size cannot be inferred.
        reject(new ImagePlus("uncalibrated", solid(0)), "Analyze > Set Scale...");
    }

    private static void reject(ImagePlus slide, String expected) {
        try {
            CalmCorner.pick(slide);
            check(false, "missing error " + expected);
        } catch (IllegalArgumentException e) {
            check(e.getMessage().contains(expected) && slide.getOverlay() == null, e.getMessage());
        }
    }

    private static void percentile() {
        ByteProcessor ip = solid(0);
        CalmCorner.Bar bar = CalmCorner.pick(image(ip)).bars[0];
        // The margin is 256 / 50 and the 50-pixel bar is wider than its label.
        Rectangle lr = new Rectangle(N - 5 - 50, bar.line.y, 50, bar.line.height + bar.text.height);
        check(bar.line.x == lr.x && bar.line.width == 50 && lr.y + lr.height == N - 5
                && bar.text.y == bar.line.y + bar.line.height, "geometry " + bar.line + " " + bar.text);
        int allowed = lr.width * lr.height / 20;
        for (int corner = 0; corner < 4; corner++) {
            int x = corner % 2 == 0 ? lr.x : 5;
            int y = corner < 2 ? lr.y : 5;
            for (int i = 0; i < allowed; i++) ip.set(x + i, y, 255);
        }
        // One pixel in twenty may fail.
        expect(CalmCorner.pick(image(ip)), "Lower Right", "White", 21);
        ip.set(lr.x + allowed, lr.y, 255);
        // One more is too many. Lower left is the next tied corner.
        expect(CalmCorner.pick(image(ip)), "Lower Left", "White", 21);

        for (int level : new int[] {8, 32}) {
            ip = solid(0);
            for (int y = lr.y; y < lr.y + lr.height; y++)
                for (int x = lr.x; x < lr.x + 25; x++) ip.set(x, y, level);
            // Half 0 and half 8 spreads L* by 1.1, within two of the empty corners. With 32 it is about 6.
            if (level == 8) expect(CalmCorner.pick(image(ip)), "Lower Right", "White", 1.05 / (0.05 + 8.0 / 255 / 12.92));
            else expect(CalmCorner.pick(image(ip)), "Lower Left", "White", 21);
        }
    }

    private static void odd() {
        // A fifth of 256 times 0.2 nm is 1.02e-8 m.
        ImagePlus metres = new ImagePlus("metres", solid(0));
        metres.getCalibration().setUnit("m");
        metres.getCalibration().pixelWidth = 2e-10;
        Choice choice = CalmCorner.pick(metres);
        check(choice.label.equals("1e-8 m") && choice.bars[0].line.width == 50, choice.label);
        check(CalmCorner.pick(1.25, 0, image(solid(0))).label.equals("1.25 \u00b5m"), "a chosen width");
        // Five ways to write the micrometre are one unit.
        for (String name : new String[] {"um", "micron", "microns", "\u03bcm", "micrometer"}) {
            ImagePlus other = image(solid(0));
            other.getCalibration().setUnit(name);
            check(CalmCorner.pick(image(solid(0)), other).label.equals("50 \u00b5m"), name);
        }
        ImagePlus labelled = image(solid(0));
        labelled.setOverlay(new Overlay(new Roi(N - 40, N - 12, 6, 6)));
        // An arrow in the overlay takes the first corner.
        expect(CalmCorner.pick(labelled), "Lower Left", "White", 21);
        labelled.getOverlay().add(new Roi(0, 0, N, N));
        // With a frame around the whole picture the order stays.
        expect(CalmCorner.pick(labelled), "Lower Left", "White", 21);
        ImagePlus busy = image(cells(0, 1, 2, 3));
        busy.setOverlay(new Overlay(new Roi(N - 40, N - 12, 6, 6)));
        // No corner passes, and still the label is not covered.
        check(CalmCorner.pick(busy).corner.equals("Lower Left"), "a label in a busy picture");
        ImagePlus strip = image(new ByteProcessor(4000, 100));
        check(inside(strip, CalmCorner.pick(strip).bars[0]), "a long strip");
        FloatProcessor holes = new FloatProcessor(N, N);
        Arrays.fill((float[])holes.getPixels(), Float.NaN);
        holes.setMinAndMax(0, 1);
        // ImageJ shows a missing value as black.
        expect(CalmCorner.pick(image(holes)), "Lower Right", "White", 21);
        ImagePlus closed = image(solid(0));
        closed.flush();
        reject(closed, "no pixels");
        ImagePlus tilted = image(solid(0));
        tilted.getCalibration().pixelWidth = -1;
        reject(tilted, "Set Scale...");
    }

    private static void shared() {
        ImagePlus left = image(cells(0, 3));
        ImagePlus right = calibrated(image(cells(1, 3)), 0.5);
        // The first alone favours lower left, the second lower right. Only upper right is clear in both.
        expect(CalmCorner.pick(left, right), "Upper Right", "White", 21);
        // The narrow field spans 128 µm. Its 25.6 µm limit admits 20.
        check(CalmCorner.pick(right, left).width == 20, "narrower field sets shared width");
        // Opposite solid backgrounds give each ink a worst ratio of 1, so white wins the tie.
        expect(CalmCorner.pick(image(solid(0)), image(solid(255))), "Lower Right", "White", 1);
    }

    private static final class CountedStack extends VirtualStack {
        int reads, first, last;
        boolean even = true;

        CountedStack() {
            super(64, 64, 2000);
        }

        @Override
        public ImageProcessor getProcessor(int n) {
            if (reads == 0) first = n;
            else if (n - last < 5 || n - last > 6) even = false;
            reads++;
            last = n;
            return new ByteProcessor(64, 64);
        }
    }

    private static void virtual() {
        CountedStack source = new CountedStack();
        ImagePlus slide = calibrated(new ImagePlus("virtual", source), 1);
        source.reads = 0;
        source.even = true;
        Choice choice = CalmCorner.pick(slide);
        // 399 gaps span 1999 steps, so each gap is 5 or 6 with both endpoints present.
        check(source.reads == 400 && source.first == 1 && source.last == 2000 && source.even,
                "400 evenly spaced reads, got " + source.reads);
        // The report must count the sampled views once each.
        check(choice.bars[0].positionsRead == 400 && choice.bars[0].positions == 2000, "sampling report");
    }

    private static void run(ImagePlus image, String options) {
        Thread thread = Thread.currentThread();
        String oldName = thread.getName();
        ImagePlus previous = WindowManager.getTempCurrentImage();
        try {
            thread.setName("Run$_CalmScaleBarTest");
            WindowManager.setTempCurrentImage(image);
            Macro.setOptions(options);
            new Calm_Scale_Bar().run("");
        } finally {
            Macro.setOptions(null);
            WindowManager.setTempCurrentImage(previous);
            thread.setName(oldName);
        }
    }

    private static void editable() {
        ImagePlus slide = stackOf(cells(0), cells(1), cells(3));
        slide.setSlice(2);
        Roi selection = new Roi(12, 19, 31, 47);
        slide.setRoi(selection);
        slide.setDisplayRange(25, 195);
        byte[][] before = new byte[3][];
        for (int i = 0; i < 3; i++) before[i] = ((byte[])slide.getStack().getPixels(i + 1)).clone();
        Overlay overlay = new Overlay();
        Roi marker = new Roi(70, 80, 4, 4);
        overlay.add(marker, "marker");
        slide.setOverlay(overlay);
        run(slide, "width=10 font=8");
        run(slide, "width=50 font=9");
        Overlay result = slide.getOverlay();
        // The marker, one line and one label make three objects after two runs.
        check(result.size() == 3 && result.get(0) == marker && result.get(2) instanceof TextRoi
                && "|SB|".equals(result.get(1).getName()) && "|SB|".equals(result.get(2).getName()),
                "one editable bar and an untouched marker");
        // The second width is 50/1 pixels. Position zero covers every slice.
        check(result.get(1).getBounds().width == 50 && result.get(1).getPosition() == 0
                && result.get(2).getPosition() == 0, "replacement on all slices");
        // The second slice, original selection and both display endpoints must survive both runs.
        check(slide.getCurrentSlice() == 2 && slide.getRoi() == selection
                && selection.getBounds().equals(new Rectangle(12, 19, 31, 47))
                && slide.getDisplayRangeMin() == 25 && slide.getDisplayRangeMax() == 195, "image state");
        // An overlay leaves all three original byte arrays unchanged.
        for (int i = 0; i < 3; i++)
            check(Arrays.equals(before[i], (byte[])slide.getStack().getPixels(i + 1)), "pixels on slice " + (i + 1));
    }

    private static void batch() {
        ImagePlus a = image(cells(0, 3));
        ImagePlus b = calibrated(image(cells(1, 3)), 0.5);
        ImagePlus pixels = new ImagePlus("no scale", solid(0));
        ImagePlus other = image(solid(255));
        other.getCalibration().setUnit("mm");
        ImagePlus[] open = {a, b, pixels, other};
        Interpreter.batchMode = true;
        try {
            for (ImagePlus slide : open) Interpreter.addBatchModeImage(slide);
            run(a, "width=0 font=0 all");
            Rectangle first = a.getOverlay().get(0).getBounds();
            Rectangle second = b.getOverlay().get(0).getBounds();
            // The joint upper right has x > 128 and y < 128 in both panels.
            check(first.x > 128 && second.x > 128 && first.y < 128 && second.y < 128, "batch corner");
            // 20 µm occupies 20 and 40 pixels respectively, both with white ink.
            check(first.width == 20 && second.width == 40 && Color.WHITE.equals(a.getOverlay().get(0).getFillColor())
                    && Color.WHITE.equals(b.getOverlay().get(0).getFillColor()), "batch width and colour");
            // Neither pixels nor mm share the active image's µm scale.
            check(pixels.getOverlay() == null && other.getOverlay() == null, "skipped images");
        } finally {
            for (ImagePlus slide : open) Interpreter.removeBatchModeImage(slide);
            Interpreter.batchMode = false;
        }
    }

    private static void fractional() {
        ImagePlus slide = calibrated(image(cells(0, 1, 2, 3)), 0.01);
        run(slide, "width=0.5 font=9 background");
        Overlay overlay = slide.getOverlay();
        // Every disk spoils both colours, so the white tie winner gets a black backing.
        check(overlay.size() == 3 && Color.BLACK.equals(overlay.get(0).getFillColor())
                && Color.WHITE.equals(overlay.get(1).getFillColor()), "background for low contrast");
        // 0.5/0.01 is 50 pixels. The label must retain its decimal.
        check(overlay.get(1).getBounds().width == 50
                && ((TextRoi)overlay.get(2)).getText().trim().equals("0.5 µm"), "fractional label");
        ByteProcessor stripes = new ByteProcessor(128, 128);
        for (int i = 0; i < 128 * 128; i += 2) stripes.set(i, 255);
        ImagePlus small = image(stripes);
        run(small, "width=0 font=24 background");
        // The box stays in the picture when the type is large and the margin is small.
        check(new Rectangle(128, 128).contains(small.getOverlay().get(0).getBounds()) && small.getOverlay().size() == 3, "box in a small picture");
        // A third of the 9-pixel type on all four sides.
        Rectangle ink = overlay.get(1).getBounds().union(overlay.get(2).getBounds());
        check(overlay.get(0).getBounds().getSize().equals(new Dimension(ink.width + 6, ink.height + 6)), "box size");
    }
}
