#!/bin/bash
set -e
cd "$(dirname "$0")"
export JAVA_HOME=$HOME/android/jdk-17.0.21.1+2
export PATH=$JAVA_HOME/bin:$PATH
SDK=$HOME/android/sdk
BT=$SDK/build-tools/34.0.0
AJAR=$SDK/platforms/android-34/android.jar
rm -rf build && mkdir -p build/classes build/dex
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -o build/unsigned.apk -I $AJAR --manifest AndroidManifest.xml build/res.zip --java build/gen
javac -encoding UTF-8 -source 17 -target 17 -cp $AJAR -d build/classes $(find src build/gen -name '*.java')
$BT/d8 --lib $AJAR --output build/dex $(find build/classes -name '*.class')
cd build && zip -q unsigned.apk -j dex/classes.dex && cd ..
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
$BT/apksigner sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out watermark-camera-v35.apk build/aligned.apk
$BT/apksigner verify watermark-camera-v35.apk && echo BUILD_OK
ls -l watermark-camera-v35.apk
