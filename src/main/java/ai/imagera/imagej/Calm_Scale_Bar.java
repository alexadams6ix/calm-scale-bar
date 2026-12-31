package ai.imagera.imagej;

import ij.IJ;
import ij.ImagePlus;
import ij.Macro;
import ij.WindowManager;
import ij.gui.GenericDialog;
import ij.gui.Overlay;
import ij.gui.TextRoi;
import ij.plugin.PlugIn;
import ij.plugin.frame.Recorder;

import java.util.ArrayList;
import java.util.List;

public final class Calm_Scale_Bar implements PlugIn {
    private static final String TITLE = "Calm Scale Bar";

    @Override
    public void run(String arg) {
        // The first version whose Scale Bar command labels every width correctly.
        if (IJ.versionLessThan("1.54f")) return;
        ImagePlus current = WindowManager.getCurrentImage();
        if (current == null) {
            IJ.noImage();
            return;
        }
        String reason = CalmCorner.skipReason(current, current);
        if (reason != null) {
            message(current.getTitle() + ". " + reason);
            return;
        }

        GenericDialog dialog = new GenericDialog(TITLE);
        dialog.addNumericField("Width", 0, 0, 8, current.getCalibration().getUnit());
        dialog.addNumericField("Font size", 0, 0, 8, "pixels");
        dialog.addMessage("Enter 0 for automatic width or font size.");
        dialog.addCheckbox("All open images, same corner", false);
        dialog.addCheckbox("Background box if no corner is calm", false);
        dialog.showDialog();
        if (dialog.wasCanceled()) return;

        double width = dialog.getNextNumber();
        double font = dialog.getNextNumber();
        boolean all = dialog.getNextBoolean();
        boolean background = dialog.getNextBoolean();
        if (dialog.invalidNumber() || !Double.isFinite(width) || width < 0
                || font < 0 || font != (int)font) {
            message("Enter a non-negative width and a whole font size of zero or more.");
            return;
        }

        List<ImagePlus> images = new ArrayList<>();
        images.add(current);
        int[] ids = all ? WindowManager.getIDList() : null;
        if (ids != null) {
            for (int id : ids) {
                ImagePlus image = WindowManager.getImage(id);
                if (image == null || image == current) continue;
                reason = CalmCorner.skipReason(image, current);
                if (reason == null) images.add(image);
                else IJ.log(image.getTitle() + " skipped. " + reason);
            }
        }

        try {
            CalmCorner.Choice choice = CalmCorner.pick(width, (int)font, background,
                    images.toArray(new ImagePlus[0]));
            for (CalmCorner.Bar bar : choice.bars) {
                apply(choice, bar);
                log(choice, bar);
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            message(e.getMessage());
        }
    }

    private static void message(String text) {
        if (IJ.isMacro() || Macro.getOptions() != null) IJ.log(TITLE + ". " + text);
        else IJ.showMessage(TITLE, text);
    }

    private static void apply(CalmCorner.Choice choice, CalmCorner.Bar bar) {
        String options = "width=" + choice.widthOption + " height=" + choice.widthOption
                + " thickness=" + bar.thickness + " font=" + bar.fontSize
                + " color=" + choice.color + " background=" + choice.background
                + " location=[" + choice.corner + "] horizontal bold overlay";
        // Only the outer command belongs in the recording. IJ.run clears the caller's options.
        boolean recording = Recorder.record;
        String previous = Macro.getOptions();
        try {
            Recorder.record = false;
            IJ.run(bar.image, "Scale Bar...", options);
        } finally {
            Recorder.record = recording;
            Macro.setOptions(previous);
        }

        Overlay overlay = bar.image.getOverlay();
        int last = overlay == null ? -1 : overlay.size() - 1;
        if (last < 1 || !"|SB|".equals(overlay.get(last).getName())
                || !(overlay.get(last) instanceof TextRoi))
            throw new IllegalStateException("ImageJ could not add a scale bar to " + bar.image.getTitle() + ".");
    }

    private static void log(CalmCorner.Choice choice, CalmCorner.Bar bar) {
        String count = bar.planesRead == bar.totalPlanes ? bar.planesRead + (bar.planesRead == 1 ? " plane" : " planes")
                : "sampled " + bar.planesRead + " of " + bar.totalPlanes + " planes evenly, first and last included";
        String note = "";
        if (!choice.background.equals("None"))
            note = ". No corner is calm. Added a " + choice.background.toLowerCase(java.util.Locale.ROOT)
                    + " background box to improve contrast.";
        else if (choice.contrast < 3)
            note = ". No corner is calm. A background box helps.";
        IJ.log(bar.image.getTitle() + " | " + choice.widthOption + " " + choice.unit
                + " | " + choice.corner + " | " + choice.color
                + " | contrast " + IJ.d2s(bar.contrast, 2) + ":1 | " + count + note);
    }
}
