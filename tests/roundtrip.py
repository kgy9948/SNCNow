"""프로토콜 왕복 시험 (이 PC 안에서만): 올리기 → 받기 → SHA-256 비교.
  python tests/roundtrip.py <SyncPier.exe 폴더> <작업 폴더> [옛 ServerNow 폴더] [옛 ClientNow 폴더]
SNCNOW_BIND=127.0.0.1 로 127.0.0.1 에서만 받고, 포터블 데이터 · 평소와 다른 포트를 써서 실제 설정 · 포트를 건드리지 않음.
옛 앱 폴더를 주면 새 ↔ 옛 조합도 시험 (옛 ServerNow 는 127.0.0.1 에만 열도록 고쳐 빌드한 것이어야 함)."""
import hashlib, json, os, shutil, subprocess, sys, time
sys.stdout.reconfigure(encoding="utf-8")
new, work = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2]); olds = [os.path.abspath(x) for x in sys.argv[3:5]]
ENV = dict(os.environ, SNCNOW_BIND="127.0.0.1", CLIENTNOW_PASSWORD="", SNCNOW_PASSWORD="")
def run(exe, *a, ok=(0,), t=180):
    p = subprocess.run([exe, *a], capture_output=True, env=ENV, timeout=t); o = (p.stdout + p.stderr).decode("utf-8", "replace")
    if ok is not None and p.returncode not in ok: raise SystemExit(f"FAIL exit {p.returncode}: {os.path.basename(exe)} {' '.join(a)}\n{o}")
    return p.returncode, o
def app(name, src, exe):
    d = os.path.join(work, name); shutil.rmtree(d, True); shutil.copytree(src, d, ignore=shutil.ignore_patterns("data")); open(os.path.join(d, "portable.txt"), "w").close(); return os.path.join(d, exe)
def tree(d): return {os.path.relpath(os.path.join(r, f), d).replace("\\", "/"): hashlib.sha256(open(os.path.join(r, f), "rb").read()).hexdigest() for r, _, fs in os.walk(d) for f in fs}
os.makedirs(work, exist_ok=True)
src = os.path.join(work, "src", "보낼 것"); shutil.rmtree(os.path.join(work, "src"), True); os.makedirs(os.path.join(src, "하위 폴더", "sub"))
open(os.path.join(src, "big.bin"), "wb").write(os.urandom(90 * 1048576 + 12345))
for i in range(12): open(os.path.join(src, "하위 폴더", f"작은 파일 {i}.txt"), "wb").write(os.urandom(i * 7919 + 1))
open(os.path.join(src, "하위 폴더", "sub", "빈 파일.dat"), "wb").close()
want = tree(src)
def server(exe, base, is_new):
    d = os.path.join(os.path.dirname(exe), "share"); os.makedirs(d); pre = ["server"] if is_new else []
    run(exe, *pre, "user", "add", "tester", "--password", "test-pass-1", "--path", d, "--write")
    for k, v in dict(zip(("sftp-port", "ftp-port", "dav-port", "now-port", "web-port"), range(base, base + 5))).items(): run(exe, *pre, "set", k, str(v))
    run(exe, *pre, "set", "pasv-min", str(base + 100)); run(exe, *pre, "set", "pasv-max", str(base + 180)); run(exe, *pre, "set", "dav", "on"); run(exe, *pre, "set", "discovery", "off")
    p = subprocess.Popen([exe, *pre, "serve"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, env=ENV); time.sleep(3)
    if p.poll() is not None: raise SystemExit("server did not start")
    return p, d
bad = 0
def trip(label, cli, d, url):
    global bad
    for x in os.listdir(d): shutil.rmtree(os.path.join(d, x), True)
    back = os.path.join(work, "back"); shutil.rmtree(back, True); os.makedirs(back); t = time.time()
    try:
        code, o = run(cli, "ls", url, "-y", "--password", "wrong-pass", ok=None)
        old_dav = "옛 1.7.0 dav" in label and label.startswith("새")   # 옛 서버는 WebDAV 거절 응답을 못 보내고 끊는 버그가 있음 (SNCNow 에서 고침)
        if code != 1 or ("로그인 실패" not in o and not old_dav): raise SystemExit("틀린 비밀번호 안내가 아님: " + o)
        run(cli, "put", url, src, "-y", "--password", "test-pass-1")
        up = tree(os.path.join(d, "보낼 것")) == want
        run(cli, "get", url, "/보낼 것", "--to", back, "-y", "--password", "test-pass-1")
        ok = up and tree(os.path.join(back, "보낼 것")) == want
    except SystemExit as e: ok = False; print(e)
    bad += not ok; print(("OK   " if ok else "FAIL ") + f"{label:34} {time.time()-t:5.1f}s", flush=True)
def all_protos(label, cli, srv, base, is_new):
    p, d = server(srv, base, is_new); pre = ["server"] if is_new else []
    try:
        for proto, port in (("now", 3), ("sftp", 0), ("ftp", 1), ("ftpes", 1), ("dav", 2)): trip(f"{label} {proto}", cli, d, f"{proto}://tester@127.0.0.1:{base+port}")
        run(srv, *pre, "set", "dav-tls", "on"); time.sleep(2); trip(f"{label} davs", cli, d, f"davs://tester@127.0.0.1:{base+2}")
        code, o = run(cli, "ls", f"now://tester@127.0.0.1:{base+3}", "-y", "--password", "wrong", ok=None); print("OK   " if code == 1 else "FAIL ", label, "틀린 비밀번호 거부"); global bad; bad += code != 1
        if is_new and cli_new == cli:
            global link; link = srv
            code, o = run(srv, "ls", "this-pc", "--json"); names = [i["name"] for i in json.loads(o)["items"]]; good = "보낼 것" in names; bad += not good; print("OK   " if good else "FAIL ", label, "'이 PC' 자동 연결 (비밀번호 없이)")
            back = os.path.join(work, "back2"); shutil.rmtree(back, True); os.makedirs(back); run(srv, "get", "이 PC", "/보낼 것", "--to", back); good = tree(os.path.join(back, "보낼 것")) == want; bad += not good; print("OK   " if good else "FAIL ", label, "'이 PC' 받기 해시")
    finally: p.kill(); p.wait()
cli_new = app("cli_new", new, "SyncPier.exe"); link = None
all_protos("새 → 새", cli_new, app("srv_new", new, "SyncPier.exe"), 42200, True)
if len(olds) == 2:
    all_protos("새 → 옛 1.7.0", cli_new, app("srv_old", olds[0], "ServerNow.exe"), 42400, False)
    cli_old = app("cli_old", olds[1], "ClientNow.exe"); srv2 = app("srv_new2", new, "SyncPier.exe")
    all_protos("옛 1.7.0 → 새", cli_old, srv2, 42600, True)
    # NowLink: SNCNow 가 만든 것을 옛 ClientNow 가, 옛 ServerNow 가 만든 것을 SNCNow 가 씀
    for lab, s, c, pre, base in (("NowLink 새 서버 ↔ 옛 ClientNow", srv2, cli_old, ["server"], 42600), ("NowLink 옛 ServerNow ↔ 새 앱", os.path.join(work, "srv_old", "ServerNow.exe"), cli_new, [], 42400)):
        _, o = run(s, "nowlink", "pair", "--json"); f = os.path.join(work, "link.json"); open(f, "w", encoding="utf-8").write(o[o.index("{"):])
        run(c, "sites", "import", f); os.remove(f); a, _ = run(c, "sites", "has-local", ok=None)
        p = subprocess.Popen([s, *pre, "serve"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, env=ENV); time.sleep(3)
        try: code, o = run(c, "ls", "NowLink (이 PC)", ok=None); code = code or run(c, "ls", "NowLink (이 PC)")[0]
        finally: p.kill(); p.wait()
        good = a == 0 and code == 0; bad += not good; print(("OK   " if good else "FAIL ") + lab, "" if good else o)
print("실패", bad); sys.exit(1 if bad else 0)
