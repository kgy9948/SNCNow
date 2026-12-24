// 이 휴대폰에서 쓸 기능 (서버 · 클라이언트 · 둘 다) — 판단만, Android 의존 없음 (단위 시험)
package com.namulabs.sncnow

enum class Role(val server: Boolean, val client: Boolean) {
    CLIENT(false, true), SERVER(true, false), BOTH(true, true);
    companion object { fun of(server: Boolean, client: Boolean): Role? = entries.firstOrNull { it.server == server && it.client == client } }
}

/** 아래쪽 탭 하나: 화면 + 그 안의 구역 (구역 -1 = 화면 안에서 고름) */
data class Tab(val screen: Int, val seg: Int = -1)

object RoleCore {
    /** 저장된 값이 없을 때: 1.0.0 부터 쓰던 휴대폰이면 둘 다 (묻지 않음), 새로 설치했으면 둘 다 + 물어봄 */
    fun first(used: Boolean) = Role.BOTH to !used

    /** 하나만 쓰면 화면 안 구역이 바로 탭이 됨 (빈자리 없이) */
    fun tabs(r: Role): List<Tab> = when (r) {
        Role.BOTH -> listOf(Tab(Ui.HOME), Tab(Ui.SERVER), Tab(Ui.FILES), Tab(Ui.SETTINGS))
        Role.SERVER -> listOf(Tab(Ui.SERVER, 0), Tab(Ui.SERVER, 1), Tab(Ui.SETTINGS))
        Role.CLIENT -> listOf(Tab(Ui.FILES, 0), Tab(Ui.FILES, 1), Tab(Ui.SETTINGS))
    }
    fun allows(r: Role, screen: Int) = tabs(r).any { it.screen == screen }
    /** 설정의 구역: 0 일반 · 1 서버 · 2 파일 전송 · 3 실험실 */
    fun settings(r: Role) = listOfNotNull(0, if (r.server) 1 else null, if (r.client) 2 else null, 3)

    // 처음 설정의 단계
    const val ROLE = 0; const val LOOK = 1; const val ACCOUNT = 2; const val NET = 3; const val FILES = 4; const val FIND = 5; const val LABS = 6; const val DONE = 7
    fun steps(r: Role) = listOfNotNull(ROLE, LOOK, if (r.server) ACCOUNT else null, if (r.server) NET else null, if (r.client) FILES else null, if (r.client) FIND else null, LABS, DONE)

    /** 바꾸기 전에 물어볼 것 */
    enum class Ask { NONE, CONNECTED, TRANSFERRING }
    fun ask(now: Role, next: Role, devices: Int, transfers: Int, okServer: Boolean, okClient: Boolean) = when {
        now.server && !next.server && devices > 0 && !okServer -> Ask.CONNECTED
        now.client && !next.client && transfers > 0 && !okClient -> Ask.TRANSFERRING
        else -> Ask.NONE
    }
}
