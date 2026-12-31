package ai.imagera.imagej;

import ij.IJ;
import ij.ImagePlus;
import ij.WindowManager;
import ij.gui.GenericDialog;
import ij.gui.Overlay;
import ij.gui.Roi;
import ij.gui.TextRoi;
import ij.plugin.PlugIn;
import ij.plugin.frame.Recorder;

import java.awt.Color;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

public final class Calm_Scale_Bar implements PlugIn {
    private static final String TITLE = "Calm Scale Bar";

    @Override
    public void run(String arg) {
        if (IJ.versionLessThan("1.53t")) return;
        ImagePlus current = WindowManager.getCurrentImage();
        if (current == null) {
            Recorder.disableCommandRecording();
            IJ.noImage();
            return;
        }
        String unit = CalmCorner.unit(current);
        String reason = CalmCorner.skipReason(current, unit);
        if (reason != null) {
            refuse(current.getTitle() + ": " + reason);
            return;
        }

        GenericDialog dialog = new GenericDialog(TITLE);
        dialog.addNumericField("Width", 0, 0, 8, unit);
        dialog.addNumericField("Font size", 0, 0, 8, "pixels");
        dialog.addMessage("0 = automatic");
        dialog.addCheckbox("All open images, same corner", false);
        dialog.addCheckbox("Background box if no corner is calm", false);
        dialog.showDialog();
        if (dialog.wasCanceled()) {
            Recorder.disableCommandRecording();
            return;
        }
        double width = dialog.getNextNumber();
        double font = dialog.getNextNumber();
        boolean all = dialog.getNextBoolean();
        boolean box = dialog.getNextBoolean();
        if (dialog.invalidNumber()) {
            refuse(dialog.getErrorMessage());
            return;
        }

        List<ImagePlus> images = new ArrayList<>();
        images.add(current);
        int[] open = all ? WindowManager.getIDList() : null;
        if (open != null) {
            for (int id : open) {
                ImagePlus image = WindowManager.getImage(id);
                if (image == null || image == current) continue;
                reason = CalmCorner.skipReason(image, unit);
                if (reason == null) images.add(image);
                else IJ.log(image.getTitle() + " skipped: " + reason);
            }
        }
        try {
            CalmCorner.Choice choice = CalmCorner.pick(width, (int)font, images.toArray(new ImagePlus[0]));
            boolean boxed = box && choice.contrast < CalmCorner.WEAK;
            for (CalmCorner.Bar bar : choice.bars) {
                draw(choice, bar, boxed);
                log(choice, bar, boxed);
            }
        } catch (IllegalArgumentException e) {
            refuse(e.getMessage());
        }
    }

    private static void refuse(String text) {
        Recorder.disableCommandRecording();
        if (IJ.isMacro()) IJ.log(TITLE + ": " + text);
        else IJ.showMessage(TITLE, text);
    }

    private static void draw(CalmCorner.Choice choice, CalmCorner.Bar bar, boolean boxed) {
        Color ink = choice.color.equals("White") ? Color.WHITE : Color.BLACK;
        Overlay overlay = bar.image.getOverlay();
        if (overlay == null) overlay = new Overlay();
        overlay.remove(CalmCorner.NAME);
        if (boxed) {
            Rectangle area = bar.line.union(bar.text);
            int room = Math.min(Math.min(area.x, area.y), Math.min(bar.image.getWidth() - area.x - area.width,
                    bar.image.getHeight() - area.y - area.height));
            int edge = Math.min(room, bar.font.getSize() / 3);
            area.grow(edge, edge);
            overlay.add(filled(area, ink == Color.WHITE ? Color.BLACK : Color.WHITE), CalmCorner.NAME);
        }
        overlay.add(filled(bar.line, ink), CalmCorner.NAME);
        TextRoi text = new TextRoi(bar.text.x, bar.text.y, choice.label, bar.font);
        text.setAntialiased(true);
        text.setStrokeColor(ink);
        overlay.add(text, CalmCorner.NAME);
        bar.image.setOverlay(overlay);
    }

    private static Roi filled(Rectangle area, Color color) {
        Roi roi = new Roi(area);
        roi.setFillColor(color);
        return roi;
    }

    private static void log(CalmCorner.Choice choice, CalmCorner.Bar bar, boolean boxed) {
        String line = bar.image.getTitle() + ": " + choice.label + ", " + choice.corner.toLowerCase() + ", " + choice.color.toLowerCase();
        if (boxed) line += " on a box, because no corner is calm";
        else line += ", contrast " + IJ.d2s(bar.contrast, 1) + (choice.contrast < CalmCorner.WEAK
                ? ". No corner is calm. A background box helps" : "");
        if (bar.positionsRead < bar.positions) line += ". Looked at " + bar.positionsRead + " of " + bar.positions + " positions";
        if (!CalmCorner.squarePixels(bar.image)) line += ". The pixels are not square: the bar is true across, not up and down";
        IJ.log(line + ".");
    }
}
