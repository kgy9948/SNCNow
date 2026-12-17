# ServerNow for Android

**이 폰의 폴더를 같은 네트워크의 PC · 기기에 내주는 파일 서버 — WebDAV(HTTP) · 웹 브라우저 · FTP.**
PC 용 [ServerNow](https://kgy9948.github.io/ServerNow/) 의 모바일 버전입니다. NAMU.LABS · MIT.

## 기능
- **공유 폴더**: 내장 저장소 · Download · DCIM 등에서 고름 (앱 안 폴더 탐색기). Android 11+ 는 '모든 파일 접근' 권한이 필요하며, 허용하지 않으면 앱 폴더(`Android/data/com.namulabs.servernow/files`)만 내줍니다. 공유 폴더 밖으로는 `..` · 바로가기(심볼릭 링크)로도 못 나갑니다.
- **WebDAV (HTTP, 기본 8080)**: PROPFIND(Depth 0/1) · GET(Range 이어받기) · HEAD · PUT(스트리밍) · DELETE · MKCOL · MOVE · COPY · PROPPATCH · LOCK/UNLOCK(흉내) · OPTIONS(`DAV: 1, 2`). Basic + Digest 로그인 — Windows 탐색기 '네트워크 위치 추가', rclone, 휴대폰 파일 앱에서 드라이브처럼.
- **웹 페이지 (같은 포트)**: 브라우저로 열면 파일 목록 · 폴더 이동 · 받기 · 여러 파일 올리기(끌어다 놓기) · 새 폴더 · 이름 바꾸기 · 지우기 · 폴더를 ZIP 으로 받기(스트리밍). 라이트 / 다크는 기기 설정, 한국어 / 영어는 브라우저 언어를 따름.
- **FTP (기본 2121)**: USER/PASS, PASV/EPSV(수동 포트 50000–50100), LIST · MLSD · MLST · NLST, RETR(REST 이어받기) · STOR · APPE, DELE · MKD · RMD · RNFR/RNTO, SIZE · MDTM · MFMT, UTF-8. 능동 모드(PORT)와 FTPS 는 없음.
- **계정**: 사용자 1명 (비밀번호는 PBKDF2-SHA256 로 저장) + 읽기 전용 / 읽기 · 쓰기. '비밀번호 없이 (같은 네트워크에서만)' 손님 접속(읽기 전용, 기본 꺼짐). 10분에 8번 틀리면 그 IP 를 15분 차단.
- **네트워크**: 기본은 같은 네트워크(LAN · VPN)에서만 — 10/8 · 172.16/12 · 192.168/16 · 100.64/10(Tailscale) · 169.254/16 · fc00::/7 · fe80::/10 · 루프백. 끄면 경고 후 모든 주소 허용.
- **ClientNow 찾기**: UDP 7981 의 `NOWDISCOVER1` 에 PC ServerNow 와 같은 JSON 으로 응답 → ClientNow '네트워크에서 찾기'에 이 폰이 보임.
- **포그라운드 서비스**: 알림에 주소 · 끄기 단추, Wi-Fi 잠금 + CPU 깨우기 잠금, '부팅하면 자동 시작'(기본 꺼짐).
- **상태 화면**: 큰 켜기/끄기 단추, 주소 + QR 코드, 접속 중인 기기(IP · 방식 · 사용자 · 지금 전송), 주고받은 양, 활동 기록(로그인 · 올림 · 받음 · 지움 · 차단, 최근 300개 · 폰 안에만).
- 심플 라이트 · 심플 다크 · 자동, 한국어 / English (폰 언어).
- 어떤 개인 정보도 어디로 보내지 않습니다 (서버 외 네트워크 요청 없음).

## 연결 방법
| 어디서 | 방법 |
|---|---|
| 브라우저 | `http://<폰 IP>:8080` (앱의 QR 코드를 찍어도 됨) |
| Windows 탐색기 | 내 PC › 마우스 오른쪽 › **네트워크 위치 추가** › `http://<폰 IP>:8080` › 사용자 이름 · 비밀번호. (Digest 로그인을 지원하므로 레지스트리 수정 없이 됩니다. 50 MB 넘는 파일을 탐색기로 받으려면 `HKLM\SYSTEM\CurrentControlSet\Services\WebClient\Parameters\FileSizeLimitInBytes` 를 늘리세요.) |
| rclone | `rclone config` → `webdav` → url `http://<폰 IP>:8080`, vendor `other`, user · pass |
| ClientNow (PC) | 사이트 › **네트워크에서 찾기** → 이 폰 → **WebDAV** (FTP 단추는 FTPS 로 연결하므로 이 폰에서는 안 됨) |
| FTP 프로그램 | `ftp://<폰 IP>:2121`, 수동(Passive) 모드, 암호화 없는 FTP |

### 에뮬레이터에서 시험
```
adb forward tcp:8080 tcp:8080      # 웹 · WebDAV → http://127.0.0.1:8080
adb forward tcp:2121 tcp:2121      # FTP 제어
# FTP 수동 포트: 설정에서 범위를 예: 50000–50004 로 줄이고 하나씩 전달
for p in 50000 50001 50002 50003 50004; do adb forward tcp:$p tcp:$p; done
```
adb forward 로 들어온 연결은 에뮬레이터 안에서 127.0.0.1 이라 '같은 네트워크만'에 걸리지 않습니다. UDP 찾기(7981)는 adb forward 로 전달되지 않습니다.

## 빌드
```
cd android-server
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk
./gradlew testReleaseUnitTest      # 경로 정리 · 요청 해석 · 진짜 소켓으로 WebDAV · 웹 · FTP 한 바퀴
```
Kotlin + Jetpack Compose, AGP 8.8, compileSdk 35, minSdk 26. 의존성: AndroidX Compose · `com.google.zxing:core`(QR). 서버는 모두 소켓 위에 직접 구현 (서버 프레임워크 없음).

**서명 키**: `signing/release.jks` + `signing/keystore.properties` 가 있으면 그 키로 서명합니다 (없으면 debug 키). 이 두 파일은 **절대 커밋하지 말고** 안전한 곳에 따로 백업하세요 — 잃어버리면 같은 앱으로 업데이트할 수 없습니다. (`.gitignore` 가 `signing/`, `*.jks`, `keystore.properties` 를 막습니다.)

## 한계 · 계획
- **SFTP 는 다음 버전 계획** (지금은 WebDAV · 웹 · FTP).
- 암호화(HTTPS · FTPS) 없음 → 기본값대로 같은 네트워크(또는 Tailscale 같은 VPN)에서만 쓰세요.
- ClientNow 고속 연결(NOW1)은 없음. 찾기 응답에 `now: 0` · `sftp: 0` 을 보내므로 ClientNow 는 WebDAV · FTP 단추만 보여 줍니다.
- FTP 능동 모드(PORT/EPRT) 없음.

---

# ServerNow for Android (English)

**A file server that shares a folder of this phone with PCs and devices on your network — WebDAV (HTTP), a web page, and FTP.** The mobile edition of [ServerNow](https://kgy9948.github.io/ServerNow/). NAMU.LABS · MIT.

## Features
- **Shared folder** picked with an in-app folder browser (internal storage, Download, DCIM…). Android 11+ needs "All files access"; without it only the app folder (`Android/data/com.namulabs.servernow/files`) is shared. Paths can never leave the shared folder (`..` and symlink escapes are rejected).
- **WebDAV over HTTP (default 8080)**: PROPFIND (depth 0/1), GET with Range, HEAD, streamed PUT, DELETE, MKCOL, MOVE, COPY, PROPPATCH, fake LOCK/UNLOCK, OPTIONS with `DAV: 1, 2`. Basic and Digest auth, so Windows Explorer "Add a network location" works without registry changes; rclone and phone file apps work too.
- **Web page on the same port**: browse, download, upload many files (drag and drop), new folder, rename, delete, stream a folder as ZIP. Light/dark follows the device, Korean/English follows the browser.
- **FTP (default 2121)**: passive mode only (PASV/EPSV, ports 50000–50100), LIST/MLSD/MLST/NLST, RETR with REST, STOR/APPE, DELE/MKD/RMD, RNFR/RNTO, SIZE/MDTM/MFMT, UTF-8. No active mode, no FTPS.
- **Account**: one user (PBKDF2-SHA256 hash) with read-only or read-write access; optional password-less read-only guest (local network only, off by default). 8 failed sign-ins in 10 minutes block that IP for 15 minutes.
- **Network**: local network (LAN · VPN) only by default; can be turned off after a warning.
- **ClientNow discovery**: answers `NOWDISCOVER1` on UDP 7981 with the same JSON as the PC ServerNow, advertising WebDAV and FTP (`now: 0`, `sftp: 0`).
- **Foreground service** with the address and a Stop action in the notification, Wi-Fi and wake locks, optional start on boot.
- **Status screen**: big on/off button, addresses with QR code, connected clients and current transfers, traffic, an activity log (last 300 entries, kept on the phone only).
- Simple light / simple dark / auto theme. Nothing is ever sent anywhere except what the servers serve.

## Connecting
- Browser: `http://<phone IP>:8080` (or scan the QR code).
- Windows Explorer: This PC › right-click › **Add a network location** › `http://<phone IP>:8080`. To download files over 50 MB in Explorer, raise `FileSizeLimitInBytes` under `HKLM\SYSTEM\CurrentControlSet\Services\WebClient\Parameters`.
- rclone: `rclone config` → `webdav`, url `http://<phone IP>:8080`, vendor `other`.
- ClientNow (PC): Sites › **Find on network** → this phone → **WebDAV** (its FTP button uses FTPS, which the phone doesn't offer).
- FTP clients: `ftp://<phone IP>:2121`, passive mode, plain FTP.

## Build
`./gradlew assembleRelease` and `./gradlew testReleaseUnitTest`. The release is signed with `signing/release.jks` + `signing/keystore.properties` when present. **Never commit them, and keep a backup** — without the key you cannot ship updates.

## Limitations / roadmap
SFTP is planned for a later version. No TLS (use it on your own network or a VPN like Tailscale). No ClientNow fast protocol (NOW1). No FTP active mode.
