// FTP 서버 (수동 모드 PASV · EPSV 만, UTF-8). 소켓 위에 직접 구현 (Android 의존 없음)
package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

class FtpServer(port: Int, val pasvFrom: Int, val pasvTo: Int) : SocketServer(port, "FTP") {
    override fun serve(s: Socket) = FtpSession(s, this).run()
}

object FtpFmt {
    private val mdtm = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
    private val recent = DateTimeFormatter.ofPattern("MMM dd HH:mm", Locale.US).withZone(ZoneId.systemDefault())
    private val old = DateTimeFormatter.ofPattern("MMM dd  yyyy", Locale.US).withZone(ZoneId.systemDefault())

    fun mdtm(ms: Long): String = mdtm.format(Instant.ofEpochMilli(ms))
    fun parseMdtm(s: String): Long? = runCatching {
        LocalDateTime.parse(s.trim().take(14), DateTimeFormatter.ofPattern("yyyyMMddHHmmss")).toInstant(ZoneOffset.UTC).toEpochMilli()
    }.getOrNull()

    /** ls -l 형식 한 줄 */
    fun listLine(f: File, write: Boolean, now: Long = System.currentTimeMillis()): String {
        val dir = f.isDirectory
        val perm = (if (dir) "d" else "-") + "r" + (if (write) "w" else "-") + (if (dir) "x" else "-") + "r-" + (if (dir) "x" else "-") + "r-" + (if (dir) "x" else "-")
        val mt = f.lastModified()
        val date = if (mt > now - 180L * 86400_000 && mt < now + 86400_000) recent.format(Instant.ofEpochMilli(mt)) else old.format(Instant.ofEpochMilli(mt))
        return "%s 1 android android %13d %s %s".format(Locale.US, perm, if (dir) 0L else f.length(), date, f.name)
    }

    /** MLSD · MLST 사실 목록 */
    fun facts(f: File, write: Boolean, name: String, type: String? = null): String {
        val dir = f.isDirectory
        val sb = StringBuilder()
        sb.append("type=").append(type ?: if (dir) "dir" else "file").append(';')
        if (!dir) sb.append("size=").append(f.length()).append(';')
        sb.append("modify=").append(mdtm(f.lastModified())).append(';')
        sb.append("perm=").append(if (dir) (if (write) "elcmpfd" else "el") else (if (write) "radfw" else "r")).append(';')
        sb.append(' ').append(name)
        return sb.toString()
    }

    /** "LIST -la sub" → 옵션 빼고 경로만 */
    fun listArg(arg: String): String {
        var a = arg.trim()
        while (a.startsWith("-")) { val sp = a.indexOf(' '); a = if (sp < 0) "" else a.substring(sp + 1).trim() }
        return a
    }

    /** "|||50001|" · "(1,2,3,4,195,81)" 를 만드는 쪽 */
    fun pasvReply(addr: ByteArray, port: Int) =
        "227 Entering Passive Mode (${addr.joinToString(",") { (it.toInt() and 0xFF).toString() }},${port shr 8},${port and 0xFF})"
}

class FtpSession(private val sock: Socket, private val srv: FtpServer) {
    private val ip = Net.ipText(sock.inetAddress)
    /** 활동 기록에 적을 이름 (보통은 주소, 이 앱의 자동 연결이면 '이 휴대폰') */
    private var who = ip
    private val ins = BufferedInputStream(CountIn(sock.getInputStream(), Hub.recv))
    private val out = BufferedOutputStream(CountOut(sock.getOutputStream(), Hub.sent))
    private val client = Hub.open(ip, "FTP")
    private var user: String? = null
    private var acc: Access? = null
    private var cwd = "/"
    private var rest = 0L
    private var rnfr: File? = null
    private var pasv: ServerSocket? = null

    /** 상대 프로그램이 끊고 갔는지 */
    private fun gone(): Boolean {
        Thread.sleep(60)
        val t = sock.soTimeout
        return try { sock.soTimeout = 1; ins.mark(1); val b = ins.read(); ins.reset(); b < 0 } catch (_: SocketTimeoutException) { false } catch (_: IOException) { true } finally { runCatching { sock.soTimeout = t } }
    }
    private fun reply(s: String) { out.write((s + "\r\n").toByteArray(Charsets.UTF_8)); out.flush() }

    fun run() {
        try {
            sock.soTimeout = 15 * 60_000
            reply("220 SyncPier for Android ready")
            while (true) {
                val line = try { HttpBits.readLine(ins, 8192) } catch (e: SocketTimeoutException) { reply("421 Timeout"); null } ?: break
                client.last = System.currentTimeMillis()
                val cmd = line.substringBefore(' ').trim().uppercase()
                val arg = if (line.contains(' ')) line.substringAfter(' ') else ""
                if (!command(cmd, arg)) break
            }
        } catch (_: IOException) {
        } finally {
            runCatching { pasv?.close() }
            Hub.close(client)
        }
    }

    private fun vfs() = Hub.vfs ?: throw IOException("no root")

    /** 인자 → 실제 파일 (공유 폴더 밖이면 null) */
    private fun res(arg: String): Pair<String, File>? {
        val v = Vfs.join(cwd, arg.ifEmpty { "." }) ?: return null
        val f = vfs().resolve(v) ?: return null
        return v to f
    }

    private fun canWrite() = acc?.write == true

    private fun command(cmd: String, arg: String): Boolean {
        val pre = setOf("USER", "PASS", "QUIT", "FEAT", "SYST", "OPTS", "AUTH", "NOOP", "HELP", "CLNT", "PBSZ", "PROT")
        if (acc == null && cmd !in pre) { reply("530 Please log in with USER and PASS"); return true }
        when (cmd) {
            "USER" -> { user = arg.trim(); acc = null; reply("331 Password required for ${user!!.take(64)}") }
            "PASS" -> {
                val u = user ?: run { reply("503 Send USER first"); return true }
                val a = Hub.login(u, arg, sock.inetAddress, "FTP")
                if (a == null) {
                    Thread.sleep(800)
                    if (Hub.guard.isBlocked(ip)) { reply("421 Too many failed logins. Try again later."); return false }
                    reply("530 Login incorrect")
                } else { acc = a; client.user = a.user; who = whoName(a, ip); reply("230 Logged in" + if (a.write) "" else " (read-only)") }
            }
            "AUTH" -> reply("502 TLS is not available on SyncPier for Android")
            "PBSZ", "PROT" -> reply("502 TLS is not available")
            "SYST" -> reply("215 UNIX Type: L8")
            "FEAT" -> reply("211-Features:\r\n UTF8\r\n EPSV\r\n PASV\r\n MLST type*;size*;modify*;perm*;\r\n MDTM\r\n MFMT\r\n SIZE\r\n REST STREAM\r\n211 End")
            "OPTS" -> reply(if (arg.trim().uppercase().startsWith("UTF8")) "200 UTF8 is always on" else "200 OK")
            "CLNT" -> reply("200 Nice to meet you")
            "NOOP" -> reply("200 OK")
            "HELP" -> reply("214 SyncPier for Android")
            "QUIT" -> { reply("221 Bye"); return false }
            "PWD", "XPWD" -> reply("257 \"${cwd.replace("\"", "\"\"")}\" is the current directory")
            "CWD", "XCWD" -> {
                val r = res(arg)
                if (r != null && r.second.isDirectory) { cwd = r.first; reply("250 OK") } else reply("550 No such directory")
            }
            "CDUP", "XCUP" -> { cwd = Vfs.parent(cwd); reply("250 OK") }
            "TYPE" -> reply("200 Type set to ${arg.trim().uppercase().take(1).ifEmpty { "I" }}")
            "MODE" -> reply(if (arg.trim().uppercase() == "S") "200 OK" else "504 Only stream mode")
            "STRU" -> reply(if (arg.trim().uppercase() == "F") "200 OK" else "504 Only file structure")
            "ALLO" -> reply("202 No storage allocation necessary")
            "STAT" -> if (arg.isBlank()) reply("211 SyncPier for Android, ${if (canWrite()) "read-write" else "read-only"}") else reply("502 Use LIST")
            "PASV" -> pasvCmd(false)
            "EPSV" -> if (arg.trim().uppercase() == "ALL") reply("200 EPSV ALL ok") else pasvCmd(true)
            "PORT", "EPRT" -> reply("502 Active mode is not supported. Use passive mode (PASV/EPSV).")
            "REST" -> { val n = arg.trim().toLongOrNull(); if (n == null || n < 0) reply("501 Bad offset") else { rest = n; reply("350 Restarting at $n") } }
            "LIST", "NLST", "MLSD" -> list(cmd, arg)
            "MLST" -> {
                val r = res(arg); if (r == null || !r.second.exists()) { reply("550 Not found"); return true }
                reply("250-Listing\r\n " + FtpFmt.facts(r.second, canWrite(), r.first) + "\r\n250 End")
            }
            "SIZE" -> { val r = res(arg); if (r != null && r.second.isFile) reply("213 ${r.second.length()}") else reply("550 Not a file") }
            "MDTM" -> {
                // "MDTM 20240101120000 file" 형식(쓰기)도 받음
                val p = arg.trim().split(' ', limit = 2)
                if (p.size == 2 && p[0].length == 14 && p[0].all { it.isDigit() }) return mfmt(p[0], p[1])
                val r = res(arg); if (r != null && r.second.exists()) reply("213 ${FtpFmt.mdtm(r.second.lastModified())}") else reply("550 Not found")
            }
            "MFMT" -> { val p = arg.trim().split(' ', limit = 2); if (p.size < 2) reply("501 Syntax") else return mfmt(p[0], p[1]) }
            "RETR" -> retr(arg)
            "STOR" -> stor(arg, false)
            "APPE" -> stor(arg, true)
            "DELE" -> {
                if (!canWrite()) { reply("550 Read-only"); return true }
                val r = res(arg); if (r == null || !r.second.isFile) { reply("550 Not a file"); return true }
                if (r.second.delete()) { Hub.log("delete", t("$who 지움 ${r.first}", "$who deleted ${r.first}")); reply("250 Deleted") } else reply("550 Cannot delete")
            }
            "MKD", "XMKD" -> {
                if (!canWrite()) { reply("550 Read-only"); return true }
                val r = res(arg); if (r == null) { reply("550 Bad path"); return true }
                if (r.second.exists()) reply("550 Already exists")
                else if (r.second.mkdir()) { Hub.log("upload", t("$who 새 폴더 ${r.first}", "$who new folder ${r.first}")); reply("257 \"${r.first.replace("\"", "\"\"")}\" created") }
                else reply("550 Cannot create")
            }
            "RMD", "XRMD" -> {
                if (!canWrite()) { reply("550 Read-only"); return true }
                val r = res(arg); if (r == null || !r.second.isDirectory || r.first == "/") { reply("550 Not a directory"); return true }
                if (Files.isSymbolicLink(r.second.toPath())) { reply("550 Cannot remove"); return true }
                if (r.second.delete()) { Hub.log("delete", t("$who 지움 ${r.first}", "$who deleted ${r.first}")); reply("250 Removed") } else reply("550 Directory not empty")
            }
            "RNFR" -> {
                if (!canWrite()) { reply("550 Read-only"); return true }
                val r = res(arg); if (r == null || r.first == "/" || !Files.exists(r.second.toPath(), LinkOption.NOFOLLOW_LINKS)) { reply("550 Not found"); return true }
                rnfr = r.second; reply("350 Ready for RNTO")
            }
            "RNTO" -> {
                val from = rnfr ?: run { reply("503 Send RNFR first"); return true }
                rnfr = null
                val r = res(arg); if (r == null || r.first == "/") { reply("550 Bad path"); return true }
                if (r.second.exists()) { reply("553 Target exists"); return true }
                if (from.renameTo(r.second)) { Hub.log("upload", t("$who 이름 바꿈 ${vfs().virtualOf(from)} → ${r.first}", "$who renamed ${vfs().virtualOf(from)} → ${r.first}")); reply("250 Renamed") }
                else reply("550 Cannot rename")
            }
            "ABOR" -> reply("226 No transfer to abort")
            "SITE" -> reply("502 SITE not supported")
            else -> reply("502 Command not implemented")
        }
        return true
    }

    private fun mfmt(time: String, path: String): Boolean {
        if (!canWrite()) { reply("550 Read-only"); return true }
        val ms = FtpFmt.parseMdtm(time) ?: run { reply("501 Bad time"); return true }
        val r = res(path); if (r == null || !r.second.exists()) { reply("550 Not found"); return true }
        r.second.setLastModified(ms)
        reply("213 Modify=${FtpFmt.mdtm(r.second.lastModified())}; ${r.first}")
        return true
    }

    private fun pasvCmd(ext: Boolean) {
        runCatching { pasv?.close() }; pasv = null
        val local = sock.localAddress
        if (!ext && local !is Inet4Address) { reply("425 Use EPSV with IPv6"); return }
        val from = srv.pasvFrom.coerceIn(1024, 65535); val to = srv.pasvTo.coerceIn(from, 65535)
        val span = to - from + 1
        val start = (Math.random() * span).toInt()
        for (i in 0 until span) {
            val p = from + (start + i) % span
            val s = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(local, p), 1) } }.getOrNull() ?: continue
            pasv = s
            reply(if (ext) "229 Entering Extended Passive Mode (|||$p|)" else FtpFmt.pasvReply(local.address, p))
            return
        }
        reply("425 No free passive port")
    }

    /** 수동 모드 데이터 연결 받기 (제어 연결과 같은 IP 만) */
    private fun data(): Socket? {
        val s = pasv ?: run { reply("425 Use PASV or EPSV first"); return null }
        pasv = null
        try {
            s.soTimeout = 20_000
            repeat(3) {
                val d = s.accept()
                if (Net.ipText(d.inetAddress) == ip) { d.soTimeout = 120_000; return d }
                runCatching { d.close() }
            }
            reply("425 Data connection from a different address"); return null
        } catch (e: IOException) { reply("425 Cannot open data connection"); return null }
        finally { runCatching { s.close() } }
    }

    private fun list(cmd: String, arg: String) {
        val a = FtpFmt.listArg(arg)
        val r = res(a) ?: run { reply("550 Bad path"); return }
        val f = r.second
        if (!f.exists()) { reply("550 Not found"); return }
        if (cmd == "MLSD" && !f.isDirectory) { reply("501 Not a directory"); return }
        val files = if (f.isDirectory) (f.listFiles() ?: emptyArray()).filter { vfs().inside(it) && !Keep.hidden(it) }.sortedBy { it.name.lowercase() } else listOf(f)
        val w = canWrite()
        val text = StringBuilder()
        for (c in files) {
            when (cmd) {
                "LIST" -> text.append(FtpFmt.listLine(c, w))
                "NLST" -> text.append(if (a.isEmpty() || !f.isDirectory) c.name else a.trimEnd('/') + "/" + c.name)
                else -> text.append(FtpFmt.facts(c, w, c.name))
            }
            text.append("\r\n")
        }
        val d = data() ?: return
        reply("150 Here comes the listing")
        try { d.getOutputStream().use { o -> CountOut(o, Hub.sent).apply { write(text.toString().toByteArray(Charsets.UTF_8)); flush() } }; reply("226 Done") }
        catch (e: IOException) { reply("426 Connection closed") } finally { runCatching { d.close() } }
    }

    private fun retr(arg: String) {
        val r = res(arg); val off = rest; rest = 0
        if (r == null || !r.second.isFile || !r.second.canRead()) { reply("550 Not a readable file"); return }
        val f = r.second
        if (off > f.length()) { reply("554 Bad REST offset"); return }
        val d = data() ?: return
        reply("150 Opening data connection for ${f.name} (${f.length()} bytes)")
        client.transfer = "↓ " + f.name; client.total = f.length() - off; client.done = 0
        if (off == 0L) Hub.log("download", t("$who 받음 ${r.first} (${Hub.fmtSize(f.length())})", "$who downloaded ${r.first} (${Hub.fmtSize(f.length())})"))
        try {
            FileInputStream(f).use { i ->
                if (off > 0) i.channel.position(off)
                val o = BufferedOutputStream(CountOut(d.getOutputStream(), Hub.sent), 128 * 1024)
                pump(i, o); o.flush()
            }
            d.close(); reply("226 Transfer complete")
        } catch (e: IOException) { reply("426 Transfer aborted") } finally { runCatching { d.close() }; client.transfer = null }
    }

    private fun stor(arg: String, append: Boolean) {
        val off = rest; rest = 0
        if (!canWrite()) { reply("550 Read-only"); return }
        val r = res(arg); if (r == null || r.first == "/" || r.second.isDirectory) { reply("553 Bad file name"); return }
        val f = r.second
        if (f.parentFile?.isDirectory != true) { reply("553 Folder does not exist"); return }
        val d = data() ?: return
        reply("150 Ready to receive ${f.name}")
        client.transfer = "↑ " + f.name; client.total = -1; client.done = 0
        var ok = false
        var keep: Keep.Rec? = null
        try {
            keep = if (append || off > 0) Keep.resume(f) else Keep.over(f)   // 다 받을 때까지 앞의 파일을 지킴
            RandomAccessFile(f, "rw").use { raf ->
                when {
                    append -> raf.seek(raf.length())
                    off > 0 -> { raf.setLength(minOf(off, raf.length())); raf.seek(off) }
                    else -> raf.setLength(0)
                }
                val o = object : OutputStream() {
                    override fun write(b: Int) = raf.write(b)
                    override fun write(b: ByteArray, o: Int, l: Int) = raf.write(b, o, l)
                }
                pump(CountIn(d.getInputStream(), Hub.recv), o)
            }
            if (keep != null && gone()) throw IOException("client gone")   // FTP 는 끝과 끊김이 같은 모양: 프로그램이 죽었으면 명령 연결도 닫혀 있음
            ok = true
            Keep.done(keep)
            reply("226 Transfer complete")
        } catch (e: IOException) { Keep.cut(keep); runCatching { reply("426 Transfer aborted") } } finally { runCatching { d.close() }; client.transfer = null }
        if (ok) Hub.log("upload", t("$who 올림 ${r.first} (${Hub.fmtSize(f.length())})", "$who uploaded ${r.first} (${Hub.fmtSize(f.length())})"))
    }

    private fun pump(i: InputStream, o: OutputStream) {
        val buf = ByteArray(128 * 1024)
        var total = 0L
        while (true) {
            val n = i.read(buf); if (n < 0) break
            o.write(buf, 0, n); total += n
            client.done = total; client.last = System.currentTimeMillis()
        }
    }
}
