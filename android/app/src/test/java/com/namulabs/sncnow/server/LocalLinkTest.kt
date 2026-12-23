package com.namulabs.sncnow.server

import com.namulabs.sncnow.client.DavRemote
import com.namulabs.sncnow.client.FtpRemote
import com.namulabs.sncnow.client.Site
import com.namulabs.sncnow.client.ThisPhone
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.nio.file.Files

/** '이 휴대폰' 자동 연결: 루프백에서 온 것만, 비밀번호 설정과 상관없이 */
class LocalLinkTest {
    private val old = Hub.cfg
    private val oldVfs = Hub.vfs
    private lateinit var root: File

    @Before fun up() {
        root = Files.createTempDirectory("snc-local").toFile()
        Hub.cfg = Config(user = "me", pwHash = Auth.hash("pass-1234", 1000), readOnly = true, pasvFrom = 50600, pasvTo = 50620)
        Hub.vfs = Vfs(root)
    }
    @After fun down() { Hub.cfg = old; Hub.vfs = oldVfs; ThisPhone.provider = null; root.deleteRecursively() }

    private fun login(from: String, pw: String = LocalLink.secret, user: String = LocalLink.USER) = Hub.login(user, pw, InetAddress.getByName(from), "TEST")

    @Test fun loopbackOnly() {
        for (a in listOf("127.0.0.1", "127.0.0.2", "::1")) { val x = login(a); assertNotNull(a, x); assertTrue(x!!.write && !x.guest) }
        for (a in listOf("192.168.0.9", "10.0.2.2", "100.64.0.1", "169.254.1.1", "8.8.8.8", "fe80::1", "fd00::1")) assertNull(a, login(a))
        assertNull(login("127.0.0.1", pw = "wrong"))
        assertNull(login("127.0.0.1", pw = ""))
        assertNull(login("127.0.0.1", user = "me"))
        for (ip in listOf("127.0.0.1", "192.168.0.9", "10.0.2.2")) Hub.guard.ok(ip)
    }

    @Test fun secretIsStrongAndNeverLogged() {
        assertTrue(LocalLink.secret.length >= 43)
        login("127.0.0.1"); login("192.168.0.9")
        assertTrue(Hub.logs().none { it.text.contains(LocalLink.secret) })
        Hub.guard.ok("192.168.0.9")
        // 이름에 공백이 있어 계정 이름으로 정할 수 없음
        assertTrue(LocalLink.USER.any { it.isWhitespace() })
    }

    private fun provider(proto: String, port: Int) = object : ThisPhone.Provider {
        override fun site() = Site(id = ThisPhone.ID, proto = proto, host = "127.0.0.1", port = port, user = LocalLink.USER)
        override fun secret() = LocalLink.secret
        override fun file(path: String) = Hub.vfs?.resolve(path)
    }

    /** 진짜 소켓으로, 앱이 쓰는 클라이언트 그대로 올리고 받기 */
    private fun roundTrip(r: com.namulabs.sncnow.client.Remote, name: String) {
        val data = ByteArray(700_001) { (it * 7 + 3).toByte() }
        r.mkdir("/d")
        r.upload(data.inputStream(), "/d/$name", 0, data.size.toLong(), 0) { true }
        assertArrayEquals(data, File(root, "d/$name").readBytes())
        assertEquals(listOf(name), r.list("/d").map { it.name })
        val o = ByteArrayOutputStream()
        r.download("/d/$name", o, 0) { true }
        assertArrayEquals(data, o.toByteArray())
        r.close()
    }

    @Test fun overWebDav() {
        val h = HttpServer(0).also { it.start() }
        try { ThisPhone.provider = provider("dav", h.boundPort); roundTrip(DavRemote.connect(ThisPhone.site()!!), "한글 이름.bin") } finally { h.stop() }
    }

    @Test fun overFtp() {
        val f = FtpServer(0, 50600, 50620).also { it.start() }
        try { ThisPhone.provider = provider("ftp", f.boundPort); roundTrip(FtpRemote.connect(ThisPhone.site()!!), "a.bin") } finally { f.stop() }
    }
}
