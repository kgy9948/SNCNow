# SyncPier

(옛 이름: SNCNow · formerly SNCNow)

**파일 서버와 파일 전송을 한 앱에서.** ServerNow 와 ClientNow 를 하나로 합쳤습니다 (Windows · Android).

**[🌐 웹사이트](https://kgy9948.github.io/SyncPier/)** · [다운로드 · Download](../../releases/latest) · [변경 내역](CHANGELOG.md) · [Android](android/README.md)

- **서버**: 켜면 다른 기기가 이 PC 의 폴더에 SFTP · SCP · FTP(S) · WebDAV · 웹 · NOW 고속 연결 · Windows 공유(SMB)로 접속합니다
- **파일 전송**: 다른 서버에 SFTP · FTP(S) · WebDAV · SMB · NOW 고속 연결로 접속해 파일을 주고받습니다
- 둘 중 하나만 써도 됩니다. 처음 켤 때 **클라이언트 · 서버 · 둘 다** 중에서 고르고, 고른 쪽의 화면만 보입니다. 서버는 처음에 꺼져 있고, 켜야만 밖에서 보입니다

## 시작하기
1. [설치 파일](../../releases/latest)을 받아 실행합니다 (설치 없이 쓰려면 Portable.zip).
   - 리눅스(시험판) · Linux (test version): `SyncPier-<버전>-linux-<x64|arm64>.AppImage` · `.deb` · `.rpm` · `.pkg.tar.zst` · `.tar.gz` — [linux/README.md](linux/README.md)
2. 무엇으로 쓸지 고릅니다. ServerNow · ClientNow 를 쓰고 있었다면 묻는 대신 설정을 가져와 쓰던 앱에 맞춥니다. 복사만 하고 옛 앱의 파일은 바꾸지 않습니다.
3. 폴더를 내주려면 **서버 켜기** → 사용자와 폴더를 정합니다. 다른 서버에 접속하려면 **새 연결** 또는 **네트워크에서 찾기**.

## 쓸 기능 고르기
설정 맨 위의 **서버 기능** · **클라이언트 기능** 스위치로 언제든 바꿉니다. 둘 중 하나는 켜 두어야 합니다.
- **서버 기능을 끄면**: 서버와 찾기 응답이 멈추고, 공유기에 연 포트 · 로그온 자동 실행 · 방화벽 허용(이 앱이 만든 것만)을 치웁니다. 접속한 기기가 있으면 먼저 묻고, 관리자 확인은 치울 것이 있을 때만 받습니다. 'Windows 공유' 로 내준 폴더는 Windows 가 맡고 있어 그대로 공유됩니다
- **클라이언트 기능을 끄면**: 열린 연결을 끊습니다. 전송 중이면 끝난 뒤에 끌지 멈출지 고릅니다
- 사용자 · 폴더 · 포트 · 사이트는 지워지지 않습니다. 다시 켜면 자동 실행까지 전에 쓰던 그대로 돌아옵니다

## 서버
- 사용자마다 보이는 폴더 · 읽기 전용 / 읽기 · 쓰기 · 사용 기한 · 속도 · 연결 수. SFTP 는 공개 키 로그인도 됩니다
- 직접 구현한 SSH: 양자 내성 키 교환 mlkem768x25519-sha256, curve25519, strict-kex
- 웹: 브라우저로 파일 보기 · 올리기 · 받기, 로그인 없이 받는 공유 링크, 관리자 화면
- 보안: 기본은 같은 네트워크에서만, 10분에 8번 틀리면 15분 차단, IP 허용 · 차단 목록, 지운 파일은 휴지통으로
- 접속 중인 기기 · 활동 기록 · 트래픽 제한 · UPnP(기본 꺼짐) · Windows 와 함께 켜기(로그인하면 조용히 / 관리자 확인 창 / 로그인하기 전에 서버만)

## 파일 전송
- 두 창(내 PC | 서버) 또는 한 창(탐색기처럼), 여러 서버를 탭으로, 끌어다 놓기, 폴더 통째로
- 대기열: 동시 전송 · 취소 · 다시 시도 · 이어받기, 같은 이름이면 묻기 · 덮어쓰기 · 이어서 · 건너뛰기 · 더 새 것만
- 사이트 저장(비밀번호는 Windows 계정으로 암호화), 서버 지문 기억, 바뀌면 경고
- NOW 고속 연결: 64 MB 가 넘는 파일을 연결 여러 개로 나눠 암호화 전송

## 둘이 이어지는 방식
- 서버가 켜져 있으면 사이트에 **이 PC** 가 저절로 나타납니다. 짝짓기도 비밀번호도 없습니다. 이 PC 안(127.0.0.1)에서, 같은 Windows 계정의 SyncPier 만 쓸 수 있습니다
- 다른 PC · 휴대폰의 ServerNow · ClientNow 1.7.0 과 그대로 통합니다 (찾기 UDP 7981, NOW 7980)
- 창을 닫으면: 서버가 켜져 있으면 알림 영역에서 계속, 꺼져 있으면 끝납니다 (설정 › 실행에서 바꿈)
- 창은 보통 권한으로 돌고, 방화벽 · Windows 공유 · 로그인 전 시작 · 시스템 설정을 바꿀 때만 관리자 확인(UAC)을 받습니다

## CLI
설치하면 어느 터미널에서나 `syncpier` 로 씁니다. 옛 명령을 그대로 옮겨 쓸 수 있습니다.

| 옛 명령 | SyncPier |
|---|---|
| `ServerNow <명령>` | `SyncPier server <명령>` 또는 `SyncPier <명령>` (이름이 겹치는 것이 없음) |
| `ClientNow <명령>` | `SyncPier <명령>` |

```
SyncPier server on | off | status                  # 서버 스위치 (창이 켜져 있으면 바로 적용)
SyncPier server serve                              # 창 없이 이 터미널에서 실행 (Ctrl+C 로 끝)
SyncPier server user add family --path D:\Photos --write
SyncPier server mount add family E:\Movies --name Movies
SyncPier server set sftp-port 2222 · set dav on · set lan-only off · set recycle on
SyncPier server smb add Photos D:\Photos --write    # Windows 공유 (관리자)
SyncPier server autostart status | off | normal | admin-uac | boot [--delay 0-300] [--window] [--protected-copy]
SyncPier server firewall status | on | off          # on · off 는 관리자
SyncPier server links · upnp status · fingerprint · log -n 50 · selftest

SyncPier ls sftp://me@nas.local/Photos
SyncPier get now://192.168.0.10 /Work/render.mov --to D:\Down
SyncPier put STUDIO-PC D:\Projects --to /Work --resume
SyncPier ls this-pc                                 # 이 PC 의 서버 ("이 PC" 도 됨)
SyncPier sites add NAS "\\nas\media" · discover · trust list

SyncPier role [client | server | both] [--json]     # 이 PC 에서 쓸 기능 보기 · 고르기
SyncPier import [--server 폴더] [--client 폴더]      # 옛 ServerNow · ClientNow 설정 복사
SyncPier lab list · lab on|off <이름> · lab revert-all
공통: --json  -q  -y
```

비밀번호는 `--password` 또는 환경 변수 `SYNCPIER_PASSWORD` (옛 `SNCNOW_PASSWORD` · `CLIENTNOW_PASSWORD` 도 됨).

**다른 프로그램에서 부를 때 (NowDock 등)** — 옛 두 앱과 같은 말을 `SyncPier` 하나로 부르면 됩니다.

| 명령 | 결과 |
|---|---|
| `SyncPier autostart on` · `off` | 로그인하면 조용히 켜기 · 끄기 (관리자 권한 필요 없음) |
| `SyncPier autostart status` | 종료 코드 0 = 켜짐, 1 = 꺼짐 (`--json` 가능) |
| `SyncPier nowlink pair --json` | 따로 설치한 ClientNow 에 넘길 접속 정보 |
| `SyncPier sites import nowlink.json` | 접속 정보 넣기. 자기 자신의 것이면 이미 '이 PC' 가 있으므로 사이트를 더 만들지 않음 |
| `SyncPier role --json` | `role` (client · server · both) 와 아직 치우거나 되돌리지 못한 것 `pending`. 꺼 둔 쪽의 명령은 종료 코드 1 과 이유 (`--json` 이면 `error` · `message` · `fix`) |
| `SyncPier sites has-local` | 종료 코드 0 = 이 PC 의 서버가 사이트로 있음 |

## 옛 앱과 함께 쓰기
- 가져오는 것: ServerNow 의 사용자 · 폴더 · 포트 · 보안 · 서버 키 · 인증서 · 공유 링크 · 옵션, ClientNow 의 사이트 · 저장한 비밀번호 · 기억한 서버 · 전송 설정
- ServerNow 가 같은 포트로 켜져 있으면, SyncPier 만 다른 포트를 쓸지 ServerNow 를 끄고 이어받을지 물어봅니다. 단추를 누르기 전에는 ServerNow 를 끄지 않습니다
- 제거하면 SyncPier 가 만든 자동 실행 · 방화벽 규칙 · 실험실이 바꾼 Windows 설정을 되돌립니다. 설정과 사이트는 남길지 고를 수 있습니다

## 앱 성격
| 항목 | SyncPier |
|---|---|
| 관리자 권한 | 필요할 때만 (방화벽 · Windows 공유 · 로그인 전 시작 · 시스템 설정) |
| 자동 실행 | O (로그인하면 · 로그인하기 전에, 선택) |
| NowDock 실행 버튼 · 관리 · 업데이트 | O · O · O |
| 앱 자체 자동 업데이트 | O |
| 추가 테마 · 클로드 에디션 | O · X |
| CLI | O |

## 빌드
- PC: .NET SDK 6 이상에서 `dotnet build -c Release` → .NET Framework 4.8 용 `SyncPier.exe` 하나 (런타임 설치 불필요)
- `src/Server` 서버 · `src/Client` 파일 전송 · `src/App` 창과 명령줄 · `src/Shared` SSH 와 NOW 프로토콜 · `src/Kit` Now 앱 공용 코드
- Android: [android/README.md](android/README.md) · 시험: [tests/README.md](tests/README.md)

## English
SyncPier combines ServerNow (file server) and ClientNow (file transfer) in one Windows app and one Android app.

- **Server**: one user list for SFTP/SCP, FTP/FTPS, WebDAV, a web page and the NOW fast link, plus Windows (SMB) share management. It is off until you turn it on, accepts only your own network by default, and keeps serving from the notification area while it is on.
- **File transfer**: two panes or one, tabs, a queue with resume, saved sites, and discovery of SyncPier and ServerNow on your network over SFTP, FTP/FTPS, WebDAV, SMB and NOW.
- While the server is on, **This PC** appears among the sites by itself, with no pairing.
- **Choose what you use**: as client, as server, or both, on the first start and with two switches at the top of Settings. The side you turn off disappears and really stops (server, discovery, router ports, autostart and this app's firewall rule). Settings are kept and come back when you turn it on. Command line: `SyncPier role client | server | both`. Folders shared under Windows sharing stay shared.
- The first launch can copy settings from ServerNow and ClientNow. The older apps' files are never changed.
- It stays compatible with ServerNow and ClientNow 1.7.0 on other devices.
- Command line: `SyncPier server <old ServerNow command>` and `SyncPier <old ClientNow command>`. Run `SyncPier help`.

MIT License · NAMU.LABS · kgy9948@naver.com · [X](https://x.com/daenamu_Labs)
