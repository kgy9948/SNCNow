"""server.json 이 깨지거나 없어졌을 때: 예비로 되살리고, 예비가 없으면 켜지도 덮어쓰지도 않고 알림. 1.3.1 이 지운 사용자도 알림.
  python tests/settings_repair.py <SyncPier 폴더 또는 리눅스 실행 파일> <작업 폴더> <첫 포트>"""
import json, os, shutil, socket, subprocess, sys, time
sys.stdout.reconfigure(encoding="utf-8"); WIN = os.name == "nt"; src, work, B = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2]), int(sys.argv[3]); shutil.rmtree(work, True); os.makedirs(work + "/share"); n = bad = 0
E = dict(os.environ, SNCNOW_BIND="127.0.0.1", NOW_NO_KEYRING="1", LANG="ko_KR.UTF-8")
if WIN: d = work + "/app"; shutil.copytree(src, d, ignore=shutil.ignore_patterns("data")); open(d + "/portable.txt", "w").close(); X = d + "/SyncPier.exe"; DATA = d + "/data"
else: X = src; E.update(HOME=work, XDG_RUNTIME_DIR=work + "/run"); os.makedirs(work + "/run", 0o700); DATA = work + "/.config/SyncPier"
F = DATA + "/server.json"
def ok(t, c, more=""):
    global n, bad; n += 1; bad += not c
    if not c: print("FAIL", t, str(more)[:600])
def run(*a): p = subprocess.run([X, *a], capture_output=True, env=E, timeout=60, stdin=subprocess.DEVNULL); return p.returncode, (p.stdout + p.stderr).decode("utf-8", "replace")
def users(): return [u["name"] for u in json.load(open(F, encoding="utf-8"))["users"]]
def setup():
    shutil.rmtree(DATA, True); run("server", "user", "add", "anna", "--password", "test-pass-1", "--path", work + "/share"); run("server", "user", "add", "ben", "--password", "test-pass-1", "--path", work + "/share")
    for i, k in enumerate(("sftp-port", "ftp-port", "dav-port", "now-port")): run("server", "set", k, str(B + i))
    run("server", "set", "discovery", "off")
def serves():
    p = subprocess.Popen([X, "server", "serve"], env=E, stdout=subprocess.PIPE, stderr=subprocess.STDOUT); time.sleep(2.5); up = p.poll() is None
    try: socket.create_connection(("127.0.0.1", B), 1).close()
    except OSError: up = False
    try: socket.create_connection(("127.0.0.1", 22 if WIN else 2222), .5).close(); print("  (기본 포트에 다른 서버가 있음)")
    except OSError: pass
    p.kill(); return up, p.stdout.read().decode("utf-8", "replace")
W0 = lambda t: open(F, "w", encoding="utf-8").write(t)
setup(); full = open(F, encoding="utf-8").read(); W0(full[:len(full) // 2]); c, o = run("server", "status"); ok("깨짐 → 예비", "되살렸" in o and users() == ["anna", "ben"], o); ok("깨진 것은 남김", os.path.exists(F + ".broken")); u, o = serves(); ok("그대로 켜짐", u, o)
setup(); os.remove(F); run("server", "status"); ok("없어짐 → 예비", os.path.exists(F) and users() == ["anna", "ben"])
setup(); W0(""); os.remove(F + ".bak"); run("server", "status"); ok("빈 파일, .bak 도 없음 → .good", users() == ["anna", "ben"])
setup(); [os.remove(F + x) for x in (".bak", ".good")]; W0('{"on":true,"us'); c, o = run("server", "status"); ok("예비가 하나도 없음: 말해 줌", "읽을 수 없습니다" in o, o); before = open(F).read(); c, o = run("server", "user", "add", "carl", "--password", "test-pass-1", "--path", work + "/share"); ok("덮어쓰지 않음", c != 0 and open(F).read() == before, o); c, o = run("server", "set", "sftp-port", "9999"); ok("설정도 저장하지 않음", c != 0 and open(F).read() == before, o); u, o = serves(); ok("켜지 않음", not u and "읽을 수 없습니다" in o, o)
c, o = run("server", "start-over", "--yes"); ok("새로 시작", c == 0 and users() == [] and open(F + ".broken").read() == before, o); c, o = run("server", "user", "add", "carl", "--password", "test-pass-1", "--path", work + "/share"); ok("그 뒤 저장됨", c == 0 and users() == ["carl"], o)
# 1.3.1 이 비운 파일 (예비는 1.3.2 부터 있음)
setup(); g = json.loads(full); g["users"] = []; W0(json.dumps(g)); run("server", "status"); ok("뜻하지 않게 비워짐 → .good", users() == ["anna", "ben"])
setup(); [os.remove(F + x) for x in (".bak", ".good")]; W0(json.dumps(g)); open(DATA + "/activity.log", "w", encoding="utf-8").write("2026-12-20 10:00:00\tSFTP\tanna\t192.168.0.5\t로그인 (OpenSSH)\n2026-12-20 10:01:00\tFTP\tmallory\t192.168.0.9\t로그인 실패\n2026-12-21 10:00:00\tNOW\tben\t192.168.0.6\t로그인\n"); c, o = run("server", "status"); ok("지워진 사용자 이름을 알려 줌", "anna, ben" in o and "mallory" not in o, o)
setup(); os.remove(F + ".good"); run("server", "status"); ok("읽기만 해도 예비가 생김", os.path.exists(F + ".good"))
# 일부러 모두 지움
setup(); run("server", "user", "del", "anna", "--yes"); run("server", "user", "del", "ben", "--yes"); c, o = run("server", "status"); ok("직접 지우면 되살아나지 않음", users() == [] and "되살렸" not in o and not os.path.exists(F + ".good"), o)
setup(); run("server", "user", "del", "anna", "--yes"); ok("예비도 지금 목록", [u["name"] for u in json.load(open(F + ".good", encoding="utf-8"))["users"]] == ["ben"])
print(f"{n - bad} ok, {bad} failed"); sys.exit(bad > 0)
