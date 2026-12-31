#!/bin/bash
# TVKit APK build (aapt2 + javac + d8 + zipalign + apksigner)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
W="$(dirname "$ROOT")"
SDK="$W/androidsdk"
AJ="$SDK/platforms/android-34/android.jar"
BT="$SDK/build-tools/34.0.0"
D8="$SDK/build-tools/36.0.0/d8"
APP="$ROOT/app"
OUT="$ROOT/build"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
mkdir -p "$APP/assets"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJ" --manifest "$APP/AndroidManifest.xml" --java "$OUT/gen" -A "$APP/assets" "$OUT/res.zip" --min-sdk-version 29 --target-sdk-version 34 --version-code 1 --version-name 1.0
rm -rf "$OUT/classes" "$OUT/dex"; mkdir -p "$OUT/classes" "$OUT/dex"
find "$APP/java" "$OUT/gen" -name "*.java" > "$OUT/sources.txt"
if ! javac -source 11 -target 11 -encoding UTF-8 -classpath "$AJ" -d "$OUT/classes" @"$OUT/sources.txt" > "$OUT/javac.log" 2>&1; then
  cat "$OUT/javac.log"
  echo "javac failed"
  exit 1
fi
grep -v "^warning:" "$OUT/javac.log" || true
"$D8" --lib "$AJ" --min-api 29 --output "$OUT/dex" $(find "$OUT/classes" -name "*.class")
( cd "$OUT/dex" && zip -q -j ../base.apk classes.dex >/dev/null )
"$BT/zipalign" -f 4 "$OUT/base.apk" "$OUT/aligned.apk"
KS="$OUT/tvkit.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias tvkit -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname "CN=TVKit, O=TVKit, C=CN" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --ks-key-alias tvkit --out "$OUT/TVKit.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify "$OUT/TVKit.apk"
echo "OK: $OUT/TVKit.apk ($(stat -c %s "$OUT/TVKit.apk") bytes)"