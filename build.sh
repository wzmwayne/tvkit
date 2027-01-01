#!/bin/bash
# TVKit APK build (aapt2 + javac + d8 + zipalign + apksigner)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
W="$(dirname "$ROOT")"
SDK="${SDK:-$W/androidsdk}"
AJ="$SDK/platforms/android-34/android.jar"
BT="${BT:-$SDK/build-tools/34.0.0}"
D8="${D8:-$SDK/build-tools/36.0.0/d8}"
APP="$ROOT/app"
OUT="$ROOT/build"
VERSION_CODE="${VERSION_CODE:-$(sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' "$APP/AndroidManifest.xml" | head -n1)}"
VERSION_NAME="${VERSION_NAME:-$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$APP/AndroidManifest.xml" | head -n1)}"
if [ -z "$VERSION_CODE" ] || [ -z "$VERSION_NAME" ]; then echo "versionCode/versionName missing in manifest" >&2; exit 2; fi
MIN_SDK="${MIN_SDK:-$(sed -n 's/.*android:minSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$APP/AndroidManifest.xml" | head -n1)}"
TARGET_SDK="${TARGET_SDK:-$(sed -n 's/.*android:targetSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$APP/AndroidManifest.xml" | head -n1)}"
if [ -z "$MIN_SDK" ] || [ -z "$TARGET_SDK" ]; then echo "minSdkVersion/targetSdkVersion missing in manifest" >&2; exit 2; fi
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
mkdir -p "$APP/assets"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJ" --manifest "$APP/AndroidManifest.xml" --java "$OUT/gen" -A "$APP/assets" "$OUT/res.zip" --min-sdk-version "$MIN_SDK" --target-sdk-version "$TARGET_SDK" --version-code "$VERSION_CODE" --version-name "$VERSION_NAME"
rm -rf "$OUT/classes" "$OUT/dex"; mkdir -p "$OUT/classes" "$OUT/dex"
find "$APP/java" "$OUT/gen" -name "*.java" > "$OUT/sources.txt"
if ! javac -source 11 -target 11 -encoding UTF-8 -classpath "$AJ" -d "$OUT/classes" @"$OUT/sources.txt" > "$OUT/javac.log" 2>&1; then
  cat "$OUT/javac.log"
  echo "javac failed"
  exit 1
fi
grep -v "^warning:" "$OUT/javac.log" || true
"$D8" --lib "$AJ" --min-api "$MIN_SDK" --output "$OUT/dex" $(find "$OUT/classes" -name "*.class")
( cd "$OUT/dex" && zip -q -j ../base.apk classes.dex >/dev/null )
"$BT/zipalign" -f 4 "$OUT/base.apk" "$OUT/aligned.apk"

if [ "${SKIP_SIGN:-0}" = "1" ]; then
  cp "$OUT/aligned.apk" "$OUT/TVKit-unsigned.apk"
  echo "UNSIGNED: $OUT/TVKit-unsigned.apk ($(stat -c %s "$OUT/TVKit-unsigned.apk") bytes)"
  exit 0
fi
# ---- signing -------------------------------------------------------------
# The keystore password is never stored in this script. Resolution order:
#   1) TVKIT_KS_PASS in the environment   (e.g. export TVKIT_KS_PASS=... )
#   2) ~/.config/tvkit/ks.pass           (first line, chmod 600 recommended)
#   3) pass show tvkit/keystore          (password-store if installed)
#   4) interactive prompt (read -s, once per build)
KS="${KS:-$OUT/tvkit.keystore}"
ALIAS="tvkit"
TVKIT_KS_PASS="${TVKIT_KS_PASS:-}"
resolve_ks_pass() {
  if [ -n "$TVKIT_KS_PASS" ]; then export TVKIT_KS_PASS; return 0; fi
  local f="$HOME/.config/tvkit/ks.pass"
  if [ -f "$f" ]; then
    TVKIT_KS_PASS="$(head -n1 "$f")"
    export TVKIT_KS_PASS
    return 0
  fi
  if command -v pass >/dev/null 2>&1; then
    local v
    if v="$(pass show tvkit/keystore 2>/dev/null | head -n1)" && [ -n "$v" ]; then
      TVKIT_KS_PASS="$v"
      export TVKIT_KS_PASS
      return 0
    fi
  fi
  printf "TVKit keystore password: "
  read -rs TVKIT_KS_PASS
  echo
  export TVKIT_KS_PASS
}
if [ ! -f "$KS" ]; then
  echo "== creating new keystore (you will be asked for a password) =="
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -alias "$ALIAS" -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=TVKit, O=TVKit, C=CN"
  chmod 600 "$KS"
fi
resolve_ks_pass
"$BT/apksigner" sign --ks "$KS" --ks-pass env:TVKIT_KS_PASS --ks-key-alias "$ALIAS" --out "$OUT/TVKit.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify "$OUT/TVKit.apk"
unset TVKIT_KS_PASS
echo "OK: $OUT/TVKit.apk ($(stat -c %s "$OUT/TVKit.apk") bytes)"
