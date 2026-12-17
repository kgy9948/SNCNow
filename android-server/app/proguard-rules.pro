# ServerNow for Android — 리플렉션을 쓰지 않으므로 규칙이 거의 필요 없음
# zxing core 는 순수 자바 (javax.imageio 같은 데스크톱 API 경고만 무시)
-dontwarn javax.imageio.**
-dontwarn java.awt.**
# 크래시 보고에서 줄 번호를 볼 수 있게
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
