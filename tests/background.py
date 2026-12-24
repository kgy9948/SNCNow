"""로그인 전에 켜진 서버(--autostart boot) 와 창이 이어지는지.  python tests/background.py <SyncPier 폴더> <작업 폴더>
화면은 보이지 않는 데스크톱, 서버는 127.0.0.1, 작업 스케줄러 · 방화벽은 가짜. 진짜 부팅 · 로그인 전 세션은 여기서 시험하지 못함 (같은 세션에서 화면 없이 켜 봄)."""
import json, os, shutil, socket, subprocess, sys, time
sys.stdout.reconfigure(encoding="utf-8"); sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gui import App
src, work = (os.path.abspath(x) for x in sys.argv[1:3]); d = os.path.join(work, "bg"); shutil.rmtree(d, True); shutil.copytree(src, d, ignore=shutil.ignore_patterns("data")); open(d + "/portable.txt", "w").close(); os.makedirs(d + "/data"); os.makedirs(work + "/share", exist_ok=True); open(work + "/share/hello.txt", "w").write("hi")
exe = os.path.join(d, "SyncPier.exe"); os.environ.update(SNCNOW_BIND="127.0.0.1", SNCNOW_SIM=os.path.join(work, "bg-sim.json"), SNCNOW_PASSWORD="", NOWKIT_AUTOSTART_SIM=""); json.dump({}, open(os.environ["SNCNOW_SIM"], "w"))
json.dump({"firstrun.done": True, "update.auto": False, "boot.anim": False, "tray.told": True, "fw.skip": True}, open(d + "/data/settings.json", "w")); bad = 0
def ck(n, ok, i=""):
    global bad; bad += not ok; print(("OK   " if ok else "FAIL ") + n + ("" if ok else "\n     " + str(i)[:900]), flush=True)
def run(*a): p = subprocess.run([exe, *a], capture_output=True, timeout=60, stdin=subprocess.DEVNULL); return p.returncode, (p.stdout + p.stderr).decode("utf-8", "replace")
def bg(): return subprocess.Popen([exe, "--autostart", "boot"], stdin=subprocess.DEVNULL)
def up(p):
    try: socket.create_connection(("127.0.0.1", p), 1).close(); return True
    except OSError: return False
def until(f, t=12):
    e = time.time() + t
    while time.time() < e:
        if f(): return True
        time.sleep(.2)
    return False
def log(): return open(d + "/data/log.txt", encoding="utf-8").read() if os.path.exists(d + "/data/log.txt") else ""
B = 45310; run("server", "user", "add", "me", "--password", "pass-123", "--path", work + "/share", "--write"); [run("server", "set", k + "-port", str(B + i)) for i, k in enumerate(("sftp", "ftp", "dav", "now", "web"))]; run("server", "set", "discovery", "off"); run("server", "on"); run("role", "both"); run("sites", "has-local")
w = None; b = bg()
try:
    ck("화면 없이 서버가 켜짐", until(lambda: up(B) and up(B + 3)) and b.poll() is None, log()); b2 = bg(); ck("두 번 켜지지 않음", b2.wait(10) == 0 and b.poll() is None)
    pf = d + "/data/ports/syncpier.json"; ports = lambda: {x["port"]: x for x in json.load(open(pf, encoding="utf-8"))["ports"]} if os.path.exists(pf) else {}
    until(lambda: B in ports()); ck("포트 알림 파일: 연 포트 · 바꾸는 명령", ports().get(B, {}).get("setPort") == "server set sftp-port {port}" and json.load(open(pf, encoding="utf-8"))["pid"] == b.pid, ports())
    c, o = run("status", "--json"); ck("status 에 background", json.loads(o)["background"] and json.loads(o)["running"], o)
    c, o = run("server", "serve"); ck("serve 는 이미 돌고 있다고 알림", c == 1 and "뒤에서" in o, o)
    c, o = run("ls", "this-pc", "-y"); ck("'이 PC' 로 접속 (처음: 토큰을 만들고 확인 값으로 맞춤)", c == 0, o); ck("확인 값 파일에 토큰이 없음", len(open(d + "/data/local-link.dat.sha256").read()) == 44)
    w = App(exe, d, "--autostart normal"); time.sleep(4); ck("창은 알림 영역에 · 서버를 또 켜지 않고 붙음", w.p.poll() is None and not w.tops() and "뒤에서 도는 서버에 붙음" in log() and up(B), log())
    k = socket.create_connection(("127.0.0.1", B)); k.settimeout(10); k.recv(100); time.sleep(2)
    run("server", "set", "web", "on"); ck("설정을 바꾸면 뒤쪽 서버가 따름", until(lambda: up(B + 4)), log()); k.settimeout(1)
    try: alive = k.recv(1) != b""
    except socket.timeout: alive = True
    except OSError: alive = False
    ck("그동안 접속은 끊기지 않음", alive); k.close()
    q = App(exe, d); q.p.wait(15); q.p.poll() is None and q.p.kill(); ck("다시 열면 창이 보임", until(lambda: bool(w.tops()))); ev = open(d + "/data/activity.log", encoding="utf-8").read(); ck("시작 기록은 한 번씩", ev.count("SFTP\t\t\t시작 (") == 1, ev)
    b.kill(); b.wait(); ck("뒤쪽 서버가 없어지면 창이 이어받음", until(lambda: "창이 이어받음" in log() and up(B) and up(B + 4)), log())
    b = bg(); ck("뒤쪽 서버가 다시 켜지면 창이 포트를 넘겨줌", until(lambda: log().count("뒤에서 도는 서버에 붙음") == 2, 10) and until(lambda: up(B) and up(B + 3) and up(B + 4), 15), log()); w.p.kill(); w.p.wait(5); time.sleep(1); ck("창을 꺼도 서버는 그대로", b.poll() is None and up(B) and up(B + 4), log())
    c, o = run("ls", "this-pc", "-y"); ck("'이 PC' 접속", c == 0, o)
    c, o = run("server", "off"); ck("server off → 뒤쪽 서버가 받기를 멈춤 (프로세스는 남음)", until(lambda: not up(B) and not up(B + 3)) and b.poll() is None, o); ck("받기를 멈추면 포트 알림도 없어짐", until(lambda: B not in ports(), 5), ports()); run("server", "on"); ck("server on → 다시", until(lambda: up(B)))
    run("role", "client", "-y"); ck("서버 기능을 끄면 멈춤", until(lambda: not up(B) and not up(B + 3))); b.kill(); b.wait(); b = bg(); ck("서버 기능이 꺼져 있으면 부팅 때도 켜지지 않음", b.wait(10) == 0 and not up(B))
    ck("뜻밖의 오류 없음", "오류:" not in log() and "Exception" not in log(), log()[-1500:])
finally:
    for p in (b, w and w.p):
        if p and p.poll() is None: p.kill()
print("ALL OK" if not bad else "%d FAILED" % bad); time.sleep(.5); shutil.rmtree(d, True); sys.exit(bad)
