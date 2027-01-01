#!/bin/bash
# build native daemons + rootd jar
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
W="$(dirname "$ROOT")"
SDK="${SDK:-$W/androidsdk}"
NDK="${NDK:-$SDK/ndk/29.0.14206865/toolchains/llvm/prebuilt/linux-x86_64/bin}"
CC="$NDK/armv7a-linux-androideabi29-clang"
AJ="$SDK/platforms/android-34/android.jar"
BT="${BT:-$SDK/build-tools/34.0.0}"
D8="${D8:-$SDK/build-tools/36.0.0/d8}"
OUT="$ROOT/build"
mkdir -p "$OUT/native" "$OUT/rootd/classes" "$OUT/rootd/dex"

echo "== build tvkeyd =="
"$CC" -O2 -Wall -Wextra -Wno-unused-parameter -o "$OUT/native/tvkeyd" "$ROOT/native/keyd/tvkeyd.c"

echo "== build tvsu =="
"$CC" -O2 -Wall -Wextra -Wno-unused-parameter -o "$OUT/native/tvsu" "$ROOT/native/su/tvsu.c"

echo "== build rootd jar =="
rm -rf "$OUT/rootd/classes" "$OUT/rootd/dex"; mkdir -p "$OUT/rootd/classes" "$OUT/rootd/dex"
javac -source 11 -target 11 -encoding UTF-8 -classpath "$AJ" -d "$OUT/rootd/classes" "$ROOT/daemon/rootd/com/tvkit/rootd/Main.java" 2>&1 | grep -v "^warning:" || true
"$D8" --lib "$AJ" --min-api 29 --output "$OUT/rootd/dex" $(find "$OUT/rootd/classes" -name "*.class")
rm -f "$OUT/tvkit-root.jar"
( cd "$OUT/rootd/dex" && zip -q -j "$OUT/tvkit-root.jar" classes.dex >/dev/null )
echo "== results =="
ls -l "$OUT/native/tvkeyd" "$OUT/native/tvsu" "$OUT/tvkit-root.jar"
file "$OUT/native/tvkeyd" "$OUT/native/tvsu" "$OUT/tvkit-root.jar"
