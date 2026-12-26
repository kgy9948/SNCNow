"""리눅스 시험 (이 컴퓨터 안에서만): python3 run.py <syncpier 실행 파일> [이름 일부…]
포트는 나가는 연결이 쓰는 범위(32768~) 아래에서. 모두 SNCNOW_BIND=127.0.0.1 · 따로 만든 HOME · 평소와 다른 포트."""
import hashlib, json, os, shutil, socket, stat, subprocess, sys, tempfile, threading, time
exe = os.path.abspath(sys.argv[1]); only = sys.argv[2:]; W = tempfile.mkdtemp(prefix="sp-"); good = bad = 0; procs = []; PW = "test-pass-1"
def ok(n, c, more=""):
    global good, bad
    if c: good += 1
    else: bad += 1; print("  틀림", n, more, flush=True)
def env(h):
    d = f"{W}/{h}"; os.makedirs(d + "/run", exist_ok=True); os.chmod(d + "/run", 0o700)
    return dict(PATH=os.environ["PATH"], HOME=d, XDG_RUNTIME_DIR=d + "/run", SNCNOW_BIND="127.0.0.1", LANG="ko_KR.UTF-8", NOW_NO_KEYRING="1", SNCNOW_GRACE_MS="400")
def run(h, *a, code=0, t=240):
    p = subprocess.run([exe, *a], capture_output=True, env=env(h), timeout=t, stdin=subprocess.DEVNULL, cwd=f"{W}/{h}"); o = (p.stdout + p.stderr).decode("utf-8", "replace")
    if code is not None and p.returncode != code: raise AssertionError(f"exit {p.returncode}: {' '.join(a)}\n{o}")
    return p.returncode, o
def w(p, t, mode=None):
    os.makedirs(os.path.dirname(p), exist_ok=True); open(p, "wb").write(t if isinstance(t, bytes) else t.encode())
    if mode: os.chmod(p, mode)
def rd(p): return open(p, "rb").read()
def tree(d): return {os.path.relpath(os.path.join(r, f), d): hashlib.sha256(rd(os.path.join(r, f))).hexdigest() for r, _, fs in os.walk(d) for f in fs}
def trash(h): d = f"{W}/{h}/.local/share/Trash/files"; return {f: d + "/" + f for f in os.listdir(d)} if os.path.isdir(d) else {}
class Server:
    def __init__(s, h, base, *sets):
        s.h, s.base = h, base; env(h); s.d = f"{W}/{h}/share"; os.makedirs(s.d); run(h, "server", "user", "add", "tester", "--password", PW, "--path", s.d, "--write")
        for k, v in zip(("sftp-port", "ftp-port", "dav-port", "now-port", "web-port"), range(base, base + 5)): run(h, "server", "set", k, str(v))
        for k, v in (("pasv-min", base + 100), ("pasv-max", base + 180), ("dav", "on"), ("web", "on"), ("discovery", "off"), *sets): run(h, "server", "set", k, str(v))
        s.start()
    def start(s):
        s.p = subprocess.Popen([exe, "server", "serve"], env=env(s.h), stdout=open(f"{W}/{s.h}.log", "ab"), stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL); procs.append(s.p)
        for _ in range(100):
            try: socket.create_connection(("127.0.0.1", s.base + 3), .2).close(); time.sleep(.3); return
            except OSError: time.sleep(.1)
        raise AssertionError("server did not start: " + open(f"{W}/{s.h}.log").read())
    def url(s, p="now", port=None): return f"{p}://tester@127.0.0.1:{port or s.base + dict(sftp=0, ftp=1, ftpes=1, dav=2, davs=2, now=3)[p]}"
    def stop(s): s.p.terminate(); s.p.wait(20)
class Cut:
    """중간에서 끊는 다리: n 바이트를 넘기면 끊음. times 번만"""
    def __init__(s, to, n, times=1):
        s.to, s.n, s.times = to, n, times; s.l = socket.create_server(("127.0.0.1", 0)); s.port = s.l.getsockname()[1]; s.cuts = 0; threading.Thread(target=s.loop, daemon=True).start()
    def loop(s):
        while True:
            c, _ = s.l.accept(); u = socket.create_connection(("127.0.0.1", s.to)); st = dict(n=0)
            def pipe(a, b, count):
                try:
                    while d := a.recv(65536):
                        if count and s.cuts < s.times:
                            st["n"] += len(d)
                            if st["n"] > s.n:
                                s.cuts += 1
                                for x in (a, b): x.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, b"\1\0\0\0\0\0\0\0"); x.shutdown(2); x.close()
                                return
                        b.sendall(d)
                except OSError: pass
                for x in (a, b):
                    try: x.shutdown(2)
                    except OSError: pass
            threading.Thread(target=pipe, args=(c, u, True), daemon=True).start(); threading.Thread(target=pipe, args=(u, c, True), daemon=True).start()
A = ("-y", "--password", PW)

def t_round():
    s = Server("srv", 23200); src = f"{W}/srv/보낼 것"; w(src + "/big.bin", os.urandom(90 * 1048576 + 12345)); w(src + "/하위/빈 파일.dat", b""); w(src + "/하위/a:b*?.txt", "이상한 이름"); w(src + "/하위/Case.txt", "대"); w(src + "/하위/case.txt", "소")
    for i in range(10): w(f"{src}/하위/작은 {i}.txt", os.urandom(i * 7919 + 1))
    want = tree(src); env("cli")
    for pr in ("now", "sftp", "ftp", "ftpes", "dav", "davs"):
        if pr == "davs": run("srv", "server", "set", "dav-tls", "on"); time.sleep(2)
        shutil.rmtree(s.d); os.makedirs(s.d); back = f"{W}/cli/back"; shutil.rmtree(back, True); os.makedirs(back)
        c, o = run("cli", "ls", s.url(pr), "-y", "--password", "wrong", code=None); ok(pr + " 틀린 비밀번호", c == 1 and "로그인 실패" in o, o)
        run("cli", "put", s.url(pr), src, *A); ok(pr + " 올림", tree(s.d + "/보낼 것") == want); run("cli", "get", s.url(pr), "/보낼 것", "--to", back, *A); ok(pr + " 받음", tree(back + "/보낼 것") == want)
    c, o = run("srv", "ls", "this-pc", "--json"); ok("이 PC", c == 0 and "보낼 것" in o, o); s.stop(); ok("끔", s.p.returncode == 0, str(s.p.returncode))

def t_share():
    s = Server("srv2", 23300); out = f"{W}/밖"; w(out + "/비밀.txt", "비밀"); w(s.d + "/안/x.txt", "x"); os.symlink(out, s.d + "/나가는"); os.symlink(out + "/비밀.txt", s.d + "/나가는파일"); os.symlink("안", s.d + "/들어오는"); os.symlink(out + "/없음", s.d + "/끊긴"); w(s.d + "/run.sh", "#!/bin/sh\n", 0o755); os.mkfifo(s.d + "/관"); env("c2")
    _, o = run("c2", "ls", s.url("now"), "--json", *A); n = {i["name"] for i in json.loads(next(l for l in o.splitlines() if l.startswith("{")))["items"]}; ok("밖을 가리키는 링크 · 파이프는 안 보임", n == {"안", "들어오는", "run.sh"}, str(n))
    for pr in ("now", "sftp", "dav"):
        c, o = run("c2", "get", s.url(pr), "/나가는/비밀.txt", "--to", f"{W}/c2", *A, code=None); ok(pr + " 링크로 나가기", c != 0 and not os.path.exists(f"{W}/c2/비밀.txt"), o); w(f"{W}/c2/끊긴", "새"); c, o = run("c2", "put", s.url(pr), f"{W}/c2/끊긴", *A, code=None); ok(pr + " 끊긴 링크로 쓰기", not os.path.exists(out + "/없음"), o)
    c, o = run("c2", "get", s.url("sftp"), "/../../../etc/hostname", "--to", f"{W}/c2", *A, code=None); ok("위로 나가기", c != 0, o); run("c2", "get", s.url("sftp"), "/들어오는/x.txt", "--to", f"{W}/c2", *A); ok("안쪽 링크", rd(f"{W}/c2/x.txt") == b"x")
    # 지우기 → 휴지통, 링크는 링크만
    run("c2", "rm", s.url("now"), "/안/x.txt", *A); ok("휴지통", "x.txt" in trash("srv2")); w(s.d + "/안/y.txt", "y"); os.symlink(".", s.d + "/고리"); os.symlink("../안", s.d + "/안/되돌이")
    for pr in ("sftp", "ftp", "now", "dav"):
        if not os.path.islink(s.d + "/들어오는"): os.symlink("안", s.d + "/들어오는")
        c, o = run("c2", "rm", s.url(pr), "/들어오는", *A, code=None); ok(pr + " 링크를 지워도 가리키는 폴더는 그대로", os.path.exists(s.d + "/안/y.txt"), o); ok(pr + " 링크만 지워짐", pr == "ftp" or not os.path.lexists(s.d + "/들어오는"), o)
        b = f"{W}/c2/b-{pr}"; os.makedirs(b); run("c2", "get", s.url(pr), "/", "--to", b, *A, code=None, t=60); ok(pr + " 도는 링크로 끝없이 받지 않음", len(tree(b)) < 12, str(len(tree(b))))
    if os.path.islink(s.d + "/들어오는"): os.remove(s.d + "/들어오는")
    run("c2", "rm", s.url("dav"), "/안", *A); ok("폴더째 휴지통", "안" in trash("srv2"))
    # 대소문자만 다른 이름
    w(s.d + "/A.txt", "큰"); w(s.d + "/a.txt", "작은"); c, o = run("c2", "mv", s.url("now"), "/A.txt", "/a.txt", *A, code=None); ok("다른 파일 위로 옮기지 않음", rd(s.d + "/A.txt") == "큰".encode() and rd(s.d + "/a.txt") == "작은".encode(), o)
    if not shutil.which("sftp"): ok("openssh-client 가 있어야 함", False)
    else:
        k = f"{W}/c2/k"; subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-f", k], check=True); run("srv2", "server", "user", "key", "tester", "add", k + ".pub"); time.sleep(1); w(f"{W}/c2/hi.sh", "#!/bin/sh\n", 0o750)
        base = ["-oStrictHostKeyChecking=no", "-oUserKnownHostsFile=/dev/null", "-oIdentitiesOnly=yes", "-i", k]; p = subprocess.run(["sftp", "-q", "-b", "-", "-P", str(s.base), *base, "tester@127.0.0.1"], input=f"put -p {W}/c2/hi.sh hi.sh\nchmod 700 run.sh\nls -l run.sh\nget -p run.sh {W}/c2/run2.sh\n".encode(), capture_output=True); ok("OpenSSH sftp", p.returncode == 0, p.stderr.decode()); ok("권한", stat.S_IMODE(os.stat(s.d + "/hi.sh").st_mode) == 0o750 and stat.S_IMODE(os.stat(s.d + "/run.sh").st_mode) == 0o700 and b"-rwx------" in p.stdout, p.stdout.decode())
        p = subprocess.run(["scp", "-O", "-q", "-P", str(s.base), *base, f"{W}/c2/hi.sh", "tester@127.0.0.1:/scp.sh"], capture_output=True); ok("scp -O", p.returncode == 0 and rd(s.d + "/scp.sh") == b"#!/bin/sh\n", p.stderr.decode())
    s.stop()

def dav(s, m, path, dest=None, **h):
    import base64, http.client, urllib.parse as u
    c = http.client.HTTPConnection("127.0.0.1", s.base + 2, timeout=20); hd = {"Authorization": "Basic " + base64.b64encode(f"tester:{PW}".encode()).decode(), **h}
    if dest: hd["Destination"] = f"http://127.0.0.1:{s.base + 2}" + u.quote(dest)
    c.request(m, u.quote(path), headers=hd); r = c.getresponse(); r.read(); return r.status
def t_dav():
    s = Server("srv3", 23400); w(s.d + "/a.txt", "하나뿐"); w(s.d + "/d/in.txt", "안")
    st = dav(s, "MOVE", "/a.txt", "/a.txt"); ok("자기 자신으로 MOVE", rd(s.d + "/a.txt") == "하나뿐".encode() and st == 403, st); st = dav(s, "COPY", "/a.txt", "/a.txt"); ok("자기 자신으로 COPY", rd(s.d + "/a.txt") == "하나뿐".encode(), st)
    st = dav(s, "MOVE", "/a.txt", "/A.txt"); ok("대소문자만 바꾸기", os.path.exists(s.d + "/A.txt") and rd(s.d + "/A.txt") == "하나뿐".encode(), st)
    st = dav(s, "MOVE", "/d/in.txt", "/d"); ok("품은 폴더 위로", rd(s.d + "/d/in.txt") == "안".encode() and st == 409, st); st = dav(s, "COPY", "/d", "/d/x"); ok("자기 안으로 COPY", st == 409 and not os.path.exists(s.d + "/d/x"), st)
    w(s.d + "/b.txt", "둘"); st = dav(s, "MOVE", "/A.txt", "/b.txt"); ok("덮어쓰는 MOVE", st == 204 and rd(s.d + "/b.txt") == "하나뿐".encode() and any(x.startswith("b") for x in trash("srv3")), st); s.stop()

def t_cut():
    s = Server("srv4", 23500); env("c4"); new = os.urandom(20 << 20); w(f"{W}/c4/f.bin", new); old = os.urandom(3 << 20)
    # 올리다 끊겼다 이어짐: 내용이 정확해야 함 (보낸 만큼 적혔다고 믿으면 깨짐)
    for pr in ("now", "sftp"):
        for k, n in enumerate((1 << 20, 7 << 20, 15 << 20, 19 << 20)):
            for had in (False, True):
                f = s.d + f"/f.bin"
                if os.path.exists(f): os.remove(f)
                if had: w(f, old)
                c = Cut(s.base + (3 if pr == "now" else 0), n, 2); code, o = run("c4", "put", s.url(pr, c.port), f"{W}/c4/f.bin", "--overwrite", *A, code=None); same = os.path.exists(f) and rd(f) == new; ok(f"{pr} 올리다 끊김 {n >> 20}MB 있던 것 {had}: 됐다면 내용이 맞음", same or code != 0, f"{code} {o}"); ok(f"{pr} {n >> 20}MB {had} 다시 이어서 됨", same, o)
    # 받다 끊김: 있던 파일은 다 받을 때까지 그대로
    w(s.d + "/big.bin", new); t = f"{W}/c4/big.bin"
    for pr in ("now", "sftp"):
        w(t, old); c = Cut(s.base + (3 if pr == "now" else 0), 3 << 20, 99); code, o = run("c4", "get", s.url(pr, c.port), "/big.bin", "--to", f"{W}/c4", "--overwrite", *A, code=None); ok(pr + " 못 받으면 있던 파일 그대로", code != 0 and rd(t) == old, o); ok(pr + " 임시 파일 없음", not [x for x in os.listdir(f"{W}/c4") if x.endswith("~")])
        c = Cut(s.base + (3 if pr == "now" else 0), 6 << 20, 1); run("c4", "get", s.url(pr, c.port), "/big.bin", "--to", f"{W}/c4", "--overwrite", *A, code=None); ok(pr + " 이어받기", rd(t) == new)
    # 덮어쓰다 영영 끊김: 앞의 것은 휴지통에
    w(s.d + "/귀한.bin", old); w(f"{W}/c4/귀한.bin", new); c = Cut(s.base + 3, 5 << 20, 99); run("c4", "put", s.url("now", c.port), f"{W}/c4/귀한.bin", "--overwrite", *A, code=None); time.sleep(1.2); got = [rd(p) == old for n, p in trash("srv4").items() if n.startswith("귀한")]; ok("덮어쓰다 끊기면 앞의 파일이 휴지통에", any(got), str(trash("srv4").keys())); ok("숨은 조각 없음", not [x for x in os.listdir(s.d) if x.endswith("~")], str(os.listdir(s.d)))
    n0 = len(trash("srv4")); run("c4", "put", s.url("now"), f"{W}/c4/귀한.bin", "--overwrite", *A); ok("끝까지 덮어쓰면 휴지통에 쌓지 않음", rd(s.d + "/귀한.bin") == new and len(trash("srv4")) == n0)
    s.stop()

def t_case():
    """이름이 같아지는 파일들이 서로 덮지 않음"""
    s = Server("srv5", 23600); env("c5"); vf = os.environ.get("SP_FAT")
    if not vf: print("  (FAT 이 없어 건너뜀)"); s.stop(); return
    for n, t in (("A.txt", "1"), ("a.txt", "2"), ("B.TXT", "3"), ("b.txt", "4")): w(f"{s.d}/m/{n}", t)
    to = tempfile.mkdtemp(dir=vf); run("c5", "get", s.url("now"), "/m", "--to", to, "--overwrite", *A); got = sorted(rd(os.path.join(to, "m", f)).decode() for f in os.listdir(to + "/m")); ok("대소문자만 다른 것 모두 받음", got == ["1", "2", "3", "4"], str(got))
    run("srv5", "server", "mount", "del", "tester", "share"); up = tempfile.mkdtemp(dir=vf); run("srv5", "server", "mount", "add", "tester", up, "--name", "fat", "--write"); time.sleep(1); run("c5", "put", s.url("now"), s.d + "/m", "--overwrite", *A); got = sorted(rd(os.path.join(up, "m", f)).decode() for f in os.listdir(up + "/m")); ok("대소문자를 안 가리는 서버에 모두 올림", got == ["1", "2", "3", "4"], str(got)); s.stop()

def t_config():
    """설정을 쓰는 동안 읽혀도 도는 서버가 기본값으로 바뀌지 않음"""
    s = Server("s8", 23750); d = f"{W}/s8/.config/SyncPier/server.json"; stop = []
    def churn():
        while not stop: run("s8", "server", "set", "name", "N" + str(time.time())[-4:], code=None)
    t = threading.Thread(target=churn); t.start(); env("c8"); r = [run("c8", "ls", s.url("sftp"), *A, code=None) for _ in range(40)]; stop.append(1); t.join(); time.sleep(1.2); log = open(f"{W}/s8/.config/SyncPier/activity.log", encoding="utf-8-sig").read() if os.path.exists(f"{W}/s8/.config/SyncPier/activity.log") else open(f"{W}/s8.log").read()
    ok("늘 접속됨", all(c == 0 for c, _ in r), str([(i, o[-160:]) for i, (c, o) in enumerate(r) if c][:3]) + f" 서버 {s.p.poll()}\n" + "\n".join(l for l in open(f"{W}/s8.log", errors="replace").read().split("\n") if "로그인" not in l and "끊김" not in l)[-900:] + "\n" + (open(f"{W}/s8/.local/state/SyncPier/log.txt").read()[-900:] if os.path.exists(f"{W}/s8/.local/state/SyncPier/log.txt") else "")); ok("기본 포트로 켜진 적 없음", "2222" not in log and "2121" not in log, log[-600:]); ok("사용자 그대로", "tester" in rd(d).decode())
    open(d, "w").write('{"on":true,"us'); time.sleep(2); ok("깨진 파일이 들어와도 쓰던 설정으로", run("c8", "ls", s.url("sftp"), *A, code=None)[0] == 0); s.stop(); c, o = run("s8", "server", "user", "list", code=None); ok("깨졌으면 앞의 것으로", "tester" in o and os.path.exists(d + ".broken"), o)
def t_secret():
    env("c6"); run("c6", "sites", "add", "집", "sftp://me@192.0.2.1", "--save-password", "--password", "아주비밀", code=None); d = f"{W}/c6/.config/SyncPier"; fs = os.listdir(d); allb = b"".join(rd(f"{d}/{f}") for f in fs); ok("비밀번호가 그대로 적히지 않음", "아주비밀".encode() not in allb and "sites.json" in fs, str(fs)); ok("열쇠 파일은 나만", "vault.key" in fs and stat.S_IMODE(os.stat(d + "/vault.key").st_mode) == 0o600, str(fs)); ok("폴더는 나만", stat.S_IMODE(os.stat(d).st_mode) == 0o700)
def t_background():
    env("s7"); run("s7", "server", "user", "add", "tester", "--password", PW, "--path", f"{W}/s7", "--write")
    for k, v in zip(("sftp-port", "ftp-port", "dav-port", "now-port", "web-port"), range(23700, 23705)): run("s7", "server", "set", k, str(v))
    run("s7", "server", "set", "discovery", "off"); run("s7", "server", "on"); p = subprocess.Popen([exe, "server", "background"], env=env("s7"), stdin=subprocess.DEVNULL); procs.append(p); time.sleep(3); c, o = run("s7", "ls", "this-pc", "--json"); ok("뒤에서 도는 서버", c == 0, o); c, o = run("s7", "server", "serve", code=None, t=20); ok("둘째는 켜지지 않음", c == 1, o); run("s7", "server", "off"); time.sleep(2)
    try: socket.create_connection(("127.0.0.1", 23703), 1).close(); ok("끄면 멈춤", False)
    except OSError: ok("끄면 멈춤", True)
    p.terminate(); ok("곱게 끝남", p.wait(15) == 0); c, o = run("s7", "server", "status", code=None); ok("상태", c == 0, o); c, o = run("s7", "selftest"); ok("암호 자체 점검", "FAIL" not in o, o)

for n, f in list(globals().items()):
    if n.startswith("t_") and (not only or any(x in n for x in only)):
        b = bad; t = time.time()
        try: f()
        except Exception as e: bad += 1; print("  예외", type(e).__name__, str(e)[:1500], flush=True)
        print(("됨   " if b == bad else "실패 ") + n, f"{time.time() - t:.1f}s", flush=True)
[p.kill() for p in procs if p.poll() is None]; print(f"\n{good} ok, {bad} failed"); shutil.rmtree(W, True); sys.exit(bad > 0)
