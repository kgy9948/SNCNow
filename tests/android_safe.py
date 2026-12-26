"""폰(에뮬레이터만): 업데이트 뒤 설정 유지, 폰 서버의 끊긴 올리기 · 옮기기, 폰에서 받기 · 올리기가 끊길 때.
  python tests/android_safe.py <emulator-55xx> <옛 apk> <새 apk> <시험용(-Pe2e) apk> <나올 폴더> <PC SyncPier 폴더>"""
import os, sys
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "android_roles.py"), encoding="utf-8").read().split('if "old" in parts:')[0]; exec(src)
import http.client, base64, struct, threading, urllib.parse as U
_launch = launch
def launch():
    _launch()
    if '평생 보지 않기' in text(): tap('평생 보지 않기')
OLD, NEW = b"OLD" * 40000, os.urandom(6 << 20); adb("forward", "tcp:%d" % PH, "tcp:8080"); WAIT = 185 if "slow" in sys.argv else 0
h = lambda b: hashlib.sha256(b).hexdigest()
def server_part():
    global root, r0
    adb("uninstall", PK); ck("설치", install(old, False)); launch(); tap("둘 다 쓰기"); tap("다음")
    for _ in range(9):
        t = text(); down(); t += text()
        if "새 비밀번호" in t: tap("새 비밀번호 (8자 이상)"); sh("input text 12341234"); sh("input keyevent 61; sleep .5; input text 12341234; sleep .3; input keyevent 4"); time.sleep(.8)
        if "시작하기" in t: tap("시작하기"); break
        tap("다음")
    time.sleep(2); shot("home"); tap("닫기") if "닫기" in text() else None; power(); ck("옛 버전 서버 켜짐", until(up)); ck("위에 새 버전", install(new)); v = sh("dumpsys package %s | grep -E 'versionCode|versionName'" % PK); ck("버전", "versionCode=5" in v and "1.3.2" in v, v); launch()
    if not up(): power()
    ck("계정 그대로 켜짐", until(up)); f = ftp()
    class R:   # 날것 FTP
        def __init__(s): s.f = ftp()
        def stor(s, name, data, die):
            s.f.voidcmd("TYPE I"); h, p = s.f.makepasv(); p2 = 42200 + p % 100; adb("forward", "tcp:%d" % p2, "tcp:%d" % p); d = socket.create_connection(("127.0.0.1", p2)); s.f.putcmd("STOR " + name); r = s.f.getresp(); d.sendall(data); time.sleep(.4)
            if die: s.f.sock.shutdown(2); s.f.sock.close(); d.shutdown(2); d.close(); return
            d.close(); return s.f.getresp()
    root = "/sp-safe"; f.mkd(root); r0 = sh("find /sdcard /storage/emulated/0/Android/data/%s -maxdepth 6 -name sp-safe -type d 2>/dev/null | head -1" % PK).strip(); ck("폰의 폴더", r0, r0)
    def files(): return {l[66:].split("/")[-1]: l[:64] for l in sh("cd '%s' && find . -type f -exec sha256sum {} +" % r0).splitlines() if l.strip()}
    A = "Basic " + base64.b64encode((USER + ":12341234").encode()).decode()
    def names():
        c = http.client.HTTPConnection("127.0.0.1", PH, timeout=20); c.request("PROPFIND", root + "/", headers={"Authorization": A, "Depth": "1"}); b = c.getresponse().read().decode(); return [U.unquote(x).split("/")[-1] for x in re.findall(r"href>([^<]+)<", b) if not x.endswith("/")]
    R().stor(root + "/f.bin", OLD, False); ck("올림", files() == {"f.bin": h(OLD)}, files()); R().stor(root + "/f.bin", NEW[:3 << 20], True); time.sleep(1); ck("끊긴 뒤 앞의 파일이 있음", h(OLD) in files().values(), files()); ck("목록에는 안 보임", names() == ["f.bin"], names())
    R().stor(root + "/f.bin", NEW, False); time.sleep(.5); ck("다시 올리면 새 것만", files() == {"f.bin": h(NEW)}, files())
    R().stor(root + "/f.bin", OLD, False); R().stor(root + "/f.bin", NEW[:3 << 20], True); time.sleep(1); sh("am force-stop " + PK); time.sleep(1); launch(); up() or power(); until(up); time.sleep(1); l = files(); ck("앱이 죽어도 다시 켜면 보이게", l.get("f (2).bin") == h(OLD), l)
    A = "Basic " + base64.b64encode((USER + ":12341234").encode()).decode()
    def dav(m, a, b=None):
        c = http.client.HTTPConnection("127.0.0.1", PH, timeout=20); c.request(m, U.quote(a), headers=dict({"Authorization": A}, **({"Destination": "http://127.0.0.1:%d" % PH + U.quote(b)} if b else {}))); x = c.getresponse(); x.read(); return x.status
    dav("DELETE", root + "/f (2).bin"); dav("MKCOL", root + "/d"); R().stor(root + "/d/x.bin", OLD, False); s = dav("MOVE", root + "/d/x.bin", root + "/d"); ck("품은 폴더로 옮기기: 원본 그대로", s == 409 and files().get("x.bin") == h(OLD), (s, files())); s = dav("MOVE", root + "/d/x.bin", root + "/d/X.BIN"); ck("대소문자만 바꾸기: 원본 그대로", h(OLD) in files().values(), (s, files())); s = dav("MOVE", root + "/f.bin", root + "/d/X.BIN"); ck("덮어쓰는 옮기기", s in (201, 204) and list(files().values()).count(h(OLD)) == 0, (s, files())); dav("DELETE", root)
if "client" not in sys.argv: server_part()
else: adb("uninstall", PK); install(new, False)
# 폰이 클라이언트
d = os.path.join(out, "srv"); shutil.rmtree(d, True); shutil.copytree(pc, d, ignore=shutil.ignore_patterns("data")); open(d + "/portable.txt", "w").close(); exe = d + "/SyncPier.exe"; share = os.path.join(out, "share"); shutil.rmtree(share, True); os.makedirs(share); e = dict(os.environ, SNCNOW_BIND="127.0.0.1"); q = lambda *a: subprocess.run([exe, "server", *a], env=e, capture_output=True, stdin=subprocess.DEVNULL)
q("user", "add", "me", "--password", "pass-1234", "--path", share, "--write"); [q("set", k + "-port", str(26710 + i)) for i, k in enumerate(("sftp", "ftp", "dav", "now"))]; q("set", "discovery", "off"); s = subprocess.Popen([exe, "server", "serve"], env=e, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(3)
class Cut:
    def __init__(s, to): s.l = socket.create_server(("127.0.0.1", 0)); s.port = s.l.getsockname()[1]; s.to = to; s.left = 1; threading.Thread(target=s.loop, daemon=True).start()
    def loop(s):
        while True:
            c, _ = s.l.accept(); u = socket.create_connection(("127.0.0.1", s.to)); k = [0]
            def pipe(a, b):
                try:
                    while x := a.recv(65536):
                        k[0] += len(x)
                        if s.left and k[0] > 3 << 20:
                            s.left = 0
                            for y in (a, b): y.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("hh", 1, 0)); y.shutdown(2); y.close()
                            return
                        b.sendall(x)
                except OSError: pass
                for y in (a, b):
                    try: y.shutdown(2)
                    except OSError: pass
            for x, y in ((c, u), (u, c)): threading.Thread(target=pipe, args=(x, y), daemon=True).start()
try:
    ck("시험용 앱", install(e2e))
    for proto, port in ((("now", 26713), ("sftp", 26710)) if "loop" not in sys.argv else (("now", 26713),) * 6):
        open(share + "/big.bin", "wb").write(NEW); open(share + "/up.bin", "wb").write(OLD); a, b = Cut(port), Cut(port)
        adb("logcat", "-c"); sh("am start -S -n %s/.E2eActivity --es safe '%s://me@10.0.2.2:%d,%s://me@10.0.2.2:%d' --es pw pass-1234" % (PK, proto, a.port, proto, b.port)); L = lambda: adb("logcat", "-d", "-s", "E2E:*").decode("utf-8", "replace"); fin = until(lambda: re.search(r"E2E\s*: DONE", L()), 60); t = L()
        if not fin: t += "\n멈춤: " + sh("logcat -d -t 80 --pid=$(pidof %s); dumpsys activity activities | grep -m3 -i resumed" % PK)[-6000:]; open(os.path.join(out, "hang.txt"), "w", encoding="utf-8").write(t)
        ck(proto + " 받다 끊김: 있던 것 그대로 · 다시 받아 온전", "OK 끊겨도" in t and "down 1: FAILED" in t and "SHA down " + h(NEW) + " [big.bin]" in t, t[-1200:]); time.sleep(.5); ck(proto + " 올리다 끊김: 다시 올려 온전 · 사본 없음", "up 1: FAILED" in t and "up 2: DONE" in t and h(open(share + "/up.bin", "rb").read()) == h(NEW) and sorted(os.listdir(share)) == ["big.bin", "up.bin"], (os.listdir(share), t[-430:]))
finally: s.kill()
adb("uninstall", PK); print("실패", bad); sys.exit(bool(bad))
