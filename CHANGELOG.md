# 변경 내역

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
