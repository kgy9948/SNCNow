// WebDAV (HTTP) + 브라우저용 웹 페이지 — 같은 포트. 소켓 위에 직접 구현 (Android 의존 없음)
package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** 서버 공통: 받기 스레드 + 연결마다 스레드 */
abstract class SocketServer(val port: Int, private val name: String) {
    private var ss: ServerSocket? = null
    protected val pool: ExecutorService = Executors.newCachedThreadPool { r -> Thread(r, name).apply { isDaemon = true } }
    private val active = AtomicInteger()
    private val conns = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    @Volatile var stopped = false; private set
    /** 실제로 연 포트 (0 을 주면 시험용으로 아무 포트) */
    val boundPort get() = ss?.localPort ?: port

    fun start() {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(port), 64)
        ss = s
        Thread({
            while (!stopped) {
                val c = try { s.accept() } catch (e: IOException) { if (stopped) break else continue }
                if (!Hub.allowIp(c.inetAddress, name) || active.get() >= 64) { runCatching { c.close() }; continue }
                active.incrementAndGet(); conns.add(c)
                pool.execute {
                    try { c.tcpNoDelay = true; serve(c) } catch (_: Throwable) { } finally {
                        runCatching { c.close() }; conns.remove(c); active.decrementAndGet()
                    }
                }
            }
        }, "$name-accept").apply { isDaemon = true }.start()
    }

    fun stop() {
        stopped = true
        runCatching { ss?.close() }
        conns.forEach { runCatching { it.close() } }
        pool.shutdownNow()
    }

    protected abstract fun serve(s: Socket)
}

class HttpServer(port: Int) : SocketServer(port, "WebDAV") {
    override fun serve(s: Socket) = HttpConn(s).run()
}

class HttpConn(private val sock: Socket) {
    private val ip = Net.ipText(sock.inetAddress)
    /** 활동 기록에 적을 이름 (보통은 주소, 이 앱의 자동 연결이면 '이 휴대폰') */
    private var who = ip
    private val ins = BufferedInputStream(CountIn(sock.getInputStream(), Hub.recv), 64 * 1024)
    private val out = BufferedOutputStream(CountOut(sock.getOutputStream(), Hub.sent), 64 * 1024)
    private lateinit var client: Client
    private lateinit var req: HttpReq
    private var body: InputStream = LimitedIn(ins, 0)
    private var hasBody = false
    private var expect100 = false
    private var sent100 = false
    private var closeAfter = false
    private var proto = "WebDAV"

    fun run() {
        client = Hub.open(ip, "HTTP")
        try {
            while (true) {
                sock.soTimeout = 120_000
                val r = try { HttpBits.readRequest(ins) } catch (e: HttpError) {
                    simple(e.code, e.message ?: ""); closeAfter = true; null
                } ?: break
                req = r
                client.last = System.currentTimeMillis()
                if (!handleOne()) break
                out.flush()
            }
            out.flush()
        } catch (_: SocketException) {
        } catch (_: IOException) {
        } finally { Hub.close(client) }
    }

    private fun handleOne(): Boolean {
        closeAfter = req.h("connection")?.contains("close", true) == true ||
            (req.version == "HTTP/1.0" && req.h("connection")?.contains("keep-alive", true) != true)
        val te = req.h("transfer-encoding")
        val cl = req.h("content-length")
        if (te != null && te.contains("chunked", true)) { body = ChunkedIn(ins); hasBody = true }
        else {
            val n = if (cl == null) 0L else cl.trim().toLongOrNull() ?: -1L
            if (n < 0) { simple(400, "bad content-length"); return false }
            body = LimitedIn(ins, n); hasBody = n > 0
        }
        expect100 = req.h("expect")?.contains("100-continue", true) == true
        sent100 = false
        val ua = req.h("user-agent") ?: ""
        proto = if (isBrowser(ua) && req.method in setOf("GET", "HEAD", "POST")) t("웹", "Web") else "WebDAV"
        if (client.proto != proto) { Hub.close(client); client = Hub.open(ip, proto).also { it.user = client.user } }

        try { dispatch() } catch (e: HttpError) { simple(e.code, e.message ?: "") }
        catch (e: SocketException) { return false }
        catch (e: IOException) { if (!sock.isClosed) runCatching { simple(500, e.message ?: "I/O error") }; return false }

        client.transfer = null
        // 다 안 읽은 본문: 작으면 마저 읽고, 크면 연결을 닫음
        val done = when (val b = body) { is LimitedIn -> b.done || (b.left < 256 * 1024 && (!expect100 || sent100) && drain(b)); is ChunkedIn -> b.done; else -> true }
        return done && !closeAfter
    }

    private fun drain(b: InputStream): Boolean = runCatching { val buf = ByteArray(8192); while (b.read(buf) >= 0) {}; true }.getOrDefault(false)

    private fun isBrowser(ua: String) = ua.startsWith("Mozilla/") && !ua.contains("Microsoft-WebDAV", true)

    // ───────── 응답 ─────────
    private fun head(code: Int, headers: List<Pair<String, String>>, len: Long?) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason(code)).append("\r\n")
        sb.append("Date: ").append(HttpBits.httpDate(System.currentTimeMillis())).append("\r\n")
        sb.append("Server: SyncPier-Android/").append(Hub.appVersion).append("\r\n")
        for ((k, v) in headers) sb.append(k).append(": ").append(v).append("\r\n")
        if (len != null) sb.append("Content-Length: ").append(len).append("\r\n") else closeAfter = true
        if (closeAfter) sb.append("Connection: close\r\n")
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun send(code: Int, type: String?, data: ByteArray, headers: List<Pair<String, String>> = emptyList()) {
        val h = ArrayList(headers); if (type != null) h.add("Content-Type" to type)
        head(code, h, data.size.toLong())
        if (!::req.isInitialized || req.method != "HEAD") out.write(data)
    }

    private fun simple(code: Int, msg: String, headers: List<Pair<String, String>> = emptyList()) {
        if (::req.isInitialized && req.method == "HEAD") { head(code, headers, 0); return }
        send(code, "text/plain; charset=utf-8", "$code ${reason(code)}${if (msg.isNotEmpty()) " — $msg" else ""}\n".toByteArray(), headers)
    }

    private fun reason(c: Int) = when (c) {
        100 -> "Continue"; 200 -> "OK"; 201 -> "Created"; 204 -> "No Content"; 206 -> "Partial Content"; 207 -> "Multi-Status"
        301 -> "Moved Permanently"; 304 -> "Not Modified"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"
        405 -> "Method Not Allowed"; 409 -> "Conflict"; 412 -> "Precondition Failed"; 415 -> "Unsupported Media Type"; 416 -> "Range Not Satisfiable"
        423 -> "Locked"; 431 -> "Request Header Fields Too Large"; 500 -> "Internal Server Error"; 503 -> "Service Unavailable"; 507 -> "Insufficient Storage"
        else -> "Status"
    }

    /** 본문 읽기 시작 (Expect: 100-continue 면 먼저 100 을 보냄) */
    private fun bodyIn(): InputStream {
        if (expect100 && !sent100) { out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); out.flush(); sent100 = true }
        return body
    }

    private fun smallBody(max: Int = 1 shl 20): ByteArray {
        if (!hasBody) return ByteArray(0)
        val b = ByteArrayOutputStream(); val buf = ByteArray(8192); val i = bodyIn()
        while (true) { val n = i.read(buf); if (n < 0) break; b.write(buf, 0, n); if (b.size() > max) throw HttpError(413, "body too large") }
        return b.toByteArray()
    }

    // ───────── 로그인 ─────────
    private fun challenge(stale: Boolean = false) {
        simple(401, t("로그인이 필요합니다", "Sign-in required"), listOf(
            "WWW-Authenticate" to "Basic realm=\"${Auth.REALM}\", charset=\"UTF-8\"",
            "WWW-Authenticate" to Auth.digestChallenge(stale)))
    }

    private fun authenticate(): Access? {
        val cfg = Hub.cfg
        val ah = req.h("authorization")
        if (ah != null) {
            if (ah.startsWith("Basic ", true)) {
                val dec = runCatching { String(Base64.getDecoder().decode(ah.substring(6).trim()), Charsets.UTF_8) }.getOrNull()
                if (dec != null && dec.contains(':')) Hub.login(dec.substringBefore(':'), dec.substringAfter(':'), sock.inetAddress, proto)?.let { return it }
                else Hub.fail("?", ip, proto)
            } else if (ah.startsWith("Digest ", true)) {
                val p = Auth.parseParams(ah.substring(7))
                val user = p["username"] ?: ""
                if (cfg.hasPassword && cfg.ha1.isNotEmpty() && user == cfg.user) {
                    when (Auth.verifyDigest(p, req.method, cfg.ha1)) {
                        Auth.DigestResult.OK -> return Hub.ok(Access(user, !cfg.readOnly, false), ip, proto)
                        Auth.DigestResult.STALE -> { challenge(true); return null }
                        Auth.DigestResult.BAD -> Hub.fail(user, ip, proto)
                    }
                } else Hub.fail(user, ip, proto)
            } else Hub.fail("?", ip, proto)
            if (Hub.guard.isBlocked(ip)) { closeAfter = true; simple(403, t("잠시 차단됨", "Temporarily blocked")); return null }
            challenge(); return null
        }
        if (cfg.guest && !req.q("login") && req.method in setOf("GET", "HEAD", "PROPFIND")) return Hub.ok(Hub.guestAccess(), ip, proto)
        challenge(); return null
    }

    // ───────── 요청 처리 ─────────
    private fun dispatch() {
        val m = req.method
        if (m == "OPTIONS") {
            head(200, davHeaders() + ("Allow" to ALLOW), 0); return
        }
        val acc = authenticate() ?: return
        client.user = acc.user
        who = whoName(acc, ip)
        val vfs = Hub.vfs ?: throw HttpError(503, "no shared folder")
        val f = vfs.resolve(req.path) ?: throw HttpError(403, t("공유 폴더 밖", "outside the shared folder"))
        val write = m in setOf("PUT", "DELETE", "MKCOL", "MOVE", "COPY", "PROPPATCH", "POST")
        if (write && !acc.write) {
            if (acc.guest) { challenge(); return }
            throw HttpError(403, t("읽기 전용", "read-only"))
        }
        when (m) {
            "GET", "HEAD" -> get(f, acc)
            "POST" -> post(f)
            "PROPFIND" -> propfind(f, vfs)
            "PROPPATCH" -> proppatch(f)
            "PUT" -> put(f)
            "DELETE" -> delete(f)
            "MKCOL" -> mkcol(f)
            "COPY", "MOVE" -> copyMove(f, vfs, m == "MOVE")
            "LOCK" -> lock(f, acc)
            "UNLOCK" -> head(204, emptyList(), 0)
            else -> simple(405, m, listOf("Allow" to ALLOW))
        }
    }

    private val ALLOW = "OPTIONS, GET, HEAD, POST, PUT, DELETE, PROPFIND, PROPPATCH, MKCOL, COPY, MOVE, LOCK, UNLOCK"
    private fun davHeaders() = listOf("DAV" to "1, 2", "MS-Author-Via" to "DAV", "Accept-Ranges" to "bytes")

    private fun etag(f: File) = "\"" + java.lang.Long.toHexString(f.length()) + "-" + java.lang.Long.toHexString(f.lastModified()) + "\""

    private fun get(f: File, acc: Access) {
        if (!f.exists()) throw HttpError(404, req.path)
        if (f.isDirectory) {
            if (req.q("zip")) return zip(f)
            if (req.method == "HEAD") { head(200, listOf("Content-Type" to "text/html; charset=utf-8"), 0); return }
            val lang = if ((req.h("accept-language") ?: "").trim().lowercase().startsWith("ko")) "ko" else "en"
            val html = Web.page(req.path, f, acc, lang, Hub.vfs!!.root.usableSpace)
            send(200, "text/html; charset=utf-8", html.toByteArray(), listOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff",
                "Content-Security-Policy" to "default-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src 'self' data:"))
            return
        }
        if (!f.canRead()) throw HttpError(403, t("읽을 수 없음", "cannot read"))
        val len = f.length()
        val tag = etag(f)
        val h = arrayListOf("Content-Type" to HttpBits.mime(f.name), "Accept-Ranges" to "bytes", "ETag" to tag, "Last-Modified" to HttpBits.httpDate(f.lastModified()))
        if (req.q("dl")) h.add("Content-Disposition" to disposition(f.name))
        if (req.h("if-none-match") == tag && req.h("range") == null) { head(304, h, 0); return }
        var range = HttpBits.parseRange(req.h("range"), len)
        val ifRange = req.h("if-range")
        if (range != null && ifRange != null && ifRange != tag && ifRange != HttpBits.httpDate(f.lastModified())) range = null
        if (range != null && range.isEmpty()) { simple(416, "", listOf("Content-Range" to "bytes */$len")); return }
        val start = range?.get(0) ?: 0L
        val end = range?.get(1) ?: (len - 1)
        val n = if (len == 0L) 0L else end - start + 1
        if (range != null) h.add("Content-Range" to "bytes $start-$end/$len")
        head(if (range != null) 206 else 200, h, n)
        if (req.method == "HEAD" || n == 0L) return
        if (start == 0L && Hub.once("dl|$ip|${req.path}", 60_000))
            Hub.log("download", t("$who 받음 ${req.path} (${Hub.fmtSize(len)})", "$who downloaded ${req.path} (${Hub.fmtSize(len)})"))
        FileInputStream(f).use { i ->
            if (start > 0) i.channel.position(start)
            client.transfer = "↓ " + f.name; client.total = n; client.done = 0
            copy(i, out, n)
        }
    }

    private fun disposition(name: String): String {
        val ascii = name.map { if (it.code in 0x20..0x7E && it != '"' && it != '\\') it else '_' }.joinToString("")
        return "attachment; filename=\"$ascii\"; filename*=UTF-8''" + HttpBits.pctEncode(name)
    }

    private fun copy(i: InputStream, o: OutputStream, max: Long): Long {
        val buf = ByteArray(128 * 1024)
        var left = max; var total = 0L
        while (left > 0) {
            val n = i.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            o.write(buf, 0, n); left -= n; total += n
            client.done = total; client.last = System.currentTimeMillis()
        }
        return total
    }

    // ── 브라우저 동작 (같은 출처 + X-SNCNow 헤더로 다른 사이트의 요청 위조를 막음) ──
    private fun post(dir: File) {
        if (req.h("x-sncnow") != "1") throw HttpError(403, "missing X-SNCNow header")
        val origin = req.h("origin")
        if (origin != null && origin != "null" && origin.substringAfter("://") != req.h("host")) throw HttpError(403, "cross-origin")
        if (!dir.isDirectory) throw HttpError(409, t("폴더가 아님", "not a folder"))
        when {
            req.q("upload") -> upload(dir)
            req.q("mkdir") -> {
                val name = Vfs.safeName(HttpBits.form(String(smallBody(), Charsets.UTF_8))["name"] ?: "") ?: throw HttpError(400, "name")
                val d = File(dir, name)
                if (!Hub.vfs!!.inside(d)) throw HttpError(403, "")
                if (d.exists()) throw HttpError(409, t("이미 있음", "already exists"))
                if (!d.mkdir()) throw HttpError(500, t("만들 수 없음", "cannot create"))
                Hub.log("upload", t("$who 새 폴더 ${Hub.vfs!!.virtualOf(d)}", "$who new folder ${Hub.vfs!!.virtualOf(d)}"))
                send(201, "application/json", "{\"ok\":true}".toByteArray())
            }
            req.q("delete") -> {
                val name = Vfs.safeName(HttpBits.form(String(smallBody(), Charsets.UTF_8))["name"] ?: "") ?: throw HttpError(400, "name")
                val d = File(dir, name)
                if (!Hub.vfs!!.inside(d) || !Files.exists(d.toPath(), LinkOption.NOFOLLOW_LINKS)) throw HttpError(404, "")
                if (!deleteTree(d)) throw HttpError(500, t("지울 수 없음", "cannot delete"))
                Hub.log("delete", t("$who 지움 ${Hub.vfs!!.virtualOf(d)}", "$who deleted ${Hub.vfs!!.virtualOf(d)}"))
                send(200, "application/json", "{\"ok\":true}".toByteArray())
            }
            req.q("rename") -> {
                val p = HttpBits.form(String(smallBody(), Charsets.UTF_8))
                val a = File(dir, Vfs.safeName(p["from"] ?: "") ?: throw HttpError(400, "from"))
                val b = File(dir, Vfs.safeName(p["to"] ?: "") ?: throw HttpError(400, "to"))
                if (!Hub.vfs!!.inside(a) || !Hub.vfs!!.inside(b) || !a.exists()) throw HttpError(404, "")
                if (b.exists()) throw HttpError(409, t("이미 있음", "already exists"))
                if (!a.renameTo(b)) throw HttpError(500, t("이름을 바꿀 수 없음", "cannot rename"))
                Hub.log("upload", t("$who 이름 바꿈 ${a.name} → ${b.name}", "$who renamed ${a.name} → ${b.name}"))
                send(200, "application/json", "{\"ok\":true}".toByteArray())
            }
            else -> throw HttpError(400, "unknown action")
        }
    }

    private fun upload(dir: File) {
        val ct = req.h("content-type") ?: ""
        val b = Regex("boundary=(\"?)([^\";]+)\\1", RegexOption.IGNORE_CASE).find(ct)?.groupValues?.get(2) ?: throw HttpError(400, "no boundary")
        val mp = Multipart(bodyIn(), b)
        var count = 0
        var bytes = 0L
        while (true) {
            val part = mp.nextPart() ?: break
            val fn = part.filename ?: continue
            val name = Vfs.safeName(fn) ?: continue
            val target = unique(dir, name)
            if (!Hub.vfs!!.inside(target)) throw HttpError(403, "")
            val tmp = File(dir, ".${target.name.take(80)}.${Integer.toHexString(System.identityHashCode(this))}.snpart")
            client.transfer = "↑ " + target.name; client.total = -1; client.done = 0
            var ok = false
            try {
                FileOutputStream(tmp).use { o -> ok = mp.readContent(o) { n -> client.done += n; client.last = System.currentTimeMillis() } }
                if (!ok) throw IOException("upload interrupted")
                if (!tmp.renameTo(target)) throw IOException("rename failed")
            } finally { if (!ok) tmp.delete() }
            count++; bytes += target.length()
            Hub.log("upload", t("$who 올림 ${Hub.vfs!!.virtualOf(target)} (${Hub.fmtSize(target.length())})", "$who uploaded ${Hub.vfs!!.virtualOf(target)} (${Hub.fmtSize(target.length())})"))
        }
        send(200, "application/json", "{\"ok\":true,\"files\":$count,\"bytes\":$bytes}".toByteArray())
    }

    /** 같은 이름이 있으면 "이름 (1).확장자" */
    private fun unique(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.', name); val ext = if (name.contains('.') && !name.startsWith('.')) "." + name.substringAfterLast('.') else ""
        val b = if (ext.isEmpty()) name else base
        var i = 1
        while (f.exists()) f = File(dir, "$b ($i)$ext").also { i++ }
        return f
    }

    private fun zip(dir: File) {
        val name = (if (req.path == "/") "SyncPier" else dir.name) + ".zip"
        head(200, listOf("Content-Type" to "application/zip", "Content-Disposition" to disposition(name), "Cache-Control" to "no-store"), null)
        if (req.method == "HEAD") return
        Hub.log("download", t("$who ZIP 으로 받음 ${req.path}", "$who downloaded ${req.path} as ZIP"))
        client.transfer = "↓ $name"; client.total = -1; client.done = 0
        val z = ZipOutputStream(object : OutputStream() {
            override fun write(b: Int) { out.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); client.done += len; client.last = System.currentTimeMillis() }
            override fun flush() { out.flush() }
        })
        val buf = ByteArray(128 * 1024)
        fun walk(d: File, prefix: String) {
            val list = d.listFiles() ?: return
            if (list.isEmpty() && prefix.isNotEmpty()) { z.putNextEntry(ZipEntry(prefix).apply { time = d.lastModified() }); z.closeEntry() }
            for (c in list.sortedBy { it.name }) {
                if (Files.isSymbolicLink(c.toPath())) continue
                if (c.isDirectory) walk(c, prefix + c.name + "/")
                else if (c.canRead()) {
                    z.setLevel(if (HttpBits.compressed(c.name)) Deflater.NO_COMPRESSION else Deflater.BEST_SPEED)
                    z.putNextEntry(ZipEntry(prefix + c.name).apply { time = c.lastModified() })
                    runCatching { FileInputStream(c).use { i -> while (true) { val n = i.read(buf); if (n < 0) break; z.write(buf, 0, n) } } }
                    z.closeEntry()
                }
            }
        }
        walk(dir, "")
        z.finish(); out.flush()
        closeAfter = true
    }

    // ───────── WebDAV ─────────
    private fun propfind(f: File, vfs: Vfs) {
        smallBody()   // 요청한 속성과 상관없이 늘 같은 속성을 돌려줌 (allprop)
        if (!Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS) || !f.exists()) throw HttpError(404, req.path)
        val depth = req.h("depth")?.trim() ?: "1"
        val sb = StringBuilder(4096)
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:multistatus xmlns:D=\"DAV:\">\n")
        entry(sb, f, req.path, true, vfs)
        if (f.isDirectory && depth != "0") {
            val base = if (req.path == "/") "" else req.path
            f.listFiles()?.forEach { c -> if (vfs.inside(c) && !Keep.hidden(c)) entry(sb, c, "$base/${c.name}", false, vfs) }
        }
        sb.append("</D:multistatus>\n")
        send(207, "application/xml; charset=utf-8", sb.toString().toByteArray(Charsets.UTF_8), davHeaders())
    }

    private fun entry(sb: StringBuilder, f: File, v: String, self: Boolean, vfs: Vfs) {
        val dir = f.isDirectory
        val mt = f.lastModified()
        sb.append("<D:response><D:href>").append(HttpBits.xml(HttpBits.encodePath(v, dir))).append("</D:href><D:propstat><D:prop>")
        sb.append("<D:displayname>").append(HttpBits.xml(if (v == "/") Hub.deviceName else f.name)).append("</D:displayname>")
        if (dir) sb.append("<D:resourcetype><D:collection/></D:resourcetype>")
        else {
            sb.append("<D:resourcetype/><D:getcontentlength>").append(f.length()).append("</D:getcontentlength>")
            sb.append("<D:getcontenttype>").append(HttpBits.xml(HttpBits.mime(f.name).substringBefore(';'))).append("</D:getcontenttype>")
            sb.append("<D:getetag>").append(HttpBits.xml(etag(f))).append("</D:getetag>")
        }
        sb.append("<D:getlastmodified>").append(HttpBits.httpDate(mt)).append("</D:getlastmodified>")
        sb.append("<D:creationdate>").append(HttpBits.isoDate(mt)).append("</D:creationdate>")
        sb.append("<D:supportedlock><D:lockentry><D:lockscope><D:exclusive/></D:lockscope><D:locktype><D:write/></D:locktype></D:lockentry>")
            .append("<D:lockentry><D:lockscope><D:shared/></D:lockscope><D:locktype><D:write/></D:locktype></D:lockentry></D:supportedlock><D:lockdiscovery/>")
        if (self && v == "/") {
            val free = vfs.root.usableSpace; val total = vfs.root.totalSpace
            sb.append("<D:quota-available-bytes>").append(free).append("</D:quota-available-bytes>")
            sb.append("<D:quota-used-bytes>").append(maxOf(0, total - free)).append("</D:quota-used-bytes>")
        }
        sb.append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>\n")
    }

    private fun parseXml(b: ByteArray): org.w3c.dom.Document? {
        if (b.isEmpty()) return null
        if (String(b, Charsets.UTF_8).contains("<!DOCTYPE", true)) throw HttpError(400, "DTD not allowed")
        val fac = DocumentBuilderFactory.newInstance()
        fac.isNamespaceAware = true
        runCatching { fac.isExpandEntityReferences = false }
        return runCatching { fac.newDocumentBuilder().parse(b.inputStream()) }.getOrNull()
    }

    /** 속성 바꾸기: 수정 시각만 실제로 반영, 나머지는 받은 척 (Windows 탐색기가 복사 뒤 보냄) */
    private fun proppatch(f: File) {
        val doc = parseXml(smallBody())
        if (!f.exists()) throw HttpError(404, req.path)
        val props = ArrayList<Element>()
        doc?.documentElement?.let { root ->
            val sets = root.getElementsByTagNameNS("DAV:", "prop")
            for (i in 0 until sets.length) {
                val p = sets.item(i) as Element
                var c = p.firstChild
                while (c != null) { if (c is Element) props.add(c); c = c.nextSibling }
            }
        }
        for (p in props) {
            if (p.localName == "Win32LastModifiedTime" || p.localName == "getlastmodified")
                HttpBits.parseHttpDate(p.textContent ?: "")?.let { f.setLastModified(it) }
        }
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:multistatus xmlns:D=\"DAV:\"><D:response><D:href>")
        sb.append(HttpBits.xml(HttpBits.encodePath(req.path, f.isDirectory))).append("</D:href><D:propstat><D:prop>")
        for (p in props) {
            val ns = p.namespaceURI ?: ""
            sb.append("<x:").append(p.localName).append(" xmlns:x=\"").append(HttpBits.xml(ns)).append("\"/>")
        }
        sb.append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>\n")
        send(207, "application/xml; charset=utf-8", sb.toString().toByteArray())
    }

    private fun put(f: File) {
        if (f.isDirectory) throw HttpError(405, t("폴더에는 쓸 수 없음", "is a folder"))
        val parent = f.parentFile
        if (parent == null || !parent.isDirectory) throw HttpError(409, t("상위 폴더가 없음", "parent folder missing"))
        val existed = f.exists()
        val tmp = File(parent, ".${f.name.take(80)}.${Integer.toHexString(System.identityHashCode(this))}.snpart")
        client.transfer = "↑ " + f.name; client.total = req.h("content-length")?.toLongOrNull() ?: -1; client.done = 0
        var ok = false
        try {
            FileOutputStream(tmp).use { o -> copy(bodyIn(), o, Long.MAX_VALUE) }
            ok = when (val b = body) { is LimitedIn -> b.done; is ChunkedIn -> b.done; else -> true }
            if (!ok) throw IOException("upload interrupted")
            // 있던 파일은 이 순간에만 바뀜 (먼저 지우지 않음)
            if (runCatching { Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }.isFailure) { ok = false; throw HttpError(500, t("저장할 수 없음", "cannot save")) }
        } finally { if (!ok) tmp.delete() }
        val len = f.length()
        if (len > 0 && Hub.once("up|$ip|${req.path}|$len", 30_000))
            Hub.log("upload", t("$who 올림 ${req.path} (${Hub.fmtSize(len)})", "$who uploaded ${req.path} (${Hub.fmtSize(len)})"))
        head(if (existed) 204 else 201, listOf("ETag" to etag(f)), 0)
    }

    private fun delete(f: File) {
        if (req.path == "/") throw HttpError(403, t("공유 폴더 자체는 지울 수 없음", "cannot delete the shared folder"))
        if (!Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) throw HttpError(404, req.path)
        if (!deleteTree(f)) throw HttpError(500, t("지울 수 없음", "cannot delete"))
        Hub.log("delete", t("$who 지움 ${req.path}", "$who deleted ${req.path}"))
        head(204, emptyList(), 0)
    }

    private fun mkcol(f: File) {
        if (hasBody) { smallBody(); throw HttpError(415, "") }
        if (Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) throw HttpError(405, t("이미 있음", "already exists"))
        if (f.parentFile?.isDirectory != true) throw HttpError(409, t("상위 폴더가 없음", "parent folder missing"))
        if (!f.mkdir()) throw HttpError(500, t("만들 수 없음", "cannot create"))
        if (Hub.once("mk|$ip|${req.path}", 30_000)) Hub.log("upload", t("$who 새 폴더 ${req.path}", "$who new folder ${req.path}"))
        head(201, emptyList(), 0)
    }

    private fun copyMove(f: File, vfs: Vfs, move: Boolean) {
        smallBody()
        val dp = HttpBits.destPath(req.h("destination") ?: throw HttpError(400, "no Destination")) ?: throw HttpError(403, "bad Destination")
        val d = vfs.resolve(dp) ?: throw HttpError(403, t("공유 폴더 밖", "outside the shared folder"))
        if (!Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) throw HttpError(404, req.path)
        if (req.path == "/" || dp == "/") throw HttpError(403, "")
        if (dp == req.path) throw HttpError(403, t("같은 위치", "same location"))
        if (f.isDirectory && (dp + "/").startsWith(req.path + "/")) throw HttpError(409, t("자기 안으로는 옮길 수 없음", "cannot copy into itself"))
        if (d.parentFile?.isDirectory != true) throw HttpError(409, t("상위 폴더가 없음", "parent folder missing"))
        val overwrite = req.h("overwrite")?.trim()?.uppercase() != "F"
        val existed = Files.exists(d.toPath(), LinkOption.NOFOLLOW_LINKS)
        if (existed) {
            // 휴대폰 저장소는 대소문자를 가리지 않음: 이름만 다르고 같은 파일이면 덮을 것이 곧 원본
            if (Files.isSameFile(f.toPath(), d.toPath())) { if (!move || !f.renameTo(d)) throw HttpError(403, t("같은 위치", "same location")); head(201, emptyList(), 0); return }
            if (!overwrite) throw HttpError(412, t("이미 있음", "already exists"))
            var up = f.parentFile; while (up != null) { if (up.exists() && Files.isSameFile(up.toPath(), d.toPath())) throw HttpError(409, t("원본을 품은 폴더로는 옮길 수 없음", "the target contains the source")); up = up.parentFile }
        }
        fun work() { if (!move) copyTree(f, d) else if (!f.renameTo(d)) { copyTree(f, d); if (!deleteTree(f)) throw HttpError(500, t("원본을 지울 수 없음", "cannot remove source")) } }
        if (existed) Keep.replacing(d) { work() } else work()
        if (move) {
            Hub.log("upload", t("$who 옮김 ${req.path} → $dp", "$who moved ${req.path} → $dp"))
        } else {
            Hub.log("upload", t("$who 복사 ${req.path} → $dp", "$who copied ${req.path} → $dp"))
        }
        head(if (existed) 204 else 201, emptyList(), 0)
    }

    private fun copyTree(a: File, b: File) {
        if (Files.isSymbolicLink(a.toPath())) return
        if (a.isDirectory) {
            if (!b.isDirectory && !b.mkdir()) throw HttpError(500, t("만들 수 없음", "cannot create"))
            a.listFiles()?.forEach { copyTree(it, File(b, it.name)) }
        } else {
            FileInputStream(a).use { i -> FileOutputStream(b).use { o -> i.copyTo(o, 128 * 1024) } }
            b.setLastModified(a.lastModified())
        }
    }

    /** 잠금은 흉내만 (Windows · macOS · Office 는 잠금이 돼야 씀) */
    private fun lock(f: File, acc: Access) {
        val b = smallBody()
        var code = 200
        if (!Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            if (!acc.write) { if (acc.guest) { challenge(); return }; throw HttpError(403, t("읽기 전용", "read-only")) }
            if (f.parentFile?.isDirectory != true) throw HttpError(409, "")
            if (!f.createNewFile()) throw HttpError(500, "")
            code = 201
        }
        val owner = Regex("<(?:[A-Za-z0-9_]+:)?owner[^>]*>(.*?)</(?:[A-Za-z0-9_]+:)?owner>", RegexOption.DOT_MATCHES_ALL)
            .find(String(b, Charsets.UTF_8))?.groupValues?.get(1)?.takeIf { !it.contains("<!") && it.length < 2000 } ?: ""
        val ifh = req.h("if") ?: ""
        val token = Regex("<(opaquelocktoken:[^>]+)>").find(ifh)?.groupValues?.get(1) ?: ("opaquelocktoken:" + UUID.randomUUID())
        val depth = req.h("depth")?.trim()?.takeIf { it == "0" } ?: "infinity"
        val xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:prop xmlns:D=\"DAV:\"><D:lockdiscovery><D:activelock>" +
            "<D:locktype><D:write/></D:locktype><D:lockscope><D:exclusive/></D:lockscope><D:depth>$depth</D:depth>" +
            "<D:owner>$owner</D:owner><D:timeout>Second-3600</D:timeout><D:locktoken><D:href>$token</D:href></D:locktoken>" +
            "<D:lockroot><D:href>${HttpBits.xml(HttpBits.encodePath(req.path, f.isDirectory))}</D:href></D:lockroot></D:activelock></D:lockdiscovery></D:prop>\n"
        send(code, "application/xml; charset=utf-8", xml.toByteArray(), listOf("Lock-Token" to "<$token>"))
    }
}
