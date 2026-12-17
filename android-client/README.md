# ClientNow for Android

ClientNow 의 Android 판 — 폰 · 태블릿에서 쓰는 파일 전송 클라이언트 (SFTP · FTP/FTPS · WebDAV · SMB · ServerNow 고속 연결).
The Android version of ClientNow — a file-transfer client for phones and tablets.

- 패키지 / Package: `com.namulabs.clientnow` · minSdk 26 (Android 8.0) · targetSdk 35
- 사이트 / Site: https://kgy9948.github.io/ServerNow/client/ · 소스 / Source: https://github.com/kgy9948/ServerNow
- NAMU.LABS · MIT

## 기능

- **사이트**: 이름 · 프로토콜 · 주소 · 포트 · 사용자 · 비밀번호 · 시작 폴더 저장. 비밀번호는 Android Keystore 의 AES-GCM 키로 암호화 (기기 밖으로 못 나감). 추가 · 편집 · 삭제, 저장 없이 **빠른 연결** ('연결만')
- **프로토콜**
  - SFTP (JSch mwiede 판 — curve25519 · ed25519 · aes-gcm · rsa-sha2). 개인 키 로그인: OpenSSH · PEM 키 파일 가져오기 (암호가 걸린 키는 비밀번호 칸에 암호)
  - FTP · FTPS 명시적 (AUTH TLS) · FTPS 암묵적 (990) — 패시브, UTF-8, MLSD (없으면 LIST), REST 이어받기 · 이어 올리기
  - WebDAV HTTP · HTTPS — PROPFIND (Depth 1), GET Range 이어받기, PUT 스트리밍, MKCOL, DELETE, MOVE
  - SMB 2/3 (smbj) — 시작 폴더에 `공유/하위폴더`, 사용자는 `user` 또는 `DOMAIN\user`
  - ClientNow 고속 연결 (NOW1 over TLS, ServerNow 전용) — 연결 하나로 (PC 판의 여러 연결 조각 전송은 없음)
- **처음 보는 서버 확인 (TOFU)**: SSH 호스트 키 지문 (`ED25519 SHA256:…`) · TLS 인증서 SHA-256 을 보여 주고 서버(주소:포트)마다 기억. 바뀌면 크게 경고 (known_hosts 와 같은 방식). 자체 서명 인증서는 지문을 받아들인 뒤에만 연결. 설정 › 믿는 서버 키에서 잊기
- **둘러보기**: 폴더 목록 (이름 · 크기 · 날짜, 파일 종류별 아이콘), 경로 칩, 당겨서 새로 고침, 정렬 (이름 · 날짜 · 크기), 길게 눌러 여러 개 선택
  - 받기 (파일 · 폴더 통째로) → 기본 `Download/ClientNow`, 또는 고른 폴더 (기억함)
  - 올리기: 파일 여러 개 · 폴더 통째로 → 지금 폴더에
  - 새 폴더 · 이름 바꾸기 · 삭제 (확인) · 열기 / 공유 (캐시에 받아 다른 앱으로)
- **전송 대기열**: 포그라운드 서비스 (dataSync) + 알림 진행률 · '모두 취소'. 항목마다 진행률 · 속도 · 남은 시간, 취소 · 다시 시도 (끊긴 곳부터 이어서). 같은 이름이면 묻기 · 덮어쓰기 · 이어서 · 건너뛰기 · 더 새 것만 · 새 이름으로 (+ 남은 것 모두 적용). 동시 전송 1–4
- **네트워크에서 ServerNow 찾기**: UDP 7981 로 `NOWDISCOVER1` 브로드캐스트 → JSON 응답 (`name, host, ver, now, sftp, ftp, dav, davTls`, 모르는 필드는 무시). PC ServerNow 는 SFTP, SFTP 가 없는 Android ServerNow 는 WebDAV 를 먼저 추천. 에뮬레이터에서는 개발 PC (10.0.2.2) 에도 물어봄
- **설정**: 화면 자동 (시스템) · 심플 라이트 · 심플 다크, 받을 곳, 동시 전송 수, 같은 이름일 때 기본 방식, 믿는 서버 키, 정보
- 한국어 / English (폰 언어)

## Features (English)

- Saved sites with passwords encrypted by an Android Keystore AES-GCM key; quick connect without saving.
- SFTP (JSch, modern kex/ciphers, private-key login), FTP / FTPS explicit & implicit, WebDAV HTTP/HTTPS, SMB 2/3, ClientNow fast protocol (NOW1 over TLS, single connection).
- Trust on first use for SSH host keys and TLS certificates, remembered per host:port, loud warning on change.
- Browser: sort, pull-to-refresh, multi-select, download files/folders, upload files/folders, new folder, rename, delete, open/share.
- Transfer queue in a dataSync foreground service with notification progress, speed, ETA, cancel, retry/resume, name-clash policy (ask · overwrite · resume · skip · if newer · rename, apply to all), 1–4 parallel transfers.
- LAN discovery of ServerNow (PC and Android) via UDP 7981 `NOWDISCOVER1`.

### 알려진 제한 / Known limits

- 대기열은 앱 프로세스 안에만 있음 (앱을 강제 종료하면 사라짐 — 덜 받은 파일은 '이어서'로 이어 받을 수 있음)
- WebDAV 는 이어 올리기 불가 (프로토콜 한계). FTPS 서버가 데이터 채널 TLS 세션 재사용을 강제하면 (vsftpd `require_ssl_reuse=YES`) 전송이 안 될 수 있음
- SMB 는 서버의 공유 목록을 보여 주지 않음 — 시작 폴더에 공유 이름을 적어야 함
- Android 11+ 에서 앱을 지웠다 다시 깔면 예전에 받은 `Download/ClientNow` 파일은 덮어쓸 수 없음 (Android 저장소 정책) — 새 이름으로 받거나 받을 폴더를 고르세요

## 빌드 / Build

필요: JDK 17+ (21 권장), Android SDK (compileSdk 35). `local.properties` 의 `sdk.dir` 을 맞추세요.

```bash
cd android-client
./gradlew testReleaseUnitTest   # PROPFIND · 찾기 응답 해석 단위 시험
./gradlew assembleRelease       # app/build/outputs/apk/release/app-release.apk
```

## 서명 키 / Signing keys — 중요

- 배포 서명: `signing/release.jks` + `signing/keystore.properties` (없으면 debug 키로 서명됨)
- **두 파일을 안전한 곳에 꼭 따로 백업하세요.** 잃어버리면 같은 앱으로 업데이트를 낼 수 없습니다.
- **절대 커밋하지 마세요.** 저장소의 `.gitignore` 가 `signing/`, `*.jks`, `keystore.properties`, `local.properties` 를 막습니다.
- Back up `signing/release.jks` and `signing/keystore.properties` somewhere safe — without them you cannot ship updates. Never commit them (they are git-ignored).

## 의존성 / Dependencies

Jetpack Compose (Material 3) · kotlinx-coroutines · androidx.documentfile ·
`com.github.mwiede:jsch` 0.2.21 · `commons-net` 3.11.1 · `okhttp` 4.12.0 · `com.hierynomus:smbj` 0.13.0 (+ bcprov-jdk18on · mbassador · asn-one).
축소 빌드용 keep 규칙은 `app/proguard-rules.pro`.
