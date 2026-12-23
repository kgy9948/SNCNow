"""SNCNow 아이콘 만들기: SVG 원본 · PNG · app.ico · Android 적응형/단색/알림 아이콘.
규격은 다른 Now 아이콘과 같음 (108 격자, 대각선 그러데이션 타일, 흰 선 6, 채운 요소 하나).
  python branding/icon.py        (Pillow, Chrome 또는 Edge 필요)"""
import os, shutil, subprocess, tempfile
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(HERE)
SW, GS, C1, C2 = 6, 0.88, "#539FDB", "#20589F"
def rrect(x, y, w, h, r): return (f"M{x+r},{y}h{w-2*r}a{r},{r} 0 0,1 {r},{r}v{h-2*r}a{r},{r} 0 0,1 {-r},{r}h{-(w-2*r)}a{r},{r} 0 0,1 {-r},{-r}v{-(h-2*r)}a{r},{r} 0 0,1 {r},{-r}z")
def circle(cx, cy, r): return f"M{cx-r},{cy}a{r},{r} 0 1,0 {2*r},0a{r},{r} 0 1,0 {-2*r},0z"
# 서버 한 대 + 상태 불(채움) + 올림 · 받음 화살표
PARTS = [("s", rrect(33, 32, 42, 18, 5)), ("s", "M41,41h10"), ("f", circle(65, 41, 3.8)),
         ("s", "M42,76V60M35.5,66.5L42,60l6.5,6.5"), ("s", "M66,60V76M59.5,69.5L66,76l6.5,-6.5")]
def svg(size=None):
    wh = f' width="{size}" height="{size}"' if size else ""
    b = "".join(f'<path d="{d}" fill="none" stroke="#fff" stroke-width="{SW}" stroke-linecap="round" stroke-linejoin="round"/>' if k == "s" else f'<path d="{d}" fill="#fff"/>' for k, d in PARTS)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72"{wh}><defs><linearGradient id="g" gradientUnits="userSpaceOnUse" x1="18" y1="18" x2="90" y2="90">'
            f'<stop offset="0" stop-color="{C1}"/><stop offset="1" stop-color="{C2}"/></linearGradient></defs><rect x="18" y="18" width="72" height="72" rx="16" fill="url(#g)"/>'
            f'<g transform="translate(54 54) scale({GS}) translate(-54 -54)">{b}</g></svg>')
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'
def vparts(ind): return "\n".join(f'{ind}<path android:pathData="{d}" android:strokeColor="#FFFFFF" android:strokeWidth="{SW}" android:strokeLineCap="round" android:strokeLineJoin="round" />' if k == "s" else f'{ind}<path android:pathData="{d}" android:fillColor="#FFFFFF" />' for k, d in PARTS)
HEAD = '<?xml version="1.0" encoding="utf-8"?>\n<!-- branding/icon.py 가 만든 파일 -->\n'
FG = HEAD + f'<vector {NS}\n    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n  <group android:pivotX="54" android:pivotY="54" android:scaleX="{GS}" android:scaleY="{GS}">\n{vparts("    ")}\n  </group>\n</vector>\n'
STAT = HEAD + f'<vector {NS}\n    android:width="24dp" android:height="24dp" android:viewportWidth="54" android:viewportHeight="54">\n  <group android:translateX="-27" android:translateY="-27">\n{vparts("    ")}\n  </group>\n</vector>\n'
BG = HEAD + f'''<vector {NS} xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="18" android:startY="18" android:endX="90" android:endY="90"
                android:startColor="{C1}" android:endColor="{C2}" />
        </aapt:attr>
    </path>
</vector>
'''
ADAPT = f'''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon {NS}>
    <background android:drawable="@drawable/ic_launcher_bg" />
    <foreground android:drawable="@drawable/ic_launcher_fg" />
    <monochrome android:drawable="@drawable/ic_launcher_fg" />
</adaptive-icon>
'''
def w(rel, txt):
    p = os.path.join(ROOT, rel); os.makedirs(os.path.dirname(p), exist_ok=True); open(p, "w", encoding="utf-8", newline="\n").write(txt)
def main():
    w("branding/SNCNow.svg", svg()); w("docs/img/icon.svg", svg())
    res = "android/app/src/main/res/"
    w(res + "drawable/ic_launcher_bg.xml", BG); w(res + "drawable/ic_launcher_fg.xml", FG); w(res + "drawable/ic_stat.xml", STAT)
    w(res + "mipmap-anydpi-v26/ic_launcher.xml", ADAPT); w(res + "mipmap-anydpi-v26/ic_launcher_round.xml", ADAPT)
    exe = next(p for p in (r"C:\Program Files\Google\Chrome\Application\chrome.exe", r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe", shutil.which("chrome") or "") if p and os.path.exists(p))
    with tempfile.TemporaryDirectory() as td:
        h = os.path.join(td, "i.html"); open(h, "w", encoding="utf-8").write('<html><body style="margin:0;background:transparent">' + svg(1024) + "</body></html>")
        png = os.path.join(td, "o.png")
        subprocess.run([exe, "--headless=new", "--disable-gpu", "--hide-scrollbars", f"--user-data-dir={os.path.join(td,'p')}", f"--screenshot={png}", "--window-size=1024,1024", "--default-background-color=00000000", h], check=True, capture_output=True, timeout=60)
        im = Image.open(png).convert("RGBA")
        for s in (512, 192): im.resize((s, s), Image.LANCZOS).save(os.path.join(HERE, f"SNCNow_{s}.png"), optimize=True)
        im.save(os.path.join(ROOT, "app.ico"), sizes=[(n, n) for n in (16, 20, 24, 32, 40, 48, 64, 128, 256)])
main()
