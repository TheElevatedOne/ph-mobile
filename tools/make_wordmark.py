#!/usr/bin/env python3
"""Draws the wordmark's "Mobile" as vector outlines and the PH tile as a squircle.

    python3 -I tools/make_wordmark.py /usr/share/fonts/liberation/LiberationSans-Bold.ttf app/src/main/res/drawable docs

The P and H in the user's logo have the proportions of Liberation Sans Bold (H width 0.855 vs 0.867 of the letter
height, stems 0.212 vs 0.212, crossbar centre 0.483 vs 0.479, P width 0.823 vs 0.826), so "Mobile" is set in it.
Liberation Sans is under the SIL Open Font License 1.1; the notice ships in assets/licenses/.

Output: wordmark_mobile.xml (VectorDrawable, viewport from baseline to the tallest letter, in font units),
docs/wordmark_mobile.svg, and ph_logo.xml with a superellipse (|x|^n + |y|^n = 1, n = 5) tile.
"""
import math, sys
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.boundsPen import BoundsPen

font_path, res_dir, docs_dir = sys.argv[1], sys.argv[2], sys.argv[3]
TEXT = "Mobile"
font = TTFont(font_path)
gs = font.getGlyphSet(); cmap = font.getBestCmap(); hmtx = font["hmtx"]
cap = font["OS/2"].sCapHeight

# Lay the glyphs out (with kerning from the 'kern' table if present), flip y so the baseline is at the bottom.
x = 0; parts = []; xmin = 1e9; xmax = -1e9; ymax = 0
kern = {}
if "kern" in font:
    for t in font["kern"].kernTables:
        kern.update(getattr(t, "kernTable", {}))
names = [cmap[ord(c)] for c in TEXT]
for i, name in enumerate(names):
    bp = BoundsPen(gs); gs[name].draw(bp)
    if bp.bounds:
        b = bp.bounds
        xmin = min(xmin, x + b[0]); xmax = max(xmax, x + b[2]); ymax = max(ymax, b[3])
    parts.append((x, name))
    x += hmtx[name][0]
    if i + 1 < len(names): x += kern.get((name, names[i + 1]), 0)
top = math.ceil(ymax); left = math.floor(xmin); width = math.ceil(xmax) - left
pen = SVGPathPen(gs)
for dx, name in parts:
    gs[name].draw(TransformPen(pen, (1, 0, 0, -1, dx - left, top)))
d = pen.getCommands()

open(f"{res_dir}/wordmark_mobile.xml", "w").write(f'''<?xml version="1.0" encoding="utf-8"?>
<!-- "Mobile" next to the PH tile, as outlines (tools/make_wordmark.py; Liberation Sans Bold, SIL OFL 1.1).
     Viewport: font units, from the tallest letter (top) to the baseline (bottom); cap height = {cap}. White: tinted per theme. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{width / top * 24:.2f}dp" android:height="24dp"
    android:viewportWidth="{width}" android:viewportHeight="{top}">
    <path android:fillColor="#FFFFFFFF" android:pathData="{d}" />
</vector>
''')
open(f"{docs_dir}/wordmark_mobile.svg", "w").write(
    f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {top}"><path fill="#000" d="{d}"/></svg>\n')
print(f"text: width={width} top={top} cap={cap}  (top/cap = {top / cap:.4f}, width/cap = {width / cap:.4f})")

# Squircle tile, 2000x2000 like the original logo; the letters stay exactly as they were.
N = 5.0; R = 1000; pts = []
for i in range(0, 360 * 2):
    t = math.radians(i / 2)
    c, s = math.cos(t), math.sin(t)
    px = R + R * math.copysign(abs(c) ** (2 / N), c)
    py = R + R * math.copysign(abs(s) ** (2 / N), s)
    pts.append(f"{px:.1f},{py:.1f}")
tile = "M" + " L".join(pts) + " Z"
open(f"{res_dir}/ph_logo.xml", "w").write(f'''<?xml version="1.0" encoding="utf-8"?>
<!-- In-app "PH" tile (traced from the user's supplied logo): a squircle (superellipse, n = {N:g}; tools/make_wordmark.py) with the letters cut in black. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="48dp" android:height="48dp"
    android:viewportWidth="2000" android:viewportHeight="2000">
    <path android:fillColor="#FFFF9000"
        android:pathData="{tile}" />
    <path android:fillColor="#FF000000" android:fillType="evenOdd"
        android:pathData="M109,492 H627 A315.5,315.5 0 0 1 627,1123 H321 V1501 H109 Z M321,671 V947 H576 A138,138 0 0 0 576,671 Z" />
    <path android:fillColor="#FF000000"
        android:pathData="M1019,492 H1237 V890 H1677 V492 H1894 V1501 H1677 V1061 H1237 V1501 H1019 Z" />
</vector>
''')
