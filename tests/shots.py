"""예시 화면 찍기 (사용자에게 보이지 않는 데스크톱에서, 서버는 켜지 않음).  python tests/shots.py <SyncPier 폴더> <나올 폴더> [페이지,…] [light-ko,dark-en,…]"""
import json, os, shutil, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gui import App, u
src, out = (os.path.abspath(x) for x in sys.argv[1:3]); pages = (sys.argv[3] if len(sys.argv) > 3 and sys.argv[3] else "home,server,users,sessions,activity,smb,files,sites,find,settings").split(",")
kinds = sys.argv[4].split(",") if len(sys.argv) > 4 else ["light-ko", "dark-ko", "light-en", "dark-en"]
os.makedirs(out, exist_ok=True)
for kd in kinds:
    th, lg = kd.split("-"); d = os.path.join(out, "app-" + kd); shutil.rmtree(d, True); shutil.copytree(src, d, ignore=shutil.ignore_patterns("data")); os.makedirs(os.path.join(d, "data")); open(os.path.join(d, "portable.txt"), "w").close()
    json.dump({"theme": th, "lang": lg, "boot.anim": False, "firstrun.done": True, "update.auto": False}, open(os.path.join(d, "data", "settings.json"), "w"))
    a = App(os.path.join(d, "SyncPier.exe"), d, "--demo"); e = time.time() + 20
    while not a.tops() and time.time() < e: time.sleep(.2)
    time.sleep(1.2); w = a.tops()[0]
    def req(t): open(os.path.join(d, "data", "open.req"), "w", encoding="utf-8").write(t)
    for p in pages:
        req("page:" + p); time.sleep(1.1); a.shot(w, os.path.join(out, f"{p}-{kd}.png"))
        if p == "settings":
            hosts = [c for c in a.kids(w) if a.rect(c)[3] > 400]
            n = 0; r0 = None
            for i in range(9):   # 휠로 내리며 찍기
                h = u.GetDlgItem(w, 0) or 0
                for c in sorted(hosts, key=lambda c: -a.rect(c)[2])[:4]: u.PostMessageW(c, 0x115, 3, 0)
                time.sleep(.35); f = os.path.join(out, f"{p}-{kd}-{i+1}.png"); a.shot(w, f)
    req("exit"); a.p.wait(5); a.p.poll() is None and a.p.kill(); shutil.rmtree(d, True)
print("ok")
