#!/bin/bash
# Install TVKit without flashing a firmware image.
# Modes:
#   system (default): push TVKit APK + daemons into /system via adb root + remount rw (persistent; needs writable system)
#   data            : adb install APK, run tvrootd/tvkeyd from /data/local/tmp/tvkit as root (no /system changes)
# Usage: tools/install_noflash.sh [--mode system|data] [--serial SERIAL] [--no-reboot]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
W="$(dirname "$ROOT")"
MODE="system"
SERIAL=""
REBOOT=1
while [ $# -gt 0 ]; do
  case "$1" in
    --mode) MODE="${2:-}"; shift 2 ;;
    --serial) SERIAL="${2:-}"; shift 2 ;;
    --no-reboot) REBOOT=0; shift ;;
    -h|--help) grep "^#" "$0" | grep -v "^#!/" | sed "s/^# \{0,1\}//"; exit 0 ;;
    *) echo "unknown arg: $1"; exit 2 ;;
  esac
done
case "$MODE" in system|data) ;; *) echo "invalid mode: $MODE"; exit 2 ;; esac
ADB="adb"
[ -n "$SERIAL" ] && ADB="adb -s $SERIAL"
BUILD="$ROOT/build"
APK="$BUILD/TVKit.apk"
KEYD="$BUILD/native/tvkeyd"
TSU="$BUILD/native/tvsu"
JAR="$BUILD/tvkit-root.jar"
SYS="$ROOT/sysroot/system"
for f in "$APK" "$KEYD" "$TSU" "$JAR" "$SYS/bin/tvrootd" "$SYS/etc/init/tvkit.rc" "$SYS/etc/tvkit/keymap.default.json" "$SYS/etc/permissions/privapp-permissions-tvkit.xml" "$SYS/usr/keylayout/tvkey.kl"; do
  if [ ! -f "$f" ]; then echo "missing $f"; echo "run: bash tvkit/build_native.sh && bash tvkit/build.sh"; exit 1; fi
done
$ADB wait-for-device
uid="$($ADB shell id -u 2>/dev/null | tr -d "\r" || true)"
if [ "$uid" != "0" ]; then
  echo "== adb root =="
  $ADB root >/dev/null 2>&1 || true
  sleep 1
  $ADB wait-for-device
  uid="$($ADB shell id -u 2>/dev/null | tr -d "\r" || true)"
fi
if [ "$uid" != "0" ]; then
  echo "ERROR: adb shell is not root (uid=$uid). Use a userdebug/eng build with adb root, or see docs/NOFLASH_INSTALL.md for su/Magisk."
  exit 1
fi
if [ "$MODE" = "system" ]; then
  echo "== remount system rw =="
  if ! $ADB shell "mount -o remount,rw /" 2>&1; then
    echo "ERROR: system remount failed. Try --mode data or a Magisk module (docs/NOFLASH_INSTALL.md)."
    exit 1
  fi
  $ADB shell "mkdir -p /system/priv-app/TVKit /system/etc/tvkit /system/usr/keylayout /system/etc/init /system/framework /system/bin /system/etc/permissions"
  $ADB push "$APK" /system/priv-app/TVKit/TVKit.apk >/dev/null
  $ADB push "$KEYD" /system/bin/tvkeyd >/dev/null
  $ADB push "$TSU" /system/bin/tvsu >/dev/null
  $ADB push "$SYS/bin/tvrootd" /system/bin/tvrootd >/dev/null
  $ADB push "$JAR" /system/framework/tvkit-root.jar >/dev/null
  $ADB push "$SYS/etc/init/tvkit.rc" /system/etc/init/tvkit.rc >/dev/null
  $ADB push "$SYS/etc/tvkit/keymap.default.json" /system/etc/tvkit/keymap.default.json >/dev/null
  $ADB push "$SYS/etc/permissions/privapp-permissions-tvkit.xml" /system/etc/permissions/privapp-permissions-tvkit.xml >/dev/null
  $ADB push "$SYS/usr/keylayout/tvkey.kl" /system/usr/keylayout/tvkey.kl >/dev/null
  $ADB shell "chmod 644 /system/priv-app/TVKit/TVKit.apk /system/framework/tvkit-root.jar /system/etc/init/tvkit.rc /system/etc/tvkit/keymap.default.json /system/etc/permissions/privapp-permissions-tvkit.xml /system/usr/keylayout/tvkey.kl; chmod 755 /system/bin/tvkeyd /system/bin/tvsu /system/bin/tvrootd"
  $ADB shell "restorecon -R /system/priv-app/TVKit /system/etc/tvkit /system/etc/init/tvkit.rc /system/usr/keylayout/tvkey.kl 2>/dev/null || true"
  echo "TVKit installed into /system (persists across factory reset)"
else
  echo "== data/local install =="
  $ADB install -r "$APK" 2>&1 | tail -1
  $ADB shell "mkdir -p /data/local/tmp/tvkit /data/system/tvkit"
  $ADB push "$KEYD" /data/local/tmp/tvkit/tvkeyd >/dev/null
  $ADB push "$TSU" /data/local/tmp/tvkit/tvsu >/dev/null
  $ADB push "$JAR" /data/local/tmp/tvkit/tvkit-root.jar >/dev/null
  $ADB push "$SYS/etc/tvkit/keymap.default.json" /data/local/tmp/tvkit/keymap.default.json >/dev/null
  $ADB push "$SYS/usr/keylayout/tvkey.kl" /data/local/tmp/tvkit/tvkey.kl >/dev/null
  $ADB shell "chmod 755 /data/local/tmp/tvkit/tvkeyd /data/local/tmp/tvkit/tvsu; [ -f /data/system/tvkit/keymap.json ] || cp /data/local/tmp/tvkit/keymap.default.json /data/system/tvkit/keymap.json; chmod 644 /data/system/tvkit/keymap.json 2>/dev/null || true"
  echo "== start daemons (root) =="
  $ADB shell "pkill -x tvkeyd 2>/dev/null; pkill -f com.tvkit.rootd.Main 2>/dev/null; true"
  $ADB shell "nohup /data/local/tmp/tvkit/tvkeyd >/dev/null 2>&1 &"
  $ADB shell "nohup env CLASSPATH=/data/local/tmp/tvkit/tvkit-root.jar /system/bin/app_process /system/bin com.tvkit.rootd.Main >/dev/null 2>&1 &"
  sleep 2
  $ADB shell "ps -A 2>/dev/null | grep -E 'tvkeyd|com.tvkit.rootd.Main' | head -5; tail -3 /data/local/tmp/tvkeyd.log 2>/dev/null || true"
  echo "NOTE: data mode does not install /system/usr/keylayout/tvkey.kl; special keys need it via mode system or Magisk module."
  echo "NOTE: daemons started this way do not auto-start after reboot; use Magisk service.d (docs/NOFLASH_INSTALL.md)."
fi
echo "== set default home =="
$ADB shell "cmd package set-home-activity --user 0 com.tvkit.box/.HomeActivity" 2>&1 || true
$ADB shell "am start -n com.tvkit.box/.HomeActivity" >/dev/null 2>&1 || true
if [ "$REBOOT" = "1" ]; then
  echo "== reboot =="
  $ADB reboot || true
fi
echo "DONE"
