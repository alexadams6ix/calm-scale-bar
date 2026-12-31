# Calm Scale Bar

Calm Scale Bar finds a quiet corner of a microscope image.
It puts a black or white scale bar there, as an overlay on every slice.
Your pixels stay as they are.

| ImageJ's default corner | The corner Calm Scale Bar picked |
|---|---|
| ![Nuclei with a scale bar in the lower right corner, on top of bright nuclei](docs/nuclei-lower-right.jpg) | ![The same nuclei with the scale bar in the upper right corner, where it is easy to read](docs/nuclei-calm.jpg) |

Image: nuclei of U2OS cells, [BBBC039v1](https://bbbc.broadinstitute.org/BBBC039), Broad Bioimage Benchmark Collection (Ljosa et al., Nature Methods, 2012), CC0.

## Install

You need Fiji, or ImageJ 1.53t or later with Java 8 or later.

- In Fiji, open **Help > Update...** and click **Manage update sites**, then **Add unlisted site**.
  Name it `CalmScaleBar` and enter the URL `https://alexadams6ix.github.io/calm-scale-bar/`.
  Click **Apply and Close**, then **Apply changes**, and restart Fiji.
- Or put `Calm_Scale_Bar.jar` in the `plugins` folder and restart ImageJ.

To build the jar, set `IJ_JAR` to the path of `ij.jar` and run `./build.sh` with a JDK.
The jar goes in `build/`.

## Use

1. Open a calibrated image. If it has no scale, use **Analyze > Set Scale...** first.
2. Choose **Analyze > Tools > Calm Scale Bar...**.
3. Set the width in the image's unit and the font size in pixels.
   Leave either at 0 for automatic sizing.
4. Click **OK**. Check the result and the Log.

Automatic width is the largest 1, 2 or 5 times a power of ten that fits in a fifth of the field.
**All open images, same corner** shares the width, corner and colour.
The narrowest field sets the automatic width.
Images need the same unit as the active image.
The Log names skipped images and gives the reason.

**Background box if no corner is calm** puts a black or white box behind the bar if the best contrast is below 3 to 1.
Run Calm Scale Bar again to replace the bar.
ImageJ's own **Analyze > Tools > Scale Bar...** replaces it too.

## Macro

```ijm
run("Calm Scale Bar...", "width=0 font=0 all background");
```

Omit `all` to use only the active image.
Omit `background` to leave the background clear.
Scripts can call `ai.imagera.imagej.CalmCorner.pick(image)` without opening a window.
The result includes `corner`, `color`, `width`, `contrast` and a `bars` entry for each image.

## How it chooses

It looks at the pixels under the bar and its label in each corner, on every slice, the way ImageJ shows them.
A corner passes if 95% of those pixels have a contrast of at least 4.5 to 1 with white or with black.
Of the corners that pass, it takes one where the lightness varies least.
Corners less than two L* units apart count as equal, and then the order is lower right, lower left, upper right, upper left.
A corner where the overlay already holds something, such as a label or an arrow, comes last.
If no corner passes, it takes the corner and colour with the best contrast.

## Limits

It does not know what a cell is.
It does not check your scale.
Of a stack with more than 400 slices or time points, it looks at 400 that are evenly spaced, and it can miss a cell between them.
In Composite mode it looks at the channels you have switched on. In Color and Grayscale modes it looks at every channel.
The bar is horizontal. If the pixels aren't square, the Log says so.

## Licence

[MIT](LICENSE)

## Who makes it

The [imagera.ai Team](https://imagera.ai/). We put a lot of words on pictures. The code was written with AI assistance.
