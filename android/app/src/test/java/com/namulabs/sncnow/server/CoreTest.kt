package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.nio.file.Files

class CoreTest {
    @Test fun normalize() {
        assertEquals("/", Vfs.normalize(""))
        assertEquals("/", Vfs.normalize("/"))
        assertEquals("/a/b", Vfs.normalize("/a/./b/"))
        assertEquals("/a/c", Vfs.normalize("/a/b/../c"))
        assertEquals("/a/b", Vfs.normalize("a\\b"))
        assertNull(Vfs.normalize("/.."))
        assertNull(Vfs.normalize("/a/../../etc/passwd"))
        assertNull(Vfs.normalize("..\\..\\x"))
        assertNull(Vfs.normalize("/a\u0000b"))
        assertEquals("/x/y", Vfs.join("/x", "y"))
        assertEquals("/y", Vfs.join("/x", "/y"))
        assertEquals("/", Vfs.join("/x", ".."))
        assertNull(Vfs.join("/x", "../.."))
        assertEquals("/a", Vfs.parent("/a/b"))
        assertEquals("/", Vfs.parent("/a"))
        assertEquals("a.txt", Vfs.safeName("../../a.txt"))
        assertEquals("a.txt", Vfs.safeName("C:\\x\\a.txt"))
        assertNull(Vfs.safeName(".."))
    }

    @Test fun resolveStaysInside() {
        val root = Files.createTempDirectory("sn-root").toFile()
        val outside = Files.createTempDirectory("sn-out").toFile()
        File(root, "sub").mkdir()
        val v = Vfs(root)
        assertEquals(v.root, v.resolve("/"))
        assertEquals(File(v.root, "sub"), v.resolve("/sub"))
        assertNull(v.resolve("/../" + outside.name))
        assertNotNull(v.resolve("/sub/new.txt"))
        assertEquals("/sub", v.virtualOf(File(v.root, "sub")))
        // 바로가기(심볼릭 링크)로 빠져나가기 — 만들 권한이 없는 OS 면 건너뜀
        val link = File(root, "esc")
        val made = runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess
        Assume.assumeTrue("symlinks not available", made)
        assertNull(v.resolve("/esc"))
        assertNull(v.resolve("/esc/secret.txt"))
        val broken = File(root, "broken")
        runCatching { Files.createSymbolicLink(broken.toPath(), File(outside, "nope").toPath()) }
        assertNull(v.resolve("/broken"))
    }

    @Test fun passwords() {
        val h = Auth.hash("correct horse", 2000)
        assertTrue(Auth.verifyHash("correct horse", h))
        assertFalse(Auth.verifyHash("wrong", h))
        assertFalse(Auth.verifyHash("x", "garbage"))
        val cfg = Config(user = "me", pwHash = h)
        assertTrue(Auth.check(cfg, "me", "correct horse"))
        assertTrue(Auth.check(cfg, "me", "correct horse"))   // 캐시
        assertFalse(Auth.check(cfg, "me", "nope"))
        assertFalse(Auth.check(cfg, "other", "correct horse"))
    }

    @Test fun digest() {
        val ha1 = Auth.ha1("me", "pw12345678")
        val nonce = Auth.nonce()
        val ha2 = Auth.md5hex("PROPFIND:/a%20b/")
        val resp = Auth.md5hex("$ha1:$nonce:00000001:abc:auth:$ha2")
        val hdr = "username=\"me\", realm=\"SyncPier\", nonce=\"$nonce\", uri=\"/a%20b/\", qop=auth, nc=00000001, cnonce=\"abc\", response=\"$resp\", algorithm=MD5"
        val p = Auth.parseParams(hdr)
        assertEquals("me", p["username"]); assertEquals("auth", p["qop"])
        assertEquals(Auth.DigestResult.OK, Auth.verifyDigest(p, "PROPFIND", ha1))
        assertEquals(Auth.DigestResult.BAD, Auth.verifyDigest(p, "GET", ha1))
        assertEquals(Auth.DigestResult.BAD, Auth.verifyDigest(p + ("nonce" to "Zm9vOmJhcg=="), "PROPFIND", ha1))
        assertEquals(Auth.DigestResult.STALE, Auth.verifyDigest(p, "PROPFIND", ha1, System.currentTimeMillis() + 2 * 3600_000))
    }

    @Test fun guard() {
        var now = 0L
        val g = Guard(clock = { now })
        repeat(7) { assertFalse(g.fail("1.2.3.4")); now += 1000 }
        assertFalse(g.isBlocked("1.2.3.4"))
        assertTrue(g.fail("1.2.3.4"))
        assertTrue(g.isBlocked("1.2.3.4"))
        now += 15 * 60_000L
        assertFalse(g.isBlocked("1.2.3.4"))
        // 10분 밖의 실패는 안 셈
        repeat(7) { g.fail("5.6.7.8"); now += 2 * 60_000L }
        assertFalse(g.fail("5.6.7.8"))
    }

    @Test fun privateNets() {
        fun p(s: String) = Net.isPrivate(InetAddress.getByName(s))
        listOf("10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.0.5", "100.64.0.1", "100.127.1.1", "127.0.0.1", "169.254.1.1", "fd7a:115c:a1e0::1", "fe80::1", "::1", "::ffff:192.168.1.2")
            .forEach { assertTrue(it, p(it)) }
        listOf("8.8.8.8", "172.32.0.1", "100.128.0.1", "11.0.0.1", "2001:4860::8888", "::ffff:8.8.8.8").forEach { assertFalse(it, p(it)) }
    }

    @Test fun ranges() {
        assertArrayEquals(longArrayOf(0, 99), HttpBits.parseRange("bytes=0-", 100))
        assertArrayEquals(longArrayOf(10, 19), HttpBits.parseRange("bytes=10-19", 100))
        assertArrayEquals(longArrayOf(90, 99), HttpBits.parseRange("bytes=-10", 100))
        assertArrayEquals(longArrayOf(50, 99), HttpBits.parseRange("bytes=50-1000", 100))
        assertEquals(0, HttpBits.parseRange("bytes=100-", 100)!!.size)
        assertNull(HttpBits.parseRange(null, 100))
        assertNull(HttpBits.parseRange("bytes=0-1,5-6", 100))
    }

    @Test fun pathsAndRequests() {
        assertEquals("/a b/한글", HttpBits.pctDecode("/a%20b/%ED%95%9C%EA%B8%80"))
        assertEquals("/a%20b/%ED%95%9C%EA%B8%80/", HttpBits.encodePath("/a b/한글", true))
        assertEquals("/", HttpBits.encodePath("/", true))
        assertEquals("/x y", HttpBits.destPath("http://192.168.0.5:8080/x%20y"))
        assertNull(HttpBits.destPath("http://h/../../etc"))
        val raw = "PROPFIND /Photos/%EC%82%AC%EC%A7%84?zip HTTP/1.1\r\nHost: x\r\nDepth: 1\r\nX-A: 1\r\nX-A: 2\r\n\r\n"
        val r = HttpBits.readRequest(ByteArrayInputStream(raw.toByteArray()))!!
        assertEquals("PROPFIND", r.method); assertEquals("/Photos/사진", r.path); assertTrue(r.q("zip")); assertEquals("1", r.h("Depth")); assertEquals("1, 2", r.h("x-a"))
        try { HttpBits.readRequest(ByteArrayInputStream("GET /../../x HTTP/1.1\r\n\r\n".toByteArray())); fail() } catch (e: HttpError) { assertEquals(403, e.code) }
        assertNull(HttpBits.readRequest(ByteArrayInputStream(ByteArray(0))))
        assertEquals(HttpBits.parseHttpDate(HttpBits.httpDate(1_700_000_000_000)), 1_700_000_000_000L)
    }

    @Test fun chunked() {
        val s = "5\r\nhello\r\n7;x=y\r\n, world\r\n0\r\nTrailer: 1\r\n\r\nNEXT"
        val ins = ByteArrayInputStream(s.toByteArray())
        val c = ChunkedIn(ins)
        assertEquals("hello, world", c.readBytes().toString(Charsets.UTF_8))
        assertTrue(c.done)
        assertEquals("NEXT", ins.readBytes().toString(Charsets.UTF_8))
    }

    @Test fun multipart() {
        val big = ByteArray(200_000) { (it * 31).toByte() }
        val body = ByteArrayOutputStream()
        body.write("preamble\r\n--XyZ\r\nContent-Disposition: form-data; name=\"note\"\r\n\r\nhi\r\n".toByteArray())
        body.write("--XyZ\r\nContent-Disposition: form-data; name=\"file\"; filename=\"사진 \\\"1\\\".jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
        body.write(big)
        body.write("\r\n--XyZ\r\nContent-Disposition: form-data; name=\"file\"; filename=\"b.txt\"\r\n\r\n\r\n--Xy not a boundary\r\n--XyZ--\r\n".toByteArray())
        val mp = Multipart(ByteArrayInputStream(body.toByteArray()), "XyZ")
        val p1 = mp.nextPart()!!; assertEquals("note", p1.name); assertNull(p1.filename)
        val p2 = mp.nextPart()!!; assertEquals("사진 \"1\".jpg", p2.filename)
        val o = ByteArrayOutputStream(); assertTrue(mp.readContent(o)); assertArrayEquals(big, o.toByteArray())
        val p3 = mp.nextPart()!!; assertEquals("b.txt", p3.filename)
        val o3 = ByteArrayOutputStream(); assertTrue(mp.readContent(o3)); assertEquals("\r\n--Xy not a boundary", o3.toString("UTF-8"))
        assertNull(mp.nextPart())
    }

    @Test fun discoveryJson() {
        val j = Discovery.reply("My \"Phone\"", "Pixel 8", "1.0.0 (Android)", 8080, 2121)
        assertTrue(j, j.contains("\"name\":\"My \\\"Phone\\\"\""))
        assertTrue(j.contains("\"now\":0") && j.contains("\"sftp\":0") && j.contains("\"dav\":8080") && j.contains("\"ftp\":2121") && j.contains("\"davTls\":false") && j.contains("\"app\":\"SyncPier\""))
    }

    @Test fun ftpFormat() {
        assertEquals("sub dir", FtpFmt.listArg("-la sub dir"))
        assertEquals("", FtpFmt.listArg("-a"))
        assertEquals("227 Entering Passive Mode (192,168,0,5,195,81)", FtpFmt.pasvReply(byteArrayOf(192.toByte(), 168.toByte(), 0, 5), 50001))
        assertEquals(1_700_000_000_000L, FtpFmt.parseMdtm(FtpFmt.mdtm(1_700_000_000_000)))
    }
}
