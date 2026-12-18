package com.namulabs.clientnow

import android.app.Application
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

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Transfers.init(this)
        Labs.init(this)
    }
}

/** 화면 언어: 설정의 lang (auto · ko · en). auto 면 폰 언어가 한국어일 때 한국어. Compose 상태라 바꾸면 화면이 다시 그려짐 */
fun t(ko: String, en: String) = if (when (Store.lang) { "ko" -> true; "en" -> false; else -> Locale.getDefault().language == "ko" }) ko else en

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
) {
    val realPort get() = if (port > 0) port else defaultPort(proto)
    val password: String get() = Crypto.decrypt(passEnc)
    fun title() = name.ifBlank { host }
    fun url() = if (proto == "smb") "\\\\" + host + (if (path.isNotBlank()) "\\" + path.trim('/', '\\').replace('/', '\\') else "")
                else "$proto://" + (if (user.isNotEmpty()) "$user@" else "") + host + (if (port > 0 && port != defaultPort(proto)) ":$port" else "") + (if (path.isNotBlank()) "/" + path.trimStart('/') else "")

    fun toJson() = JSONObject().put("id", id).put("name", name).put("proto", proto).put("host", host).put("port", port).put("user", user)
        .put("pass", passEnc).put("path", path).put("key", keyFile)

    companion object {
        val Protos = listOf("sftp", "now", "ftp", "ftpes", "ftps", "dav", "davs", "smb")
        fun defaultPort(p: String) = when (p) { "sftp" -> 22; "ftp", "ftpes" -> 21; "ftps" -> 990; "dav" -> 80; "davs" -> 443; "smb" -> 445; "now" -> 7980; else -> 0 }
        fun label(p: String) = when (p) {
            "sftp" -> "SFTP"; "ftp" -> "FTP"; "ftpes" -> t("FTPS (명시적)", "FTPS (explicit)"); "ftps" -> t("FTPS (암묵적)", "FTPS (implicit)")
            "dav" -> "WebDAV"; "davs" -> "WebDAV (HTTPS)"; "smb" -> t("SMB (Windows 공유)", "SMB (Windows share)"); "now" -> t("ClientNow 고속", "ClientNow fast"); else -> p
        }
        fun fromJson(o: JSONObject) = Site(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() }, name = o.optString("name"), proto = o.optString("proto", "sftp"),
            host = o.optString("host"), port = o.optInt("port"), user = o.optString("user"), passEnc = o.optString("pass"),
            path = o.optString("path"), keyFile = o.optString("key"))
    }
}

/** 비밀번호 암호화: Android Keystore 안의 AES 키 (기기 밖으로 못 나감) */
object Crypto {
    private const val ALIAS = "clientnow_sites"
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
    var theme by mutableStateOf("system")          // system · light · dark
    var downloadTree by mutableStateOf("")         // "" = Download/ClientNow, 아니면 SAF 트리 URI
    var parallel by mutableStateOf(2)              // 동시 전송 1–4
    var clash by mutableStateOf("ASK")             // 같은 이름일 때 기본 (Clash 이름)
    var lang by mutableStateOf("auto")             // 화면 언어 auto · ko · en
    var firstRun by mutableStateOf(false)          // 첫 실행 설정 화면 (설정 › '처음 설정 다시' 로도 켬)
    val sites = mutableStateListOf<Site>()

    fun init(ctx: Context) {
        app = ctx.applicationContext
        p = ctx.getSharedPreferences("clientnow", Context.MODE_PRIVATE)
        theme = p.getString("theme", "system") ?: "system"
        downloadTree = p.getString("downloadTree", "") ?: ""
        parallel = p.getInt("parallel", 2).coerceIn(1, 4)
        clash = p.getString("clash", "ASK") ?: "ASK"
        lang = p.getString("lang", "auto") ?: "auto"
        firstRun = !p.getBoolean("firstRunDone", false)
        sites.clear()
        try { JSONArray(p.getString("sites", "[]")).let { a -> for (i in 0 until a.length()) sites.add(Site.fromJson(a.getJSONObject(i))) } } catch (_: Exception) {}
    }
    fun saveTheme(v: String) { theme = v; p.edit().putString("theme", v).apply() }
    fun saveDownloadTree(v: String) { downloadTree = v; p.edit().putString("downloadTree", v).apply() }
    fun saveParallel(v: Int) { parallel = v.coerceIn(1, 4); p.edit().putInt("parallel", parallel).apply() }
    fun saveClash(v: String) { clash = v; p.edit().putString("clash", v).apply() }
    fun saveLang(v: String) { lang = v; p.edit().putString("lang", v).apply() }
    /** 첫 실행 설정을 '본 것' 으로 (중간에 닫아도) */
    fun markFirstRunSeen() { p.edit().putBoolean("firstRunDone", true).apply() }
    fun get(key: String, def: String = "") = p.getString(key, def) ?: def
    fun put(key: String, v: String) { p.edit().putString(key, v).apply() }

    fun saveSite(s: Site) {
        val i = sites.indexOfFirst { it.id == s.id }
        if (i >= 0) sites[i] = s else sites.add(s)
        persist()
    }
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

    private val prefs get() = Store.app.getSharedPreferences("clientnow_trust", Context.MODE_PRIVATE)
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

    /** "SHA256 AA:BB:…" — ServerNow 설정 화면 · PC ClientNow 와 같은 형식 */
    fun tlsFp(der: ByteArray) = "SHA256 " + MessageDigest.getInstance("SHA-256").digest(der).joinToString(":") { "%02X".format(it) }
    /** "ED25519 SHA256:base64" — OpenSSH · PC ClientNow 와 같은 형식 */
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
