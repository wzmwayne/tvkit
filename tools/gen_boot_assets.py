#!/usr/bin/env python3
# Generate TVKit boot logo (RGB565 BMP) and bootanimation frames (PNG) in TVKit style.
import os, subprocess, sys, struct, shutil

W = "/home/wayne/文档/deepseek-harness/default-workspace"
OUT = os.path.join(W, "tvkit/build")
ANIM = os.path.join(OUT, "bootanim")
ART = os.path.join(OUT, "logo_art")
FONT_B = "/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf"
FONT_R = "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"

BG = "#0e0e0e"; SURFACE = "#181818"; SUBTLE = "#232323"; CONTROL = "#2b2b2b"
FG = "#e6e6e6"; MUTED = "#8c8c8c"; WARNING = "#c9a34a"

def run(args):
    r = subprocess.run(args, capture_output=True, text=True)
    if r.returncode != 0:
        sys.stderr.write("CMD FAIL: " + " ".join(args[:8]) + "\n" + r.stderr[:500] + "\n")
        sys.exit(1)

def rect(x, y, w, h, color):
    return ["-fill", color, "-draw", "rectangle %d,%d %d,%d" % (x, y, x + w - 1, y + h - 1)]

def mark(x0, y0, cell, gap, colors, alpha=1.0):
    # colors: TL, TR, BL, BR
    args = []
    pos = [(x0, y0), (x0 + cell + gap, y0), (x0, y0 + cell + gap), (x0 + cell + gap, y0 + cell + gap)]
    for (x, y), c in zip(pos, colors):
        if alpha < 1.0:
            c = c + ""  # colors are hex; alpha handled separately via rgba not needed for intro (cells pop in)
        args += rect(x, y, cell, cell, c)
    return args

# ---------- 1920x1080 boot animation ----------
W_, H_ = 1920, 1080
CELL, GAP = 56, 8
MARK_X = W_ // 2 - (2 * CELL + GAP) // 2
MARK_Y = 340
WORD_Y = 520
TAG_Y = 716
BAR_CELL, BAR_GAP = 26, 10
BAR_N = 16
BAR_W = BAR_N * BAR_CELL + (BAR_N - 1) * BAR_GAP
BAR_X = W_ // 2 - BAR_W // 2
BAR_Y = 880

def base_args(with_bar_track=False):
    a = ["magick", "-size", "%dx%d" % (W_, H_), "xc:" + BG]
    a += mark(MARK_X, MARK_Y, CELL, GAP, [FG, CONTROL, CONTROL, WARNING])
    return a

def text_args(word_alpha, tag_alpha):
    a = []
    def mix(v, a, bg=14):
        x = int(round(bg + (v - bg) * a))
        return "#%02x%02x%02x" % (x, x, x)
    wc = mix(230, word_alpha)
    tc = mix(140, tag_alpha)
    a += ["-fill", wc, "-font", FONT_B, "-pointsize", "150", "-kerning", "0", "-gravity", "North", "-annotate", "+0+%d" % WORD_Y, "TVKit"]
    a += ["-fill", tc, "-font", FONT_R, "-pointsize", "28", "-kerning", "8", "-gravity", "North", "-annotate", "+0+%d" % TAG_Y, "S905L3A  ·  ANDROID 14 GSI"]
    return a

os.makedirs(os.path.join(ANIM, "part0"), exist_ok=True)
os.makedirs(os.path.join(ANIM, "part1"), exist_ok=True)
for d in ("part0", "part1"):
    for f in os.listdir(os.path.join(ANIM, d)):
        os.remove(os.path.join(ANIM, d, f))

# part0: intro (20 frames)
# frames 0: bg only; 1-4: cells appear one each; 5-13: word fades; 14-19: tag fades
INTRO = 20
for i in range(INTRO):
    a = base_args()
    cells = min(4, max(0, i)) if i >= 1 else 0
    a = ["magick", "-size", "%dx%d" % (W_, H_), "xc:" + BG]
    pos = [(MARK_X, MARK_Y), (MARK_X + CELL + GAP, MARK_Y), (MARK_X, MARK_Y + CELL + GAP), (MARK_X + CELL + GAP, MARK_Y + CELL + GAP)]
    cols = [FG, CONTROL, CONTROL, WARNING]
    for k in range(min(cells, 4)):
        x, y = pos[k]
        a += rect(x, y, CELL, CELL, cols[k])
    wa = max(0.0, min(1.0, (i - 4) / 8.0))
    ta = max(0.0, min(1.0, (i - 12) / 6.0))
    if wa > 0 or ta > 0:
        a += text_args(wa, ta)
    a.append("PNG8:" + os.path.join(ANIM, "part0", "%03d.png" % i))
    run(a)

# part1: loop (32 frames) progress segments
base = os.path.join(ANIM, "part1_base.png")
a = base_args() + text_args(1.0, 1.0)
for k in range(BAR_N):
    x = BAR_X + k * (BAR_CELL + BAR_GAP)
    a += rect(x, BAR_Y, BAR_CELL, BAR_CELL, SUBTLE)
a.append("PNG8:" + base)
run(a)
LOOP = 32
for i in range(LOOP):
    a = ["magick", base]
    filled = int((i + 1) * BAR_N / LOOP)  # 1..16
    for k in range(min(filled, BAR_N)):
        x = BAR_X + k * (BAR_CELL + BAR_GAP)
        col = WARNING if k == min(filled, BAR_N) - 1 else FG
        a += rect(x, BAR_Y, BAR_CELL, BAR_CELL, col)
    a.append("PNG8:" + os.path.join(ANIM, "part1", "%03d.png" % i))
    run(a)
os.remove(base)
with open(os.path.join(ANIM, "desc.txt"), "w") as f:
    f.write("1920 1080 30\np 1 0 part0 #0e0e0e\np 0 0 part1 #0e0e0e\n")

# ---------- square boot logo (360x360) ----------
def square_logo(size, mark_cell, mark_gap, word_size, tag_size, word_y, tag_y, mark_y, out_png):
    a = ["magick", "-size", "%dx%d" % (size, size), "xc:" + BG]
    mx = size // 2 - (2 * mark_cell + mark_gap) // 2
    a += mark(mx, mark_y, mark_cell, mark_gap, [FG, CONTROL, CONTROL, WARNING])
    a += ["-fill", FG, "-font", FONT_B, "-pointsize", str(word_size), "-gravity", "North", "-annotate", "+0+%d" % word_y, "TVKit"]
    a += ["-fill", MUTED, "-font", FONT_R, "-pointsize", str(tag_size), "-kerning", "4", "-gravity", "North", "-annotate", "+0+%d" % tag_y, "S905L3A"]
    a.append("PNG24:" + out_png)
    run(a)

os.makedirs(ART, exist_ok=True)
square_logo(360, 40, 6, 62, 16, 190, 272, 96, os.path.join(ART, "bootup_360.png"))
square_logo(300, 34, 5, 52, 13, 160, 228, 78, os.path.join(ART, "upgrade_logo_300.png"))

# ---------- write RGB565 BMP (BITMAPV3 header, masks F800/07E0/001F) ----------
def png_to_bmp565(png, bmp):
    raw = subprocess.run(["magick", png, "-depth", "8", "rgb:-"], capture_output=True).stdout
    w = int(subprocess.run(["magick", "identify", "-format", "%w", png], capture_output=True, text=True).stdout)
    h = int(subprocess.run(["magick", "identify", "-format", "%h", png], capture_output=True, text=True).stdout)
    assert len(raw) == w * h * 3, (len(raw), w, h)
    row_bytes = w * 2
    pad = (4 - (row_bytes % 4)) % 4
    img_size = (row_bytes + pad) * h
    off = 14 + 56
    fh = struct.pack("<2sIHHI", b"BM", off + img_size, 0, 0, off)
    ih = struct.pack("<IiiHHIIiiII", 56, w, h, 1, 16, 3, img_size, 2834, 2834, 0, 0)
    masks = struct.pack("<IIII", 0xF800, 0x07E0, 0x001F, 0)
    cstype = struct.pack("<I", 0)
    data = bytearray()
    for y in range(h - 1, -1, -1):
        base = y * w * 3
        for x in range(w):
            r = raw[base + x * 3]; g = raw[base + x * 3 + 1]; b = raw[base + x * 3 + 2]
            v = ((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3)
            data += struct.pack("<H", v)
        data += b"\x00" * pad
    with open(bmp, "wb") as f:
        f.write(fh); f.write(ih); f.write(masks); f.write(cstype); f.write(data)

png_to_bmp565(os.path.join(ART, "bootup_360.png"), os.path.join(ART, "bootup.bmp"))
png_to_bmp565(os.path.join(ART, "upgrade_logo_300.png"), os.path.join(ART, "upgrade_logo.bmp"))
print("done: frames", len(os.listdir(os.path.join(ANIM, "part0"))), len(os.listdir(os.path.join(ANIM, "part1"))))