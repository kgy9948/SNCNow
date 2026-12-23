# ── JSch (SFTP): 알고리즘 클래스를 이름(문자열)으로 만들어 씀 ──
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.slf4j.**
-dontwarn com.sun.jna.**
-dontwarn org.newsclub.net.unix.**
-dontwarn javax.annotation.**

# ── BouncyCastle (JSch 의 curve25519 · ed25519, smbj 의 MD4 · AES-CMAC 등) ──
# 두 라이브러리가 직접 부르므로 R8 이 따라감 (리플렉션 없음) → 쓰는 것만 남김
-dontwarn org.bouncycastle.**

# ── smbj (SMB 2/3) + mbassador (이벤트: 리플렉션 · @Handler) + asn-one ──
-keep class com.hierynomus.** { *; }
-dontwarn com.hierynomus.**
-keep class net.engio.mbassy.** { *; }
-dontwarn net.engio.mbassy.**
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class * { @net.engio.mbassy.listener.Handler *; }

# ── commons-net (FTP · FTPS): 목록 해석기를 이름으로 고름 ──
-keep class org.apache.commons.net.** { *; }
-dontwarn org.apache.commons.net.**

# ── OkHttp (WebDAV) ──
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# ── 이 앱 ──
-keep class com.namulabs.sncnow.client.Remote { *; }
-dontwarn java.lang.invoke.StringConcatFactory

# ── zxing (QR): 순수 자바, 데스크톱 API 경고만 무시 ──
-dontwarn javax.imageio.**
-dontwarn java.awt.**

# 크래시 보고에서 줄 번호를 볼 수 있게
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
