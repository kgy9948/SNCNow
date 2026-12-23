// 화면 언어 (Android 의존 없음 → 서버 · 전송 코드의 JVM 단위 시험에서도 씀)
package com.namulabs.sncnow

import java.util.Locale

/** auto 면 휴대폰 언어가 한국어일 때 한국어. pick 은 App 이 Compose 상태로 바꿔 끼움 (바꾸면 화면이 다시 그려짐) */
object Lang {
    @Volatile var pick: () -> String = { "auto" }
    val ko get() = when (pick()) { "ko" -> true; "en" -> false; else -> Locale.getDefault().language == "ko" }
}
fun t(ko: String, en: String) = if (Lang.ko) ko else en
