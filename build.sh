#!/bin/sh
set -eu

: "${IJ_JAR:?Set IJ_JAR to the path of ij.jar}"
cd "$(dirname "$0")"
mkdir -p build/classes
javac -encoding UTF-8 -source 8 -target 8 -classpath "$IJ_JAR" \
    -d build/classes src/main/java/ai/imagera/imagej/*.java
jar cf build/Calm_Scale_Bar.jar -C build/classes ai -C src/main/resources plugins.config
