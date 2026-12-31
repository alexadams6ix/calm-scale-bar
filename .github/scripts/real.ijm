// Runs the command on ImageJ's own sample pictures and saves what a reader would see.
#@ String out
setBatchMode(true);
base = "https://imagej.net/images/";
names = newArray("FluorescentCells.zip", "hela-cells.zip", "blobs.gif", "embryos.jpg", "t1-head.zip", "confocal-series.zip", "Cell_Colony.jpg", "TEM_filter_sample.jpg");
for (i = 0; i < names.length; i++) {
	open(base + names[i]);
	getPixelSize(unit, w, h);
	if (unit == "pixel" || unit == "pixels") run("Set Scale...", "distance=5 known=1 unit=um");
	before = getValue("Mean raw");
	run("Calm Scale Bar...", "width=0 font=0");
	if (Overlay.size > 0 && getValue("Mean raw") == before) print("OK " + names[i] + " overlay " + Overlay.size);
	else print("FAILED " + names[i] + " overlay " + Overlay.size);
	run("Flatten");
	saveAs("png", out + replace(names[i], ".", "-") + ".png");
	close("*");
}
log = getInfo("log");
print(log);
run("Quit");
