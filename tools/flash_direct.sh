#!/bin/bash
# TVKit direct partition flash for Amlogic g12a USB burn mode.
# Uses raw partition files in build14/level1 directly: NO image pack, NO unpack, NO compression.
# Usage:
#   ./flash_direct.sh                 # write only system (default, fast iteration)
#   ./flash_direct.sh system logo     # write listed partitions
#   ./flash_direct.sh --all           # write dtb/bootloader + all partitions (no data wipe)
#   ./flash_direct.sh --all --wipe    # erase partitions then write all (formats /data)
#   ./flash_direct.sh --help
set -u
self="$(cd "$(dirname "$0")" && pwd)"
W="$(cd "$self/../.." && pwd)"
U="$W/aml-flash-tool/tools/linux-x86/update"
L="$W/build14/level1"

if [ ! -x "$U" ]; then echo "missing $U"; exit 1; fi

ALL=0; WIPE=0; PARTS=()
for a in "$@"; do
  case "$a" in
    --all) ALL=1 ;;
    --wipe) WIPE=1 ;;
    -h|--help) grep "^#" "$0" | grep -v "^#!/" | sed "s/^# \{0,1\}//"; exit 0 ;;
    -*) echo "unknown option $a"; exit 2 ;;
    *) PARTS+=("$a") ;;
  esac
done
if [ "$WIPE" = 1 ]; then ALL=1; fi
if [ "$ALL" = 1 ] && [ ${#PARTS[@]} -eq 0 ]; then
  PARTS=(boot dtbo logo odm product recovery system vbmeta vendor)
fi
if [ "$ALL" = 0 ] && [ ${#PARTS[@]} -eq 0 ]; then
  PARTS=(system)
fi

file_of() { case "$1" in _aml_dtb) echo "$L/_aml_dtb.PARTITION";; bootloader) echo "$L/DDR.USB";; *) echo "$L/$1.PARTITION";; esac; }
fmt_of() { case "$1" in odm|product|vendor) echo sparse;; *) echo normal;; esac; }
upd() { echo; echo ">>> update $*"; "$U" "$@" 2>&1; }
need() { if [ ! -f "$1" ]; then echo "missing file: $1"; exit 1; fi; }

for p in "${PARTS[@]}"; do need "$(file_of "$p")"; done
need "$L/DDR.USB"; need "$L/_aml_dtb.PARTITION"; need "$L/platform.conf"

echo "== identify =="
out="$("$U" identify 7 2>&1)"
echo "$out" | tail -2
if ! echo "$out" | grep -qi firmware; then echo "Amlogic USB burn device not found"; exit 1; fi

echo; echo "== init DDR (g12a) =="
"$U" rreg 4 0xff800228 >/dev/null 2>&1 || true
upd write "$L/DDR.USB" 0xfffa0000 0x10000 || exit 1
upd run 0xfffa0000 || exit 1
sleep 8
echo "== load u-boot (bl2_boot) =="
upd bl2_boot "$L/DDR.USB" || exit 1
sleep 8
upd bulkcmd "     echo 12345" || exit 1

echo; echo "== dtb / partition table =="
upd mwrite "$L/_aml_dtb.PARTITION" mem dtb normal || exit 1
if [ "$WIPE" = 1 ]; then upd bulkcmd "     disk_initial 1" || exit 1; else upd bulkcmd "     disk_initial 0" || exit 1; fi
if [ "$ALL" = 1 ]; then
  upd partition _aml_dtb "$L/_aml_dtb.PARTITION" normal || exit 1
  upd partition bootloader "$L/DDR.USB" normal || exit 1
  upd bulkcmd "     setenv upgrade_step 1" || true
  upd bulkcmd "     save" || true
fi

for p in "${PARTS[@]}"; do
  f="$(file_of "$p")"; fmt="$(fmt_of "$p")"
  echo; echo "== writing $p ($fmt, $(stat -c%s "$f") bytes) =="
  upd partition "$p" "$f" "$fmt" || exit 1
done

echo; echo "== reset board =="
upd bulkcmd "     burn_complete 1" || true
echo "DONE"