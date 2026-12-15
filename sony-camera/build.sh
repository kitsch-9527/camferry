#!/bin/bash
set -eu
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
tools="$sdk/build-tools/35.0.0"
jar="$sdk/platforms/android-34/android.jar"
mkdir -p build/classes
javac -encoding UTF-8 --release 8 -classpath "$jar" -d build/classes src/*.java
"$tools/d8" --min-api 10 --lib "$jar" --output build build/classes/dev/camferry/camera/*.class
"$tools/aapt" package -f -M AndroidManifest.xml -S res -A assets -I "$jar" -F build/base.apk
cd build
"$tools/aapt" add base.apk classes.dex
"$tools/zipalign" -f 4 base.apk aligned.apk
"$tools/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --ks-key-alias androiddebugkey --v1-signing-enabled true --v2-signing-enabled false --v3-signing-enabled false --out CamFerry-Camera.apk aligned.apk
"$tools/apksigner" verify --min-sdk-version 10 --max-sdk-version 16 CamFerry-Camera.apk
