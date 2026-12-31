# Calm Scale Bar

Calm Scale Bar finds a quiet corner of a microscope image.
It asks ImageJ to add a black or white scale bar as an editable overlay.
The bar appears on every slice.

## Install

You need Fiji, or ImageJ 1.54f or later with Java 8 or later.

- In Fiji, open **Help > Update... > Manage update sites**.
  Add **Calm Scale Bar** with the URL `https://alexadams6ix.github.io/calm-scale-bar/`.
  Enable the site, apply changes and restart Fiji.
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

**Background box if no corner is calm** adds a contrasting box if the best ratio is below 3 to 1.
The Log reports contrast against the original image.
Use **Analyze > Tools > Scale Bar...** to edit the bar.
Run Calm Scale Bar again to replace it.

## Macro

```ijm
run("Calm Scale Bar...", "width=0 font=0 all background");
```

Omit `all` to use only the active image.
Omit `background` to leave the background clear.
Scripts can call `ai.imagera.imagej.CalmCorner.pick(image)` without opening a window.
The result includes `corner`, `color`, `width`, `contrast` and a `bars` entry for each image.

## How it chooses

In each corner, it checks the displayed pixels under the bar and label.
Where 95% reach 4.5 to 1 contrast on every sampled plane, the least variation in lightness wins.
If no corner passes, it picks the colour and corner with the highest minimum contrast.

## Limits

It does not know what a cell is.
It does not check your scale.
It checks up to 400 evenly spaced planes per image, including the first and last.
It can miss a cell between them.
Composite mode adds the visible channels.
Color and Grayscale modes check active channels separately.

## Licence

[MIT](LICENSE)

## Who makes it

The [imagera.ai Team](https://imagera.ai/). We put a lot of words on pictures. The code was written with AI assistance.
