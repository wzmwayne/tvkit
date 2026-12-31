#!/bin/bash
# Rebuild the TVKit WebView provider overlay (priority 9999) used to register
# third-party system WebViews (e.g. Thorium WebView) in config_webview_packages.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
W="$(cd "$ROOT/../../.." && pwd)"
SDK="${ANDROID_SDK:-$W/androidsdk}"
AJ="$SDK/platforms/android-34/android.jar"
BT="$SDK/build-tools/34.0.0"
KS="${KS:-$W/tvkit/build/tvkit.keystore}"
OUT="$ROOT/out"
mkdir -p "$OUT"
"$BT/aapt2" compile --dir "$ROOT/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/overlay.apk" -I "$AJ" --manifest "$ROOT/AndroidManifest.xml" "$OUT/res.zip" --min-sdk-version 29 --target-sdk-version 34
"$BT/zipalign" -f 4 "$OUT/overlay.apk" "$OUT/aligned.apk"
if [ -z "$TVKIT_KS_PASS" ]; then
  printf "keystore password: "
  read -rs TVKIT_KS_PASS
  echo
  export TVKIT_KS_PASS
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass env:TVKIT_KS_PASS --ks-key-alias tvkit --out "$OUT/treble-overlay-tvkit-thorium.apk" "$OUT/aligned.apk"
echo "OK: $OUT/treble-overlay-tvkit-thorium.apk"
