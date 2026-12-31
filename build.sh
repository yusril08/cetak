#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk-17.0.21.1+2}"
SDK="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
export PATH="$JAVA_HOME/bin:$PATH"
VERSION_CODE="${1:-1}"
VERSION_NAME="${2:-1.0}"

rm -rf build && mkdir -p build/classes build/dex
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  -A assets \
  build/res.zip
find src -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR" \
  -d build/classes @build/sources.txt
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class')
cp build/unsigned.apk build/app.apk
(cd build/dex && zip -q ../app.apk classes.dex)
"$BT/zipalign" -f 4 build/app.apk build/aligned.apk
if [ ! -f cetak.keystore ]; then
  keytool -genkeypair -keystore cetak.keystore -alias cetak \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass cetaksenja -keypass cetaksenja \
    -dname "CN=Cetak, O=Senja, C=ID"
fi
"$BT/apksigner" sign --ks cetak.keystore --ks-pass pass:cetaksenja \
  --key-pass pass:cetaksenja --out Cetak.apk build/aligned.apk
"$BT/apksigner" verify Cetak.apk
ls -l Cetak.apk
