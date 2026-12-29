#!/usr/bin/env python3
"""Generate tvkey.kl for embedding TVKit into another Android image.

Usage: gen_tvkey_kl.py <stock Generic.kl> <output tvkey.kl>

Android rejects the whole keylayout file when a scan code is defined twice and
falls back to Generic.kl. This script removes existing definitions for the
overridden codes, appends the TVKit mappings, and verifies there are no
duplicate scan codes.
"""
import re
import sys

OVERRIDES = {
    111: "DEL",
    176: "SETTINGS",
    232: "DPAD_CENTER",
    353: "DPAD_CENTER",
    402: "CHANNEL_UP",
    403: "CHANNEL_DOWN",
    523: "POUND",
}

def main():
    if len(sys.argv) != 3:
        print(__doc__)
        return 2
    src, dst = sys.argv[1], sys.argv[2]
    lines = open(src, encoding="utf-8").read().splitlines()
    out = []
    for line in lines:
        m = re.match(r"\s*key\s+(\d+)\s+", line)
        if m and int(m.group(1)) in OVERRIDES:
            continue
        out.append(line)
    out.append("# TVKit virtual keyboard overrides (tvkey, vendor 0x1209 product 0x0002)")
    for code, name in OVERRIDES.items():
        out.append("key %d %s" % (code, name))
    data = "\n".join(out) + "\n"
    open(dst, "w", encoding="utf-8").write(data)
    seen = set()
    dups = []
    for line in out:
        m = re.match(r"\s*key\s+(\d+)\s+", line)
        if m:
            c = int(m.group(1))
            if c in seen:
                dups.append(c)
            seen.add(c)
    if dups:
        print("ERROR: duplicate scan codes:", dups)
        return 1
    print("wrote %s (%d lines, %d key definitions, no duplicates)" % (dst, len(out), len(seen)))
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
