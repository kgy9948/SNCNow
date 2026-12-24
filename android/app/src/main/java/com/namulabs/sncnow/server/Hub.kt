// 서버 공통 상태 (Android 의존 없음 → JVM 단위 시험 가능)
//   설정 · 로그인 확인(PBKDF2 · Digest) · 틀린 횟수 차단 · 같은 네트워크 판별 · 접속 중 기기 · 활동 기록
package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class Config(
    val root: String = "",
    val dav: Boolean = true, val davPort: Int = 8080,
    val ftp: Boolean = true, val ftpPort: Int = 2121, val pasvFrom: Int = 50000, val pasvTo: Int = 50100,
    val user: String = "phone", val pwHash: String = "", val ha1: String = "",
    val readOnly: Boolean = false, val lanOnly: Boolean = true, val guest: Boolean = false,
    val discovery: Boolean = true, val bootStart: Boolean = false,
    /** UPnP 로 공유기에 웹 · WebDAV 포트 열기 (기본 꺼짐, 비밀번호 · 모든 네트워크 허용일 때만) */
    val upnp: Boolean = false,
) {
    val hasPassword get() = pwHash.isNotEmpty()
}

/** 로그인한 사람: 이름 · 쓰기 가능 · 손님(비밀번호 없이) */
class Access(val user: String, val write: Boolean, val guest: Boolean)

object Auth {
    const val REALM = "SyncPier"
    private const val ITER = 120_000
    private val rnd = SecureRandom()
    private val b64 = Base64.getEncoder()
    private val ub64 = Base64.getDecoder()

    fun hash(pw: String, iter: Int = ITER): String {
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        return "pbkdf2-sha256$" + iter + "$" + b64.encodeToString(salt) + "$" + b64.encodeToString(derive(pw, salt, iter))
    }

    fun verifyHash(pw: String, stored: String): Boolean {
        val p = stored.split('$')
        if (p.size != 4 || p[0] != "pbkdf2-sha256") return false
        val iter = p[1].toIntOrNull() ?: return false
        val salt = runCatching { ub64.decode(p[2]) }.getOrNull() ?: return false
        val want = runCatching { ub64.decode(p[3]) }.getOrNull() ?: return false
        return MessageDigest.isEqual(derive(pw, salt, iter), want)
    }

    private fun derive(pw: String, salt: ByteArray, iter: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw.toCharArray(), salt, iter, 256)).encoded

    /** HTTP Digest 용 HA1 = MD5(user:realm:password) — Windows 탐색기(WebClient)는 일반 http 에서 Basic 을 막으므로 Digest 가 필요 */
    fun ha1(user: String, pw: String) = md5hex("$user:$REALM:$pw")

    fun md5hex(s: String) = hex(MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)))
    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    // 맞은 비밀번호는 기억 (PBKDF2 는 느려서 WebDAV 요청마다 계산하면 탐색기가 버벅임). 설정이 바뀌면 자동으로 안 맞게 됨
    private val okCache = ConcurrentHashMap.newKeySet<String>()

    fun check(cfg: Config, user: String, pw: String): Boolean {
        if (!cfg.hasPassword || user != cfg.user) return false
        val key = hex(MessageDigest.getInstance("SHA-256").digest((cfg.pwHash + "\u0000" + user + "\u0000" + pw).toByteArray(Charsets.UTF_8)))
        if (okCache.contains(key)) return true
        if (!verifyHash(pw, cfg.pwHash)) return false
        if (okCache.size > 64) okCache.clear()
        okCache.add(key)
        return true
    }

    // ── Digest (RFC 7616, MD5 · qop=auth) ──
    private val secret = ByteArray(32).also { rnd.nextBytes(it) }
    private const val NONCE_LIFE = 60 * 60_000L

    private fun mac(s: String): String {
        val m = Mac.getInstance("HmacSHA256"); m.init(SecretKeySpec(secret, "HmacSHA256"))
        return hex(m.doFinal(s.toByteArray())).take(32)
    }

    fun nonce(now: Long = System.currentTimeMillis()): String = b64.encodeToString("$now:${mac(now.toString())}".toByteArray())

    fun digestChallenge(stale: Boolean = false) =
        "Digest realm=\"$REALM\", qop=\"auth\", algorithm=MD5, nonce=\"${nonce()}\"" + (if (stale) ", stale=true" else "")

    fun parseParams(h: String): Map<String, String> {
        val m = HashMap<String, String>()
        var i = 0
        while (i < h.length) {
            while (i < h.length && (h[i] == ' ' || h[i] == ',')) i++
            val eq = h.indexOf('=', i); if (eq < 0) break
            val k = h.substring(i, eq).trim().lowercase()
            i = eq + 1
            val v: String
            if (i < h.length && h[i] == '"') {
                val sb = StringBuilder(); i++
                while (i < h.length && h[i] != '"') { if (h[i] == '\\' && i + 1 < h.length) i++; sb.append(h[i]); i++ }
                i++; v = sb.toString()
            } else {
                val e = h.indexOf(',', i).let { if (it < 0) h.length else it }
                v = h.substring(i, e).trim(); i = e
            }
            m[k] = v
        }
        return m
    }

    enum class DigestResult { OK, STALE, BAD }

    /** Authorization: Digest ... 의 매개변수 확인 */
    fun verifyDigest(p: Map<String, String>, method: String, ha1: String, now: Long = System.currentTimeMillis()): DigestResult {
        val nonce = p["nonce"] ?: return DigestResult.BAD
        val dec = runCatching { String(ub64.decode(nonce)) }.getOrNull() ?: return DigestResult.BAD
        val ts = dec.substringBefore(':').toLongOrNull() ?: return DigestResult.BAD
        if (!MessageDigest.isEqual(mac(ts.toString()).toByteArray(), dec.substringAfter(':').toByteArray())) return DigestResult.BAD
        val uri = p["uri"] ?: return DigestResult.BAD
        val ha2 = md5hex("$method:$uri")
        val qop = p["qop"]
        val want = if (qop == null) md5hex("$ha1:$nonce:$ha2") else md5hex("$ha1:$nonce:${p["nc"]}:${p["cnonce"]}:$qop:$ha2")
        if (!MessageDigest.isEqual(want.toByteArray(), (p["response"] ?: "").lowercase().toByteArray())) return DigestResult.BAD
        return if (now - ts > NONCE_LIFE || ts > now + 60_000) DigestResult.STALE else DigestResult.OK
    }
}

/** 10분에 8번 틀리면 그 IP 를 15분 막음 */
class Guard(
    private val maxFails: Int = 8, private val windowMs: Long = 10 * 60_000L, private val blockMs: Long = 15 * 60_000L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val fails = HashMap<String, ArrayDeque<Long>>()
    private val blocked = HashMap<String, Long>()

    @Synchronized fun isBlocked(ip: String): Boolean {
        val until = blocked[ip] ?: return false
        if (clock() >= until) { blocked.remove(ip); return false }
        return true
    }

    /** 틀림 기록. 이번에 막히게 됐으면 true */
    @Synchronized fun fail(ip: String): Boolean {
        val now = clock()
        val q = fails.getOrPut(ip) { ArrayDeque() }
        q.addLast(now)
        while (q.isNotEmpty() && q.first() < now - windowMs) q.removeFirst()
        if (q.size >= maxFails) { blocked[ip] = now + blockMs; fails.remove(ip); return true }
        return false
    }

    @Synchronized fun ok(ip: String) { fails.remove(ip) }
    @Synchronized fun blockedIps(): List<Pair<String, Long>> { val now = clock(); blocked.entries.removeIf { it.value <= now }; return blocked.map { it.key to it.value } }
    @Synchronized fun unblock(ip: String) { blocked.remove(ip); fails.remove(ip) }
}

object Net {
    /** 같은 네트워크(LAN · VPN): 10/8 · 172.16/12 · 192.168/16 · 100.64/10(Tailscale · CGNAT) · 169.254/16 · fc00::/7 · fe80::/10 · 루프백 */
    fun isPrivate(a: InetAddress): Boolean {
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress) return true
        val b = a.address
        if (a is Inet4Address) {
            val b0 = b[0].toInt() and 0xFF; val b1 = b[1].toInt() and 0xFF
            return b0 == 100 && (b1 and 0xC0) == 64
        }
        if (a is Inet6Address) {
            if ((b[0].toInt() and 0xFE) == 0xFC) return true
            // ::ffff:a.b.c.d
            if ((0 until 10).all { b[it].toInt() == 0 } && b[10].toInt() and 0xFF == 0xFF && b[11].toInt() and 0xFF == 0xFF)
                return isPrivate(InetAddress.getByAddress(b.copyOfRange(12, 16)))
        }
        return false
    }

    fun ipText(a: InetAddress): String = (a.hostAddress ?: "?").substringBefore('%')
}

/**
 * 같은 앱의 '파일 전송' 이 이 휴대폰의 서버에 자동으로 붙는 길 ('이 휴대폰').
 * 비밀번호 대신 프로세스마다 새로 만드는 무작위 값을 쓰고, 메모리에만 있음 (저장 · 기록하지 않음).
 * 이 휴대폰 안(루프백)에서 온 연결일 때만 받아들임.
 */
object LocalLink {
    /** 공백이 있어 사용자가 정하는 이름과 겹칠 수 없음 */
    const val USER = "this phone"
    val secret: String = ByteArray(32).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    fun accepts(user: String, pw: String, from: InetAddress): Boolean =
        from.isLoopbackAddress && user == USER && MessageDigest.isEqual(pw.toByteArray(Charsets.UTF_8), secret.toByteArray(Charsets.UTF_8))
}

class Client(val id: Long, val ip: String, val proto: String) {
    /** 다른 기기가 아니라 이 앱의 '이 휴대폰' 연결인지 */
    val local get() = user == LocalLink.USER
    @Volatile var user = ""
    @Volatile var transfer: String? = null
    @Volatile var done = 0L
    @Volatile var total = -1L
    @Volatile var last = System.currentTimeMillis()
    val since = System.currentTimeMillis()
}

/** 활동 기록 · 접속 목록에 보일 이름 */
fun whoName(a: Access, ip: String) = if (a.user == LocalLink.USER) t("이 휴대폰", "This phone") else ip

class LogEntry(val time: Long, val kind: String, val text: String)

object Hub {
    @Volatile var cfg = Config()
    /** 실험실 '접속 알림' 이 쓰는 고리 (사용자, 주소, 프로토콜) — 없으면 아무 일 없음 */
    @Volatile var onLogin: ((String, String, String) -> Unit)? = null
    @Volatile var vfs: Vfs? = null
    @Volatile var appVersion = "1.0.0"
    @Volatile var deviceName = "Android"
    @Volatile var host = "Android"
    @Volatile var running = false
    @Volatile var davRunning = false
    @Volatile var ftpRunning = false
    @Volatile var errors: List<String> = emptyList()

    val guard = Guard()
    val sent = AtomicLong()
    val recv = AtomicLong()
    val clients = ConcurrentHashMap<Long, Client>()
    private val ids = AtomicLong()
    private val logs = java.util.ArrayDeque<LogEntry>()
    private val lastNote = ConcurrentHashMap<String, Long>()
    const val MAX_LOG = 300

    fun log(kind: String, text: String) = synchronized(logs) {
        logs.addLast(LogEntry(System.currentTimeMillis(), kind, text))
        while (logs.size > MAX_LOG) logs.removeFirst()
    }

    fun logs(): List<LogEntry> = synchronized(logs) { logs.toList() }
    fun clearLog() = synchronized(logs) { logs.clear() }

    /** 같은 일을 짧은 시간에 여러 번 적지 않음 (WebDAV 는 요청마다 로그인) */
    fun once(key: String, everyMs: Long): Boolean {
        val now = System.currentTimeMillis()
        val prev = lastNote[key]
        if (prev != null && now - prev < everyMs) return false
        if (lastNote.size > 2000) lastNote.clear()
        lastNote[key] = now
        return true
    }

    fun open(ip: String, proto: String) = Client(ids.incrementAndGet(), ip, proto).also { clients[it.id] = it }
    fun close(c: Client) { clients.remove(c.id) }

    /** 연결을 받아도 되는지 (같은 네트워크만 · 차단된 IP) */
    fun allowIp(a: InetAddress, proto: String): Boolean {
        val ip = Net.ipText(a)
        if (cfg.lanOnly && !Net.isPrivate(a)) {
            if (once("lan|$ip", 60_000)) log("blocked", t("$ip ($proto) — 같은 네트워크가 아니라 거절", "$ip ($proto) — refused: not on the local network"))
            return false
        }
        if (guard.isBlocked(ip)) {
            if (once("blk|$ip", 60_000)) log("blocked", t("$ip ($proto) — 비밀번호를 여러 번 틀려 차단 중", "$ip ($proto) — blocked after too many failed logins"))
            return false
        }
        return true
    }

    /** 이름 · 비밀번호 확인. null 이면 실패 (틀린 횟수 기록) */
    fun login(user: String, pw: String, from: InetAddress, proto: String): Access? {
        val c = cfg
        val ip = Net.ipText(from)
        val a = when {
            LocalLink.accepts(user, pw, from) -> return Access(LocalLink.USER, true, false)   // 휴대폰 주인이 자기 폴더를 보는 것이라 읽기 전용 · 접속 알림과 상관없음
            c.guest && (user.equals("anonymous", true) || user.equals("guest", true) || user.equals("ftp", true)) -> Access("guest", false, true)
            Auth.check(c, user, pw) -> Access(user, !c.readOnly, false)
            else -> null
        }
        return if (a != null) ok(a, ip, proto) else { fail(user, ip, proto); null }
    }

    fun ok(a: Access, ip: String, proto: String): Access {
        guard.ok(ip)
        if (once("login|$ip|$proto|${a.user}", 30 * 60_000L)) {
            log("login", t("$ip 로그인 ($proto · ${if (a.guest) "손님 · 읽기 전용" else a.user + if (a.write) " · 읽기 · 쓰기" else " · 읽기 전용"})",
                "$ip signed in ($proto · ${if (a.guest) "guest · read-only" else a.user + if (a.write) " · read-write" else " · read-only"})"))
            runCatching { onLogin?.invoke(a.user, ip, proto) }
        }
        return a
    }

    fun fail(user: String, ip: String, proto: String) {
        val nowBlocked = guard.fail(ip)
        log("blocked", t("$ip 로그인 실패 ($proto · ${user.take(40)})", "$ip failed sign-in ($proto · ${user.take(40)})"))
        if (nowBlocked) log("blocked", t("$ip 를 15분 동안 막음 (10분에 8번 틀림)", "$ip blocked for 15 minutes (8 failures in 10 minutes)"))
    }

    fun guestAccess() = Access("guest", false, true)

    fun fmtSize(n: Long): String = when {
        n < 1024 -> "$n B"
        n < 1024L * 1024 -> "%.1f KB".format(Locale.US, n / 1024.0)
        n < 1024L * 1024 * 1024 -> "%.1f MB".format(Locale.US, n / 1048576.0)
        else -> "%.2f GB".format(Locale.US, n / 1073741824.0)
    }
}

/** 폴더 · 파일을 지울 때 바로가기(심볼릭 링크)는 따라가지 않음 */
fun deleteTree(f: File): Boolean {
    val p = f.toPath()
    if (java.nio.file.Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS))
        f.listFiles()?.forEach { deleteTree(it) }
    return f.delete() || !java.nio.file.Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)
}
