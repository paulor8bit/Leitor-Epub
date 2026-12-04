#!/bin/bash
# Builds ChatLivro.apk without Android Studio and copies it to the Download folder.
set -e
cd "$(dirname "$0")"
ANDROID_JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
rm -rf build && mkdir -p build/classes build/apk/lib/arm64-v8a

# Natural voice engine (sherpa-onnx, local neural TTS). 1.13.x still bundles espeak-ng, which Piper voices need.
SHERPA_VER=1.13.8
SHERPA_SO=third_party/libsherpa-onnx-jni-$SHERPA_VER.so
if [ ! -f "$SHERPA_SO" ]; then
  echo "[0/6] downloading sherpa-onnx $SHERPA_VER"
  mkdir -p third_party
  curl -fL -o third_party/sherpa.aar \
    https://github.com/k2-fsa/sherpa-onnx/releases/download/v$SHERPA_VER/sherpa-onnx-static-link-onnxruntime-$SHERPA_VER.aar
  unzip -p third_party/sherpa.aar jni/arm64-v8a/libsherpa-onnx-jni.so > "$SHERPA_SO"
  rm third_party/sherpa.aar
fi
cp "$SHERPA_SO" build/apk/lib/arm64-v8a/libsherpa-onnx-jni.so

echo "[1/6] icon"
java -Djava.awt.headless=true tools/MakeIcon.java res/mipmap-xxxhdpi/ic_launcher.png

echo "[2/6] resources"
aapt package -f -M AndroidManifest.xml -S res -I "$ANDROID_JAR" -F build/unsigned.apk

echo "[3/6] java"
javac -source 8 -target 8 -nowarn -Xlint:-options -encoding UTF-8 \
  -bootclasspath "$ANDROID_JAR" -d build/classes src/com/chatlivro/*.java src/com/k2fsa/sherpa/onnx/*.java

echo "[4/6] dex"
dalvik-exchange --dex --min-sdk-version=23 --output=build/classes.dex build/classes
cp build/classes.dex build/apk/
(cd build/apk && aapt add ../unsigned.apk classes.dex lib/arm64-v8a/libsherpa-onnx-jni.so >/dev/null)

echo "[5/6] align + sign"
zipalign -f -p 4 build/unsigned.apk build/aligned.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android \
  -keypass android -alias chatlivro -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=ChatLivro" >/dev/null 2>&1
apksigner sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out build/ChatLivro.apk build/aligned.apk

echo "[6/6] done: build/ChatLivro.apk"
# Optional: copy the APK somewhere else, e.g. COPY_APK_TO=/sdcard/Download ./build.sh
if [ -n "$COPY_APK_TO" ]; then
  timeout 60 cp build/ChatLivro.apk "$COPY_APK_TO/ChatLivro.apk" || echo "copy to $COPY_APK_TO timed out"
  timeout 20 ls -la "$COPY_APK_TO/ChatLivro.apk" || true
fi
