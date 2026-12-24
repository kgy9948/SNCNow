package com.namulabs.sncnow

import com.namulabs.sncnow.RoleCore.Ask
import org.junit.Assert.*
import org.junit.Test

class RoleTest {
    @Test fun firstStart() {
        assertEquals(Role.BOTH to true, RoleCore.first(used = false))    // 새로 설치: 물어봄
        assertEquals(Role.BOTH to false, RoleCore.first(used = true))    // 1.0.0 에서 업데이트: 묻지 않고 둘 다
        assertNull(Role.of(false, false))                                // 둘 다 끌 수는 없음
        assertEquals(Role.SERVER, Role.of(true, false))
    }
    @Test fun tabsFitTheRole() {
        assertEquals(listOf(Ui.HOME, Ui.SERVER, Ui.FILES, Ui.SETTINGS), RoleCore.tabs(Role.BOTH).map { it.screen })
        assertEquals(Tab(Ui.SERVER, 0), RoleCore.tabs(Role.SERVER).first())
        assertEquals(Tab(Ui.FILES, 0), RoleCore.tabs(Role.CLIENT).first())
        assertFalse(RoleCore.allows(Role.SERVER, Ui.FILES)); assertFalse(RoleCore.allows(Role.CLIENT, Ui.SERVER)); assertFalse(RoleCore.allows(Role.CLIENT, Ui.HOME))
        Role.entries.forEach { assertTrue(RoleCore.allows(it, Ui.SETTINGS)); assertTrue(0 in RoleCore.settings(it)) }
        assertEquals(listOf(0, 1, 3), RoleCore.settings(Role.SERVER)); assertEquals(listOf(0, 2, 3), RoleCore.settings(Role.CLIENT))
    }
    @Test fun setupStepsFitTheRole() {
        val c = RoleCore.steps(Role.CLIENT); assertFalse(RoleCore.ACCOUNT in c); assertFalse(RoleCore.NET in c); assertTrue(RoleCore.FILES in c)
        val s = RoleCore.steps(Role.SERVER); assertFalse(RoleCore.FILES in s); assertFalse(RoleCore.FIND in s); assertTrue(RoleCore.ACCOUNT in s)
        assertEquals((0..7).toList(), RoleCore.steps(Role.BOTH))
        Role.entries.forEach { assertEquals(RoleCore.ROLE, RoleCore.steps(it).first()); assertEquals(RoleCore.DONE, RoleCore.steps(it).last()) }
    }
    @Test fun asksOnlyWhenSomethingWouldBeCut() {
        assertEquals(Ask.NONE, RoleCore.ask(Role.BOTH, Role.CLIENT, 0, 5, false, false))
        assertEquals(Ask.CONNECTED, RoleCore.ask(Role.BOTH, Role.CLIENT, 1, 0, false, false))
        assertEquals(Ask.TRANSFERRING, RoleCore.ask(Role.BOTH, Role.SERVER, 3, 2, false, false))
        // 서버 → 클라이언트로 갈아탈 때처럼 둘 다 걸리면 하나씩 묻고, 답한 것은 다시 묻지 않음
        assertEquals(Ask.NONE, RoleCore.ask(Role.BOTH, Role.CLIENT, 1, 0, true, false))
        assertEquals(Ask.NONE, RoleCore.ask(Role.BOTH, Role.SERVER, 0, 2, false, true))
        assertEquals(Ask.NONE, RoleCore.ask(Role.CLIENT, Role.BOTH, 0, 9, false, false))
    }
}
