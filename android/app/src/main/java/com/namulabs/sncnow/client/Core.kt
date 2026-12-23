package com.namulabs.sncnow.client

import com.namulabs.sncnow.t
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// ═══════════ 사이트 ═══════════
data class Site(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val proto: String = "sftp",     // sftp · ftp · ftpes · ftps · dav · davs · smb · now
    val host: String = "",
    val port: Int = 0,
    val user: String = "",
    val passEnc: String = "",       // Android Keystore AES-GCM 으로 암호화 (base64)
    val path: String = "",          // 시작 폴더 (SMB 는 공유/하위 폴더)
    val keyFile: String = "",       // SFTP 개인 키 (앱 안 파일 이름)
    val last: Long = 0,             // 마지막으로 연결한 때 (홈의 '최근' 순서)
) {
    /** '이 휴대폰' — 저장하지 않고, 주소 · 비밀번호는 연결할 때마다 ThisPhone 에서 받음 */
    val local get() = id == ThisPhone.ID
    val realPort get() = if (port > 0) port else defaultPort(proto)
    val password: String get() = if (local) ThisPhone.provider?.secret() ?: "" else Crypto.decrypt(passEnc)
    fun title() = if (local) t("이 휴대폰", "This phone") else name.ifBlank { host }
    fun url() = if (proto == "smb") "\\\\" + host + (if (path.isNotBlank()) "\\" + path.trim('/', '\\').replace('/', '\\') else "")
                else "$proto://" + (if (user.isNotEmpty()) "$user@" else "") + host + (if (port > 0 && port != defaultPort(proto)) ":$port" else "") + (if (path.isNotBlank()) "/" + path.trimStart('/') else "")

    fun toJson() = JSONObject().put("id", id).put("name", name).put("proto", proto).put("host", host).put("port", port).put("user", user)
        .put("pass", passEnc).put("path", path).put("key", keyFile).put("last", last)

    companion object {
        val Protos = listOf("sftp", "now", "ftp", "ftpes", "ftps", "dav", "davs", "smb")
        fun defaultPort(p: String) = when (p) { "sftp" -> 22; "ftp", "ftpes" -> 21; "ftps" -> 990; "dav" -> 80; "davs" -> 443; "smb" -> 445; "now" -> 7980; else -> 0 }
        fun label(p: String) = when (p) {
            "sftp" -> "SFTP"; "ftp" -> "FTP"; "ftpes" -> t("FTPS (명시적)", "FTPS (explicit)"); "ftps" -> t("FTPS (암묵적)", "FTPS (implicit)")
            "dav" -> "WebDAV"; "davs" -> "WebDAV (HTTPS)"; "smb" -> t("SMB (Windows 공유)", "SMB (Windows share)"); "now" -> t("NOW 고속 연결", "NOW fast link"); else -> p
        }
        /** 목록처럼 좁은 곳에 쓰는 짧은 이름 */
        fun short(p: String) = if (p == "now") "NOW" else label(p)
        fun fromJson(o: JSONObject) = Site(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() }, name = o.optString("name"), proto = o.optString("proto", "sftp"),
            host = o.optString("host"), port = o.optInt("port"), user = o.optString("user"), passEnc = o.optString("pass"),
            path = o.optString("path"), keyFile = o.optString("key"), last = o.optLong("last"))
    }
}

/**
 * 이 휴대폰의 서버로 가는 자동 연결. 파일 전송 쪽은 서버 쪽 코드를 모르고, 앱(App)이 provider 를 끼워 줌.
 * 서버가 꺼져 있으면 site() 가 null.
 */
object ThisPhone {
    const val ID = "this-phone"
    interface Provider {
        fun site(): Site?
        /** 이 프로세스에서만 쓰는 값 (저장 · 기록하지 않음) */
        fun secret(): String
        /** 서버 경로 → 실제 파일 (같은 파일을 자기 자신에게 옮기는 것을 막는 데 씀) */
        fun file(path: String): File?
    }
    @Volatile var provider: Provider? = null
    fun site() = provider?.site()
}

/** 비밀번호 암호화: Android Keystore 안의 AES 키 (기기 밖으로 못 나감) */
object Crypto {
    private const val ALIAS = "sncnow_sites"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }
    fun encrypt(s: String): String {
        if (s.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }
    fun decrypt(s: String): String {
        if (s.isEmpty()) return ""
        return try {
            val b = Base64.decode(s, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
            String(c.doFinal(b, 12, b.size - 12))
        } catch (_: Exception) { "" }
    }
}

// ═══════════ 설정 · 사이트 저장 ═══════════
object Store {
    private lateinit var p: SharedPreferences
    lateinit var app: Context
    var downloadTree by mutableStateOf("")         // "" = Download/SNCNow, 아니면 SAF 트리 URI
    var parallel by mutableStateOf(2)              // 동시 전송 1–4
    var clash by mutableStateOf("ASK")             // 같은 이름일 때 기본 (Clash 이름)
    val sites = mutableStateListOf<Site>()

    fun init(ctx: Context) {
        app = ctx.applicationContext
        p = ctx.getSharedPreferences("client", Context.MODE_PRIVATE)
        downloadTree = p.getString("downloadTree", "") ?: ""
        parallel = p.getInt("parallel", 2).coerceIn(1, 4)
        clash = p.getString("clash", "ASK") ?: "ASK"
        sites.clear()
        try { JSONArray(p.getString("sites", "[]")).let { a -> for (i in 0 until a.length()) sites.add(Site.fromJson(a.getJSONObject(i))) } } catch (_: Exception) {}
    }
    fun saveDownloadTree(v: String) { downloadTree = v; p.edit().putString("downloadTree", v).apply() }
    fun saveParallel(v: Int) { parallel = v.coerceIn(1, 4); p.edit().putInt("parallel", parallel).apply() }
    fun saveClash(v: String) { clash = v; p.edit().putString("clash", v).apply() }
    fun get(key: String, def: String = "") = p.getString(key, def) ?: def
    fun put(key: String, v: String) { p.edit().putString(key, v).apply() }

    fun saveSite(s: Site) {
        val i = sites.indexOfFirst { it.id == s.id }
        if (i >= 0) sites[i] = s else sites.add(s)
        persist()
    }
    /** 연결에 성공한 저장된 사이트의 시각을 적음 */
    fun touch(s: Site) { val i = sites.indexOfFirst { it.id == s.id }; if (i >= 0) { sites[i] = sites[i].copy(last = System.currentTimeMillis()); persist() } }
    /** 최근에 쓴 것부터 (안 쓴 것은 저장한 순서대로 뒤에) */
    fun recent() = sites.sortedByDescending { it.last }
    fun deleteSite(s: Site) {
        sites.removeAll { it.id == s.id }
        if (s.keyFile.isNotEmpty() && sites.none { it.keyFile == s.keyFile }) keyDir().resolve(s.keyFile).delete()
        persist()
    }
    fun site(id: String) = sites.firstOrNull { it.id == id }
    private fun persist() { p.edit().putString("sites", JSONArray().apply { sites.forEach { put(it.toJson()) } }.toString()).apply() }
    fun keyDir() = app.noBackupFilesDir.resolve("keys").apply { mkdirs() }
}

// ═══════════ 처음 본 서버 키 · 인증서 (known_hosts 와 같은 방식) ═══════════
object Trust {
    class Ask(val host: String, val fp: String, val old: String?) {
        internal val latch = CountDownLatch(1)
        @Volatile internal var ok = false
        fun answer(v: Boolean) { ok = v; latch.countDown() }
    }
    /** 화면에 띄울 확인 창 (UI 가 보고 answer()) */
    var pending by mutableStateOf<Ask?>(null)

    private val prefs get() = Store.app.getSharedPreferences("trust", Context.MODE_PRIVATE)
    fun key(proto: String, host: String, port: Int) = proto + "://" + host.lowercase() + ":" + port
    fun get(key: String): String? = prefs.getString(key, null)
    fun set(key: String, fp: String) { prefs.edit().putString(key, fp).apply() }
    fun all(): List<Pair<String, String>> = prefs.all.map { it.key to (it.value as? String ?: "") }.sortedBy { it.first }
    fun remove(key: String) { prefs.edit().remove(key).apply() }

    /** 작업 스레드에서 부름: 아는 지문이면 통과, 처음 · 바뀐 지문이면 사용자에게 물음 (최대 3분) */
    fun check(proto: String, host: String, port: Int, fp: String): Boolean {
        val k = key(proto, host, port)
        if (get(k) == fp) return true
        synchronized(this) {
            val old = get(k)
            if (old == fp) return true      // 기다리는 동안 다른 연결에서 받아들임
            val a = Ask("$host:$port", fp, old)
            pending = a
            val answered = a.latch.await(3, TimeUnit.MINUTES)
            if (pending === a) pending = null
            if (!answered || !a.ok) return false
        }
        set(k, fp)
        return true
    }

    /** "SHA256 AA:BB:…" — PC SNCNow · ServerNow 설정 화면과 같은 형식 */
    fun tlsFp(der: ByteArray) = "SHA256 " + MessageDigest.getInstance("SHA-256").digest(der).joinToString(":") { "%02X".format(it) }
    /** "ED25519 SHA256:base64" — OpenSSH · PC SNCNow 와 같은 형식 */
    fun sshFp(blob: ByteArray): String {
        val type = try {
            val n = (blob[0].toInt() and 0xff shl 24) or (blob[1].toInt() and 0xff shl 16) or (blob[2].toInt() and 0xff shl 8) or (blob[3].toInt() and 0xff)
            String(blob, 4, n, Charsets.US_ASCII)
        } catch (_: Exception) { "?" }
        val t = when { type == "ssh-rsa" -> "RSA"; type == "ssh-ed25519" -> "ED25519"; type.startsWith("ecdsa") -> "ECDSA"; else -> type }
        return t + " SHA256:" + java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(blob)).trimEnd('=')
    }
}

fun fmtSize(b: Long): String {
    if (b < 1024) return "$b B"
    val u = arrayOf("KB", "MB", "GB", "TB"); var v = b / 1024.0; var i = 0
    while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
    return String.format(Locale.US, if (v >= 100) "%.0f %s" else "%.1f %s", v, u[i])
}
fun fmtTime(sec: Long): String = when {
    sec < 0 -> "—"
    sec < 60 -> t("${sec}초", "${sec}s")
    sec < 3600 -> t("${sec / 60}분 ${sec % 60}초", "${sec / 60}m ${sec % 60}s")
    else -> t("${sec / 3600}시간 ${sec % 3600 / 60}분", "${sec / 3600}h ${sec % 3600 / 60}m")
}
