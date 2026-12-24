"""실제 창 조작 시험 (보이지 않는 데스크톱 · 127.0.0.1 · 포터블 데이터).  python tests/flow.py <SyncPier 폴더> <작업 폴더> <옛 ServerNow 폴더> <옛 ClientNow 폴더>"""
import json, os, shutil, subprocess, sys, time
sys.stdout.reconfigure(encoding="utf-8"); os.environ["SNCNOW_BIND"] = "127.0.0.1"
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gui import App, u
new, work, osrv, ocli = (os.path.abspath(x) for x in sys.argv[1:5]); bad = 0
def ck(n, ok, i=""):
    global bad; bad += not ok; print(("OK   " if ok else "FAIL ") + n + ("" if ok else "  " + str(i)[:400]), flush=True)
def run(exe, *a): p = subprocess.run([exe, *a], capture_output=True, timeout=60, stdin=subprocess.DEVNULL); return p.returncode, (p.stdout + p.stderr).decode("utf-8", "replace")
def fresh(n, src, exe, **st):
    d = os.path.join(work, n); shutil.rmtree(d, True); shutil.copytree(src, d, ignore=shutil.ignore_patterns("data")); os.makedirs(d + "/data"); open(d + "/portable.txt", "w").close()
    json.dump(dict({"lang": "ko", "theme": "light", "boot.anim": False, "update.auto": False}, **st), open(d + "/data/settings.json", "w")); return os.path.join(d, exe)
def shot(a, name): time.sleep(.5); w = a.tops()[0]; a.shot(w, os.path.join(work, name + ".png"))
def start(exe, args=""):
    a = App(exe, os.path.dirname(exe), args); e = time.time() + 20
    while not a.tops() and time.time() < e: time.sleep(.2)
    time.sleep(1); return a
def text(a): return "\n".join(t for w in a.tops() for t in [a.text(c) for c in a.kids(w)] if t)
# 1. 첫 실행: 마법사 → 서버 켜기 → 사용자 → 포트
N = fresh("f1", new, "SyncPier.exe"); share = os.path.join(work, "f_share"); shutil.rmtree(share, True); os.makedirs(share); open(share + "/hello.txt", "w").write("hi")
json.dump({"sftpPort": 43010, "ftpPort": 43011, "davPort": 43012, "nowPort": 43013, "webPort": 43014, "discovery": False}, open(os.path.dirname(N) + "/data/server.json", "w"))
a = start(N); time.sleep(1.5); ck("처음 켜면 마법사", len(a.tops()) == 2, len(a.tops()))
wz = a.tops()[0]; a.shot(wz, work + "/wizard1.png"); t = text(a)
ck("서버는 처음에 꺼져 있음", run(N, "server", "status", "--json")[1].find('"on":false') > 0)
def wait(f, t=8):
    e = time.time() + t
    while time.time() < e and not f(): time.sleep(.2)
def nxt():
    was = text(a); a.btn("다음"); wait(lambda: text(a) != was, 5); time.sleep(.6)
if "쓰던 설정 가져오기" in t: a.btn("건너뛰기"); time.sleep(.5)
ck("모양 단계", "모양" in text(a)); nxt(); wait(lambda: "이 PC 를 파일 서버로 쓰기" in text(a)); ck("서버 단계", "이 PC 를 파일 서버로 쓰기" in text(a), text(a))
nxt(); ck("서버를 안 켜면 폴더 · 포트 단계를 건너뜀", "두 창은 왼쪽에 내 PC" in text(a), text(a)); a.btn("이전"); time.sleep(.5)
a.btn("이 PC 를 파일 서버로 쓰기", nth=0) if False else a.click(a.find("이 PC 를 파일 서버로 쓰기"), 12); nxt(); ck("서버를 켜면 사용자 단계", "보이는 폴더" in text(a), text(a)); a.shot(a.tops()[0], work + "/wizard3.png")
ck("서버 켜짐 (127.0.0.1)", run(N, "ls", "this-pc")[1].find("사용자가 없습니다") >= 0, run(N, "ls", "this-pc"))
for _ in range(6): "시작하기" in text(a) or (a.btn("건너뛰기"), time.sleep(.5))
a.shot(a.tops()[0], work + "/wizard9.png"); a.btn("시작하기"); time.sleep(1.2); ck("마법사 끝", len(a.tops()) == 1)
# 2. 명령줄로 사용자를 만들면 켜져 있는 창이 바로 따라감 → '이 PC' 로 연결
run(N, "server", "user", "add", "me", "--password", "pass-123", "--path", share, "--write"); time.sleep(1.5)
open(os.path.dirname(N) + "/data/open.req", "w").write("page:home"); time.sleep(1); shot(a, "home_on"); ck("한눈에: 서버 켜짐 + '이 PC'", "● 켜짐" in text(a) and "이 PC" in text(a), text(a))
a.btn("연결"); time.sleep(3); shot(a, "files_local"); t = text(a); ck("'이 PC' 연결 (묻지 않음)", "이 PC 에 연결됨" in t and len(a.tops()) == 1, t)
# 3. 두 번째로 실행하면 새 창 대신 켜져 있는 창이 받음
c = App(N, os.path.dirname(N), "--page users"); ck("두 번째 실행은 바로 끝남", c.p.wait(10) == 0); time.sleep(1); ck("그 창에서 '사용자' 페이지", "사용자 추가…" in text(a), text(a))
# 4. 닫으면: 서버가 켜져 있으면 계속, 꺼져 있으면 끝남
a.close(a.tops()[0]); time.sleep(1.5); ck("서버가 켜져 있으면 닫아도 계속", a.p.poll() is None and not a.tops() and run(N, "ls", "this-pc")[0] == 0)
App(N, os.path.dirname(N)).p.wait(10); time.sleep(1.5); ck("다시 실행하면 창이 돌아옴", len(a.tops()) == 1)
open(os.path.dirname(N) + "/data/open.req", "w").write("page:server"); time.sleep(1); a.btn("서버 끄기"); time.sleep(1.5); ck("서버 끄기 단추", run(N, "ls", "this-pc")[0] == 1); shot(a, "server_off")
a.close(a.tops()[0]); ck("서버가 꺼져 있으면 닫을 때 끝남", a.p.wait(8) is not None, a.p.poll()); a.p.poll() is None and a.p.kill()
# 5. 옛 ServerNow 가 같은 포트로 켜져 있을 때
S = fresh("f_old", osrv, "ServerNow.exe"); ports = dict(sftp=43110, ftp=43111, dav=43112, now=43113, web=43114)
run(S, "user", "add", "old", "--password", "pass-123", "--path", share); [run(S, "set", k + "-port", str(v)) for k, v in ports.items()]; run(S, "set", "discovery", "off")
M = fresh("f2", new, "SyncPier.exe", **{"firstrun.done": True}); run(M, "import", "--server", os.path.dirname(S), "-y"); json.dump(dict(json.load(open(os.path.dirname(M) + "/data/settings.json", encoding="utf-8")), theme="light", lang="ko"), open(os.path.dirname(M) + "/data/settings.json", "w"))
o = subprocess.Popen([S, "serve"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(3)
b = start(M); wait(lambda: "ServerNow 끄고 이어받기" in text(b), 15); t = text(b); ck("옛 ServerNow 와 포트가 겹치면 쉬운 말로 물음", "ServerNow 끄고 이어받기" in t, t); b.shot(b.tops()[0], work + "/conflict.png")
b.btn("다른 포트로"); time.sleep(2); t = text(b); ck("다른 포트로 옮김", "포트를 바꿨습니다" in t, t); b.shot(b.tops()[0], work + "/moved.png"); b.btn("확인"); time.sleep(1)
st = json.loads(run(M, "status", "--json")[1]); ck("새 포트로 켜짐 · 옛 것은 그대로", st["sftpPort"] != 43110 and st["running"] and o.poll() is None and run(M, "ls", "this-pc")[0] == 0, st)
o.kill(); b.p.kill()
print("실패", bad); sys.exit(bool(bad))
