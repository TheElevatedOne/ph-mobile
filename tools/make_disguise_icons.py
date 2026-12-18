"""Original adaptive icons for the launcher disguises (generic calculator / camera / gallery / notes)."""
import sys, os
res = sys.argv[1]

def rr(x0, y0, x1, y1, r):
    return (f"M{x0+r},{y0} H{x1-r} A{r},{r} 0 0 1 {x1},{y0+r} V{y1-r} A{r},{r} 0 0 1 {x1-r},{y1} "
            f"H{x0+r} A{r},{r} 0 0 1 {x0},{y1-r} V{y0+r} A{r},{r} 0 0 1 {x0+r},{y0} Z")
def circ(cx, cy, r):
    return f"M{cx-r},{cy} A{r},{r} 0 1 0 {cx+r},{cy} A{r},{r} 0 1 0 {cx-r},{cy} Z"

def vec(paths, comment):
    body = "\n".join(
        f'    <path android:fillColor="{c}"{" android:fillType=\"evenOdd\"" if eo else ""} android:pathData="{d}" />'
        for c, d, eo in paths)
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<!-- {comment} Original drawing for the app\'s disguise mode. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'
            f'{body}\n</vector>\n')

O = "#FFFF9000"; W = "#FFFFFFFF"
icons = {}

# Calculator: light body, dark display, 4x3 keys, orange "=" key.
keys = []
for row in range(3):
    for col in range(3):
        x = 37 + col * 12; y = 50 + row * 10
        keys.append((x, y, x + 9, y + 7))
body = rr(31, 26, 77, 84, 7); disp = rr(37, 32, 71, 44, 3)
keyp = " ".join(rr(*k, 2) for k in keys[:-1]); eq = rr(*keys[-1], 2)
icons["calculator"] = dict(bg="#FF26282C", fg=[("#FFF1F1F1", body, False), ("#FF3B3E44", disp, False), ("#FFBDBFC4", keyp, False), (O, eq, False)],
    mono=[(W, body + " " + disp + " " + keyp + " " + eq, True)])

# Camera: body with a top bump, two-ring lens, orange centre, flash dot.
cbody = rr(24, 38, 84, 78, 8); bump = rr(40, 31, 60, 41, 3)
icons["camera"] = dict(bg="#FF1F2933", fg=[("#FFECEFF1", bump, False), ("#FFECEFF1", cbody, False), ("#FF263238", circ(54, 58, 14), False), (O, circ(54, 58, 8), False), ("#FF263238", circ(75, 46, 2.5), False)],
    mono=[(W, bump, False), (W, cbody + " " + circ(54, 58, 14) + " " + circ(54, 58, 8) + " " + circ(75, 46, 2.5), True)])

# Gallery: picture frame, hills, orange sun.
frame = rr(25, 30, 83, 78, 6); inner = rr(30, 35, 78, 73, 3)
hills = "M30,73 L30,64 L44,50 L56,62 L63,56 L78,69 L78,73 Z"
icons["gallery"] = dict(bg="#FF0F3D5C", fg=[("#FFFFFFFF", frame, False), ("#FFDDEEF8", inner, False), ("#FF2B7A4B", hills, False), (O, circ(66, 45, 5), False)],
    mono=[(W, frame + " " + inner, True), (W, hills, False), (W, circ(66, 45, 5), False)])

# Notes: page with a folded corner and ruled lines, orange margin line.
page = "M33,26 H64 L76,38 V79 A5,5 0 0 1 71,84 H38 A5,5 0 0 1 33,79 V31 A5,5 0 0 1 38,26 Z"
fold = "M64,26 L76,38 H67 A3,3 0 0 1 64,35 Z"
lines = " ".join(rr(42, y, 69, y + 3, 1.5) for y in (46, 54, 62, 70))
icons["notes"] = dict(bg="#FF3A2E1F", fg=[("#FFFFF8E7", page, False), ("#FFE2D6BC", fold, False), ("#FF9E9584", lines, False), (O, rr(38, 42, 40, 76, 1), False)],
    mono=[(W, page + " " + lines, True)])

for name, i in icons.items():
    d = os.path.join(res, "drawable")
    open(f"{d}/ic_disguise_{name}_foreground.xml", "w").write(vec(i["fg"], f"Disguise icon ({name}), foreground."))
    open(f"{d}/ic_disguise_{name}_monochrome.xml", "w").write(vec(i["mono"], f"Disguise icon ({name}), themed-icon layer."))
    open(f"{d}/ic_disguise_{name}_background.xml", "w").write(
        f'<?xml version="1.0" encoding="utf-8"?>\n<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">\n    <solid android:color="{i["bg"]}" />\n</shape>\n')
    open(f"{res}/mipmap-anydpi-v26/ic_disguise_{name}.xml", "w").write(
        '<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        f'    <background android:drawable="@drawable/ic_disguise_{name}_background" />\n'
        f'    <foreground android:drawable="@drawable/ic_disguise_{name}_foreground" />\n'
        f'    <monochrome android:drawable="@drawable/ic_disguise_{name}_monochrome" />\n</adaptive-icon>\n')
print("ok")
