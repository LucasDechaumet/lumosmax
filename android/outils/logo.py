"""Génère le logo (bannière, icône) de Lumos Max. Usage : python outils/logo.py  (nécessite fonttools)"""
import os, sys
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
RES = os.path.join(os.path.dirname(__file__), '../app/src/main/res/')

# Dessin dans un carré de 100 : une baguette et sa lumière. Repris dans ui/components/LumosLogo.kt.
import math
TIP, ANGLE = (67, 32), 40
WAND = ("M-1.3,0H1.3L2.8,45H-2.8Z M-4.2,46.2H4.2V49.6H-4.2Z M-3.6,51H3.6Q5.6,53 5.6,56Q5.2,58 4.4,60L5,70Q6,72 6,74Q6,78.5 0,78.5"
        "Q-6,78.5 -6,74Q-6,72 -5,70L-4.4,60Q-5.2,58 -5.6,56Q-5.6,53 -3.6,51Z")
def star():
    p = []
    for i in range(16):
        r = 5.5 if i % 2 else (29 if i % 4 == 0 else 18); a = math.radians(i * 22.5 - 90)
        p.append(f"{r * math.cos(a):.2f},{r * math.sin(a):.2f}")
    return "M" + "L".join(p) + "Z M-9,0A9,9 0,1 1,9 0A9,9 0,1 1,-9 0Z"
STAR = star()
HALO = "M-32,0A32,32 0,1 1,32 0A32,32 0,1 1,-32 0Z"

def text(t, size, x, base):
    f = instantiateVariableFont(TTFont(RES + 'font/outfit.ttf'), {"wght": 400}); gs = f.getGlyphSet(); cm = f.getBestCmap(); k = size / f['head'].unitsPerEm
    pen = SVGPathPen(gs, ntos=lambda v: f"{v:.2f}".rstrip('0').rstrip('.'))
    for c in t:
        gs[cm[ord(c)]].draw(TransformPen(pen, (k, 0, 0, -k, x, base))); x += gs[cm[ord(c)]].width * k
    return pen.getCommands(), x

def logo(s, x, y, bg):
    grad = '<gradient android:type="radial" android:centerX="0" android:centerY="0" android:gradientRadius="32" android:startColor="#CCC3C9FF" android:endColor="#00C3C9FF"/>'
    return f'''    <group android:scaleX="{s}" android:scaleY="{s}" android:translateX="{x:.1f}" android:translateY="{y:.1f}">
        <group android:translateX="{TIP[0]}" android:translateY="{TIP[1]}">
            <path android:pathData="{HALO}"><aapt:attr name="android:fillColor">{grad}</aapt:attr></path>
            <path android:fillColor="#FFFFFF" android:pathData="{STAR}"/>
            <group android:rotation="{ANGLE}"><path android:fillColor="#FFFFFF" android:pathData="{WAND}"/></group>
        </group>
    </group>
'''
HEAD = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Généré par outils/logo.py -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"\n'
size, s = 37, .84
_, w = text("Lumos Max", size, 0, 0)
x0 = (320 - (84 + 12 + w)) / 2
name, _ = text("Lumos Max", size, x0 + 96, 90 + .35 * size)
BG = "#11121D"
open(RES + 'drawable/banner.xml', 'w').write(HEAD + f'''    android:width="320dp" android:height="180dp" android:viewportWidth="320" android:viewportHeight="180">
    <path android:fillColor="{BG}" android:pathData="M0,0h320v180h-320z"/>
{logo(s, x0, 90 - 50 * s, BG)}    <path android:fillColor="#FFFFFF" android:pathData="{name}"/>
</vector>
''')
R = "M24,0h60a24,24 0,0 1,24 24v60a24,24 0,0 1,-24 24h-60a24,24 0,0 1,-24 -24v-60a24,24 0,0 1,24 -24z"
open(RES + 'drawable/ic_launcher_legacy.xml', 'w').write(HEAD + f'''    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="{BG}" android:pathData="{R}"/>
{logo(.8, 14, 14, BG)}</vector>
''')
if len(sys.argv) > 1:  # aperçu SVG
    g = lambda s, x, y: f'<g transform="translate({x},{y}) scale({s}) translate({TIP[0]},{TIP[1]})"><path fill="url(#g)" d="{HALO}"/><path fill="#fff" d="{STAR}"/><path transform="rotate({ANGLE})" fill="#fff" d="{WAND}"/></g>'
    open(sys.argv[1], 'w').write(f'<svg xmlns="http://www.w3.org/2000/svg" width="960" height="960" viewBox="0 0 320 320"><defs><radialGradient id="g" gradientUnits="userSpaceOnUse" cx="0" cy="0" r="32"><stop stop-color="#C3C9FF" stop-opacity=".8"/><stop offset="1" stop-color="#C3C9FF" stop-opacity="0"/></radialGradient></defs><rect width="320" height="320" fill="#333"/><rect width="320" height="180" fill="{BG}"/>{g(s,x0,90-50*s)}<path fill="#fff" d="{name}"/><g transform="translate(20,195)"><path fill="{BG}" d="{R}"/>{g(.8,14,14)}</g><g transform="translate(160,220) scale(.4)"><path fill="{BG}" d="{R}"/>{g(.8,14,14)}</g></svg>')
