"""쓸 기능(서버 · 클라이언트) 시험: 명령줄 · 저장 · 중간에 꺼짐 · 가져오기 · 1.0.0 에서 업데이트.
  python tests/roles.py <SyncPier 폴더> <작업 폴더> <옛 ServerNow 폴더> <옛 ClientNow 폴더> [SyncPier(SNCNow) 1.0.0 폴더]
작업 스케줄러 · 방화벽 · 관리자 확인은 SNCNOW_SIM 의 가짜 파일로만 (실제 Windows 는 읽지도 바꾸지도 않음), 서버는 127.0.0.1 에만."""
import hashlib, http.server, json, os, re, shutil, socket, subprocess, sys, threading, time
sys.stdout.reconfigure(encoding="utf-8")
new, work, osrv, ocli = (os.path.abspath(x) for x in sys.argv[1:5]); v100 = os.path.abspath(sys.argv[5]) if len(sys.argv) > 5 else None
os.makedirs(work, exist_ok=True); bad = 0
def ck(n, ok, i=""):
    global bad; bad += not ok; print(("OK   " if ok else "FAIL ") + n + ("" if ok else "\n     " + str(i)[:600]), flush=True)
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
class PC:
    """포터블 SyncPier 한 벌 + 가짜 Windows"""
    def __init__(s, n, src=None, exe="SyncPier.exe"):
        s.d = os.path.join(work, n); shutil.rmtree(s.d, True); shutil.copytree(src or new, s.d, ignore=shutil.ignore_patterns("data")); open(s.d + "/portable.txt", "w").close(); os.makedirs(s.d + "/data")
        s.exe = os.path.join(s.d, exe); s.simf = os.path.join(work, n + "-sim.json"); s.sim(); s.env = dict(os.environ, SNCNOW_BIND="127.0.0.1", SNCNOW_SIM=s.simf, SNCNOW_PASSWORD="", CLIENTNOW_PASSWORD="")
    def sim(s, **k): sim_put(s.simf, k)
    def win(s): return sim_get(s.simf)
    def raw(s): return sim_get(s.simf, True)
    def run(s, *a, t=60): p = subprocess.run([s.exe, *a], capture_output=True, env=s.env, timeout=t, stdin=subprocess.DEVNULL); return p.returncode, (p.stdout + p.stderr).decode("utf-8", "replace")
    def admin(s, *a): return s.run("--admin", *a)[0]
    def bg(s, *a): return subprocess.Popen([s.exe, *a], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=s.env, stdin=subprocess.DEVNULL)
    def data(s, f): return os.path.join(s.d, "data", f)
    def role(s): return json.load(open(s.data("role.json"), encoding="utf-8"))
    def snap(s, *f): return [hashlib.sha256(open(s.data(x), "rb").read()).hexdigest() for x in f]
    def server(s, base, share):
        s.run("server", "user", "add", "me", "--password", "pass-123", "--path", share, "--write"); [s.run("server", "set", k + "-port", str(base + i)) for i, k in enumerate(("sftp", "ftp", "dav", "now", "web"))]
        s.run("server", "set", "discovery", "off"); s.run("sites", "add", "저장한 곳", "sftp://me@127.0.0.1:%d" % base, "--password", "pass-123"); s.run("server", "on")
def up(port):
    try: socket.create_connection(("127.0.0.1", port), 1).close(); return True
    except OSError: return False
share = os.path.join(work, "r_share"); os.makedirs(share, exist_ok=True); open(share + "/hello.txt", "w").write("hi")

# 1. 새 PC / 쓰던 PC
a = PC("r1"); c, o = a.run("role", "--json"); r = json.loads(o); ck("새 PC: 둘 다, 처음 켤 때 물어봄", r["role"] == "both" and a.role()["ask"] is True, (o, a.role()))
b = PC("r1b"); json.dump({"firstrun.done": True}, open(b.data("settings.json"), "w")); b.run("role"); ck("1.0.0 을 쓰던 PC: 둘 다, 묻지 않음", b.role() == {"server": True, "client": True, "ask": False, "autostart": "", "firewall": False, "cleanup": False}, b.role())
ck("role nope = 2", a.run("role", "nope")[0] == 2); b2 = PC("r1c"); b2.run("role", "both"); ck("명령줄로 골랐으면 처음 켤 때 묻지 않음", b2.role()["ask"] is False, b2.role())

# 2. 서버를 끄면: 도는 서버가 멈추고, 설정은 그대로, 명령은 쉬운 말로
a.server(44010, share); keep = a.snap("server.json", "sites.json"); a.sim(task=a.exe, firewall=a.exe)
p = a.bg("server", "serve"); time.sleep(3); ck("서버가 돎", up(44013) and a.run("ls", "저장한 곳", "-y")[0] == 0)
k = socket.create_connection(("127.0.0.1", 44010)); k.settimeout(10); k.recv(100)
c, o = a.run("role", "client"); ck("서버가 켜져 있으면 물음 (답이 없으면 그대로)", c == 1 and a.role()["server"] and p.poll() is None, o)
keep = a.snap("server.json", "sites.json")
c, o = a.run("role", "client", "-y", "--json"); r = json.loads(o[o.index("{"):]); ck("role client: 관리자가 아니면 남은 것을 알림", c == 0 and r["role"] == "client" and sorted(r["pending"]) == ["autostart", "firewall"], o)
try: p.wait(8)
except subprocess.TimeoutExpired: pass
ck("돌고 있던 serve 도 멈춤", p.poll() == 0 and not up(44010) and not up(44013), p.poll()); p.poll() is None and p.kill()
def cut():
    try:
        while k.recv(4096): pass
        return True
    except ConnectionError: return True
    except OSError: return False
ck("접속해 있던 기기도 끊김", cut()); k.close()
ck("설정은 그대로 (사용자 · 폴더 · 사이트)", a.snap("server.json", "sites.json") == keep)
for v in (["server", "serve"], ["serve"], ["server", "on"], ["server"], ["status"], ["user", "list"], ["autostart", "status"], ["upnp", "status"]):
    c, o = a.run(*v); ck("꺼 둔 서버 명령: " + " ".join(v), c == 1 and "서버 기능을 꺼 두었습니다" in o and "syncpier role both" in o and not up(44013), (c, o))
c, o = a.run("status", "--json"); r = json.loads(o); ck("--json 으로도 이유 · 켜는 법", c == 1 and r["error"] == "server-disabled" and r["fix"] == "syncpier role both", o)
ck("클라이언트 명령은 됨", a.run("sites", "--json")[0] == 0 and a.run("trust", "list")[0] == 0)
c, o = a.run("help"); ck("도움말에 꺼 둔 쪽은 없음", c == 0 and "server mount add" not in o and "discover" in o and "role [client" in o, o)
ck("가짜 Windows 는 아직 그대로 (관리자 확인 없이 못 바꿈)", a.win()["task"] == a.exe and a.win()["firewall"] == a.exe)
ck("관리자 권한으로 한 번 더", a.admin("role", "client") == 0 and a.win()["task"] == "" and a.win()["firewall"] == "" and a.role()["cleanup"] is False and a.role()["autostart"] == "normal;0;0;1", (a.win(), a.role()))

# 3. 다시 켜면 전에 쓰던 그대로
a.admin("role", "both"); w = a.win(); r = a.role(); ck("다시 켜면 자동 실행 · 방화벽도 되돌림", w["run"] == a.exe and w["task"] == "" and w["firewall"] == a.exe and r["server"] and r["autostart"] == "" and not r["firewall"], (w, r))
ck("예전 관리자 작업은 보통 권한으로 조용히 켜는 것으로 바뀜", w["runcmd"].endswith("--autostart normal"), w)
c, o = a.run("server", "autostart", "boot", "--delay", "9", "--protected-copy", "--json"); ck("로그인 전 시작: 보통 권한 작업", c == 0 and "<RunLevel>LeastPrivilege<" in a.win()["xml"] and "S4U" in a.win()["xml"], (o, a.win()))
a.admin("role", "client"); ck("끄면 로그인 전 시작도 치우고 기억", a.win()["task"] == "" and a.win()["run"] == "" and a.role()["autostart"] == "boot;9;0;1", (a.win(), a.role())); a.admin("role", "both"); w = a.win(); ck("다시 켜면 로그인 전 시작까지 되돌림", "--autostart boot" in w["xml"] and "PT9S" in w["xml"] and w["runcmd"].endswith("--autostart normal"), w); a.run("server", "autostart", "off")
for q_ in ("admin-quiet", "admin-notify"): ck("관리자 권한으로 조용히는 없음: " + q_, a.run("server", "autostart", q_)[0] == 2)
ck("예전 이름 quiet 는 조용히(보통 권한) · uac", a.run("server", "autostart", "quiet")[0] == 0 and a.win()["runcmd"].endswith("--autostart normal") and a.run("server", "autostart", "uac")[0] == 0 and a.win()["runcmd"].endswith("--autostart admin-uac"), a.win())
ck("설정도 그대로", a.snap("server.json", "sites.json") == keep)
p = a.bg("serve"); time.sleep(3); ck("서버가 다시 돎 (옛 포트 · 사용자)", up(44010) and a.run("ls", "저장한 곳", "-y")[0] == 0); p.kill(); p.wait()

# 4. 서버만
c, o = a.run("role", "server"); ck("role server", c == 0 and a.role()["client"] is False and a.role()["server"], o)
for v in (["ls", "저장한 곳"], ["get", "x", "/y"], ["sites"], ["discover"], ["trust", "list"]):
    c, o = a.run(*v); ck("꺼 둔 클라이언트 명령: " + v[0], c == 1 and "클라이언트 기능을 꺼 두었습니다" in o, (c, o))
ck("서버 명령은 됨 · 사이트는 그대로", a.run("server", "status")[0] == 0 and a.snap("sites.json") == keep[1:])
ck("영어 안내", (json.dump(dict(json.load(open(a.data("settings.json"), encoding="utf-8")) if os.path.exists(a.data("settings.json")) else {}, lang="en"), open(a.data("settings.json"), "w")), "client features are turned off" in a.run("ls", "x")[1])[1], a.run("ls", "x"))

# 5. 끄는 도중에 갑자기 꺼짐
for at in ("saved", "stopped"):
    x = PC("r5" + at); x.server(44110, share); x.sim(task=x.exe, firewall=x.exe, run=x.exe, crash=at); c, o = x.run("role", "client", "-y"); r = x.role()
    ck(at + " 에서 꺼짐: 꺼짐으로 저장되고 남은 일이 적혀 있음", c != 0 and r["server"] is False and r["cleanup"] and r["autostart"] == "normal;0;0;1" and r["firewall"], (c, o, r))
    s = x.raw(); s["crash"] = ""; x.sim(**s)
    c, o = x.run("serve"); ck(at + " 뒤에 서버가 되살아나지 않음", c == 1 and not up(44113), o)
    c, o = x.run("role", "client", "--json"); ck(at + " 뒤에 관리자 확인이 필요 없는 것은 바로 치움", x.win()["run"] == "" and json.loads(o)["pending"] == ["autostart", "firewall"], (o, x.win()))
    q = subprocess.run([x.exe, "--tray"], env=x.env, timeout=20); ck(at + " 뒤에 로그온 자동 실행으로 켜져도 조용히 끝", q.returncode == 0 and not up(44113), q.returncode)
    x.admin("role", "client"); ck(at + " 뒤에 이어서 치움", x.win()["task"] == "" and x.win()["firewall"] == "" and not x.role()["cleanup"], (x.win(), x.role()))
    s = x.raw(); s["crash"] = "saved"; x.sim(**s); x.admin("role", "both"); s = x.raw(); s["crash"] = ""; x.sim(**s)
    ck(at + " 켜는 도중 꺼짐: 되돌릴 것을 기억", x.role()["server"] and x.role()["autostart"] == "normal;0;0;1" and x.role()["firewall"], x.role())
    x.admin("role", "both"); ck(at + " 이어서 되돌림", x.win()["run"] == x.exe and x.win()["firewall"] == x.exe and x.role()["autostart"] == "", (x.win(), x.role()))

# 6. 이 앱이 만들지 않은 것은 건드리지 않음
y = PC("r6"); other = r"C:\Other\SNCNow\SNCNow.exe"; y.sim(task=other, firewall=other); y.admin("role", "client"); ck("다른 폴더의 SyncPier 것은 그대로", y.win()["task"] == other and y.win()["firewall"] == other and not y.role()["cleanup"] and y.role()["autostart"] == "", (y.win(), y.role()))
# 7. 공유기에 연 포트 (기록이 남은 채 꺼진 경우)
hits = []
class GW(http.server.BaseHTTPRequestHandler):
    def do_POST(s): hits.append(s.rfile.read(int(s.headers["Content-Length"])).decode()); s.send_response(200); s.end_headers(); s.wfile.write(b"<ok/>")
    def log_message(s, *a): pass
g = http.server.HTTPServer(("127.0.0.1", 0), GW); threading.Thread(target=g.serve_forever, daemon=True).start()
json.dump({"control": "http://127.0.0.1:%d/c" % g.server_port, "service": "urn:schemas-upnp-org:service:WANIPConnection:1", "name": "test", "local": "127.0.0.1", "maps": [{"port": 44013, "what": "now"}]}, open(y.data("upnp.json"), "w"))
y.run("role", "both"); y.run("role", "client"); ck("공유기에 연 포트를 닫음", any("DeletePortMapping" in h and "44013" in h for h in hits), hits)
# 8. 파일이 깨지면 바로 전 것으로
open(y.data("role.json"), "w").write("{"); c, o = y.run("role", "--json"); ck("role.json 이 깨져도 읽음", c == 0 and json.loads(o)["role"] in ("both", "client"), o)

# 9. 옛 앱에서 옮겨 옴: 쓰던 앱에 맞춤
S, C = PC("r_srv", osrv, "ServerNow.exe"), PC("r_cli", ocli, "ClientNow.exe"); S.run("user", "add", "old", "--password", "pass-123", "--path", share); C.run("sites", "add", "NAS", "\\\\nas\\media")
for args, want in ((["--server", S.d], "server"), (["--client", C.d], "client"), (["--server", S.d, "--client", C.d], "both")):
    z = PC("r9"); c, o = z.run("import", *args, "-y"); ck("가져오기 → " + want, c == 0 and json.loads(z.run("role", "--json")[1])["role"] == want and not z.role()["ask"] and "syncpier role" in o, (o, z.role()))
z = PC("r9b"); json.dump({"firstrun.done": True}, open(z.data("settings.json"), "w")); z.run("import", "--client", C.d, "-y"); ck("이미 쓰던 PC 는 가져와도 그대로 둘 다", z.role()["server"] and z.role()["client"], z.role())

# 10. 1.0.0 에서 업데이트
if v100:
    v = PC("r10", v100); v.server(44210, share); v.run("lab", "on", "hash"); h = v.snap("server.json", "sites.json"); se = json.load(open(v.data("settings.json"), encoding="utf-8"))
    for f in os.listdir(new): os.path.isfile(os.path.join(new, f)) and shutil.copy2(os.path.join(new, f), v.d)
    c, o = v.run("status", "--json"); ck("1.0.0 → 새 버전: 설정 그대로 · 둘 다 · 묻지 않음", c == 0 and json.loads(o)["on"] and v.snap("server.json", "sites.json") == h and json.load(open(v.data("settings.json"), encoding="utf-8")) == se and v.role()["server"] and v.role()["client"] and not v.role()["ask"], (o, v.role()))
    p = v.bg("serve"); time.sleep(3); ck("서버 · 저장한 비밀번호도 그대로", v.run("ls", "저장한 곳", "-y")[0] == 0 and v.run("ls", "this-pc")[0] == 0); p.kill(); p.wait()
print("실패", bad); sys.exit(bool(bad))
