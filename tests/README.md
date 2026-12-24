# 시험

모두 `SNCNOW_BIND=127.0.0.1` 로 이 PC 안에서만 받고, 포터블 데이터 폴더와 평소와 다른 포트를 씁니다. 설치 · 자동 실행 · 방화벽 · 레지스트리는 바꾸지 않습니다.
창 시험은 보이지 않는 데스크톱에서 돌아 화면과 포커스를 건드리지 않습니다 (Python 3 + Pillow).

```
dotnet build -c Release -o out
python tests/roundtrip.py  out work [옛 ServerNow 폴더] [옛 ClientNow 폴더]   # 프로토콜 왕복 + SHA-256
python tests/import_cli.py out work <옛 ServerNow 폴더> <옛 ClientNow 폴더>     # 가져오기 · 명령줄 · 찾기
python tests/flow.py       out work <옛 ServerNow 폴더> <옛 ClientNow 폴더>     # 창 조작 (처음 설정 · 닫기 · 포트 겹침)
python tests/roles.py      out work <옛 ServerNow 폴더> <옛 ClientNow 폴더> [1.0.0 폴더]  # 쓸 기능: 명령줄 · 중간에 꺼짐 · 업데이트
python tests/background.py out work                                         # 로그인 전에 켜진 서버와 창이 이어지는지
python tests/roles_gui.py  out work                                         # 쓸 기능: 처음 설정 · 스위치 (실제 창)
python tests/shots.py      out shots                                        # 예시 화면 (라이트 · 다크, 한 · 영)
dotnet build tests/update -o upd -p:App=<out\SyncPier.exe 전체 경로>              # 업데이트 확인 (가짜 릴리스 JSON). upd 에 portable.txt 를 두고 updatetest.exe 실행
```
Android 와 실제 PC 서버: `./gradlew assembleRelease -Pe2e` 로 만든 시험용 APK 를 에뮬레이터에 넣고 `E2eActivity` 를 부름 (`android/app/src/e2e`). 에뮬레이터에서 이 PC 는 `10.0.2.2`, FTP 의 패시브 포트는 `adb reverse` 로 이어 줌.

쓸 기능 시험은 `SNCNOW_SIM=파일.json` 을 주어 작업 스케줄러 · 방화벽 · 로그온 실행 · 관리자 확인을 그 파일 안에서만 흉내 냅니다 (실제 Windows 는 읽지도 바꾸지도 않음). Android 는 `python tests/android_roles.py emulator-5582 <1.0.0 apk> <새 apk> <-Pe2e apk> <나올 폴더> out`.

옛 ServerNow 는 `Net.Listen` 과 찾기를 127.0.0.1 에만 열도록 고쳐 빌드한 것을 씁니다.
