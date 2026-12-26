"""덮어쓰는 올리기가 끊겨도 앞의 파일이 남는지: NOW · SFTP · SCP · FTP · WebDAV · 웹, 권한 · 잠금 · 링크, 도중에 꺼진 서버.
  python tests/safe_upload.py <SyncPier 폴더 또는 리눅스 실행 파일> <작업 폴더> <첫 포트>   — 127.0.0.1 에서만, 따로 둔 데이터"""
import base64, ctypes, http.client, json, os, shutil, socket, ssl, struct, subprocess, sys, threading, time, urllib.parse as U
sys.stdout.reconfigure(encoding="utf-8"); WIN = os.name == "nt"; src, work, B = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2]), int(sys.argv[3]); shutil.rmtree(work, True); os.makedirs(work); PW = "test-pass-1"
E = dict(os.environ, SNCNOW_BIND="127.0.0.1", SNCNOW_PASSWORD="", CLIENTNOW_PASSWORD="", SNCNOW_GRACE_MS="6000", NOW_NO_KEYRING="1", LANG="ko_KR.UTF-8")
if WIN: d = work + "/app"; shutil.copytree(src, d, ignore=shutil.ignore_patterns("data")); open(d + "/portable.txt", "w").close(); X = d + "/SyncPier.exe"; DATA = d + "/data"
else: X = src; E.update(HOME=work, XDG_RUNTIME_DIR=work + "/run"); os.makedirs(work + "/run", 0o700); DATA = work + "/.config/SyncPier"
SH = os.path.join(work, "share"); os.makedirs(SH); bad = 0; n = 0
def ok(t, c, more=""):
    global bad, n; n += 1; bad += not c
    if not c: print("FAIL", t, str(more)[:700], flush=True)
def run(*a, t=90): p = subprocess.run([X, *a], capture_output=True, env=E, timeout=t, stdin=subprocess.DEVNULL); return p.returncode, (p.stdout + p.stderr).decode("utf-8", "replace")
def start():
    global P; P = subprocess.Popen([X, "server", "serve"], env=E, stdout=open(work + "/serve.log", "ab"), stderr=subprocess.STDOUT)
    for _ in range(80):
        try: socket.create_connection(("127.0.0.1", B + 3), .2).close(); time.sleep(.3); return
        except OSError: time.sleep(.1)
    raise SystemExit("server did not start")
run("server", "user", "add", "tester", "--password", PW, "--path", SH, "--write")
for k, v in {"sftp-port": B, "ftp-port": B + 1, "dav-port": B + 2, "now-port": B + 3, "web-port": B + 4, "pasv-min": B + 10, "pasv-max": B + 40, "dav": "on", "web": "on", "discovery": "off"}.items(): run("server", "set", k, str(v))
start(); OLD, NEW = b"OLD" * 40000, os.urandom(9 << 20); NEWF = os.path.join(work, "f.bin"); open(NEWF, "wb").write(NEW)
def rd(p): return open(p, "rb").read()
def ls(): return sorted(os.listdir(SH))
def reset():
    for f in ls():
        p = os.path.join(SH, f)
        if os.path.isdir(p): shutil.rmtree(p)
        else:
            if WIN: ctypes.windll.kernel32.SetFileAttributesW(p, 128)
            os.remove(p)
def old_somewhere():
    l = [os.path.join(SH, f) for f in ls()]; t = work + "/.local/share/Trash/files"; l += [t + "/" + f for f in os.listdir(t)] if os.path.isdir(t) else []; return any(os.path.isfile(p) and rd(p) == OLD for p in l)
def empty_trash(): shutil.rmtree(work + "/.local/share/Trash", True)
# ── 올리다 끊기 ──
class Cut:
    def __init__(s, to, at):
        s.l = socket.create_server(("127.0.0.1", 0)); s.port = s.l.getsockname()[1]; s.to, s.at = to, at; threading.Thread(target=s.loop, daemon=True).start()
    def loop(s):
        while True:
            c, _ = s.l.accept(); u = socket.create_connection(("127.0.0.1", s.to)); k = [0]
            def pipe(a, b, count):
                try:
                    while d := a.recv(65536):
                        if count: k[0] += len(d)
                        if count and k[0] > s.at:
                            for x in (a, b): x.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("hh" if WIN else "ii", 1, 0)); x.shutdown(2); x.close()
                            return
                        b.sendall(d)
                except OSError: pass
                for x in (a, b):
                    try: x.shutdown(2)
                    except OSError: pass
            threading.Thread(target=pipe, args=(c, u, True), daemon=True).start(); threading.Thread(target=pipe, args=(u, c, False), daemon=True).start()
def app(proto, port, cut):
    c = Cut(port, 4 << 20) if cut else None; return run("put", f"{proto}://tester@127.0.0.1:{c.port if c else port}", NEWF, "-y", "--password", PW, "--overwrite")
class Ftp:
    def __init__(s):
        s.c = socket.create_connection(("127.0.0.1", B + 1)); s.f = s.c.makefile("rb"); s.r(); s("USER tester"); s("PASS " + PW); s("TYPE I")
    def r(s):
        while True:
            l = s.f.readline().decode()
            if l[3:4] == " " or not l: return l
    def __call__(s, t): s.c.sendall((t + "\r\n").encode()); return s.r()
    def stor(s, name, data, rest=0):
        p = s("PASV"); a = p[p.index("(") + 1:p.index(")")].split(","); d = socket.create_connection(("127.0.0.1", int(a[4]) * 256 + int(a[5])))
        if rest: s(f"REST {rest}")
        r = s("STOR " + name); 
        if not r.startswith("150"): return r
        d.sendall(data); return d
def rst(x): x.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("hh" if WIN else "ii", 1, 0)); x.close()
def ftp(cut, how="fin"):
    f = Ftp(); d = f.stor("f.bin", NEW[:4 << 20] if cut else NEW)
    if cut and how == "fin": f.f.close(); f.c.shutdown(2); f.c.close(); d.shutdown(2); d.close()   # 프로그램이 죽음: 둘 다 곱게 닫힘
    elif cut: rst(d); f.r(); f.c.close()
    else: d.close(); ok("ftp 끝", f.r().startswith("226")); f.c.close()
BASIC = "Basic " + base64.b64encode(f"tester:{PW}".encode()).decode()
def raw(port, head, cut):
    s = socket.create_connection(("127.0.0.1", port)); s.sendall(head.encode()); s.sendall(NEW[:4 << 20] if cut else NEW)
    if cut: s.close(); return
    r = s.recv(200); s.close(); ok("응답 " + head.split()[0], r[9:10] == b"2", r)
def dav(cut): raw(B + 2, f"PUT /f.bin HTTP/1.1\r\nHost: x\r\nAuthorization: {BASIC}\r\nContent-Length: {len(NEW)}\r\n\r\n", cut)
def web_cookie():
    c = http.client.HTTPConnection("127.0.0.1", B + 4); c.request("POST", "/api/login", json.dumps({"user": "tester", "pass": PW}), {"Content-Type": "application/json", "X-SN": "1"}); r = c.getresponse(); b = r.read(); return r.getheader("Set-Cookie", "").split(";")[0], b
CK = None
def web(cut):
    global CK
    CK = CK or web_cookie(); raw(B + 4, f"PUT /api/up?p=/f.bin&ow=1 HTTP/1.1\r\nHost: 127.0.0.1:{B + 4}\r\nCookie: {CK[0]}\r\n{HDR}Content-Length: {len(NEW)}\r\n\r\n", cut)
HDR = "X-SN: 1\r\n"
key = os.path.join(work, "k"); subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-f", key], check=True); run("server", "user", "key", "tester", "add", key + ".pub"); time.sleep(1.2)
SO = ["-oStrictHostKeyChecking=no", "-oUserKnownHostsFile=" + ("NUL" if WIN else "/dev/null"), "-oIdentitiesOnly=yes", "-i", key]
def scp(cut):
    a = ["scp", "-O", "-q", *(["-l", "24000"] if cut else []), "-P", str(B), *SO, NEWF, "tester@127.0.0.1:/f.bin"]; p = subprocess.Popen(a, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
    if cut: time.sleep(1.8); p.kill(); p.wait()
    else: ok("scp 끝", p.wait(60) == 0, p.stderr.read())
WAYS = {"now": lambda c: app("now", B + 3, c), "sftp": lambda c: app("sftp", B, c), "scp": scp, "ftp 죽음": lambda c: ftp(c), "ftp 끊김": lambda c: ftp(c, "rst"), "webdav": dav, "web": web}
F = os.path.join(SH, "f.bin")
for w, f in WAYS.items():
    reset(); empty_trash(); open(F, "wb").write(OLD); f(True); time.sleep(.7); ok(w + ": 끊긴 뒤 앞의 파일이 있음", old_somewhere(), ls()); f(False); time.sleep(.6)
    ok(w + ": 다시 올리면 새 것", os.path.exists(F) and rd(F) == NEW, ls()); time.sleep(6.5); ok(w + ": 남은 찌꺼기 · 사본 없음", ls() == ["f.bin"] and not old_somewhere(), ls())
    reset(); empty_trash(); open(F, "wb").write(OLD); f(True); time.sleep(7.5); l = ls(); ok(w + ": 그대로 두면 앞의 파일이 보이게 남음", old_somewhere() and not any(x.endswith("~") for x in l), l); ok(w + ": 적어 둔 것 없음", not os.listdir(DATA + "/aside"), os.listdir(DATA + "/aside"))
# 이어 올리기 (다른 프로그램): 크기를 보고 REST
reset(); empty_trash(); open(F, "wb").write(OLD); ftp(True); time.sleep(.6); at = os.path.getsize(F); ok("조각이 제 이름에", 0 < at <= 4 << 20 and rd(F) == NEW[:at], at); f = Ftp(); d = f.stor("f.bin", NEW[at:], at); d.close(); f.r(); time.sleep(.4); ok("이어 올리기", rd(F) == NEW); time.sleep(6.5); ok("이어 올린 뒤 사본 없음", ls() == ["f.bin"] and not old_somewhere(), ls())
# 서버가 도중에 죽음
for w in ("webdav", "sftp"):
    reset(); empty_trash(); open(F, "wb").write(OLD); s = socket.create_connection(("127.0.0.1", B + 2)); s.sendall(f"PUT /f.bin HTTP/1.1\r\nHost: x\r\nAuthorization: {BASIC}\r\nContent-Length: {len(NEW)}\r\n\r\n".encode() + NEW[:3 << 20]); time.sleep(.6); P.kill(); P.wait(); s.close(); ok("죽은 뒤에도 있음", old_somewhere(), ls()); start(); time.sleep(.6); ok("다시 켜면 보이게", old_somewhere() and not any(x.endswith("~") for x in ls()), ls())
# 같은 파일을 두 번 끊음: 사본이 쌓이지 않음
reset(); empty_trash(); open(F, "wb").write(OLD); [dav(True) or time.sleep(.5) for _ in range(3)]; time.sleep(7); l = ls(); ok("세 번 끊겨도 사본은 하나", len(l) <= 2 and old_somewhere(), l)
def mv(m, a, b, **h):
    c = http.client.HTTPConnection("127.0.0.1", B + 2); c.request(m, U.quote(a), headers={"Authorization": BASIC, "Destination": f"http://127.0.0.1:{B + 2}" + U.quote(b), **h}); r = c.getresponse(); r.read(); return r.status
reset(); empty_trash(); open(F, "wb").write(OLD); open(SH + "/a.bin", "wb").write(b"a"); os.makedirs(SH + "/d/e"); open(SH + "/d/e/x", "w").write("x"); ok("덮어쓰는 옮기기", mv("MOVE", "/a.bin", "/f.bin") == 204 and rd(F) == b"a" and ls() == ["d", "f.bin"], ls()); ok("덮어쓰는 폴더 복사", mv("COPY", "/d", "/f.bin") == 204 and os.path.exists(F + "/e/x"), ls()); ok("품은 폴더로", mv("MOVE", "/d/e", "/d") == 409 and os.path.exists(SH + "/d/e/x")); ok("자기 자신", mv("MOVE", "/d", "/d") == 403 and os.path.exists(SH + "/d/e/x"))
if WIN:
    k = ctypes.windll.kernel32; k.CreateFileW.restype = ctypes.c_void_p; k.CloseHandle.argtypes = [ctypes.c_void_p]; hold = lambda share: k.CreateFileW(F, 0x80000000, share, None, 3, 0, None)
    def quiet(cut): f = Ftp(); d = f.stor("f.bin", NEW[:2 << 20] if cut else NEW); return d if isinstance(d, str) else (rst(d) if cut else d.close(), f.r())[1]
    reset(); open(F, "wb").write(OLD); h = hold(1); r = quiet(False); ok("다른 프로그램이 쓰기를 막은 파일: 거절 · 그대로", r.startswith("550") and rd(F) == OLD and ls() == ["f.bin"], (r, ls())); k.CloseHandle(h)
    h = hold(3); r = quiet(True); ok("이름을 못 바꾸는 파일: 복사해 두고 씀", old_somewhere(), (r, ls())); k.CloseHandle(h); time.sleep(7); ok("그 뒤 보이게", old_somewhere() and not any(x.endswith("~") for x in ls()), ls())
    reset(); open(F, "wb").write(OLD); k.SetFileAttributesW(F, 1); r = quiet(False); ok("읽기 전용: 거절", r.startswith("550") and rd(F) == OLD, r)
    reset(); open(F, "wb").write(OLD); subprocess.run(["icacls", F, "/grant", "*S-1-5-32-545:(R)", "/deny", "*S-1-5-32-546:(W)"], capture_output=True); k.SetFileAttributesW(F, 2); a = subprocess.run(["icacls", F], capture_output=True).stdout; quiet(False); time.sleep(.4); ok("권한 그대로", subprocess.run(["icacls", F], capture_output=True).stdout == a and rd(F) == NEW, a); ok("숨김 그대로", k.GetFileAttributesW(F) & 2 == 2)
    reset(); open(F, "wb").write(OLD); os.link(F, SH + "/link.bin"); quiet(False); time.sleep(.4); ok("하드 링크 그대로", rd(SH + "/link.bin") == NEW and ls() == ["f.bin", "link.bin"], ls())
else:
    reset(); open(F, "wb").write(OLD); os.chmod(F, 0o640); os.link(F, SH + "/link.bin"); dav(False); ok("하드 링크 · 권한 그대로", rd(SH + "/link.bin") == NEW and os.stat(F).st_mode & 0o777 == 0o640)
P.kill(); P.wait(); print(f"{n - bad} ok, {bad} failed"); sys.exit(bad > 0)
