# SyncPier for Android

**이 휴대폰을 파일 서버로 쓰고, PC · NAS · 다른 서버와 파일을 주고받는 앱.** 예전의 ServerNow 와 ClientNow (Android) 를 하나로 합쳤습니다. NAMU.LABS · MIT.

- 패키지 `com.namulabs.sncnow` · Android 8.0 이상 (minSdk 26, targetSdk 35) · 한국어 / English · 자동 / 심플 라이트 / 심플 다크
- 사이트 https://kgy9948.github.io/SyncPier/ · 소스 https://github.com/kgy9948/SyncPier

## 화면
| 탭 | 하는 일 |
|---|---|
| 홈 | 서버 켜기 · 끄기, 주소, 접속한 기기, 최근에 쓴 곳에 바로 연결 |
| 서버 | 상태 · QR 코드 · 접속 중 · 활동 기록 · 차단 풀기 / 공유 폴더 고르기 |
| 파일 전송 | 사이트 · 폴더 둘러보기 / 전송 목록 |
| 설정 | 일반 · 서버 · 파일 전송 · 실험실 |

처음 켤 때 **클라이언트 · 서버 · 둘 다** 중에서 고르고, 설정 맨 위의 **서버 기능** · **클라이언트 기능** 스위치로 언제든 바꿉니다 (하나는 켜 두어야 함). 하나만 쓰면 탭이 그쪽에 맞게 바뀝니다: 서버 · 공유 폴더 · 설정, 또는 파일 · 전송 목록 · 설정. 서버 기능을 끄면 서비스 · 알림 · 부팅 시작 · 공유기에 연 포트가 모두 멈춥니다. 계정과 사이트는 지워지지 않습니다.

## 서버
- **웹 · WebDAV (HTTP, 기본 8080)**: 브라우저, Windows 탐색기의 '네트워크 위치 추가', rclone. Basic + Digest 로그인, 이어받기, 여러 파일 올리기, 폴더를 ZIP 으로 받기.
- **FTP (기본 2121)**: 수동 모드만 (포트 50000–50100). 능동 모드와 FTPS 는 없습니다.
- **접속 범위**: 기본은 같은 네트워크(LAN · VPN)에서만. 10분에 8번 틀린 주소는 15분 막습니다. 손님 접속(읽기 전용)과 UPnP 는 기본 꺼짐.
- **공유 폴더**: 밖으로는 `..` 나 바로가기로도 못 나갑니다. Android 11 이상에서 앱 폴더 밖을 공유하려면 '모든 파일 접근' 을 허용해야 합니다.
- 켜 둔 동안 알림에 주소가 보입니다. '부팅하면 자동 시작' 은 직접 켰을 때만 동작합니다.
- 암호화(HTTPS)가 없으니 집 · 회사 네트워크나 VPN 안에서 쓰세요. SFTP 와 NOW 고속 연결은 휴대폰 서버에 없습니다.

## 파일 전송
- **프로토콜**: SFTP(비밀번호 · 개인 키), FTP, FTPS, WebDAV(HTTP · HTTPS), SMB 2/3, NOW 고속 연결(PC 의 SyncPier · ServerNow).
- **이 휴대폰**: 이 휴대폰의 서버를 켜면 목록에 저절로 나타나고, 비밀번호 없이 바로 열립니다. 앱을 켤 때마다 새로 만드는 무작위 값을 메모리에만 두고 쓰며, 휴대폰 안(루프백)에서 온 연결만 받습니다.
- **네트워크에서 찾기**: 같은 Wi-Fi 의 SyncPier · ServerNow (PC · Android) 를 찾습니다 (UDP 7981). ServerNow · ClientNow 1.7.0 과도 서로 통합니다.
- **전송 목록**: 앱을 닫아도 이어지고, 이어받기 · 다시 시도 · 같은 이름일 때 처리 · 동시 전송 1–4개. 기본 받을 곳은 `Download/SyncPier`.
- 사이트 비밀번호는 Android Keystore 키로 암호화합니다. 처음 보는 서버의 지문은 묻고 기억하며, 바뀌면 경고합니다.
- **한계**: WebDAV 는 이어 올리기가 안 됩니다. SMB 는 공유 이름을 직접 적어야 합니다. 전송 목록은 앱을 강제 종료하면 사라집니다.

## 업데이트
앱 안에서 끝납니다: 설정 › 일반 › **업데이트 확인** → 달라진 점 → 받기(진행률) → 설치. 앱을 열 때 하루에 한 번만 저절로 확인하고, 끌 수 있습니다.
- 받은 파일은 크기 · SHA-256(릴리스 정보에 있을 때) · 앱 이름(`com.namulabs.sncnow`) · 서명이 지금 앱과 같은지 확인하고, 하나라도 다르면 지웁니다.
- 처음 한 번은 Android 가 'SyncPier 의 앱 설치 허용' 을 묻습니다. 이 권한은 자기 업데이트에만 씁니다.
- 확인하는 곳: `kgy9948.github.io/releases.json` (3시간 안에 만든 것) → GitHub API → 최신 릴리스 주소.
- **새 버전을 낼 때**: `versionName` 과 `versionCode` 를 함께 올리고, 같은 키로 서명해 `SyncPier-<버전>.apk` 이름으로 올립니다.

## 예전 앱에서 옮겨 오기
Android 는 다른 앱의 저장 내용을 읽을 수 없게 막고, 예전 앱에는 내보내기 기능이 없었습니다. 그래서 **ServerNow · ClientNow 의 설정과 사이트는 자동으로 옮겨지지 않습니다.** 처음 설정에서 다시 정해 주세요. 받은 파일은 그대로 남아 있습니다. 예전 ServerNow 를 함께 켜 두면 포트가 겹치니 끄거나 지우세요.

## 빌드
```
cd android
./gradlew testReleaseUnitTest
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
# 시험용 (배포하지 말 것)
./gradlew assembleRelease -PupdateBase=http://10.0.2.2:48611    # 가짜 릴리스 서버로 업데이트 시험
./gradlew assembleRelease -Pe2e                                 # 실제 서버와 주고받는 시험 (src/e2e)
```
JDK 17 이상과 Android SDK 35 가 필요하고, `local.properties` 의 `sdk.dir` 을 맞춰야 합니다. 코드는 `server` (서버) · `client` (파일 전송) 와, 둘을 잇는 바깥 패키지로 나뉩니다.

**서명 키**: `signing/release.jks` 와 `signing/keystore.properties` 가 있으면 그 키로, 없으면 debug 키로 서명합니다. **커밋하지 말고 따로 백업하세요.** 잃어버리면 같은 앱으로 업데이트할 수 없습니다.

---

# English

**Use this phone as a file server, and exchange files with PCs, NAS boxes and other servers.** SyncPier merges the former ServerNow and ClientNow Android apps; choose client, server or both on the first start, or with two switches at the top of Settings. A side that is off disappears and really stops; its settings are kept.

- **Server**: web page + WebDAV (8080) and FTP (2121, passive only) with one account, optional read-only guest, local network only by default, brute-force blocking, optional UPnP and start on boot. No TLS: use it on your own network or a VPN.
- **File transfer**: SFTP, FTP(S), WebDAV, SMB 2/3 and the NOW fast link to SyncPier · ServerNow on a PC; background queue with resume, discovery on UDP 7981. Compatible with ServerNow / ClientNow 1.7.0.
- **This phone** appears among the sites while the server is on and opens without a password, using a per-process random secret that is kept in memory and accepted from loopback only.
- **Updates** finish inside the app: check, notes, download, then the system installer. Files are verified by size, SHA-256 when published, package name and signing certificate. The daily check can be turned off.
- **Moving from the old apps**: Android doesn't let an app read another app's data and the old apps had no export, so settings and sites are not carried over.
- **Build**: `./gradlew testReleaseUnitTest assembleRelease`. Back up `signing/` and never commit it.
