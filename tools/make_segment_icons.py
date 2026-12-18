#!/usr/bin/env python3
"""Gender-symbol icons for the Straight / Gay / Sapphic / Trans switch (own drawings of the standard symbols
U+26A4, U+26A3, U+26A2, U+26A7): white strokes with one accent part, round caps, 24x24.

    python3 -I tools/make_segment_icons.py app/src/main/res/drawable
"""
import math, os, sys
out = sys.argv[1]
W = "#FFFFFFFF"; O = "#FFFF9000"; SW = 1.9

def circle(cx, cy, r):
    return f"M{cx - r:.2f},{cy:.2f} a{r},{r} 0 1,0 {2 * r:.2f},0 a{r},{r} 0 1,0 {-2 * r:.2f},0"

def ray(cx, cy, r, deg, length):
    """Line leaving the circle at [deg] (0 = right, 90 = up), plus its end point."""
    a = math.radians(deg); dx, dy = math.cos(a), -math.sin(a)
    x0, y0 = cx + dx * r, cy + dy * r; x1, y1 = x0 + dx * length, y0 + dy * length
    return f"M{x0:.2f},{y0:.2f} L{x1:.2f},{y1:.2f}", (x1, y1, dx, dy)

def arrow(end, size=2.6):
    x, y, dx, dy = end
    # two barbs at ±40° back from the tip
    out = []
    for s in (1, -1):
        a = math.atan2(-dy, -dx) + s * math.radians(40)
        out.append(f"M{x:.2f},{y:.2f} L{x + math.cos(a) * size:.2f},{y + math.sin(a) * size:.2f}")
    return " ".join(out)

def cross(end, half=2.2, back=1.6):
    x, y, dx, dy = end
    mx, my = x - dx * back, y - dy * back
    px, py = -dy, dx
    return f"M{mx - px * half:.2f},{my - py * half:.2f} L{mx + px * half:.2f},{my + py * half:.2f}"

def male(cx, cy, r, deg=45, length=4.2):
    line, end = ray(cx, cy, r, deg, length)
    return circle(cx, cy, r), line + " " + arrow(end)

def female(cx, cy, r, deg=-90, length=4.6):
    line, end = ray(cx, cy, r, deg, length)
    return circle(cx, cy, r), line + " " + cross(end)

def vec(paths, note):
    body = "\n".join(
        f'    <path android:strokeColor="{c}" android:strokeWidth="{SW}" android:strokeLineCap="round" android:strokeLineJoin="round" android:fillColor="#00000000" android:pathData="{d}" />'
        for c, d in paths)
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<!-- {note} (tools/make_segment_icons.py) -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
            f'{body}\n</vector>\n')

icons = {}
# Straight: female ring (white, cross down-left) linked with a male ring (accent, arrow up-right).
fc, fl = female(9.6, 14.2, 4.0, deg=225, length=3.4)
mc, ml = male(14.4, 9.8, 4.0, deg=45, length=3.4)
icons["seg_straight"] = ([(W, fc), (W, fl), (O, mc), (O, ml)], "Straight: linked male and female symbols")
# Gay: two linked male rings, arrows up-right.
a, al = male(7.8, 15.2, 3.8, deg=45, length=3.4)
b, bl = male(14.2, 15.2, 3.8, deg=45, length=3.4)
icons["seg_gay"] = ([(W, a), (W, al), (O, b), (O, bl)], "Gay: two linked male symbols")
# Sapphic: two linked female rings side by side, crosses down.
a, al = female(9.2, 9.6, 4.0, length=4.4)
b, bl = female(14.8, 9.6, 4.0, length=4.4)
icons["seg_sapphic"] = ([(W, a), (W, al), (O, b), (O, bl)], "Sapphic: two linked female symbols")
# Trans: one ring; female cross down, male arrow up-right, combined arrow + cross up-left.
cx, cy, r = 12.0, 13.4, 4.0
ring = circle(cx, cy, r)
_, fem = female(cx, cy, r, deg=-90, length=4.0)
_, mal = male(cx, cy, r, deg=45, length=3.6)
line, end = ray(cx, cy, r, 135, 3.6)
both = line + " " + arrow(end) + " " + cross(end, half=1.6, back=2.0)
icons["seg_trans"] = ([(W, ring), (W, fem), (O, mal), (O, both)], "Trans: the transgender symbol")

for name, (paths, note) in icons.items():
    open(os.path.join(out, name + ".xml"), "w").write(vec(paths, note))
print("ok", list(icons))
