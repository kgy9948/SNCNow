# 변경 내역

## 1.3.2 (2026-12-27) — 설정과 파일을 잃지 않게 · No more lost settings or files
**업데이트한 뒤 SyncPier 를 한 번 열어 주세요.** 1.3.1 까지는 서버의 사용자 목록이 지워질 수 있었습니다. 지워진 것으로 보이면 전에 접속하던 이름을 알려 드립니다. 비밀번호는 되살릴 수 없어 그 사용자는 다시 만들어야 합니다. 사용자가 그대로 보이면 하실 일이 없습니다.
- **사용자 목록이 지워지던 문제를 고쳤습니다 (PC).** 다른 기기가 로그인하는 순간과 겹치면 서버가 설정을 못 읽고 기본값으로 다시 켜졌고, 드물게 사용자와 포트 설정이 지워졌습니다
- **설정의 예비를 둡니다 (PC · 리눅스).** 설정 파일이 깨지거나 없어지면 예비로 되살리고 알려 줍니다. 예비도 없으면 서버를 켜지 않고, 깨진 파일을 덮어쓰지도 않습니다 (`syncpier server start-over` 로 새로 시작)
- **덮어쓰는 올리기가 끊겨도 앞의 파일이 남습니다** (NOW · SFTP · SCP · FTP · WebDAV · 웹). 다 받으면 바뀌고, 끊긴 채 3분이 지나면 앞의 파일이 '이름 (2)' 로 보입니다 (리눅스는 휴지통). 그동안 디스크에 두 파일의 자리가 함께 필요합니다
- **받다가 끊겨도 있던 파일이 그대로 있습니다** (PC · 리눅스 · Android)
- 끊긴 올리기를 이을 때 가운데가 잘못될 수 있던 것과, 끊긴 파일이 다 올라간 것처럼 보이던 것을 고쳤습니다
- WebDAV 로 자기 자신 · 자기를 품은 폴더 · 자기 안으로 옮기거나 복사할 때 원본이 지워지던 것을 고쳤습니다. 옮기기가 실패하면 덮일 뻔한 것도 돌아옵니다
- SFTP · FTP 로 폴더를 가리키는 링크를 지우면 그 폴더 안까지 지우던 것을 고쳤습니다. 이제 링크만 지웁니다
- 이름의 대소문자만 다른 두 파일을 함께 받을 때 하나가 사라지던 것을 고쳤습니다
- **Android 1.3.2**: 위의 전송 문제를 폰에서도 고쳤습니다. '새 이름으로' 를 고른 전송이 끊긴 뒤 다시 시도하면 있던 파일 뒤에 이어 붙어 그 파일이 깨지던 것도 고쳤습니다

---
**Please open SyncPier once after updating.** Up to 1.3.1 the server's user list could be erased. If that seems to have happened, SyncPier shows the names that used to sign in. Passwords cannot be recovered, so those users have to be created again. If your users are still there, there is nothing to do.
- **The user list is no longer erased (PC).** When another device signed in at the wrong moment, the server could not read its settings and restarted with defaults. In rare cases the users and ports were lost
- **A spare copy of the settings is kept (PC, Linux).** A damaged or missing settings file is restored from it, and you are told. Without a spare, the server does not start and the damaged file is not overwritten (`syncpier server start-over` begins again)
- **If an upload that overwrites a file is cut off, the previous file stays** (NOW, SFTP, SCP, FTP, WebDAV, web). It is replaced once the upload is complete. Three minutes after a cut, the previous file appears as 'name (2)' (on Linux, in the trash). Until then the disk needs room for both
- **An interrupted download leaves your existing file as it was** (PC, Linux, Android)
- Resuming a cut upload could leave wrong data in the middle, and a cut upload could look complete. Both fixed
- WebDAV: moving or copying something onto itself, onto the folder that contains it or into itself no longer deletes the original. If a move fails, whatever it would have replaced comes back
- SFTP and FTP: deleting a link to a folder no longer empties that folder. Only the link is deleted
- Downloading two files whose names differ only in upper and lower case no longer loses one of them
- **Android 1.3.2**: the transfer problems above are fixed on the phone too. Retrying a cut transfer after choosing 'New name' no longer appends to, and damages, the existing file

## 1.3.1 — 리눅스 시험판 (2026-12-26) · Linux test version
- **SyncPier 가 리눅스에서도 됩니다** (x64 · arm64, AppImage · deb · rpm · pacman · tar.gz). 서버와 파일 전송이 한 창에 있고, Windows 판과 서로 접속합니다
- 창 없이 켜 두기(systemd 사용자 서비스), 방화벽 · 낮은 포트를 여는 명령 보기, 열쇠고리에 비밀번호 열쇠 두기, 공유 폴더 밖을 가리키는 링크 막기, 권한(SFTP · SCP) 주고받기
- 받다가 끊겨도 있던 파일이 그대로 있고, 다른 기기가 덮어쓰다 끊기면 앞의 파일을 휴지통에 남깁니다
- **아직 없는 것**: Windows 공유(SMB) · 한눈에 페이지 · 한 창 보기 · 서버 여러 개를 탭으로 · 창 밖이나 두 목록 사이로 끌기 · 받을 폴더 골라 받기 · 숨긴 파일 보기 · 경로 복사 · 사이트 복제와 가져오기 · 사이트마다 동시 전송 수와 처음 열 폴더 · 같은 이름일 때의 기본 동작 · 남은 시간 · 오류 복사 · 속도 묶음과 사용자별 제한 · 우선순위 · 옛 ServerNow · ClientNow 설정 가져오기 · 켜기 전 기다리기 · 관리자 권한으로 켜기 · 시스템 실험 기능 3개 · FireGuard 에 포트 알리기. 사용 기한 · 허용과 차단 주소 · 웹 관리자 비밀번호 · 공유 링크 · 공유기 포트 · FTP 데이터 포트 · NowLink · 여러 SSH 키는 명령줄로만 됩니다. 폰 앱과는 이 판에서 시험하지 않았습니다

---
- **SyncPier now runs on Linux** (x64 and arm64; AppImage, deb, rpm, pacman, tar.gz). Server and file transfer share one window, and it connects to and from the Windows version
- Keeps running without a window (systemd user service), shows the commands that open a firewall or low ports, keeps the password key in the keyring, refuses links that lead outside a shared folder, and carries permissions over SFTP and SCP
- An interrupted download leaves your existing file as it was. If another device is cut off while overwriting a file here, the previous file goes to the trash
- **Not there yet**: Windows shares (SMB), the overview page, the one-pane view, several servers in tabs, dragging out of the window or between the lists, download to a chosen folder, hidden files, copying paths, duplicating and importing sites, per-site parallel transfers and start folder, a default action for existing files, remaining time, copying errors, speed presets and per-user limits, priority, importing ServerNow and ClientNow settings, start delay, starting as administrator, the three system experiments, and announcing ports to FireGuard. User expiry, allowed and blocked addresses, the web admin password, share links, router ports, the FTP data ports, NowLink and several SSH keys work only on the command line. Not tested with the phone app in this version

## 1.3.1 (2026-12-25) — 창 크기와 업데이트 고침 · Window size and update fixes
- PC 에서 창을 최대화 · 최소화했다가 되돌릴 때마다 길어져 전송 줄이 화면 밖으로 나가던 문제를 고쳤습니다
- 앱 안에서 업데이트하면 지금 쓰는 SyncPier 가 그 자리에서 바뀝니다. 모든 사용자용으로 폴더를 직접 골라 설치했을 때 사용자 폴더에 하나 더 깔리고 쓰던 것은 옛 버전으로 남던 문제를 고쳤습니다 (PC)
- **Android 1.3.1**: 앱을 켜면 Google 의 'Android 개발자 확인' 제도를 알려 주는 안내가 나옵니다. 이번만 닫기 · 다음 업데이트까지 닫기 · 평생 보지 않기 중에서 고르고, 설정에서 다시 볼 수 있습니다

---
- On the PC, the window no longer grows each time it is restored from maximised or minimised, which pushed the transfer row off the screen
- Updating from inside the app now replaces the SyncPier you use. If it was installed for all users in a folder of your choice, a second copy went into your user folder and the one in use stayed old (PC)
- **Android 1.3.1**: A notice about Google's Android developer verification appears when the app opens. Close it once, until the next update or for good; Settings can bring it back

## 1.3.0 (2026-12-25) — 새 이름 SyncPier · New name: SyncPier
- **SNCNow 의 이름이 SyncPier 로 바뀌었습니다.** 설정과 기록은 그대로 이어집니다. 옛 명령 `sncnow` 도 계속 쓸 수 있습니다
- 아이콘 · 시작 애니메이션 · 강조 색을 새로 만들었습니다
- **업데이트한 뒤 다시 켜기** (설정 › 업데이트): 업데이트가 끝나면 쓰던 상태로 다시 켤지 고릅니다 (PC · Android)
- **열어 둔 포트 알리기**: 어떤 서버가 어떤 포트를 쓰는지 같은 PC 의 다른 앱(FireGuard)이 이름과 함께 보여 줄 수 있습니다
- 관리자 확인 창을 보고 켜기 · 로그인하기 전에 켜기는 아직 여러 PC 에서 확인하지 못해 고르는 창에 (시험 중)이라고 적었습니다
- 접속하던 기기 · 저장한 사이트 · 인증서는 그대로 쓰입니다. 방화벽을 허용해 두었다면 새 이름으로 한 번 더 물을 수 있습니다

---
- **SNCNow is now SyncPier.** Your settings and history carry over, and the old `sncnow` command keeps working
- New icon, start animation and accent colour
- **Reopen after an update** (Settings › Updates): choose whether the app comes back the way it was (PC and Android)
- **Announces its open ports**: another app on the same PC (FireGuard) can show which server uses which port
- Starting with the administrator prompt and starting before sign-in have not been tried on many PCs yet, so those choices are marked (testing)
- Paired devices, saved sites and certificates keep working. If you had allowed the app in the firewall, it may ask once more under the new name

## 1.2.0 (2026-12-24)
- **컴퓨터가 켜지면 바로** (설정 › 서버 맨 위 › Windows 와 함께 시작): 아무도 로그인하지 않아도 서버가 뒤에서 돕니다. 내 계정의 보통 권한으로 돌고, 암호를 저장하지 않습니다
- **로그인하면 이어서 붙습니다**: 창은 서버를 또 켜지 않고 이미 도는 서버에 붙어 접속 · 활동을 그대로 보여 줍니다. 접속한 기기는 끊기지 않습니다. 뒤쪽 서버가 멈추면 창이 이어받습니다
- **로그인하면 켜기**: 확인 창 없이 조용히(보통 권한) 또는 켤 때마다 관리자 확인 창. 0 – 300초 기다렸다가 켤 수 있습니다
- **더 안전하게**: 네트워크에서 접속을 받는 서버라서, 예전의 '조용히 실행'(관리자 권한)은 없앴습니다. 쓰고 있었다면 보통 권한으로 조용히 켜는 것으로 묻지 않고 바뀝니다. 관리자만 볼 수 있는 폴더를 공유했다면 '켤 때마다 관리자 확인 창' 을 고르세요
- 로그인 전에 켜지는 파일은 다른 프로그램이 바꿀 수 없는 곳에 있어야만 등록됩니다. 아니면 Program Files 아래 관리자만 쓸 수 있는 폴더에 복사본을 둡니다 (방화벽 허용도 함께 맞춥니다)
- 업데이트로 받은 파일이 릴리스에 적힌 SHA-256 과 다르면 지우고 설치하지 않습니다
- 명령줄 `sncnow server autostart status | off | normal | admin-uac | boot` (`--delay`, `--window`, `--protected-copy`, `--json`). 예전의 quiet · uac 도 됩니다
- 네트워크 드라이브의 폴더는 로그인한 뒤에만 열립니다. Android 앱은 바뀌지 않았습니다

---
- **As soon as the computer starts** (Settings › Server › Start with Windows): the server runs in the background even if nobody signs in, with the normal rights of your account and without storing your password
- **The window attaches when you sign in**: it does not start a second server but shows the connections and activity of the running one. Connected devices are not cut off. If the background server stops, the window takes over
- **When you sign in**: silently with normal rights, or after the administrator prompt every time, optionally after 0 – 300 seconds
- **Safer**: because this server takes connections from the network, the old "Run quietly" with administrator rights is gone. If you used it, it changes to a silent start with normal rights without asking. If you share folders only administrators can open, choose the prompt instead
- What starts before sign-in is only registered if other programs cannot change it. Otherwise a copy is kept in an administrator-only folder under Program Files (the firewall rule covers it too)
- A downloaded update that does not match the SHA-256 of the release is deleted, not installed
- Command line: `sncnow server autostart status | off | normal | admin-uac | boot` (`--delay`, `--window`, `--protected-copy`, `--json`). The old quiet and uac still work
- Folders on network drives only open after you sign in. The Android app is unchanged

## 1.1.0 (2026-12-24)
- **처음 켤 때 무엇으로 쓸지 고릅니다** (PC · Android): 클라이언트로 쓰기 · 서버로 쓰기 · 둘 다. 이어지는 단계도 고른 쪽 것만 나옵니다. 고르지 않고 건너뛰면 둘 다 쓰고, 서버는 켜지지 않습니다
- **설정 맨 위에 스위치 두 개**: '서버 기능' 과 '클라이언트 기능' 을 언제든 끄고 켭니다. 하나만 쓰면 메뉴도 그쪽 화면만 남고 바로 그 화면으로 열립니다. 둘 중 하나는 켜 두어야 합니다
- **서버 기능을 끄면 정말로 멈춥니다**: 접속한 기기가 있으면 먼저 묻고, 서버 · 찾기 응답 · 공유기에 연 포트를 닫습니다. PC 는 로그온 자동 실행과 방화벽 허용(이 앱이 만든 것만)도 치우며 그때만 관리자 확인을 받습니다. Android 는 서비스와 부팅 시작이 꺼집니다. 끄는 도중 앱이 꺼져도 서버가 되살아나지 않습니다
- **클라이언트 기능을 끄면**: 전송 중일 때는 끝난 뒤에 끌지, 바로 멈출지 고릅니다
- **설정은 지워지지 않습니다**: 다시 켜면 사용자 · 폴더 · 포트 · 사이트 · 자동 실행이 전에 쓰던 그대로 돌아옵니다
- **CLI**: `sncnow role [client | server | both] [--json]`. 꺼 둔 쪽의 명령은 이유와 켜는 방법을 알려 줍니다. `server serve` 와 로그온 자동 실행도 이 설정을 따릅니다
- **1.0.0 을 쓰고 있었다면** 묻지 않고 둘 다 켜진 그대로입니다. ServerNow 나 ClientNow 의 설정을 처음 가져오는 PC 는 쓰던 앱에 맞춥니다
- 'Windows 공유' 로 내준 폴더는 Windows 가 맡고 있어, 서버 기능을 꺼도 그대로 공유됩니다

---
- **Choose what you use it for on the first start** (PC and Android): as client, as server, or both. The next steps only cover your choice. Skipping uses both, without turning the server on
- **Two switches at the top of Settings**: turn "Server features" and "Client features" off or on any time. With only one side on, the menu shows only its pages and the app opens right there. At least one has to stay on
- **Turning the server features off really stops them**: it asks first if devices are connected, then stops the server, discovery replies and router ports. On PC it also removes the start at sign-in and the firewall rule (only those made by this app), asking for administrator rights only then. On Android the service and start on boot are turned off. If the app is killed halfway, the server does not come back
- **Turning the client features off**: if files are being transferred, choose between finishing first and stopping now
- **Settings are never deleted**: turning a side on again brings back users, folders, ports, sites and autostart as they were
- **Command line**: `sncnow role [client | server | both] [--json]`. Commands of a disabled side say why and how to turn it on. `server serve` and the start at sign-in follow this setting too
- **Updating from 1.0.0** asks nothing and keeps both sides on. A PC that imports ServerNow or ClientNow settings for the first time is set to match the app you were using
- Folders shared under "Windows sharing" are handled by Windows and stay shared even with the server features off

## 1.0.0 (2026-12-23) — 첫 버전 · First release
ServerNow 1.7.0 과 ClientNow 1.7.0 을 하나로 합쳤습니다. 두 앱의 기능은 모두 들어 있습니다.

- **한 창, 두 부분**: 왼쪽 메뉴가 '서버' 와 '파일 전송' 으로 나뉘고, 첫 화면 '한눈에' 에서 둘을 함께 봅니다. 둘 중 하나만 써도 됩니다
- **서버 스위치**: 서버 전체를 단추 하나로 켜고 끕니다. 새로 설치하면 꺼져 있습니다. 켜져 있으면 창을 닫아도 알림 영역에서 계속하고, 꺼져 있으면 닫을 때 끝납니다
- **짝짓기 없는 '이 PC'**: 서버가 켜져 있으면 사이트에 저절로 나타나 비밀번호 없이 연결됩니다. 이 PC 안에서만 통합니다
- **설정 가져오기**: ServerNow 의 사용자 · 폴더 · 포트 · 서버 키 · 인증서와 ClientNow 의 사이트 · 저장한 비밀번호 · 기억한 서버를 복사해 옵니다. 옛 앱의 파일은 바꾸지 않습니다
- **ServerNow 와 포트가 겹칠 때**: 다른 포트를 쓸지, ServerNow 를 끄고 이어받을지 물어봅니다
- **관리자 확인은 필요할 때만**: 방화벽 허용 · Windows 공유 · 조용한 자동 실행 · 시스템 설정을 바꿀 때만 UAC 창이 나옵니다
- **설정 한 페이지, 처음 설정 한 번**: 테마 · 언어 · 업데이트 · 실험실이 한 번씩만 나옵니다. 서버를 쓰지 않으면 서버 단계는 묻지 않습니다
- **CLI 하나**: `SNCNow server …` 와 `SNCNow ls · get · put …`. 옛 명령을 그대로 쓸 수 있습니다
- **호환**: 다른 기기의 ServerNow · ClientNow 1.7.0 과 그대로 통합니다
- **Android 앱**도 하나로: 홈 · 서버 · 파일 전송 · 설정. 업데이트도 앱 안에서 확인하고 받아 설치하며, 받은 파일의 서명까지 확인합니다. 휴대폰의 옛 앱 설정은 Android 제한 때문에 가져오지 못합니다
- **고친 것** (ServerNow · ClientNow 1.7.0 에 있던 문제): WebDAV 에서 비밀번호가 틀리거나 권한이 없을 때 이유를 알려 주지 않고 연결이 끊기던 것, Android 에서 FTPS 로 올리면 끝부분에서 실패하던 것, Android 에서 SFTP 비밀번호를 한 번 틀리면 여러 번 틀린 것으로 세어 곧 막히던 것

이전 기록은 [ServerNow 저장소](https://github.com/kgy9948/ServerNow/blob/main/CHANGELOG.md)에 있습니다.

---
ServerNow 1.7.0 and ClientNow 1.7.0 in one app, with every feature of both.

- **One window, two parts**: the menu is split into Server and File transfer, and Overview shows both. Using only one is fine
- **Server switch**: one button turns the whole server on or off. It is off on a new install. While on, closing the window keeps it in the notification area; while off, closing quits
- **"This PC" without pairing**: appears among the sites while the server is on and connects without a password, only on this PC
- **Import**: copies users, folders, ports, server keys and certificates from ServerNow, and sites, saved passwords and remembered servers from ClientNow. The older apps' files are not changed
- **When ServerNow uses the same ports**: you choose between other ports and stopping ServerNow to take over
- **Administrator only when needed**: UAC appears only for the firewall, Windows sharing, quiet autostart and system settings
- **One settings page and one first-run setup**: theme, language, updates and labs appear once. Server steps are skipped if you don't use the server
- **One command line**: `SNCNow server …` and `SNCNow ls · get · put …`. The old commands still work
- **Compatible** with ServerNow and ClientNow 1.7.0 on other devices
- **One Android app** too: Home, Server, File transfer, Settings. Updates are checked, downloaded and installed from inside the app, and the file's signature is verified. Settings from the older phone apps can't be imported because of Android limits
- **Fixed** (problems in ServerNow and ClientNow 1.7.0): WebDAV dropped the connection instead of saying that the password was wrong or access was denied; FTPS uploads from Android failed at the end; one wrong SFTP password on Android counted as several and soon led to a block

Earlier history is in the [ServerNow repository](https://github.com/kgy9948/ServerNow/blob/main/CHANGELOG.md).
