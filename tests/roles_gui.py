"""쓸 기능 고르기 · 끄고 켜기를 실제 창으로 (보이지 않는 데스크톱 · 127.0.0.1 · 가짜 Windows).  python tests/roles_gui.py <SyncPier 폴더> <작업 폴더> [1,2,3,4,5]"""
import atexit, ftplib, json, os, re, shutil, socket, subprocess, sys, time
sys.stdout.reconfigure(encoding="utf-8"); os.environ["SNCNOW_BIND"] = "127.0.0.1"; os.environ["SNCNOW_PASSWORD"] = ""
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
new, work = (os.path.abspath(x) for x in sys.argv[1:3]); parts = (sys.argv[3] if len(sys.argv) > 3 else "1,2,3,4,5").split(","); os.makedirs(work, exist_ok=True)
tag = parts[0]; simf = os.path.join(work, "sim%s.json" % tag); os.environ["SNCNOW_SIM"] = simf; json.dump({}, open(simf, "w"))
from gui import App, u
bad = 0
def ck(n, ok, i=""):
    global bad; bad += not ok; print(("OK   " if ok else "FAIL ") + n + ("" if ok else "  " + str(i)[:500]), flush=True)
def _legacy(exe): return '<?xml version="1.0" encoding="UTF-16"?><Task xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task"><Triggers><LogonTrigger/></Triggers><Principals><Principal><RunLevel>HighestAvailable</RunLevel></Principal></Principals><Settings/><Actions><Exec><Command>"%s"</Command><Arguments>--tray</Arguments></Exec></Actions></Task>' % exe
def _auto(f): return os.path.splitext(f)[0] + ".auto.json"
def sim_put(f, k):   # task · run 은 자동 실행 흉내 파일로 (1.1.0 이 만들던 모양), 나머지는 그대로
    a = {}; t, r = k.pop("task", ""), k.pop("run", "")
    if t: a["task:NAMU.LABS\\SyncPier"] = t if t.startswith("<?xml") else _legacy(t)
    if r: a["run:SyncPier"] = r if r.startswith('"') else '"%s" --tray' % r
    json.dump(k, open(f, "w", encoding="utf-8")); json.dump(a, open(_auto(f), "w", encoding="utf-8"))
def sim_get(f, raw=False):   # raw = 다시 넣을 수 있는 그대로
    w = json.load(open(f, encoding="utf-8")); a = json.load(open(_auto(f), encoding="utf-8")) if os.path.exists(_auto(f)) else {}; t, r = a.get("task:NAMU.LABS\\SyncPier", ""), a.get("run:SyncPier", "")
    if raw: return dict(w, task=t, run=r)
    m = re.search(r"<Command>(.*?)</Command>", t); return dict({"firewall": ""}, **dict(w, task=m.group(1).strip('"') if m else "", run=r.split('"')[1] if r else "", runcmd=r, xml=t))
def sim(**k): sim_put(simf, k)
def win(): return sim_get(simf)
def raw(): return sim_get(simf, True)
def run(exe, *a): p = subprocess.run([exe, *a], capture_output=True, timeout=60, stdin=subprocess.DEVNULL); return p.returncode, (p.stdout + p.stderr).decode("utf-8", "replace")
def fresh(n, role=None, lang="ko", theme="light", **st):
    d = os.path.join(work, n); shutil.rmtree(d, True); shutil.copytree(new, d, ignore=shutil.ignore_patterns("data")); os.makedirs(d + "/data"); open(d + "/portable.txt", "w").close()
    json.dump(dict({"lang": lang, "theme": theme, "boot.anim": False, "update.auto": False}, **st), open(d + "/data/settings.json", "w"))
    if role: json.dump(role, open(d + "/data/role.json", "w"))
    return os.path.join(d, "SyncPier.exe")
def role(exe): return json.load(open(os.path.dirname(exe) + "/data/role.json", encoding="utf-8"))
def ports(exe, base, share):
    run(exe, "server", "user", "add", "me", "--password", "pass-123", "--path", share, "--write"); [run(exe, "server", "set", k + "-port", str(base + i)) for i, k in enumerate(("sftp", "ftp", "dav", "now", "web"))]; run(exe, "server", "set", "discovery", "off")
def start(exe, args=""):
    a = App(exe, os.path.dirname(exe), args); atexit.register(a.p.kill); e = time.time() + 20
    while not a.tops() and time.time() < e: time.sleep(.2)
    time.sleep(1.2); return a
def text(a): return "\n".join(t for w in a.tops() for t in [a.text(c) for c in a.kids(w)] if t)
def wz(a): return "\n".join(t for t in [a.text(c) for c in a.kids(a.tops()[0])] if t)   # 맨 앞 창(마법사)만
def until(f, t=12):
    e = time.time() + t
    while time.time() < e:
        if f(): return True
        time.sleep(.25)
    return False
def req(exe, r):
    f = os.path.dirname(exe) + "/data/open.req"; open(f, "w").write(r); until(lambda: not os.path.exists(f), 6); time.sleep(1.3)
def shot(a, n): time.sleep(.4); a.shot(a.tops()[0], os.path.join(work, n + ".png"))
def up(p):
    try: socket.create_connection(("127.0.0.1", p), 1).close(); return True
    except OSError: return False
def wizard(n, server=None, **k):
    x = fresh(n, **k)
    if server: json.dump(server, open(os.path.dirname(x) + "/data/server.json", "w")); json.dump(dict(server=True, client=True, ask=True), open(os.path.dirname(x) + "/data/role.json", "w"))
    a = start(x); until(lambda: len(a.tops()) == 2); time.sleep(.6)
    return x, a
def nxt(a, t="다음"):
    was = wz(a); a.btn(t); until(lambda: a.tops() and wz(a) != was, 5); time.sleep(.9)
share = os.path.join(work, "g_share"); os.makedirs(share, exist_ok=True); open(share + "/hello.txt", "w").write("hi")

if "1" in parts:
    # 클라이언트로 시작
    x, a = wizard("g1"); t = text(a); ck("첫 단계: 세 가지, 아무것도 골라져 있지 않음", all(s in t for s in ("무엇으로 쓸까요?", "클라이언트로 쓰기", "서버로 쓰기", "둘 다")) and "✓" not in t, t); shot(a, "first-ko-light")
    nxt(a); ck("고르지 않으면 넘어가지 않음", "무엇으로 쓸까요?" in text(a) and role(x)["ask"])
    a.btn("클라이언트로 쓰기"); ck("고른 것 표시", "✓ 클라이언트로 쓰기" in text(a)); shot(a, "first-picked"); nxt(a); seen = [wz(a)]
    for _ in range(8):
        if "시작하기" in text(a): break
        nxt(a, "건너뛰기"); seen.append(wz(a))
    s = "\n".join(seen); ck("서버 단계는 나오지 않음", "내 PC 쪽 시작 폴더" in s and not any(k in s for k in ("바꾸기…", "프로토콜", "보이는 폴더", "UPnP")), s); shot(a, "end-client")
    a.btn("시작하기"); ck("창이 파일 화면으로 바로 열림", until(lambda: len(a.tops()) == 1 and "보기: 두 창 (커맨더)" in text(a)), text(a)); shot(a, "client-files")
    r = role(x); ck("저장: 클라이언트만", not r["server"] and r["client"] and not r["ask"], r)
    req(x, "page:server"); ck("서버 페이지는 열리지 않음", "보기: 두 창 (커맨더)" in text(a))
    req(x, "page:settings"); t = text(a); ck("설정: 스위치 둘, 서버 설정 없음", "서버 기능" in t and "클라이언트 기능" in t and "FTP 패시브 포트 범위" not in t and "미끼 사용자 이름" not in t, t); shot(a, "settings-client")
    a.click(a.find("클라이언트 기능"), 12); ck("마지막 하나는 꺼지지 않고 한 줄로 알림", "둘 중 하나는 켜 두어야 합니다." in text(a) and role(x)["client"], text(a)); shot(a, "settings-last")
    a.click(a.find("서버 기능"), 12); ck("서버 기능 켜기 → 메뉴가 돌아옴", until(lambda: role(x)["server"] and "FTP 패시브 포트 범위" in text(a)), text(a))
    req(x, "page:home"); ck("둘 다면 '한눈에'", "서버 자세히" in text(a) and not json.loads(run(x, "server", "status", "--json")[1])["on"], text(a)); shot(a, "both-home")
    a.close(a.tops()[0]); a.p.wait(8); a.p.poll() is None and a.p.kill()
if "2" in parts:
    # 서버로 시작 (평소와 다른 포트)
    x, a = wizard("g2", dict(sftpPort=44310, ftpPort=44311, davPort=44312, nowPort=44313, webPort=44314, discovery=False), theme="dark"); shot(a, "first-ko-dark"); a.btn("서버로 쓰기"); nxt(a); nxt(a, "건너뛰기"); t = text(a); ck("서버 단계 (켜기)", "서버 켜기" in t and "바꾸기…" in t, t)
    shot(a, "power-server"); nxt(a); ck("골라 둔 대로 서버가 켜지고 폴더 단계로", until(lambda: up(44310) and "보이는 폴더" in text(a)), text(a)); s = ""
    for _ in range(8):
        if "시작하기" in text(a): break
        nxt(a, "건너뛰기"); s += wz(a)
    ck("파일 전송 단계는 나오지 않음", "프로토콜" in s and "내 PC 쪽 시작 폴더" not in s and "네트워크에서 찾기" not in s, s)
    a.btn("시작하기"); ck("창이 서버 화면으로 바로 열림", until(lambda: len(a.tops()) == 1 and "서버 끄기" in text(a)), text(a)); time.sleep(1); shot(a, "server-page")
    req(x, "url:sftp://me@127.0.0.1:1"); ck("주소를 넘겨도 연결하지 않고 알림", "클라이언트 기능을 꺼 두어" in text(a), text(a)); a.p.kill()
    # 모두 건너뛰기 = 둘 다, 서버는 꺼짐
    x, a = wizard("g2b", lang="en", theme="light"); shot(a, "first-en-light")
    a.btn("Skip"); time.sleep(.5)
    for _ in range(12):
        if "Start" in [a.text(c) for w in a.tops() for c in a.kids(w)] or len(a.tops()) == 1: break
        try: a.btn("Skip", wait=2)
        except SystemExit: break
        time.sleep(.4)
    a.close(a.tops()[0]); time.sleep(1.2); r = role(x); ck("건너뛰면 둘 다 · 서버는 켜지 않음", r["server"] and r["client"] and not r["ask"] and len(a.tops()) == 1 and not json.loads(run(x, "status", "--json")[1])["running"], r); req(x, "page:settings"); shot(a, "settings-en"); a.p.kill()
if "3" in parts:
    # 1.0.0 사용자 + 접속 중인 기기 + 자동 실행 · 방화벽
    x = fresh("g3", **{"firstrun.done": True}); ports(x, 44410, share); run(x, "server", "on"); os.remove(os.path.dirname(x) + "/data/role.json"); sim(task=x, firewall=x)
    a = start(x); ck("업데이트한 사용자: 묻지 않고 둘 다", len(a.tops()) == 1 and until(lambda: "서버 자세히" in text(a) and up(44410)), text(a))
    k = ftplib.FTP(); k.connect("127.0.0.1", 44411, 8); k.login("me", "pass-123"); time.sleep(.5)
    req(x, "page:settings"); shot(a, "settings-both"); a.click(a.find("서버 기능"), 12); ck("접속한 기기가 있으면 물음", until(lambda: "지금 1개 기기가 접속해 있습니다" in text(a)), text(a)); shot(a, "ask-connected")
    a.btn("취소"); ck("취소하면 그대로", role(x)["server"] and up(44410)); s = raw(); s["uac"] = "deny"; sim(**s)
    a.click(a.find("서버 기능"), 12); a.btn("끊고 끄기"); ck("관리자 확인을 취소해도 서버는 멈추고 알림", until(lambda: not up(44410) and "다시 물어봅니다" in text(a)), text(a)); shot(a, "uac-denied")
    r = role(x); ck("남은 일을 기억", not r["server"] and r["cleanup"] and win()["task"] == x, r); ck("자동 실행으로 켜져도 창 · 서버 없음", App(x, os.path.dirname(x), "--tray").p.wait(10) == 0 and not up(44410))
    a.close(a.tops()[0]); time.sleep(1.5); ck("클라이언트만이면 닫을 때 끝남", a.p.wait(8) is not None); s = raw(); s["uac"] = "ok"; sim(**s)
    a = start(x); ck("다음에 열면 남은 것을 알림", until(lambda: "규칙이 남아 있습니다" in text(a)), text(a)); shot(a, "leftover"); a.btn("치우기"); ck("치우기 → 정리됨", until(lambda: win()["task"] == "" and win()["firewall"] == "" and not role(x)["cleanup"]), win())
    req(x, "page:settings"); a.click(a.find("서버 기능"), 12); ck("다시 켜면 서버 · 자동 실행 · 방화벽이 전처럼", until(lambda: up(44410) and win()["run"] == x and win()["firewall"] == x, 20), (win(), role(x))); ck("사용자도 그대로", run(x, "ls", "this-pc")[0] == 0)
    run(x, "role", "client", "-y"); ck("명령줄에서 꺼도 열린 창이 따라감", until(lambda: not up(44410) and "FTP 패시브 포트 범위" not in text(a) and "서버 기능" in text(a)), text(a)); k.close(); a.p.kill()
if "4" in parts:
    # 전송 중에 클라이언트 끄기: 느린 서버(따로 켠 것)에 올리는 동안
    y = fresh("g4s", **{"firstrun.done": True}); ports(y, 44510, share); p = os.path.dirname(y) + "/data/server.json"; o = json.load(open(p, encoding="utf-8")); o["limits"] = dict(o.get("limits") or {}, preset=3, down=1500, up=1500); json.dump(o, open(p, "w", encoding="utf-8"))
    big = os.path.join(share, "big.bin"); open(big, "wb").write(os.urandom(14 << 20)); srv = subprocess.Popen([y, "serve"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, stdin=subprocess.DEVNULL); atexit.register(srv.kill); time.sleep(3); got = os.path.join(work, "g_got")
    for mode in ("끝나면", "멈추고"):
        shutil.rmtree(got, True); os.makedirs(got); x = fresh("g4", **{"firstrun.done": True, "local.dir": got, "view": "commander"}); run(x, "sites", "add", "느린 곳", "sftp://me@127.0.0.1:44510/", "--password", "pass-123"); run(x, "ls", "느린 곳", "-y"); keep = open(os.path.dirname(x) + "/data/sites.json", "rb").read()
        a = start(x); a.btn("연결"); until(lambda: "느린 곳 에 연결됨" in text(a) ); time.sleep(1.5)
        w0 = a.rect(a.tops()[0])[0]; L = min((c for c in a.kids(a.tops()[0]) if a.rect(c)[3] > 200 and a.rect(c)[2] > 300 and a.rect(c)[0] - w0 > 600), key=lambda c: a.rect(c)[2] * a.rect(c)[3])
        a.click(L, 80, 38); shot(a, "slow-" + mode); a.btn("← 받기"); files = lambda: [f for r, _, fs in os.walk(got) for f in fs]
        ck("받는 중", until(lambda: any(f.startswith("big") for f in files())), files()); req(x, "page:settings"); a.click(a.find("클라이언트 기능"), 12)
        ck("전송 중이면 물음", until(lambda: "전송이 끝나면 끄기" in text(a), 5), text(a)); shot(a, "ask-busy")
        if mode == "끝나면":
            a.btn("전송이 끝나면 끄기"); ck("아직 켜져 있음", role(x)["client"] and "전송이 끝나면 클라이언트 기능을 끕니다." in text(a), text(a)); shot(a, "wait-note")
            ck("끝나면 꺼지고 파일은 온전", until(lambda: not role(x)["client"], 40) and next(open(os.path.join(r, "big.bin"), "rb").read() for r, _, fs in os.walk(got) if "big.bin" in fs) == open(big, "rb").read(), files())
        else:
            a.btn("멈추고 끄기"); ck("멈추고 바로 꺼짐", until(lambda: not role(x)["client"], 6) and until(lambda: "서버 기능" in text(a) and "기억한 서버" not in text(a)), text(a))
        ck("저장한 사이트는 그대로", open(os.path.dirname(x) + "/data/sites.json", "rb").read() == keep); a.p.kill(); time.sleep(.5)
    srv.kill()
if "5" in parts:
    # 옛 앱을 쓰던 PC: 가져오면 쓰던 앱에 맞추고 묻지 않음 (옛 설정은 시험용 폴더에서)
    for app, f, data, only, page in (("ServerNow", "server.json", {"users": [], "sftpPort": 44610}, "server", "Windows 계정으로 접속"), ("ClientNow", "sites.json", [], "client", "보기: 두 창 (커맨더)")):
        old = os.path.join(work, "old-" + app); shutil.rmtree(old, True); os.makedirs(os.path.join(old, app)); json.dump(data, open(os.path.join(old, app, f), "w")); sim(old=old)
        x, a = wizard("g5"); ck(app + ": 가져오기가 첫 단계", "쓰던 설정 가져오기" in text(a), text(a)); nxt(a); t = text(a); ck(app + ": 무엇으로 쓸지 묻지 않고 맞춤", "무엇으로 쓸까요?" not in t and role(x)[only] and role(x)["server"] != role(x)["client"], (t, role(x)))
        for _ in range(8):
            if "시작하기" in text(a): break
            nxt(a, "건너뛰기")
        ck(app + ": 바꾸는 곳을 한 줄로 알림", "쓰던 앱에 맞춰" in text(a) and "설정 맨 위에서" in text(a), text(a)); shot(a, "fit-" + only); a.btn("시작하기"); ck(app + ": 그 화면으로 열림", until(lambda: len(a.tops()) == 1 and page in text(a)), text(a)); a.p.kill(); time.sleep(.5)
    x, a = wizard("g5b"); nxt(a, "건너뛰기"); ck("가져오기를 건너뛰면 물음", "무엇으로 쓸까요?" in text(a), text(a)); a.p.kill()
print("실패", bad); sys.exit(bool(bad))
