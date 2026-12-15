#!/usr/bin/env python3
"""
Generates every AirMouse icon from ONE geometry, so the Android app and the Windows host look identical.

    python tools/icons/make_icons.py

Writes
  Android  airmouse-client-android/app/src/main/res/drawable/ic_launcher_{background,foreground,monochrome}.xml
           airmouse-client-android/app/src/main/res/drawable/ic_stat_airmouse.xml
  Host     airmouse-server-wpf/AirMouse Host/Resources/app.ico            (program icon, no dot)
           airmouse-server-wpf/AirMouse Host/Resources/tray_waiting.ico   (grey dot: waiting for a phone)
           airmouse-server-wpf/AirMouse Host/Resources/tray_connected.ico (green dot: a phone is connected)
  Docs     docs/icon.png (512 px), tools/icons/preview.png

Design (108 x 108 grid, like an Android adaptive icon): a white mouse with two signal arcs on a blue-violet to cyan
gradient. Needs Pillow (pip install pillow).
"""
import io
import math
import struct
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "airmouse-client-android/app/src/main/res"
HOST = ROOT / "airmouse-server-wpf/AirMouse Host/Resources"

# ---------------------------------------------------------------- geometry (108 grid)
C1, C2 = (0x4F, 0x3D, 0xD8), (0x25, 0xB7, 0xE8)          # gradient, top-left -> bottom-right
MID = tuple((a + b) // 2 for a, b in zip(C1, C2))        # colour under the scroll notch
BODY = (42, 48, 66, 84)                                  # mouse: x0, y0, x1, y1 (pill, radius 12)
NOTCH = ((54, 55), (54, 62), 3.4)
ARC_CENTER = (54, 43)
ARCS = [(10, 1.0, 3.6), (18, 0.6, 3.6)]                  # radius, opacity, stroke width; spans +-45 deg from up
TILE = (4, 4, 104, 104)                                  # rounded square used by the Windows icons
TILE_RADIUS = 23
GREY, GREEN = (154, 163, 178), (46, 204, 113)


def hexc(c):
    return "#%02X%02X%02X" % c


def arc_end(r, sign):
    d = r * math.sin(math.radians(45))
    return (ARC_CENTER[0] + sign * d, ARC_CENTER[1] - r * math.cos(math.radians(45)))


# ---------------------------------------------------------------- Android vectors
def vector(body, w=108):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{w}dp"\n    android:height="{w}dp"\n'
            f'    android:viewportWidth="{w}"\n    android:viewportHeight="{w}">\n{body}</vector>\n')


def arc_path(r, scale=1.0, ox=0.0, oy=0.0):
    (x0, y0), (x1, _) = arc_end(r, -1), arc_end(r, +1)
    f = lambda v, o: round(v * scale + o, 2)
    return f"M{f(x0, ox)},{f(y0, oy)} A{f(r, 0)},{f(r, 0)} 0 0,1 {f(x1, ox)},{f(y0, oy)}"


def body_path(scale=1.0, ox=0.0, oy=0.0):
    x0, y0, x1, y1 = BODY
    r = (x1 - x0) / 2
    f = lambda v, o: round(v * scale + o, 2)
    return (f"M{f(x0, ox)},{f(y0 + r, oy)} A{f(r, 0)},{f(r, 0)} 0 0,1 {f(x1, ox)},{f(y0 + r, oy)} "
            f"V{f(y1 - r, oy)} A{f(r, 0)},{f(r, 0)} 0 0,1 {f(x0, ox)},{f(y1 - r, oy)} Z")


def write_android():
    bg = ('    <path android:pathData="M0,0h108v108h-108z">\n        <aapt:attr name="android:fillColor">\n'
          '            <gradient android:endX="108" android:endY="108" android:startX="0" android:startY="0" android:type="linear">\n'
          f'                <item android:color="{hexc(C1)}" android:offset="0" />\n'
          f'                <item android:color="{hexc(C2)}" android:offset="1" />\n'
          '            </gradient>\n        </aapt:attr>\n    </path>\n')
    (RES / "drawable/ic_launcher_background.xml").write_text(
        vector(bg).replace('xmlns:android="http://schemas.android.com/apk/res/android"',
                           'xmlns:android="http://schemas.android.com/apk/res/android"\n    xmlns:aapt="http://schemas.android.com/aapt"'), newline="\n")

    fg = ""
    for r, alpha, sw in ARCS:
        fg += (f'    <path android:pathData="{arc_path(r)}" android:strokeColor="#FFFFFF" android:strokeAlpha="{alpha}" '
               f'android:strokeWidth="{sw}" android:strokeLineCap="round" />\n')
    fg += f'    <path android:pathData="{body_path()}" android:fillColor="#FFFFFF" />\n'
    (n0, n1, nw) = NOTCH
    fg += (f'    <path android:pathData="M{n0[0]},{n0[1]} V{n1[1]}" android:strokeColor="{hexc(MID)}" '
           f'android:strokeWidth="{nw}" android:strokeLineCap="round" />\n')
    (RES / "drawable/ic_launcher_foreground.xml").write_text(vector(fg), newline="\n")

    # themed icon: one colour only, so the mouse is an outline with the notch inside
    mono = f'    <path android:pathData="{body_path(1, 0, 0)}" android:strokeColor="#000000" android:strokeWidth="3.4" android:strokeLineJoin="round" />\n'
    mono += f'    <path android:pathData="M{n0[0]},{n0[1] - 1} V{n1[1]}" android:strokeColor="#000000" android:strokeWidth="{nw}" android:strokeLineCap="round" />\n'
    for r, alpha, sw in ARCS:
        mono += (f'    <path android:pathData="{arc_path(r)}" android:strokeColor="#000000" android:strokeAlpha="{alpha}" '
                 f'android:strokeWidth="{sw}" android:strokeLineCap="round" />\n')
    (RES / "drawable/ic_launcher_monochrome.xml").write_text(vector(mono), newline="\n")

    # status bar icon (24 dp): the same drawing, scaled so it fills the box
    s, ox, oy = 0.32, 12 - 54 * 0.32, 1.6 - 25 * 0.32 + 0.0
    stat = f'    <path android:pathData="{body_path(s, ox, oy)}" android:strokeColor="#FFFFFF" android:strokeWidth="1.6" android:strokeLineJoin="round" />\n'
    stat += f'    <path android:pathData="M12,{round(55 * s + oy, 2)} V{round(62 * s + oy, 2)}" android:strokeColor="#FFFFFF" android:strokeWidth="1.6" android:strokeLineCap="round" />\n'
    for r, alpha, sw in ARCS:
        stat += (f'    <path android:pathData="{arc_path(r, s, ox, oy)}" android:strokeColor="#FFFFFF" android:strokeAlpha="{alpha}" '
                 f'android:strokeWidth="1.6" android:strokeLineCap="round" />\n')
    (RES / "drawable/ic_stat_airmouse.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n<!-- Status bar icon: the AirMouse mouse (alpha only, the system tints it). Generated by tools/icons/make_icons.py -->\n'
        + vector(stat, 24).split("?>\n", 1)[1].replace('android:width="24dp"', 'android:width="24dp"'), newline="\n")


# ---------------------------------------------------------------- raster (Windows icons)
SS = 4  # supersampling


def render(size, dot=None, tile=True):
    """RGBA image of the icon at size x size. dot = None or an (r, g, b) colour."""
    big = size * SS * 2
    k = big / 108.0
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))

    if tile:
        grad = Image.new("RGBA", (big, big))
        px = grad.load()
        for y in range(big):
            for x in range(big):
                t = (x + y) / (2.0 * (big - 1))
                px[x, y] = tuple(round(a + (b - a) * t) for a, b in zip(C1, C2)) + (255,)
        mask = Image.new("L", (big, big), 0)
        ImageDraw.Draw(mask).rounded_rectangle([v * k for v in TILE], TILE_RADIUS * k, fill=255)
        img.paste(grad, (0, 0), mask)

    layer = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    for r, alpha, sw in ARCS:
        pts = [(ARC_CENTER[0] + r * math.sin(math.radians(a)), ARC_CENTER[1] - r * math.cos(math.radians(a)))
               for a in [(-45 + 90 * i / 40) for i in range(41)]]
        arc = Image.new("RGBA", (big, big), (0, 0, 0, 0))
        ad = ImageDraw.Draw(arc)
        ad.line([(x * k, y * k) for x, y in pts], fill=(255, 255, 255, round(255 * alpha)), width=round(sw * k), joint="curve")
        for x, y in (pts[0], pts[-1]):
            ad.ellipse([(x - sw / 2) * k, (y - sw / 2) * k, (x + sw / 2) * k, (y + sw / 2) * k], fill=(255, 255, 255, round(255 * alpha)))
        layer = Image.alpha_composite(layer, arc)
    d = ImageDraw.Draw(layer)
    x0, y0, x1, y1 = BODY
    d.rounded_rectangle([x0 * k, y0 * k, x1 * k, y1 * k], (x1 - x0) / 2 * k, fill=(255, 255, 255, 255))
    (a, b, w) = NOTCH
    d.line([(a[0] * k, a[1] * k), (b[0] * k, b[1] * k)], fill=MID + (255,), width=round(w * k))
    for p in (a, b):
        d.ellipse([(p[0] - w / 2) * k, (p[1] - w / 2) * k, (p[0] + w / 2) * k, (p[1] + w / 2) * k], fill=MID + (255,))
    img = Image.alpha_composite(img, layer)

    if dot is not None:
        r, ring = (17, 4) if size <= 24 else (13, 3.4) if size <= 48 else (11.5, 3)
        cx = cy = 82
        dd = ImageDraw.Draw(img)
        dd.ellipse([(cx - r - ring) * k, (cy - r - ring) * k, (cx + r + ring) * k, (cy + r + ring) * k], fill=(255, 255, 255, 255))
        dd.ellipse([(cx - r) * k, (cy - r) * k, (cx + r) * k, (cy + r) * k], fill=dot + (255,))

    return img.resize((size, size), Image.LANCZOS)


def ico_bytes(images):
    frames = []
    for im in images:
        buf = io.BytesIO()
        im.save(buf, "PNG")
        frames.append((im.width, im.height, buf.getvalue()))
    out = struct.pack("<HHH", 0, 1, len(frames))
    offset = 6 + 16 * len(frames)
    body = b""
    for w, h, data in frames:
        out += struct.pack("<BBBBHHII", w % 256, h % 256, 0, 0, 1, 32, len(data), offset + len(body))
        body += data
    return out + body


def write_windows():
    HOST.mkdir(parents=True, exist_ok=True)
    sizes = [16, 20, 24, 32, 40, 48, 64, 128, 256]
    for name, dot in (("app", None), ("tray_waiting", GREY), ("tray_connected", GREEN)):
        (HOST / f"{name}.ico").write_bytes(ico_bytes([render(s, dot) for s in sizes]))
    docs = ROOT / "docs"
    docs.mkdir(exist_ok=True)
    render(512).save(docs / "icon.png")

    sheet = Image.new("RGBA", (3 * 140 + 20, 3 * 140 + 20), (236, 238, 244, 255))
    x = 10
    for dot in (None, GREY, GREEN):
        y = 10
        for s in (128, 48, 24):
            sheet.alpha_composite(render(s, dot), (x + (128 - s) // 2, y))
            y += 140 if s == 128 else 60
        x += 140
    sheet.save(ROOT / "tools/icons/preview.png")


if __name__ == "__main__":
    write_android()
    write_windows()
    print("icons written")
