#!/bin/bash
# Builds ChatLivro.apk without Android Studio and copies it to the Download folder.
set -e
cd "$(dirname "$0")"
ANDROID_JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
rm -rf build && mkdir -p build/classes

echo "[1/6] icon"
java -Djava.awt.headless=true tools/MakeIcon.java res/mipmap-xxxhdpi/ic_launcher.png

echo "[2/6] resources"
aapt package -f -M AndroidManifest.xml -S res -I "$ANDROID_JAR" -F build/unsigned.apk

echo "[3/6] java"
javac -source 8 -target 8 -nowarn -Xlint:-options -encoding UTF-8 \
  -bootclasspath "$ANDROID_JAR" -d build/classes src/com/chatlivro/*.java

echo "[4/6] dex"
dalvik-exchange --dex --min-sdk-version=23 --output=build/classes.dex build/classes
(cd build && aapt add unsigned.apk classes.dex >/dev/null)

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
