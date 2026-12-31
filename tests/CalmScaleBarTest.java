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
        check(choice.bars[0].planesRead == 3 && slide.getCurrentSlice() == 2, "three planes, slice 2");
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

        ImagePlus overlap = stackOf(solid(160), solid(160));
        overlap.setDimensions(2, 1, 1);
        CompositeImage sum = new CompositeImage(overlap, CompositeImage.COMPOSITE);
        sum.setChannelLut(LUT.createLutFromColor(Color.WHITE), 1);
        sum.setChannelLut(LUT.createLutFromColor(Color.WHITE), 2);
        // 160 + 160 saturates at 255 in each RGB component of the single merged view.
        expect(CalmCorner.pick(sum), "Lower Right", "Black", 21);

        ImagePlus multi = stackOf(solid(0), cells(0), solid(0), cells(1),
                solid(0), solid(0), solid(0), cells(2));
        multi.setDimensions(2, 2, 2);
        CompositeImage gray = new CompositeImage(multi, CompositeImage.GRAYSCALE);
        gray.setPosition(1, 2, 2);
        gray.getActiveChannels()[1] = true;
        Choice choice = CalmCorner.pick(gray);
        // Only the upper left stays dark across the second channel's three visits.
        expect(choice, "Upper Left", "White", 21);
        // Two channels times two slices times two frames give eight views. C1 Z2 T2 is index 7.
        check(choice.bars[0].planesRead == 8 && gray.getCurrentSlice() == 7 && gray.getChannel() == 1,
                "grayscale C, Z and T");
        gray.getActiveChannels()[1] = false;
        // Channel 1 is blank on all four z and t combinations.
        expect(CalmCorner.pick(gray), "Lower Right", "White", 21);
        CompositeImage color = new CompositeImage(pair, CompositeImage.COLOR);
        color.getActiveChannels()[1] = true;
        // Black and green in separate views give black 1 and white 1.05/0.7652 at worst.
        expect(CalmCorner.pick(color), "Lower Right", "White", 1.05 / 0.7652);
    }

    private static void sizes() {
        Choice tiny = CalmCorner.pick(image(new ByteProcessor(40, 40)));
        // A fifth is 8 µm, so 5 is the largest allowed width.
        check(tiny.width == 5 && new Rectangle(40, 40).contains(tiny.bars[0].bounds), "tiny image");
        Choice wide = CalmCorner.pick(image(new ByteProcessor(4096, 256)));
        // A fifth is 819.2 µm. The 500 µm bar needs 500 pixels.
        check(wide.width == 500 && wide.bars[0].bounds.width == 500
                && new Rectangle(4096, 256).contains(wide.bars[0].bounds), "wide image");
        // A 5-pixel height cannot hold even the 6-pixel minimum type.
        reject(image(new ByteProcessor(100, 5)), "do not fit");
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
        ImagePlus slide = image(ip);
        // (256 + 256) / 100
        int margin = 5;
        int bottom = N - margin - 13;
        Rectangle lr = new Rectangle(N - margin - 50, bottom, 50, 13);
        // At 256 pixels, the 50-pixel bar beats the label width. Height is 2 + floor(9*1.25).
        check(CalmCorner.pick(slide).bars[0].bounds.equals(lr), "native box geometry");
        for (int corner = 0; corner < 4; corner++) {
            int x = corner % 2 == 0 ? lr.x : margin;
            int y = corner < 2 ? bottom : margin;
            for (int i = 0; i < 32; i++) ip.set(x + i, y, 255);
        }
        // 32 of 650 can fail because 618/650 is above 95%.
        expect(CalmCorner.pick(slide), "Lower Right", "White", 21);
        ip.set(lr.x + 32, bottom, 255);
        // 617/650 is below 95%. Lower left is the next tied corner.
        expect(CalmCorner.pick(slide), "Lower Left", "White", 21);

        ip = solid(0);
        for (int y = lr.y; y < lr.y + lr.height; y++)
            for (int x = lr.x; x < lr.x + 25; x++) ip.set(x, y, 8);
        // Half 0 and half 8 gives L* deviation 1.10, within two of the empty corners.
        expect(CalmCorner.pick(image(ip)), "Lower Right", "White",
                1.05 / (0.05 + 8.0 / 255 / 12.92));
        for (int y = lr.y; y < lr.y + lr.height; y++)
            for (int x = lr.x; x < lr.x + 25; x++) ip.set(x, y, 32);
        // Half 0 and half 32 gives L* deviation about 6.1, so the empty lower left wins.
        expect(CalmCorner.pick(image(ip)), "Lower Left", "White", 21);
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
                "400 evenly spaced processor reads, got " + source.reads);
        // The report must count the sampled views once each.
        check(choice.bars[0].planesRead == 400 && choice.bars[0].totalPlanes == 2000, "sampling report");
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
        // The marker plus one native line and one native label make three objects after two runs.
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
        // The backing adds max(2,50/20) pixels on all four sides to a 50 by 13 box.
        check(overlay.get(0).getBounds().getSize().equals(new java.awt.Dimension(54, 17)), "padded dimensions");
    }
}
