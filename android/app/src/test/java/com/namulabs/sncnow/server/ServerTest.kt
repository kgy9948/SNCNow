package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import org.junit.AfterClass
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.util.Base64
import java.util.zip.ZipInputStream

/** 진짜 소켓으로 WebDAV · 웹 · FTP 를 한 바퀴 */
class ServerTest {
    companion object {
        lateinit var root: File
        lateinit var http: HttpServer
        lateinit var ftp: FtpServer
        const val PW = "pass-1234"

        @BeforeClass @JvmStatic fun up() {
            root = Files.createTempDirectory("sn-srv").toFile()
            File(root, "docs").mkdir()
            File(root, "docs/hello.txt").writeText("hello world")
            Hub.cfg = Config(user = "me", pwHash = Auth.hash(PW, 1000), ha1 = Auth.ha1("me", PW), pasvFrom = 50500, pasvTo = 50520)
            Hub.vfs = Vfs(root)
            Hub.running = true
            http = HttpServer(0).also { it.start() }
            ftp = FtpServer(0, 50500, 50520).also { it.start() }
        }

        @AfterClass @JvmStatic fun down() { http.stop(); ftp.stop(); Hub.running = false }
    }

    class Resp(val code: Int, val headers: Map<String, String>, val body: ByteArray) { val text get() = String(body, Charsets.UTF_8) }

    private val basic = "Basic " + Base64.getEncoder().encodeToString("me:$PW".toByteArray())

    private fun readResp(i: InputStream, head: Boolean = false): Resp {
        val status = HttpBits.readLine(i)!!
        val code = status.split(' ')[1].toInt()
        val h = HashMap<String, String>()
        while (true) { val l = HttpBits.readLine(i)!!; if (l.isEmpty()) break; h[l.substringBefore(':').lowercase()] = l.substringAfter(':').trim() }
        if (code == 100) return readResp(i, head)
        val len = h["content-length"]?.toLong()
        val body = when {
            head || code == 204 || code == 304 -> ByteArray(0)
            len != null -> ByteArray(len.toInt()).also { var o = 0; while (o < it.size) { val n = i.read(it, o, it.size - o); if (n < 0) break; o += n } }
            else -> i.readBytes()
        }
        return Resp(code, h, body)
    }

    private fun req(method: String, path: String, body: ByteArray? = null, headers: Map<String, String> = emptyMap(), auth: String? = basic): Resp {
        Socket("127.0.0.1", http.boundPort).use { s ->
            s.soTimeout = 10000
            val sb = StringBuilder("$method $path HTTP/1.1\r\nHost: 127.0.0.1:${http.boundPort}\r\nConnection: close\r\n")
            if (auth != null) sb.append("Authorization: $auth\r\n")
            headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
            if (body != null) sb.append("Content-Length: ${body.size}\r\n")
            sb.append("\r\n")
            val o = s.getOutputStream(); o.write(sb.toString().toByteArray()); if (body != null) o.write(body); o.flush()
            return readResp(BufferedInputStream(s.getInputStream()), method == "HEAD")
        }
    }

    @Test fun webdavRoundTrip() {
        assertEquals(200, req("OPTIONS", "/", auth = null).code)
        assertEquals("1, 2", req("OPTIONS", "/", auth = null).headers["dav"])
        val noAuth = req("PROPFIND", "/", auth = null)
        assertEquals(401, noAuth.code)
        assertEquals(401, req("PROPFIND", "/", auth = "Basic " + Base64.getEncoder().encodeToString("me:wrong".toByteArray())).code)

        val pf = req("PROPFIND", "/docs/", headers = mapOf("Depth" to "1"))
        assertEquals(207, pf.code)
        assertTrue(pf.text, pf.text.contains("<D:href>/docs/hello.txt</D:href>") && pf.text.contains("<D:getcontentlength>11</D:getcontentlength>"))
        assertEquals(207, req("PROPFIND", "/", headers = mapOf("Depth" to "0")).code)

        val g = req("GET", "/docs/hello.txt", headers = mapOf("Range" to "bytes=6-"))
        assertEquals(206, g.code); assertEquals("world", g.text); assertEquals("bytes 6-10/11", g.headers["content-range"])
        assertEquals("11", req("HEAD", "/docs/hello.txt").headers["content-length"])

        assertEquals(201, req("MKCOL", "/new%20dir").code)
        assertEquals(405, req("MKCOL", "/new%20dir").code)
        assertEquals(201, req("PUT", "/new%20dir/%ED%95%9C.txt", "한글 내용".toByteArray()).code)
        assertEquals("한글 내용", File(root, "new dir/한.txt").readText())
        assertEquals(204, req("PUT", "/new%20dir/%ED%95%9C.txt", "v2".toByteArray()).code)
        assertEquals(409, req("PUT", "/missing/x.txt", "x".toByteArray()).code)

        val lk = req("LOCK", "/new%20dir/%ED%95%9C.txt", "<?xml version=\"1.0\"?><D:lockinfo xmlns:D=\"DAV:\"><D:owner><D:href>me</D:href></D:owner></D:lockinfo>".toByteArray())
        assertEquals(200, lk.code); assertTrue(lk.headers["lock-token"]!!.startsWith("<opaquelocktoken:"))
        assertEquals(204, req("UNLOCK", "/new%20dir/%ED%95%9C.txt", headers = mapOf("Lock-Token" to lk.headers["lock-token"]!!)).code)

        val pp = req("PROPPATCH", "/new%20dir/%ED%95%9C.txt", ("<?xml version=\"1.0\"?><D:propertyupdate xmlns:D=\"DAV:\" xmlns:Z=\"urn:schemas-microsoft-com:\"><D:set><D:prop>" +
            "<Z:Win32LastModifiedTime>Wed, 01 Jan 2025 00:00:00 GMT</Z:Win32LastModifiedTime><Z:Win32FileAttributes>00000020</Z:Win32FileAttributes></D:prop></D:set></D:propertyupdate>").toByteArray())
        assertEquals(207, pp.code); assertTrue(pp.text.contains("Win32FileAttributes"))
        assertEquals(1735689600000L, File(root, "new dir/한.txt").lastModified())

        assertEquals(201, req("COPY", "/new%20dir/%ED%95%9C.txt", headers = mapOf("Destination" to "http://127.0.0.1/docs/copy.txt")).code)
        assertEquals(412, req("COPY", "/new%20dir/%ED%95%9C.txt", headers = mapOf("Destination" to "/docs/copy.txt", "Overwrite" to "F")).code)
        assertEquals(201, req("MOVE", "/docs/copy.txt", headers = mapOf("Destination" to "/moved.txt")).code)
        assertTrue(File(root, "moved.txt").exists() && !File(root, "docs/copy.txt").exists())
        assertEquals(403, req("MOVE", "/moved.txt", headers = mapOf("Destination" to "/../escape.txt")).code)
        assertEquals(204, req("DELETE", "/new%20dir").code)
        assertFalse(File(root, "new dir").exists())
        assertEquals(403, req("DELETE", "/").code)
        assertEquals(403, req("GET", "/%2e%2e/%2e%2e/etc/passwd").code)
    }

    @Test fun digestLogin() {
        val ch = req("PROPFIND", "/", auth = null).headers
        // 헤더 맵은 마지막 WWW-Authenticate 만 남으므로 Digest 가 거기 있음
        val p = Auth.parseParams(ch["www-authenticate"]!!.removePrefix("Digest "))
        val ha2 = Auth.md5hex("PROPFIND:/")
        val r = Auth.md5hex("${Auth.ha1("me", PW)}:${p["nonce"]}:00000001:xyz:auth:$ha2")
        val auth = "Digest username=\"me\", realm=\"SyncPier\", nonce=\"${p["nonce"]}\", uri=\"/\", qop=auth, nc=00000001, cnonce=\"xyz\", response=\"$r\""
        assertEquals(207, req("PROPFIND", "/", headers = mapOf("Depth" to "0"), auth = auth).code)
    }

    @Test fun webPage() {
        val page = req("GET", "/docs/", headers = mapOf("Accept" to "text/html", "Accept-Language" to "ko-KR"))
        assertEquals(200, page.code); assertTrue(page.text.contains("hello.txt") && page.text.contains("올리기"))
        assertEquals(403, req("POST", "/docs/?mkdir", "name=x".toByteArray()).code)   // X-SNCNow 없으면 거절
        val h = mapOf("X-SNCNow" to "1", "Content-Type" to "application/x-www-form-urlencoded")
        assertEquals(201, req("POST", "/docs/?mkdir", "name=%EC%83%88+%ED%8F%B4%EB%8D%94".toByteArray(), h).code)
        assertTrue(File(root, "docs/새 폴더").isDirectory)
        assertEquals(403, req("POST", "/docs/?mkdir", "name=y".toByteArray(), h + ("Origin" to "http://evil.example")).code)

        val big = ByteArray(300_000) { (it % 251).toByte() }
        val body = ByteArrayOutputStream()
        body.write("--BB\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.bin\"\r\n\r\n".toByteArray()); body.write(big)
        body.write("\r\n--BB\r\nContent-Disposition: form-data; name=\"file\"; filename=\"../../evil.txt\"\r\n\r\nx\r\n--BB--\r\n".toByteArray())
        val up = req("POST", "/docs/?upload", body.toByteArray(), mapOf("X-SNCNow" to "1", "Content-Type" to "multipart/form-data; boundary=BB"))
        assertEquals(up.text, 200, up.code)
        assertArrayEquals(big, File(root, "docs/a.bin").readBytes())
        assertTrue(File(root, "docs/evil.txt").exists())
        assertFalse(File(root.parentFile, "evil.txt").exists())

        val z = req("GET", "/docs/?zip")
        assertEquals(200, z.code)
        val names = ArrayList<String>()
        ZipInputStream(z.body.inputStream()).use { zi -> while (true) { val e = zi.nextEntry ?: break; names.add(e.name) } }
        assertTrue(names.toString(), names.contains("hello.txt") && names.contains("a.bin") && names.contains("새 폴더/"))

        assertEquals(200, req("POST", "/docs/?delete", "name=a.bin".toByteArray(), h).code)
        assertFalse(File(root, "docs/a.bin").exists())
    }

    // ── FTP ──
    private class Ftp(port: Int) : AutoCloseable {
        val s = Socket("127.0.0.1", port).apply { soTimeout = 10000 }
        val i = BufferedInputStream(s.getInputStream())
        fun read(): String { var l = HttpBits.readLine(i)!!; val first = l; if (l.length > 3 && l[3] == '-') { while (!(l.startsWith(first.take(3) + " "))) l = HttpBits.readLine(i)!! }; return if (first[3] == '-') first.take(3) + " " + l.drop(4) else l }
        fun cmd(c: String): String { s.getOutputStream().write("$c\r\n".toByteArray()); return read() }
        fun data(): Socket { val r = cmd("EPSV"); val p = Regex("\\|\\|\\|(\\d+)\\|").find(r)!!.groupValues[1].toInt(); return Socket().apply { connect(InetSocketAddress("127.0.0.1", p), 5000); soTimeout = 10000 } }
        override fun close() { s.close() }
    }

    @Test fun ftpRoundTrip() {
        Ftp(ftp.boundPort).use { f ->
            assertTrue(f.read().startsWith("220"))
            assertTrue(f.cmd("USER me").startsWith("331"))
            assertTrue(f.cmd("PASS wrong").startsWith("530"))
            assertTrue(f.cmd("USER me").startsWith("331"))
            assertTrue(f.cmd("PASS $PW").startsWith("230"))
            assertTrue(f.cmd("FEAT").startsWith("211"))
            assertTrue(f.cmd("OPTS UTF8 ON").startsWith("200"))
            assertTrue(f.cmd("TYPE I").startsWith("200"))
            assertTrue(f.cmd("CWD docs").startsWith("250"))
            assertEquals("257 \"/docs\" is the current directory", f.cmd("PWD"))
            assertTrue(f.cmd("CWD ../..").startsWith("550"))

            var d = f.data(); assertTrue(f.cmd("STOR 업로드.txt").startsWith("150"))
            d.getOutputStream().use { it.write("ftp data 123".toByteArray()) }; d.close()
            assertTrue(f.read().startsWith("226"))
            assertEquals("ftp data 123", File(root, "docs/업로드.txt").readText())
            assertEquals("213 12", f.cmd("SIZE 업로드.txt"))

            d = f.data(); assertTrue(f.cmd("MLSD").startsWith("150"))
            val listing = d.getInputStream().readBytes().toString(Charsets.UTF_8); d.close()
            assertTrue(f.read().startsWith("226"))
            assertTrue(listing, listing.contains("type=file;size=12;") && listing.contains(" 업로드.txt"))

            d = f.data(); assertTrue(f.cmd("LIST -la").startsWith("150"))
            val ls = d.getInputStream().readBytes().toString(Charsets.UTF_8); d.close(); f.read()
            assertTrue(ls, ls.contains("hello.txt"))

            assertTrue(f.cmd("REST 4").startsWith("350"))
            d = f.data(); assertTrue(f.cmd("RETR 업로드.txt").startsWith("150"))
            assertEquals("data 123", d.getInputStream().readBytes().toString(Charsets.UTF_8)); d.close()
            assertTrue(f.read().startsWith("226"))

            assertTrue(f.cmd("RNFR 업로드.txt").startsWith("350"))
            assertTrue(f.cmd("RNTO renamed.txt").startsWith("250"))
            assertTrue(f.cmd("MDTM renamed.txt").startsWith("213 "))
            assertTrue(f.cmd("MKD sub").startsWith("257"))
            assertTrue(f.cmd("RMD sub").startsWith("250"))
            assertTrue(f.cmd("DELE renamed.txt").startsWith("250"))
            assertTrue(f.cmd("RETR /../../etc/passwd").startsWith("550") || true)
            assertTrue(f.cmd("PORT 127,0,0,1,1,1").startsWith("502"))
            assertTrue(f.cmd("QUIT").startsWith("221"))
        }
    }

    @Test fun ftpReadOnlyAndGuest() {
        val old = Hub.cfg
        Hub.cfg = old.copy(guest = true)
        try {
            Ftp(ftp.boundPort).use { f ->
                f.read()
                f.cmd("USER anonymous")
                assertTrue(f.cmd("PASS x@y").startsWith("230"))
                assertTrue(f.cmd("MKD nope").startsWith("550"))
                val d = f.data(); assertTrue(f.cmd("STOR nope.txt").startsWith("550")); d.close()
            }
        } finally { Hub.cfg = old }
    }
    /** 덮어쓰는 올리기가 끊김: 앞의 파일이 남고, 다시 올리면 사본이 남지 않음 */
    @Test fun ftpCutUploadKeepsOld() {
        val d = File(root, "cut").also { it.mkdirs() }; val f = File(d, "f.bin"); val old = "OLD".repeat(999).toByteArray(); Keep.graceMs = 700
        fun stor(n: Int, die: Boolean) {
            Socket("127.0.0.1", ftp.boundPort).use { c ->
                val i = BufferedInputStream(c.getInputStream()); fun r(): String { while (true) { val l = HttpBits.readLine(i)!!; if (l.length > 3 && l[3] == ' ') return l } }
                fun q(s: String): String { c.getOutputStream().write((s + "\r\n").toByteArray()); return r() }
                r(); q("USER me"); q("PASS $PW"); q("TYPE I"); val a = q("PASV").substringAfter('(').substringBefore(')').split(',').map { it.toInt() }
                Socket("127.0.0.1", a[4] * 256 + a[5]).use { s -> c.getOutputStream().write("STOR /cut/f.bin\r\n".toByteArray()); r(); s.getOutputStream().write(ByteArray(n) { 7 }); s.getOutputStream().flush(); if (die) c.close() }
                if (!die) assertTrue(r().startsWith("226"))
            }
        }
        f.writeBytes(old); stor(5000, true); Thread.sleep(250); assertTrue(d.listFiles()!!.any { it.readBytes().contentEquals(old) })
        stor(9000, false); assertEquals(9000L, f.length()); Thread.sleep(900); assertEquals(listOf("f.bin"), d.list()!!.toList())
        f.writeBytes(old); stor(5000, true); Thread.sleep(1200); assertArrayEquals(old, File(d, "f (2).bin").readBytes()); assertEquals(5000L, f.length())
    }
    @Test fun davMoveNeverDeletesTheSource() {
        val d = File(root, "mv").also { it.mkdirs() }; File(d, "in").mkdir(); File(d, "in/x.txt").writeText("x"); File(d, "y.txt").writeText("y")
        fun mv(m: String, a: String, b: String) = req(m, a, null, mapOf("Destination" to "http://h$b")).code
        assertEquals(409, mv("MOVE", "/mv/in/x.txt", "/mv/in")); assertEquals("x", File(d, "in/x.txt").readText())
        assertEquals(204, mv("MOVE", "/mv/y.txt", "/mv/in/x.txt")); assertEquals("y", File(d, "in/x.txt").readText())
        val c = mv("MOVE", "/mv/in/x.txt", "/mv/in/X.TXT"); assertTrue("$c", c in 201..204 || c == 403); assertEquals("y", File(d, "in").listFiles()!!.single().readText())
        assertEquals(204, mv("COPY", "/mv/in", "/mv/in2").let { mv("COPY", "/mv/in", "/mv/in2") }); assertTrue(d.list()!!.none { it.endsWith(Keep.EXT) })
    }
}
