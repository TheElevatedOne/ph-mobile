import math, sys, os
W='#FFFFFFFF'; O='#FFFF9000'
def circle(cx,cy,r):  # exact circle, centred on (cx,cy)
    return f"M{cx-r:.2f},{cy:.2f}a{r:.2f},{r:.2f} 0 1,0 {2*r:.2f},0a{r:.2f},{r:.2f} 0 1,0 {-2*r:.2f},0z"
def rrect(x,y,w,h,r):
    return (f"M{x+r:.2f},{y:.2f}h{w-2*r:.2f}a{r},{r} 0 0 1 {r},{r}v{h-2*r:.2f}a{r},{r} 0 0 1 {-r},{r}"
            f"h{-(w-2*r):.2f}a{r},{r} 0 0 1 {-r},{-r}v{-(h-2*r):.2f}a{r},{r} 0 0 1 {r},{-r}z")
def poly(pts): return "M"+" L".join(f"{x:.2f},{y:.2f}" for x,y in pts)+" Z"
def solid(c,d,round_w=1.6):  # filled shape whose corners are rounded by a same-colour round-joined stroke
    return (f'    <path android:fillColor="{c}" android:strokeColor="{c}" android:strokeWidth="{round_w}" '
            f'android:strokeLineJoin="round" android:strokeLineCap="round" android:pathData="{d}" />\n')
def fill(c,d): return f'    <path android:fillColor="{c}" android:pathData="{d}" />\n'
def line(c,d,w=2.2):
    return (f'    <path android:strokeColor="{c}" android:strokeWidth="{w}" android:strokeLineCap="round" '
            f'android:strokeLineJoin="round" android:fillColor="#00000000" android:pathData="{d}" />\n')
def play(cx,cy,w,h,nudge=0.25):  # right-pointing triangle centred by its box (+ a tiny optical nudge right)
    x0=cx-w/2+nudge; return poly([(x0,cy-h/2),(x0,cy+h/2),(x0+w,cy)])
def star(cx,cy,R,r):
    return poly([(cx+(R if k%2==0 else r)*math.cos(math.radians(-90+36*k)), cy+(R if k%2==0 else r)*math.sin(math.radians(-90+36*k))) for k in range(10)])
def arc_pt(cx,cy,r,deg): a=math.radians(deg); return cx+r*math.cos(a), cy+r*math.sin(a)

icons={}
# Home: rounded house, centred orange door.
icons['nav_home']=(solid(W,"M12,4.3 L4.2,11 V19.3 a1.7,1.7 0 0 0 1.7,1.7 H18.1 a1.7,1.7 0 0 0 1.7,-1.7 V11 Z",1.8)
    +fill(O,"M10,21 V16.2 a1.5,1.5 0 0 1 1.5,-1.5 H12.5 a1.5,1.5 0 0 1 1.5,1.5 V21 Z"))
# Shorts: rounded card centred on (12,12), play mark centred by its centroid.
icons['nav_shorts']=line(W,rrect(5.6,3,12.8,18,3),2.2)+solid(O,play(12,12,5.2,6.4),1.6)
# Explore: ring + diamond needle through the exact centre, orange tip up-right.
c=12; t=4.9; s=1.9; d=1/math.sqrt(2)
up=(c+t*d,c-t*d); dn=(c-t*d,c+t*d); p1=(c+s*d,c+s*d); p2=(c-s*d,c-s*d)
icons['nav_explore']=line(W,circle(12,12,8.9),2.2)+solid(O,poly([up,p1,p2]),1.2)+solid(W,poly([dn,p2,p1]),1.2)
# Categories: four rounded tiles on a symmetric grid, one orange.
icons['nav_categories']=(fill(O,rrect(3.5,3.5,7.4,7.4,2.2))+fill(W,rrect(13.1,3.5,7.4,7.4,2.2))
    +fill(W,rrect(3.5,13.1,7.4,7.4,2.2))+fill(W,rrect(13.1,13.1,7.4,7.4,2.2)))
# Pornstars: person + rounded orange star.
icons['nav_pornstars']=(fill(W,circle(10,8.3,3.6))+solid(W,"M3.4,20.2 a6.6,6 0 0 1 13.2,0 Z",1.6)+solid(O,star(18.4,6.4,3.3,1.45),1.1))
# Channels: centred dot, inner white arcs, outer orange arcs, all on (12,12).
def arcs(r,span):
    a1=arc_pt(12,12,r,180-span); a2=arc_pt(12,12,r,180+span); b1=arc_pt(12,12,r,-span); b2=arc_pt(12,12,r,span)
    return (f"M{a1[0]:.2f},{a1[1]:.2f} A{r},{r} 0 0,1 {a2[0]:.2f},{a2[1]:.2f} "
            f"M{b1[0]:.2f},{b1[1]:.2f} A{r},{r} 0 0,1 {b2[0]:.2f},{b2[1]:.2f}")
icons['nav_channels']=fill(W,circle(12,12,2.6))+line(W,arcs(5.6,42),2.2)+line(O,arcs(9.4,42),2.2)
# GIFs: rounded frame + orange loop arrow centred in it.
r=3.3; st=-40; en=st+290
p0=arc_pt(12,12,r,st); pe=arc_pt(12,12,r,en)
loop=f"M{p0[0]:.2f},{p0[1]:.2f} A{r},{r} 0 1,1 {pe[0]:.2f},{pe[1]:.2f}"
ang=math.radians(en); tx,ty=-math.sin(ang),math.cos(ang)   # tangent at the end (clockwise direction)
nx,ny=math.cos(ang),math.sin(ang)
tip=(pe[0]+tx*1.9,pe[1]+ty*1.9); b1=(pe[0]+nx*1.5,pe[1]+ny*1.5); b2=(pe[0]-nx*1.5,pe[1]-ny*1.5)
icons['nav_gifs']=line(W,rrect(3,5,18,14,3),2.2)+line(O,loop,2.1)+solid(O,poly([tip,b1,b2]),1.0)
# Photos: back frame edge, front rounded frame, orange sun, rounded mountains.
icons['nav_photos']=(line(W,"M8,3.6 H17.6 a2.8,2.8 0 0 1 2.8,2.8 V16",2.0)
    +line(W,rrect(3.6,7.2,13.2,13.2,2.6),2.1)
    +fill(O,circle(12.6,11.3,1.5))
    +solid(W,"M6.2,18.2 L9.4,14.4 L11.8,16.8 L13.3,15.4 L14.6,18.2 Z",1.3))
# Clips: scissors, white blades crossing above two orange rings.
icons['nav_clips']=(line(W,"M6.2,3.6 L15.1,15.6 M17.8,3.6 L8.9,15.6",2.2)+line(O,circle(7.1,18.1,2.7),2.1)+line(O,circle(16.9,18.1,2.7),2.1))
# Community: two members, the one in front white, the one behind orange.
icons['nav_community']=(line(O,"M15.2,5.4 a3.2,3.2 0 0 1 0,6.2 M17.4,14.6 a5.2,5.2 0 0 1 3.4,4.8",2.2)
    +fill(W,circle(9.2,8.4,3.5))+solid(W,"M3,19.8 a6.2,5.6 0 0 1 12.4,0 Z",1.6))
# Downloads: rounded orange arrow, rounded white tray, both centred on x=12.
icons['nav_downloads']=(line(O,"M12,3.6 V14.2 M7.6,10 L12,14.4 L16.4,10",2.4)
    +line(W,"M4.6,15.6 V18.4 a2,2 0 0 0 2,2 H17.4 a2,2 0 0 0 2,-2 V15.6",2.3))
# History: ring + orange hands from the exact centre.
icons['nav_history']=line(W,circle(12,12,8.9),2.2)+line(O,"M12,7.3 V12 L15.3,14",2.2)
# Settings: three rounded sliders with orange knobs.
icons['nav_settings']=(line(W,"M4.2,6.5 H19.8 M4.2,12 H19.8 M4.2,17.5 H19.8",2.0)
    +fill(O,circle(9,6.5,2.3))+fill(O,circle(15.4,12,2.3))+fill(O,circle(8,17.5,2.3)))

out=sys.argv[1]
for name,body in icons.items():
    open(os.path.join(out,name+'.xml'),'w').write(f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Original bottom-bar icon (tools: scratchpad make_icons.py): white shape, one orange accent, rounded joins. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
{body}</vector>
''')
print(len(icons),'icons')
