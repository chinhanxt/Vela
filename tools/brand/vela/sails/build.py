"""Draws the Vela mark (two sails, one wind) and writes the app drawables: python3 build.py <repo root>"""
import math,sys
def sail(K,H,b):
    (x0,y0),(x1,y1)=K,H; c=math.hypot(x1-x0,y1-y0); s=c*b; R=(c*c/4+s*s)/(2*s)
    return K,H,R
L=sail((112,211),(39.8,86),.245); R_=sail((138,211),(194,44),.245); W=16
# bbox incl. arc by sampling -> centre optically
def pts(K,H,R):
    (x0,y0),(x1,y1)=K,H; dx,dy=x1-x0,y1-y0;c=math.hypot(dx,dy)
    mx,my=(x0+x1)/2,(y0+y1)/2; h=math.sqrt(R*R-c*c/4); nx,ny=-dy/c,dx/c
    cx,cy=mx-nx*h,my-ny*h  # centre left of belly
    a0=math.atan2(y1-cy,x1-cx);a1=math.atan2(y0-cy,x0-cx)
    while a1<a0:a1+=2*math.pi
    return [(cx+R*math.cos(a0+(a1-a0)*t/60),cy+R*math.sin(a0+(a1-a0)*t/60)) for t in range(61)]
P=pts(*L)+pts(*R_)+[L[0],L[1],R_[0],R_[1]]
xs=[p[0] for p in P];ys=[p[1] for p in P]
bx=(min(xs)-8,max(xs)+8,min(ys)-8,max(ys)+8);print(bx)
cx,cy=(bx[0]+bx[1])/2,(bx[2]+bx[3])/2;size=max(bx[1]-bx[0],bx[3]-bx[2])
gap=min(math.dist(p,q) for p in pts(*L) for q in [(R_[0][0]+(R_[1][0]-R_[0][0])*t/80,R_[0][1]+(R_[1][1]-R_[0][1])*t/80) for t in range(81)])-W
print('gap',gap)
def path(S,to,at):
    k=to/size; f=lambda p:(at+(p[0]-cx)*k,at+(p[1]-cy)*k)
    (a,b),(c,d),r=f(S[0]),f(S[1]),S[2]*k
    return f'M{a:.2f},{b:.2f} L{c:.2f},{d:.2f} A{r:.2f},{r:.2f} 0 0 1 {a:.2f},{b:.2f} Z',W*k
I,O,WH='#15171A','#F4511E','#FAF8F5'
def svg(n,a,b,to=200,bg=None):
    s=''.join(f'<path fill="{c}" stroke="{c}" stroke-width="{w:.2f}" stroke-linejoin="round" d="{d}"/>' for (d,w),c in((path(L,to,128),a),(path(R_,to,128),b)))
    open(n,'w').write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256"><title>Vela</title>{bg or ""}{s}</svg>')
svg('vela.svg',I,O); svg('vela-white.svg',WH,O); svg('vela-mono.svg',I,I)
svg('vela-icon.svg',WH,O,138,f'<rect width="256" height="256" fill="#141619"/>')
def vec(a,b,to,c):
    s=''.join(f'''    <path
        android:fillColor="{x}"
        android:strokeColor="{x}"
        android:strokeWidth="{w:.2f}"
        android:strokeLineJoin="round"
        android:pathData="{d}" />
''' for (d,w),x in((path(L,to,54),a),(path(R_,to,54),b)))
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- {c} Two sails filled by the same wind: a V, and the waves of a voice. Masters: tools/brand/vela/sails/ -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
{s}</vector>
'''
if len(sys.argv)>1:
    r=sys.argv[1]+'/app/src/main/res/drawable/'
    open(r+'mika_launcher_foreground.xml','w').write(vec('#FFFAF8F5','#FFF4511E',55,'Vela launcher foreground (108dp viewport, 66dp safe zone).'))
    open(r+'vela_launcher_monochrome.xml','w').write(vec('#FFFFFFFF','#FFFFFFFF',55,'Vela themed-icon layer.'))
    open(r+'vela_mark.xml','w').write(vec('#FF15171A','#FFF4511E',96,'Vela mark for light pages.'))
    (a,wa),(b,wb)=path(L,21,12),path(R_,21,12)
    open(r+'ic_notification.xml','w').write(f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Vela status-bar icon (24dp white silhouette). Masters: tools/brand/vela/sails/ -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path android:fillColor="#FFFFFFFF" android:strokeColor="#FFFFFFFF" android:strokeWidth="{wa:.2f}" android:strokeLineJoin="round" android:pathData="{a}" />
    <path android:fillColor="#FFFFFFFF" android:strokeColor="#FFFFFFFF" android:strokeWidth="{wb:.2f}" android:strokeLineJoin="round" android:pathData="{b}" />
</vector>
''')
