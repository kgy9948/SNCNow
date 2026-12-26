# SyncPier — 리눅스 (시험판)

서버(NOW · SFTP/SCP · FTP/FTPS · WebDAV · 웹)와 파일 전송을 한 창에서. 주고받는 방식은 Windows 판과 같은 코드(`../src`)이고, 명령줄(`syncpier …`)도 같은 실행 파일에 들어 있습니다. 관리자 권한은 쓰지 않습니다.

| 받는 파일 | 누구에게 |
|---|---|
| `SyncPier-<버전>-linux-x64.AppImage` · `arm64` | 대부분. 실행 권한을 주고 더블 클릭 |
| `.deb` · `.rpm` · `.pkg.tar.zst` | 시스템 꾸러미로 쓰고 싶을 때 |
| `.tar.gz` | 풀어서 바로 (`./syncpier`) 또는 `./install-user.sh` |

glibc 2.27 이상 (musl 은 안 됨), X11 또는 XWayland.

## 알아둘 것
- **포트**: SFTP 2222 · FTP 2121 로 시작합니다 (Windows 판은 22 · 21). 리눅스에서 1024 아래 포트는 관리자만 열 수 있어서, 그런 번호를 고르면 허용하는 명령을 보여 줍니다. SyncPier 는 그 명령을 실행하지 않습니다.
- **방화벽**: ufw · firewalld 가 켜져 있으면 여는 명령을 보여 줍니다 (`syncpier server firewall`). 실행은 직접 하세요. FTP 는 50000–50100, 찾기는 UDP 7981 도 씁니다.
- **창 없이 켜 두기**: 켰을 때만 내 계정의 systemd 서비스(`~/.config/systemd/user/syncpier.service`)를 만들고, 끄면 지웁니다. systemd 가 없으면 로그인할 때 창을 숨긴 채 켭니다. 로그인하기 전에도 돌게 하려면 `loginctl enable-linger <내 이름>` 을 직접 실행하세요. 알림 영역이 없는 데스크톱에서는 창을 닫으면 서버도 꺼집니다 (먼저 물어봅니다).
- **비밀번호**: 저장한 사이트의 비밀번호는 암호화하고, 푸는 열쇠는 데스크톱의 열쇠고리에 둡니다. 쓸 수 있는 열쇠고리가 없으면 나만 읽을 수 있는 파일(0600)에 두고 알려 줍니다. 서버의 키 · 인증서는 로그인하지 않아도 읽어야 해서 언제나 그런 파일에 있습니다 (sshd 와 같음).
- **링크**: 공유 폴더 밖을 가리키는 링크는 보이지도 열리지도 않습니다 (서버 › 보안에서 바꿀 수 있음). 링크를 지우면 링크만 지웁니다. 폴더를 통째로 받을 때 폴더 링크는 따라가지 않습니다.
- **권한**: SFTP · SCP 는 rwx 권한을 주고받습니다. 소유자 · setuid · 확장 속성은 옮기지 않습니다. NOW · FTP · WebDAV · 웹은 권한을 옮기지 않습니다.
- **덮어쓰기**: 받을 때는 다 받은 뒤에 바꿔 넣고, 다른 기기가 올리다 끊기면 앞의 파일을 휴지통에 남깁니다. 지운 파일은 휴지통으로 갑니다. 휴지통을 쓸 수 없는 디스크에서는 바로 지우고 활동에 적습니다.
- **이름**: 대소문자만 다른 두 파일을 그런 구별이 없는 디스크(USB 등)로 받으면 (2) 를 붙입니다. 이름에 `\` 가 든 파일은 다른 기기에서 다룰 수 없어 보이지 않습니다.

## Windows 판에 있고 아직 없는 것
- Windows 공유(SMB): 연결 · 폴더 공유 · 끝내기. 파일 관리자에서 `smb://` 로 연결한 폴더는 '이 컴퓨터' 쪽에서 쓸 수 있습니다
- '한눈에' 페이지, 한 창(탐색기) 보기, 서버 여러 개를 탭으로 함께 열기
- 창에서 다른 앱으로 끌어다 놓기, 두 목록 사이 끌기 (파일 관리자에서 창으로 끌어 올리기는 됨), '받을 폴더를 골라 받기'
- 숨긴 파일 보기, 경로 복사, 사이트 복제 · 가져오기, 사이트마다 동시 전송 수 · 처음 열 내 폴더, 같은 이름일 때의 기본 동작, 남은 시간 표시, 오류 복사
- 창에서는 안 되고 명령줄로 되는 것: 사용 기한(`server user expire`), 허용 · 차단 주소(`server set allow-ips · deny-ips`), 웹 관리자 비밀번호(`server set admin-password`), 공유 링크 관리(`server links`), 공유기 포트(`server upnp`), FTP 데이터 포트(`server set pasv-min · pasv-max`), NowLink(`server nowlink`), SSH 키를 여러 개 다루기(`server user key`)
- 속도 제한의 묶음(균형 · 절약), 사용자 · 연결마다 다른 제한, 우선순위 · 효율 모드 (사용자별 제한은 웹 관리 화면에서)
- 옛 ServerNow · ClientNow 설정 가져오기 (SNCNow 이름의 설정은 이어받음)
- 켤 때까지 기다리는 시간, 관리자 권한으로 켜기, 시스템을 바꾸는 실험 기능 3개(네트워크 절전 · 멀티미디어 제한 · SMB 제한), 다른 앱(FireGuard)에 포트 알리기
- 폰 앱과는 이 판에서 따로 시험하지 않았습니다 (같은 방식을 씁니다)

설정: `~/.config/SyncPier` (나만 읽을 수 있음) · 기록 `~/.local/state/SyncPier`.

만들기: `bash NowKit/Linux/build.sh SNCNow` 또는 `dotnet publish linux/SyncPier.Linux.csproj -c Release -r linux-x64`. 시험: `python3 tests/linux/run.py <syncpier>`.

---
**English (test version).** A file server (NOW, SFTP/SCP, FTP/FTPS, WebDAV, web) and file transfer in one window. It uses the same transfer code as the Windows version, and the `syncpier` command line is in the same program. No root needed. Needs glibc 2.27+, X11 or XWayland.

- **Ports**: SFTP starts at 2222 and FTP at 2121, because only root can open ports below 1024. If you choose a lower one, or if ufw or firewalld is on, SyncPier shows the command that allows it. It never runs that command.
- **Keep running without the window** creates a systemd service of your account only when you turn it on, and removes it when you turn it off. Without systemd it starts at login. To run it before you log in: `loginctl enable-linger <you>`.
- **Saved passwords** are encrypted, with the key in the desktop keyring. Without a usable keyring the key is in a file only you can read (0600), and SyncPier says so. The server's own keys are always in such a file, like sshd.
- **Links** that lead outside a shared folder are hidden and refused unless you allow them. Deleting a link deletes only the link.
- **Permissions** (rwx) travel over SFTP and SCP only. Owners, setuid and extended attributes are not transferred.
- **Overwriting**: a download replaces the old file only when it is complete. If an upload to this computer is cut off, the previous file goes to the trash. Deleted files go to the trash.

**Not there yet, compared with Windows**: Windows shares (SMB); the overview page, the one-pane view and several servers in tabs; dragging out of the window or between the lists, and 'download to…'; showing hidden files, copying paths, duplicating and importing sites, per-site parallel transfers and local start folder, a default action for existing files, remaining time, copying errors; speed presets, per-user and per-connection limits and priority; importing ServerNow and ClientNow settings; start delay, starting as administrator, the three system experiments, and announcing ports to FireGuard. Only on the command line: user expiry, allowed and blocked addresses, the web admin password, share links, router ports (UPnP), the FTP data port range, NowLink, and handling several SSH keys. Not tested with the phone app in this version.
