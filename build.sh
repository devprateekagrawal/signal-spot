#!/usr/bin/env bash
# Build Signal Spot APK with plain SDK tools (no Gradle). Run with bash (Git Bash on Windows, Linux, macOS).
set -euo pipefail
cd "$(dirname "$0")"
# Needs a JDK 17+ (JAVA_HOME or java on PATH) and an Android SDK (ANDROID_HOME, or the default Windows location).
[ -n "${JAVA_HOME:-}" ] && export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$LOCALAPPDATA/Android/Sdk}}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
JAR="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)/android.jar"
EXE=""; [ -f "$BT/aapt2.exe" ] && EXE=".exe"
rm -rf build; mkdir -p build/classes build/dex
"$BT/aapt2$EXE" link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml --min-sdk-version 29 --target-sdk-version 31
javac -encoding UTF-8 --release 11 -classpath "$JAR" -d build/classes $(find src -name '*.java')
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 29 --lib "$JAR" --output build/dex $(find build/classes -name '*.class')
cp build/base.apk build/unsigned.apk
(cd build/dex && jar uf ../unsigned.apk classes.dex)
"$BT/zipalign$EXE" -f 4 build/unsigned.apk build/aligned.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias signalspot -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Signal Spot" >/dev/null 2>&1
java -jar "$BT/lib/apksigner.jar" sign --ks debug.keystore --ks-pass pass:android --ks-key-alias signalspot --out build/SignalSpot.apk build/aligned.apk
java -jar "$BT/lib/apksigner.jar" verify build/SignalSpot.apk && echo "OK: build/SignalSpot.apk"
