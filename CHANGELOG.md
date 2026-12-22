# 변경 내역

## 1.7.0 (2026-12-22) — 부팅 애니메이션 · Startup animation
- **앱을 켤 때 짧은 부팅 애니메이션**: ServerNow 는 서버 두 대가 끼워지고 불이 켜지며, ClientNow 는 노트북이 펴지고 화살표가 내려받습니다. 이어서 로고 자리에서 원이 열리며 바로 앱 화면이 나옵니다 (약 1.5초)
- **끄기**: 설정 › 화면 의 부팅 애니메이션 항목. 클릭하거나 키를 누르면 그때만 건너뜁니다. Windows 의 애니메이션 효과를 꺼 두었으면 나오지 않습니다
- **Android 앱**에도 같은 애니메이션과 끄기 스위치 (설정). 화면을 누르면 건너뜁니다

---
- **A short startup animation**: in ServerNow two server units slide in and light up; in ClientNow a laptop opens and an arrow downloads, then a circle opens from the logo onto the app (about 1.5 s)
- **Turn it off** with the startup animation switch in Settings › Display. Click or press a key to skip it once. It does not play when animation effects are off in Windows
- **The Android app** has the same animation and switch (in Settings). Tap the screen to skip it

## 1.6.0 (2026-12-22) — 앱 안에서 업데이트 · In-app updates
- **ServerNow · ClientNow 업데이트 창**: 새 버전 확인 → 달라진 점 → 받기 → 설치 → 다시 열기까지 브라우저를 열지 않고 앱 안에서 끝납니다. ServerNow · ClientNow 에 맞는 안내가 나오고, '끝낼 때 설치' 와 '이 버전 건너뛰기' 를 고를 수 있습니다
- 설치 권한 요청을 취소하면 앱을 끄지 않고 지금 버전을 그대로 씁니다
- ClientNow: 전송 중이면 업데이트를 시작하지 않습니다

---
- **ServerNow · ClientNow update window**: check, read what changed, download, install and reopen without leaving the app or opening a browser. It shows guidance written for ServerNow · ClientNow, plus "Install on exit" and "Skip this version"
- Cancelling the administrator prompt now leaves the app running on the current version
- ClientNow: the update will not start while files are transferring

## 1.5.1 (2026-12-22) — 깜빡임 · 끊김 고침 · Flicker fixes
- **페이지를 바꿀 때 깜빡이던 것 고침**: 예전에는 덜 그려진 화면이 최대 0.1초 동안 조각조각 보였습니다. 이제 다 그린 뒤 한 번에 바뀝니다
- **창이 사라졌다 나타나지 않음**: 테마 · 언어 · 모니터 배율이 바뀔 때 새 창을 다 그린 뒤 바꿔 끼웁니다. 알림 영역에 있거나 최소화한 창은 저절로 튀어나오지 않고, 다른 프로그램(게임)을 쓰는 중이면 포커스를 가져오지 않으며, 최대화한 창은 그대로 최대화됩니다
- 게임 전체 화면 전환처럼 배율이 잠깐 바뀔 때 여러 번 다시 그리지 않음 · 같은 페이지를 다시 그려도 보던 자리 유지
- **알림 영역 아이콘이 없어졌다 생기지 않음**: 탐색기가 다시 시작되거나 화면 배율이 바뀌어도 아이콘을 다시 넣고 (관리자 권한으로 켠 경우 포함), 끝낼 때 남는 유령 아이콘을 지웁니다
- 창을 열고 닫을 때마다 알림 영역 아이콘을 껐다 켜던 것을 없앰 — '알림 영역에서 계속' 이 켜져 있으면 늘 보입니다
- 접속 기록 화면: 기록이 몰려 올 때 0.5초에 한 번만 다시 그림

---
- **No more flicker when switching pages**: half-drawn pages used to show for up to 0.1 s; the new page now appears all at once
- **The window no longer vanishes and comes back** when the theme, language or monitor scale changes. Hidden or minimized windows stay put, focus is not taken from the app or game you are using, and maximized windows stay maximized
- Brief scale changes (a game going full screen) no longer redraw the window several times; refreshing a page keeps your scroll position
- **The notification area icon stays**: it is put back when Explorer restarts or the scale changes (also when running as administrator), and no ghost icon is left after exit
- The icon is no longer toggled each time the window opens or closes; it stays visible while 'keep running in the notification area' is on
- Activity page: bursts of events redraw at most once every 0.5 s

## 1.5.0 — 2026-12-18
처음 설정 마법사 · UPnP
- ServerNow · ClientNow (PC) · ServerNow · ClientNow for Android: **처음 설정 마법사** — 처음 켤 때 한 번 몇 단계로 꼭 필요한 것만 정합니다. 모든 단계 '건너뛰기' 가능, [다음] 을 눌러야 그 단계가 적용되어 아무것도 고르지 않으면 동작이 바뀌지 않음. 중간에 닫아도 다시 뜨지 않고, 설정 › **'처음 설정 다시'** 로 언제든 다시 엶 (PC 는 Enter 다음 · Esc 닫기 · Alt+← 이전)
  - ServerNow: 모양(테마 · 언어) → 시작(로그온할 때 자동 실행 · 알림 영역) → 공유 폴더 · 사용자(첫 사용자 · 폴더 · 쓰기 권한 · 서버 이름) → 서버 · 포트(프로토콜 · 포트 · 같은 네트워크에서만 · 찾기) → 인터넷(UPnP) → 실험실 → 끝(바꾼 것 요약)
  - ClientNow: 모양 → 시작(파일 화면 모양 · 내 PC 시작 폴더) → 전송(동시 전송 · 같은 이름일 때 · 숨김 파일) → 네트워크(ServerNow 찾기 → 사이트로 저장 · NowLink 안내) → 실험실 → 끝
  - ServerNow for Android: 모양 → 시작(부팅 자동 시작) → 폴더 · 계정 → 서버 · 네트워크(UPnP 포함) → 실험실 → 끝 / ClientNow for Android: 모양 → 시작(받을 곳 · 알림 권한) → 전송 → 네트워크(ServerNow 찾기 → 사이트로 저장) → 실험실 → 끝
  - 실험실 단계에서 시스템을 건드리는 항목은 원래의 경고 창을 그대로 거칩니다.
- ServerNow: **UPnP 로 공유기 포트 열기** (기본 꺼짐, 켤 때 '이 PC 가 인터넷에 노출된다' 는 경고) — 켜 둔 SFTP · ClientNow (고르면 웹 · WebDAV) 포트를 공유기에 엽니다. FTP 는 열지 않음. 임대 1시간 · 20분마다 다시 등록, 끄거나 · 끝내거나 · 제거할 때 닫음 (연 것은 data\upnp.json 에 기록해 비정상 종료 뒤에도 정리). 켜면 '같은 네트워크에서만' 이 꺼짐 (설정 › 보안, CLI `upnp status|scan|on|off|ports`, `selftest` 에 가짜 공유기 시험)
- ServerNow for Android: **UPnP** (기본 꺼짐 · 경고 · 비밀번호 필요) — 웹 · WebDAV 포트를 공유기에 엶 (암호화 없음 안내), 서버를 끄거나 항목을 끄면 닫고, 앱을 지우면 공유기가 1시간 안에 스스로 닫음. '공유기 확인' 은 포트를 열지 않고 지원 여부만 봄
- Android: 화면 **언어** 고르기 (자동 · 한국어 · English), 버전을 PC 릴리스와 같은 1.5.0 으로

---
First-run wizard · UPnP
- ServerNow · ClientNow (PC) and ServerNow · ClientNow for Android: **first-run setup wizard** — shown once on first launch to set the essentials in a few steps. Every step can be skipped; a step is applied only when you press Next, so choosing nothing changes nothing. Closing it midway counts as seen; reopen it any time from Settings › **'Run first-time setup again'** (PC: Enter next · Esc close · Alt+← back)
  - ServerNow: Appearance (theme · language) → Startup (start at sign-in · notification area) → Shared folders · users (first user · folder · write access · server name) → Servers · ports (protocols · ports · local network only · discovery) → Internet (UPnP) → Labs → Summary
  - ClientNow: Appearance → Startup (file view layout · start folder on this PC) → Transfers (parallel · on name clash · hidden files) → Network (find ServerNow → save as site · NowLink tip) → Labs → Summary
  - ServerNow for Android: Appearance → Startup (start on boot) → Folder · account → Servers · network (incl. UPnP) → Labs → Summary / ClientNow for Android: Appearance → Startup (download folder · notification permission) → Transfers → Network (find ServerNow → save as site) → Labs → Summary
  - Lab items that change system settings still go through their original warning dialogs.
- ServerNow: **Open router ports with UPnP** (off by default; turning it on warns that the PC becomes reachable from the internet) — opens the running SFTP and ClientNow ports (optionally Web/WebDAV) on the router. FTP is never opened. 1-hour lease renewed every 20 minutes; closed when turned off, on exit and on uninstall (recorded in data\upnp.json so it can be cleaned up after a crash). Turning it on turns off 'Local network only' (Settings › Security, CLI `upnp status|scan|on|off|ports`, fake-router checks in `selftest`)
- ServerNow for Android: **UPnP** (off by default, warning, password required) — opens the Web/WebDAV port on the router (unencrypted, as the warning says); closed when the server stops or the option is turned off, and the router drops it within 1 hour if the app is uninstalled. 'Check router' only checks UPnP support without opening anything
- Android: choose the display **language** (Auto · 한국어 · English); app versions now match the PC release (1.5.0)

## 1.4.1 (2026-12-18) — ClientNow — 업데이트 확인 · Update check
- 업데이트 확인이 사이트의 releases.json 을 먼저 읽어 GitHub 요청 한도(403)에 덜 걸립니다 (3시간 이내 정보는 그대로 쓰고, 아니면 GitHub 에 물어봄).
---
- Update checks read the site's releases.json first, so they hit GitHub's rate limit (403) less often (data under 3 hours old is used as is, otherwise GitHub is asked).

## 1.4.1 (2026-12-18) — ServerNow — 업데이트 확인 · Update check
- 업데이트 확인이 사이트의 releases.json 을 먼저 읽어 GitHub 요청 한도(403)에 덜 걸립니다 (3시간 이내 정보는 그대로 쓰고, 아니면 GitHub 에 물어봄).
---
- Update checks read the site's releases.json first, so they hit GitHub's rate limit (403) less often (data under 3 hours old is used as is, otherwise GitHub is asked).

## 1.4.0 — 2026-12-18
실험실 2차 — 시스템 설정을 건드려 이득을 보는 실험 기능 (모두 기본 꺼짐, ⚠ 표시는 켤 때 무엇을 바꾸는지 · 문제 · 되돌리는 법을 보여 주는 경고 창, 바꾸기 전 값을 백업해 끄면 정확히 복원, '실험실 › 모두 되돌리기' 버튼)
- ServerNow: 🧪 **접속 중에는 잠자기 막기** — 기기가 접속해 있는 동안 PC 가 절전에 들지 않음 (Windows 설정은 바꾸지 않음, 끊기거나 끝내면 풀림)
- ServerNow: 🧪 **접속 알림** — 누가 로그인하면 알림 영역 풍선 알림 (같은 사용자 · 주소는 10분에 한 번)
- ServerNow: 🧪 ⚠ **네트워크 절전 끄기** — 연결된 어댑터의 '컴퓨터가 이 장치를 끌 수 있음'(WMI MSPower_DeviceEnable) 끔 + 전원 계획 Wi-Fi 절전 모드를 최대 성능으로 (AC · DC)
- ServerNow: 🧪 ⚠ **멀티미디어 네트워크 제한 풀기** — HKLM …\Multimedia\SystemProfile NetworkThrottlingIndex = 0xFFFFFFFF (다시 시작 후 적용)
- ServerNow: 실험실 › **모두 되돌리기** (CLI `lab revert-all`), 제거할 때도 실험실이 바꾼 값을 자동으로 원래대로. `selftest` 에 백업 · 복원 시험 추가
- ClientNow: **실험실** 새로 — 🧪 전송 중 잠자기 막기 · 🧪 전송이 끝나면 알림(작업 표시줄 깜빡임 · 소리) · 🧪 ⚠ SMB 대역폭 제한 끄기(EnableBandwidthThrottling, 관리자 권한은 그때만 요청), 모두 되돌리기 · CLI `lab` · 제거 때 복원
- ServerNow for Android 1.1.0: **실험실** — 🧪 접속 알림 · 🧪 ⚠ 배터리 최적화 예외(시스템 창에서 허용, 끄면 되돌릴 화면을 엶) · 🧪 ⚠ 충전 중 화면 켜 두기(Settings.Global stay_on_while_plugged_in, WRITE_SECURE_SETTINGS 는 adb 로 주는 명령 안내 · 원래 값 복원), 모두 되돌리기
- ClientNow for Android 1.1.0: **실험실** — 🧪 전송 중 Wi-Fi 고성능 유지(Wi-Fi · CPU 잠금) · 🧪 전송이 끝나면 알림 · 🧪 ⚠ 배터리 최적화 예외, 모두 되돌리기

---
Labs round 2 — experimental features that tweak system settings for a real benefit (all off by default; ⚠ items show a warning with what changes, possible problems and how to undo, back up the previous values and restore them exactly when turned off; new 'Labs › Revert all' button)
- ServerNow: 🧪 **Keep the PC awake while clients are connected** (no Windows settings changed)
- ServerNow: 🧪 **Sign-in notifications** — balloon notification when someone signs in
- ServerNow: 🧪 ⚠ **Turn off network power saving** — 'Allow the computer to turn off this device' off on connected adapters + power plan Wi-Fi power saving to Maximum Performance (AC/DC)
- ServerNow: 🧪 ⚠ **Lift the multimedia network throttle** — NetworkThrottlingIndex = 0xFFFFFFFF (after a restart)
- ServerNow: Labs › **Revert all** (CLI `lab revert-all`); uninstalling also restores values Labs changed; backup/restore checks in `selftest`
- ClientNow: new **Labs** — 🧪 keep the PC awake during transfers · 🧪 notify when transfers finish · 🧪 ⚠ turn off SMB bandwidth throttling (asks for admin rights only then), Revert all, CLI `lab`, restored on uninstall
- ServerNow for Android 1.1.0: **Labs** — 🧪 sign-in alerts · 🧪 ⚠ battery optimization exemption · 🧪 ⚠ stay awake while charging (Settings.Global stay_on_while_plugged_in, adb command shown for WRITE_SECURE_SETTINGS, original value restored), Revert all
- ClientNow for Android 1.1.0: **Labs** — 🧪 keep Wi-Fi at full speed during transfers · 🧪 notify when transfers finish · 🧪 ⚠ battery optimization exemption, Revert all

## 1.3.0 — 2026-12-18
- ServerNow: **휴지통으로 지우기** (기본 켜짐) — SFTP · FTP · WebDAV · ClientNow · 웹에서 지운 파일 · 폴더가 Windows 휴지통으로 가서 되살릴 수 있음 (설정 › 보안, CLI `set recycle on|off`)
- ServerNow: **IP 허용 · 차단 목록** — 주소나 범위(CIDR, 예: 10.0.0.0/8)로 접속을 허용하거나 막음. 허용 목록을 적으면 그 주소에서만, 이 PC 자신은 늘 허용 (설정 › 보안, 웹 관리, CLI `set allow-ips` · `set deny-ips`)
- ServerNow: **사용자 사용 기한** — 날짜가 지나면 그 사용자는 로그인 못 함 (사용자 › 편집, 웹 관리, CLI `user expire <이름> <날짜|never>`, `user add --expires`)
- ServerNow: **웹 공유 링크** — 웹에서 파일 · 폴더를 고르고 '링크' → 로그인 없이 받는 주소 (폴더는 ZIP). 기한(1 · 7 · 30일 · 없음) · 한 번만 받기, '내 링크' 에서 끊기. 토큰은 해시로만 저장, 모르는 링크는 로그인 실패처럼 셈 (설정 › 공유 링크, CLI `links`)
- ServerNow: **실험실** (설정 맨 아래, 모두 기본 꺼짐 · CLI `lab list|on|off`) — 🧪 미끼 사용자 이름(root · admin 등으로 시도하면 1시간 차단), 🧪 큰 네트워크 버퍼(4 MB), 🧪 올린 파일 SHA-256 기록, 🧪 숨김 파일 감추기
- ClientNow: ServerNow 와 버전 맞춤 (바뀐 기능 없음)

---
- ServerNow: **Delete to Recycle Bin** (on by default) — files and folders deleted over SFTP, FTP, WebDAV, ClientNow or the web go to the Windows Recycle Bin and can be restored
- ServerNow: **IP allow/block lists** — allow or block addresses or CIDR ranges; with an allow list only those addresses (plus this PC) can connect
- ServerNow: **User expiry dates** — a user can no longer sign in after the date
- ServerNow: **Web share links** — pick a file or folder on the web and press 'Link' to get a sign-in-free download address (folders as ZIP), with expiry (1/7/30 days or none) and single-download option; tokens are stored only as hashes
- ServerNow: **Labs** (bottom of Settings, all off by default) — 🧪 decoy user names (1-hour block), 🧪 large 4 MB network buffers, 🧪 SHA-256 log of uploads, 🧪 hide hidden files
- ClientNow: version aligned with ServerNow (no changes)

## 1.2.5 — 2026-12-17
- ClientNow: 네트워크에서 찾은 ServerNow for Android(폰)에 FTP 로 붙을 때 FTPS 대신 일반 FTP 를 씀 (폰은 TLS 없음)
- ClientNow: '사이트로 저장'이 켜진 프로토콜 중 가장 좋은 것을 고름 (ClientNow 연결 → SFTP → WebDAV → FTP). 폰 서버를 SFTP 22 로 저장하던 문제
- ServerNow: 찾기 응답에 FTP TLS 지원 여부(ftpTls) 추가
- Android: ServerNow · ClientNow for Android 1.0.0 (APK)

## 1.2.4 — 2026-12-16
- 고침: 창을 열거나 페이지를 바꿀 때 잠깐 검은 화면 · 반쯤 그린 회색 칸으로 깨져 보이던 문제 (다 그린 뒤 한 번에 보이도록)

## 1.2.3 — 2026-12-15
- 고침: 숫자 칸에 직접 입력한 값이 Enter 없이 바로 다른 버튼을 누르면 적용되지 않던 문제 (입력하는 대로 바로 반영) (ServerNow · ClientNow)

## 1.2.2 — 2026-12-11
- 설정 › 정보에 버그 리포트 버튼: 개인정보(사용자 이름 · 경로 · 이메일 · 토큰)를 가린 로그 ZIP 을 만들고, 기기 · 조건 · 오류 · 시각 · 원인 요약이 채워진 메일 창을 엽니다 (요약 복사도 가능)
- 이메일 · X · 후원 버튼 추가 (후원은 웹사이트의 후원 안내로 연결)
- 버그 리포트에 Windows '이 장치로 듣기'가 켜진 마이크 감지 포함 (방송 · 녹화에서 목소리가 울리는 원인)

## 1.2.1 — 2026-12-09
- ServerNow 웹: 오류 문구를 브라우저 언어(한국어 · 영어)로 보여 줌 (예: 'Already exists' → '이미 있습니다', 틀린 로그인 · 잠김 안내)
- ServerNow 웹: 선택 상자를 앱 색에 맞추고 크기를 키움

## 1.2.0 — 2026-12-09
- ServerNow: **웹 (브라우저)** — 다른 기기의 브라우저에서 접속. 사용자는 탐색기처럼 파일 보기 · 올리기(끌어 놓기) · 받기 · 여러 개를 ZIP 으로 받기 · 미리 보기(사진 · 영상 · 음악 · 글) · 이름 바꾸기 · 지우기. 관리자 비밀번호로 들어가면 서버 켜기/끄기 · 사용자와 폴더 · 접속 끊기 · 활동 · 포트 · 보안 · 트래픽 제한까지 웹에서 모두 관리. HTTPS 선택, 다크 · 라이트 · 자동 (CLI: servernow set web on, set admin-password …)
- ServerNow: **트래픽 · 리소스 제한** — 제한 없음 · 균형 · 절약 · 직접 설정. 내려받기 · 올리기 속도(전체 · 연결 하나당 · 사용자 한 명당), 동시 연결 수(전체 · 사용자당), CPU 우선순위, 효율 모드. 사용자마다 따로 정할 수도 있음
- 설치 프로그램: 다른 폴더에 모든 사용자용으로 설치한 뒤 제거하면 빈 폴더가 남던 문제 고침

## 1.1.0 — 2026-12-09
- ServerNow: 로그온할 때 자동 실행을 조용히(서비스처럼, UAC 창 없음) / UAC 창으로 확인 중에서 고름 (CLI: servernow autostart quiet|uac|off)
- ServerNow: 설정 › 'ClientNow 연결 (NowLink)' — 이 PC 의 ClientNow 에 버튼 한 번으로 연결, 파일로 저장, 끊기
- ClientNow: 여러 서버에 동시에 연결 (탭), 두 창(커맨더) / 한 창(탐색기) 보기
- ClientNow: 사이트 › '가져오기…' · '이 PC 의 ServerNow 연결', 다른 프로그램이 바꾼 사이트 목록 다시 읽기

## 1.0.0 — 2026-12-09
처음 공개 (ServerNow · ClientNow).

### ServerNow
- SFTP(v3 + posix-rename · statvfs · fsync · limits · expand-path) · SCP(옛 -t/-f 방식) · FTP/FTPS · WebDAV · ClientNow 서버
- SSH: mlkem768x25519-sha256 · curve25519 · DH group16/14, strict-kex, AES-CTR, HMAC-SHA2-256/512, rsa-sha2-512/256 호스트 키
- SFTP 공개 키 로그인 (Ed25519 · ECDSA · RSA-SHA2, 사용자마다 authorized_keys), `user key <이름> list|add|del`
- 사용자 · 보이는 폴더 · 권한, 접속 중인 기기, 활동 기록, 무차별 대입 차단, LAN 만 허용
- Windows 공유(SMB) 만들기 · 끝내기, 공용 네트워크 알림
- 알림 영역 · 로그온 자동 실행 · 방화벽 규칙, 네트워크에서 찾기
- NowLink: LauncherNow '앱 연결' 로 이 PC 의 ClientNow 와 비밀번호 없이 짝짓기 (127.0.0.1 에서만)
- CLI: serve · status · user · mount · set · smb · autostart(on · off · status) · nowlink · fingerprint · log · selftest

### ClientNow
- 두 창 파일 관리 · 끌어다 놓기 · 전송 대기열 (동시 전송 · 이어받기 · 다시 연결)
- SFTP · FTP · FTPS · WebDAV · SMB · ClientNow 고속 연결(큰 파일 병렬 조각 전송)
- 서버 키 · 인증서 기억 · 바뀌면 경고, 사이트 저장, 네트워크에서 찾기
- SFTP 공개 키 로그인: ssh-agent · ~/.ssh 기본 키 · 키 파일(OpenSSH · PEM · PKCS#8), 서명 전에 서버에 먼저 물어봄. CLI `--key FILE`
- CLI: ls · get · put · rm · mkdir · mv · sites(add · del · import · has-local) · discover · trust

## English
1.0.0 — first release of ServerNow (SFTP/SCP/FTP/FTPS/WebDAV/SMB/ClientNow file server) and ClientNow (dual-pane transfer client with a fast parallel link to ServerNow).
