// HTTP 요청 읽기 · 경로 인코딩 · Range · 본문 스트림 · multipart (Android 의존 없음)
package com.namulabs.servernow

import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class HttpError(val code: Int, msg: String) : IOException(msg)

class HttpReq(val method: String, val target: String, val path: String, val query: String?, val version: String, val headers: Map<String, String>) {
    fun h(n: String) = headers[n.lowercase()]
    /** "?zip" · "?upload&x=1" 의 키 */
    fun q(key: String) = query != null && query.split('&').any { it.substringBefore('=') == key }
}

object HttpBits {
    private const val MAX_LINE = 16 * 1024
    private const val MAX_HEAD = 64 * 1024

    /** \n 까지 한 줄 (끝의 \r 제거). 처음부터 끝이면 null */
    fun readLine(ins: InputStream, max: Int = MAX_LINE): String? {
        val b = ByteArrayOutputStream(128)
        while (true) {
            val c = ins.read()
            if (c < 0) { if (b.size() == 0) return null; break }
            if (c == '\n'.code) break
            if (b.size() >= max) throw HttpError(431, "line too long")
            b.write(c)
        }
        val a = b.toByteArray()
        val n = if (a.isNotEmpty() && a[a.size - 1] == '\r'.code.toByte()) a.size - 1 else a.size
        return String(a, 0, n, Charsets.UTF_8)
    }

    fun readRequest(ins: InputStream): HttpReq? {
        var line = readLine(ins) ?: return null
        while (line.isEmpty()) line = readLine(ins) ?: return null   // 요청 사이 빈 줄 허용
        val p = line.split(' ')
        if (p.size != 3 || !p[2].startsWith("HTTP/")) throw HttpError(400, "bad request line")
        val headers = HashMap<String, String>()
        var total = 0
        while (true) {
            val h = readLine(ins) ?: throw HttpError(400, "eof in headers")
            if (h.isEmpty()) break
            total += h.length
            if (total > MAX_HEAD || headers.size > 100) throw HttpError(431, "headers too large")
            val i = h.indexOf(':'); if (i <= 0) continue
            val k = h.substring(0, i).trim().lowercase(); val v = h.substring(i + 1).trim()
            headers[k] = if (headers.containsKey(k)) headers[k] + ", " + v else v
        }
        var target = p[1]
        // 절대 URL 형태 (프록시식) 도 받음
        if (target.startsWith("http://", true) || target.startsWith("https://", true)) target = target.substringAfter("://").let { r -> r.indexOf('/').let { if (it < 0) "/" else r.substring(it) } }
        val raw = target.substringBefore('?')
        val query = if (target.contains('?')) target.substringAfter('?') else null
        val dec = pctDecode(raw) ?: throw HttpError(400, "bad path")
        val norm = Vfs.normalize(dec) ?: throw HttpError(403, "path outside root")
        return HttpReq(p[0].uppercase(), target, norm, query, p[2], headers)
    }

    fun pctDecode(s: String): String? {
        if (!s.contains('%')) return s
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%') {
                if (i + 2 >= s.length) return null
                val v = s.substring(i + 1, i + 3).toIntOrNull(16) ?: return null
                out.write(v); i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8)); i++
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun unreserved(b: Int) = b in 'a'.code..'z'.code || b in 'A'.code..'Z'.code || b in '0'.code..'9'.code || b == '-'.code || b == '.'.code || b == '_'.code || b == '~'.code

    fun pctEncode(s: String): String {
        val sb = StringBuilder()
        for (byte in s.toByteArray(Charsets.UTF_8)) {
            val b = byte.toInt() and 0xFF
            if (unreserved(b)) sb.append(b.toChar()) else sb.append('%').append("%02X".format(b))
        }
        return sb.toString()
    }

    /** "/a b/c" → "/a%20b/c" (+ 폴더면 끝에 /) */
    fun encodePath(v: String, dir: Boolean = false): String {
        val e = v.split('/').filter { it.isNotEmpty() }.joinToString("/") { pctEncode(it) }
        return "/" + e + if (dir && e.isNotEmpty()) "/" else ""
    }

    fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    /** Range: bytes=a-b → [start, end] (끝 포함). 헤더가 없거나 해석 불가면 null(전체), 범위가 파일 밖이면 빈 배열(416) */
    fun parseRange(h: String?, len: Long): LongArray? {
        if (h == null || !h.trim().startsWith("bytes=", true)) return null
        val spec = h.trim().substring(6).trim()
        if (spec.contains(',')) return null   // 여러 범위는 지원 안 함 → 전체
        val a = spec.substringBefore('-').trim(); val b = spec.substringAfter('-', "").trim()
        if (a.isEmpty()) {
            val n = b.toLongOrNull() ?: return null
            if (n <= 0) return LongArray(0)
            if (len == 0L) return LongArray(0)
            return longArrayOf(maxOf(0, len - n), len - 1)
        }
        val s = a.toLongOrNull() ?: return null
        if (s < 0 || s >= len) return LongArray(0)
        val e = if (b.isEmpty()) len - 1 else (b.toLongOrNull() ?: return null).coerceAtMost(len - 1)
        if (e < s) return null
        return longArrayOf(s, e)
    }

    /** Destination: http://host:port/a%20b → "/a b" */
    fun destPath(dest: String): String? {
        var d = dest.trim()
        if (d.startsWith("http://", true) || d.startsWith("https://", true)) {
            val r = d.substringAfter("://")
            d = r.indexOf('/').let { if (it < 0) "/" else r.substring(it) }
        }
        d = d.substringBefore('?')
        return Vfs.normalize(pctDecode(d) ?: return null)
    }

    private val httpFmt = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).withZone(ZoneOffset.UTC)
    fun httpDate(ms: Long): String = httpFmt.format(Instant.ofEpochMilli(ms))
    fun isoDate(ms: Long): String = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(ms / 1000 * 1000))
    fun parseHttpDate(s: String): Long? = runCatching { ZonedDateTime.parse(s.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { Instant.parse(s.trim()).toEpochMilli() }.getOrNull()

    fun form(body: String): Map<String, String> = body.split('&').filter { it.contains('=') }.associate {
        (pctDecode(it.substringBefore('=').replace('+', ' ')) ?: "") to (pctDecode(it.substringAfter('=').replace('+', ' ')) ?: "")
    }

    fun mime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "txt", "log", "md", "csv", "ini", "srt" -> "text/plain; charset=utf-8"
        "html", "htm" -> "text/html; charset=utf-8"
        "css" -> "text/css"; "js" -> "text/javascript"; "json" -> "application/json"; "xml" -> "application/xml"
        "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "gif" -> "image/gif"; "webp" -> "image/webp"; "heic" -> "image/heic"; "svg" -> "image/svg+xml"; "bmp" -> "image/bmp"
        "mp4", "m4v" -> "video/mp4"; "webm" -> "video/webm"; "mkv" -> "video/x-matroska"; "mov" -> "video/quicktime"; "3gp" -> "video/3gpp"
        "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "aac" -> "audio/aac"; "flac" -> "audio/flac"; "wav" -> "audio/wav"; "ogg", "opus" -> "audio/ogg"
        "pdf" -> "application/pdf"; "zip" -> "application/zip"; "apk" -> "application/vnd.android.package-archive"
        else -> "application/octet-stream"
    }

    /** 다시 압축해 봐야 줄지 않는 파일 */
    fun compressed(name: String) = name.substringAfterLast('.', "").lowercase() in setOf(
        "jpg", "jpeg", "png", "gif", "webp", "heic", "mp4", "m4v", "webm", "mkv", "mov", "3gp", "mp3", "m4a", "aac", "flac", "ogg", "opus",
        "zip", "7z", "rar", "gz", "xz", "apk", "pdf", "docx", "xlsx", "pptx")
}

/** Content-Length 만큼만 읽음 */
class LimitedIn(private val src: InputStream, var left: Long) : InputStream() {
    override fun read(): Int { if (left <= 0) return -1; val c = src.read(); if (c >= 0) left-- else throw IOException("eof"); return c }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left <= 0) return -1
        val n = src.read(b, off, minOf(len.toLong(), left).toInt())
        if (n < 0) throw IOException("connection closed early")
        left -= n; return n
    }
    val done get() = left <= 0
}

/** Transfer-Encoding: chunked */
class ChunkedIn(private val src: InputStream) : InputStream() {
    private var left = 0L
    var done = false; private set
    private fun next(): Boolean {
        if (done) return false
        val line = HttpBits.readLine(src) ?: throw IOException("eof")
        val size = line.substringBefore(';').trim().toLongOrNull(16) ?: throw HttpError(400, "bad chunk")
        if (size == 0L) { while (true) { val t = HttpBits.readLine(src) ?: break; if (t.isEmpty()) break }; done = true; return false }
        left = size; return true
    }
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) <= 0) -1 else b[0].toInt() and 0xFF }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left == 0L) {
            if (done) return -1
            if (!next()) return -1
        }
        val n = src.read(b, off, minOf(len.toLong(), left).toInt())
        if (n < 0) throw IOException("eof")
        left -= n
        if (left == 0L) HttpBits.readLine(src)   // 조각 끝 \r\n
        return n
    }
}

class CountIn(src: InputStream, private val c: AtomicLong) : FilterInputStream(src) {
    override fun read(): Int { val r = super.read(); if (r >= 0) c.incrementAndGet(); return r }
    override fun read(b: ByteArray, off: Int, len: Int): Int { val n = `in`.read(b, off, len); if (n > 0) c.addAndGet(n.toLong()); return n }
}

class CountOut(dst: OutputStream, private val c: AtomicLong) : FilterOutputStream(dst) {
    override fun write(b: Int) { out.write(b); c.incrementAndGet() }
    override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); c.addAndGet(len.toLong()) }
}

/** multipart/form-data 를 메모리에 다 올리지 않고 조각마다 흘려 읽음 */
class Multipart(private val src: InputStream, boundary: String) {
    private val delim = ("\r\n--$boundary").toByteArray(Charsets.ISO_8859_1)
    private val buf = ByteArray(64 * 1024 + delim.size * 2)
    private var start = 0
    private var end = 0
    private var eof = false
    private var finished = false

    class Part(val headers: Map<String, String>) {
        val disposition get() = headers["content-disposition"] ?: ""
        val name get() = param("name")
        val filename get() = param("filename")
        private fun param(k: String): String? {
            val m = Regex("(?:^|;)\\s*" + k + "=(\"((?:[^\"\\\\]|\\\\.)*)\"|[^;]*)", RegexOption.IGNORE_CASE).find(disposition) ?: return null
            return (m.groups[2]?.value ?: m.groups[1]!!.value.trim()).replace("\\\"", "\"").replace("%22", "\"")
        }
    }

    init {
        // 맨 앞의 "--boundary" 도 "\r\n--boundary" 로 찾을 수 있게 \r\n 을 앞에 붙여 둠
        buf[0] = '\r'.code.toByte(); buf[1] = '\n'.code.toByte(); end = 2
    }

    private fun fill(): Boolean {
        if (eof) return false
        if (start > 0) { System.arraycopy(buf, start, buf, 0, end - start); end -= start; start = 0 }
        if (end == buf.size) return true
        val n = src.read(buf, end, buf.size - end)
        if (n < 0) { eof = true; return false }
        end += n; return true
    }

    private fun indexOfDelim(): Int {
        var i = start
        val last = end - delim.size
        outer@ while (i <= last) {
            for (j in delim.indices) if (buf[i + j] != delim[j]) { i++; continue@outer }
            return i
        }
        return -1
    }

    /** 다음 구분선까지 out 으로 (null 이면 버림). 구분선을 찾으면 true */
    private fun copyPart(out: OutputStream?, onBytes: (Int) -> Unit = {}): Boolean {
        while (true) {
            val i = indexOfDelim()
            if (i >= 0) {
                if (i > start) { out?.write(buf, start, i - start); onBytes(i - start) }
                start = i + delim.size
                return true
            }
            val safe = end - (delim.size - 1)
            if (safe > start) { out?.write(buf, start, safe - start); onBytes(safe - start); start = safe }
            if (!fill()) return false
        }
    }

    private fun readByte(): Int {
        if (start >= end && !fill()) return -1
        if (start >= end) return -1
        return buf[start++].toInt() and 0xFF
    }

    private fun readLine(): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = readByte()
            if (c < 0) return if (b.size() == 0) null else b.toString("UTF-8")
            if (c == '\n'.code) break
            if (b.size() > 16384) throw HttpError(400, "multipart header too long")
            b.write(c)
        }
        return b.toString("UTF-8").trimEnd('\r')
    }

    private var first = true
    private fun begin(): Part? {
        if (first) { first = false; if (!copyPart(null)) { finished = true; return null } }
        return nextAfterDelim()
    }

    private fun nextAfterDelim(): Part? {
        if (finished) return null
        val a = readByte(); val b = readByte()
        if (a == '-'.code && b == '-'.code) { finished = true; return null }
        if (a < 0 || b < 0) { finished = true; return null }
        if (!(a == '\r'.code && b == '\n'.code)) { readLine() }
        val h = HashMap<String, String>()
        while (true) {
            val line = readLine() ?: throw HttpError(400, "multipart eof")
            if (line.isEmpty()) break
            val i = line.indexOf(':'); if (i > 0) h[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }
        return Part(h)
    }

    private var pending = false

    /** 다음 조각 머리 (끝이면 null). 내용은 copyPart 로 읽음 — 안 읽었으면 건너뜀 */
    fun nextPart(): Part? {
        if (pending) { pending = false; if (!copyPart(null)) { finished = true; return null } }
        val p = if (first) begin() else nextAfterDelim()
        pending = p != null
        return p
    }

    /** 지금 조각의 내용을 out 으로. 구분선까지 다 읽었으면 true (아니면 본문이 중간에 끊김) */
    fun readContent(out: OutputStream?, onBytes: (Int) -> Unit = {}): Boolean { pending = false; return copyPart(out, onBytes) }
}
