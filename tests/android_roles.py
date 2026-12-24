"""Android 의 쓸 기능 시험 (에뮬레이터에서만):  python tests/android_roles.py <emulator-55xx> <1.0.0 apk> <새 apk> <시험용(-Pe2e) apk> <나올 폴더> <PC SNCNow 폴더> [old,cut,crash,busy,fresh]
adb 로 화면을 읽고 누름. 받는 쪽 PC 서버는 127.0.0.1 에만 (에뮬레이터에서는 10.0.2.2)."""
import ftplib, hashlib, json, os, re, shutil, socket, subprocess, sys, time
sys.stdout.reconfigure(encoding="utf-8")
S, old, new, e2e, out, pc = sys.argv[1:7]; assert S.startswith("emulator-"); parts = (sys.argv[7] if len(sys.argv) > 7 else "old,cut,crash,busy,fresh").split(","); os.makedirs(out, exist_ok=True)
PK = "com.namulabs.sncnow"; env = dict(os.environ, MSYS_NO_PATHCONV="1"); bad = 0; PF, PH = 42121, 48080
def adb(*a, t=90): return subprocess.run(["adb", "-s", S, *a], capture_output=True, env=env, timeout=t).stdout
def sh(c): return adb("shell", c).decode("utf-8", "replace")
def ck(n, ok, i=""):
    global bad; bad += not ok; print(("OK   " if ok else "FAIL ") + n + ("" if ok else "  " + str(i)[:500]), flush=True)
def dump():
    for _ in range(4):
        L = []
        for m in re.finditer(r"<node [^>]*>", sh("uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml; rm /sdcard/u.xml")):
            g = lambda k: (re.search(" " + k + '="([^"]*)"', m.group(0)) or ["", ""])[1]
            b = list(map(int, re.findall(r"\d+", g("bounds")))); s = (g("text") or g("content-desc")).replace("&amp;", "&").replace("&#10;", " ").replace("&apos;", "'")
            if s and len(b) == 4: L.append((s, b))
        if L: return L
        time.sleep(.8)
    return []
def text(): return "\n".join(s for s, _ in dump())
def tap(t, last=False, dy=0):
    for _ in range(4):
        L = dump(); h = [x for x in L if x[0] == t] or [x for x in L if t in x[0]]
        if h: b = h[-1 if last else 0][1]; sh("input tap %d %d" % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2 + dy)); time.sleep(.9); return True
        time.sleep(.7)
    print("     없음: " + t, [s[:18] for s, _ in L][:16]); return False
def shot(n): time.sleep(.6); open(os.path.join(out, n + ".png"), "wb").write(adb("exec-out", "screencap", "-p"))
def until(f, t=15):
    e = time.time() + t
    while time.time() < e:
        if f(): return True
        time.sleep(.5)
    return False
def launch(): sh("monkey -p %s -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1" % PK); time.sleep(4.5)
def install(apk, r=True): o = adb("install", *(["-r"] if r else []), apk).decode(); sh("pm grant %s android.permission.POST_NOTIFICATIONS; cmd locale set-app-locales %s --locales ko" % (PK, PK)); return "Success" in o
def tabs(): L = dump(); h = max(b[3] for _, b in L); return [s for s, b in L if b[1] > h * .9]
def ftp():
    f = ftplib.FTP(); f.connect("127.0.0.1", PF, 6); f.login("me", "pass-1234"); return f
def up():
    try: f = ftp(); f.close(); return True
    except Exception: return False
def svc(): return "ServerService" in sh("dumpsys activity services " + PK)
def boot_off(): o = sh("dumpsys package " + PK); i = o.find("disabledComponents:"); return i >= 0 and "BootReceiver" in o[i:i + 400]
def power(): L = dump(); b = next(b for s, b in L if s == "이 휴대폰의 서버"); sh("input tap %d %d" % (W * .86, b[3])); time.sleep(3)
W = int(re.findall(r"(\d+)x\d+", sh("wm size"))[-1]); adb("forward", "tcp:%d" % PF, "tcp:2121"); sh("settings put global window_animation_scale 0; settings put global transition_animation_scale 0")
def prepare(apk):
    """1.0.0 을 새로 깔고 어두운 테마 · 계정을 정한 상태"""
    adb("uninstall", PK); ck("설치", install(apk, False)); launch(); tap("심플 다크"); tap("다음")
    tap("사용자 이름"); sh("input keyevent KEYCODE_MOVE_END; " + "input keyevent 67; " * 8 + "input text me"); sh("input keyevent 111"); time.sleep(.6)
    sh("input swipe %d 1500 %d 600 300" % (W // 2, W // 2)); time.sleep(.8)
    tap("새 비밀번호 (8자 이상)"); sh("input text pass-1234"); sh("input keyevent 111"); time.sleep(.5); tap("비밀번호 확인"); sh("input text pass-1234"); sh("input keyevent 111"); time.sleep(.5); tap("다음"); time.sleep(2); tap("닫기")
if "old" in parts:
    prepare(old); ck("1.0.0 홈", "이 휴대폰의 서버" in text(), text())
    ck("위에 새 버전 설치 (같은 서명)", install(new)); v = sh("dumpsys package %s | grep versionCode" % PK); ck("versionCode 2", "versionCode=2" in v, v); launch(); t = text()
    ck("업데이트한 사용자: 묻지 않고 탭 넷", "무엇으로 쓸까요?" not in t and tabs() == ["홈", "서버", "파일 전송", "설정"], (t, tabs())); shot("updated-home")
    power(); ck("계정이 그대로: 서버가 켜지고 옛 비밀번호로 접속", until(up)); ck("부팅 수신기 켜져 있음", not boot_off())
if "cut" in parts:
    if not up(): power(); until(up)
    f = ftp(); time.sleep(1.5); tap("설정"); t = text(); ck("설정 맨 위에 스위치 둘", "서버 기능" in t and "클라이언트 기능" in t, t); shot("settings")
    tap("서버 기능"); ck("접속한 기기가 있으면 물음", "대가 접속해 있습니다" in text(), text()); shot("ask-connected"); tap("취소"); ck("취소하면 그대로", up() and "서버" in tabs())
    tap("서버 기능"); tap("끊고 끄기"); ck("서버가 멈춤", until(lambda: not up() and not svc())); ck("부팅 수신기 꺼짐", boot_off())
    try: f.voidcmd("NOOP"); cut = False
    except Exception: cut = True
    ck("접속해 있던 기기도 끊김", cut); ck("서버 알림 없음", "서버 켜짐" not in sh("dumpsys notification --noredact | grep -A3 'pkg=%s'" % PK)); ck("탭이 클라이언트에 맞춤", tabs() == ["파일", "전송 목록", "설정"], tabs()); shot("settings-client")
    tap("클라이언트 기능"); ck("마지막 하나는 꺼지지 않고 한 줄로 알림", "둘 중 하나는 켜 두어야 합니다." in text(), text()); shot("settings-last"); tap("파일"); shot("client-files")
    tap("설정"); tap("서버 기능"); ck("다시 켜면 탭 넷 · 수신기 켜짐", tabs() == ["홈", "서버", "파일 전송", "설정"] and not boot_off(), tabs()); tap("홈"); power(); ck("계정 그대로 다시 켜짐", until(up))
if "crash" in parts:
    ck("시험용 앱을 위에 설치", install(e2e)); launch()
    if not up(): power(); until(up)
    ck("서버 켜짐", up()); sh("am start -n %s/.E2eActivity --es crash CLIENT" % PK); time.sleep(12); ck("저장 직후 앱이 죽어도 서버가 되살아나지 않음", not up() and not svc()); launch(); ck("다시 열면 클라이언트만", tabs() == ["파일", "전송 목록", "설정"], tabs()); ck("부팅 수신기도 꺼짐", boot_off())
    tap("설정"); tap("서버 기능"); time.sleep(1)
if "busy" in parts:
    d = os.path.join(out, "srv"); shutil.rmtree(d, True); shutil.copytree(pc, d, ignore=shutil.ignore_patterns("data")); open(d + "/portable.txt", "w").close(); exe = os.path.join(d, "SNCNow.exe"); share = os.path.join(out, "share"); os.makedirs(share, exist_ok=True); big = os.urandom(24 << 20); open(share + "/big.bin", "wb").write(big)
    e = dict(os.environ, SNCNOW_BIND="127.0.0.1", SNCNOW_SIM=os.path.join(out, "sim.json")); r = lambda *a: subprocess.run([exe, *a], env=e, capture_output=True, stdin=subprocess.DEVNULL)
    r("user", "add", "me", "--password", "pass-1234", "--path", share); [r("set", k + "-port", str(44710 + i)) for i, k in enumerate(("sftp", "ftp", "dav", "now", "web"))]; r("set", "discovery", "off"); p = d + "/data/server.json"; o = json.load(open(p, encoding="utf-8")); o["limits"].update(preset=3, down=900, up=900); json.dump(o, open(p, "w", encoding="utf-8"))
    s = subprocess.Popen([exe, "serve"], env=e, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(3)
    try:
        for how in ("전송이 끝나면 끄기", "멈추고 끄기"):
            install(e2e); launch(); sh("am start -n %s/.E2eActivity --es job sftp://me@10.0.2.2:44710 --es pw pass-1234" % PK); time.sleep(5); launch(); tap("설정"); tap("클라이언트 기능"); t = text(); ck("전송 중이면 물음", how in t, t); shot("ask-busy"); tap(how); t = text()
            if how.startswith("전송이"):
                ck("아직 켜져 있고 알림", "전송이 끝나면 클라이언트 기능을 끕니다." in t and "파일 전송" in tabs(), t); shot("wait"); ck("끝나면 꺼짐", until(lambda: tabs() == ["서버", "공유 폴더", "설정"], 60), tabs())
                got = sh("find /sdcard/Android/data/%s/files/job -type f -exec sha256sum {} +" % PK); ck("받은 파일은 온전", hashlib.sha256(big).hexdigest() in got, got)
            else: ck("멈추고 바로 꺼짐", until(lambda: tabs() == ["서버", "공유 폴더", "설정"], 8), tabs()); ck("전송 서비스도 끝남", until(lambda: "TransferService" not in sh("dumpsys activity services " + PK), 10))
            shot("server-only-settings"); tap("클라이언트 기능"); tap("파일 전송"); ck("저장한 사이트는 그대로", "느린 곳" in text(), text())
    finally: s.kill()
if "fresh" in parts:
    adb("uninstall", PK); ck("새로 설치", install(new, False)); launch(); t = text(); ck("첫 단계: 세 가지, 고른 것 없음", all(x in t for x in ("무엇으로 쓸까요?", "클라이언트로 쓰기", "서버로 쓰기", "둘 다 쓰기", "1 / 8 단계")), t); shot("first-light"); tap("다음"); ck("고르지 않으면 넘어가지 않음", "하나를 고르거나" in text())
    tap("서버로 쓰기"); shot("first-picked"); tap("다음"); seen = ""
    for _ in range(9):
        t = text(); seen += t
        if "시작하기" in t: break
        tap("건너뛰기")
    ck("서버의 단계만", "공유 폴더 · 계정" in seen and "다른 기기 찾기" not in seen and "받을 곳" not in seen, seen); shot("end-server"); tap("시작하기"); ck("서버 화면부터, 빈자리 없는 탭", tabs() == ["서버", "공유 폴더", "설정"], tabs()); shot("server-home")
    # 건너뛰기 = 둘 다 (어두운 모드 · 영어 · 큰 글자)
    adb("uninstall", PK); install(new, False); sh("cmd locale set-app-locales %s --locales en; cmd uimode night yes; settings put system font_scale 1.3" % PK); launch(); shot("first-dark-en-13"); tap("Skip"); tap("Close"); ck("건너뛰면 둘 다", tabs() == ["Home", "Server", "Transfer", "Settings"], tabs()); ck("서버는 켜지지 않음", not svc()); tap("Settings"); shot("settings-dark-en-13"); sh("cmd uimode night no; settings put system font_scale 1.0")
print("실패", bad); sys.exit(bool(bad))
