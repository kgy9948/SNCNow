// Android 쪽 공통: 설정 저장 · 저장소 권한 · 이 폰의 주소 · 알림 채널
package com.namulabs.servernow

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Labs.init(this)
        Upnp.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(ServerService.CHANNEL, t("서버 실행 중", "Server running"), NotificationManager.IMPORTANCE_LOW).apply {
            description = t("ServerNow 가 켜져 있는 동안 주소를 보여 줍니다", "Shows the address while ServerNow is running")
            setShowBadge(false)
        })
    }
}

object Prefs {
    private lateinit var sp: SharedPreferences
    /** 화면이 보는 설정 (Hub.cfg 와 같음) */
    var ui by mutableStateOf(Config())
    /** 권한 화면에서 돌아올 때 다시 그리기 */
    var storageTick by mutableIntStateOf(0)
    /** 화면 언어 (auto · ko · en) */
    var lang by mutableStateOf("auto")
    /** 첫 실행 설정 화면을 보여 줄지 (설정 › '처음 설정 다시' 로도 켬) */
    var firstRun by mutableStateOf(false)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("servernow", Context.MODE_PRIVATE)
        val c = load()
        Hub.cfg = c; ui = c
        lang = sp.getString("lang", "auto") ?: "auto"
        Lang.pick = { lang }
        firstRun = !sp.getBoolean("firstRunDone", false)
        Hub.appVersion = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "1.0.0"
        Hub.deviceName = runCatching { Settings.Global.getString(ctx.contentResolver, "device_name") }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL
        Hub.host = Build.MODEL ?: "Android"
    }

    private fun load(): Config {
        val d = Config()
        return Config(
            root = sp.getString("root", d.root) ?: "",
            dav = sp.getBoolean("dav", d.dav), davPort = sp.getInt("davPort", d.davPort),
            ftp = sp.getBoolean("ftp", d.ftp), ftpPort = sp.getInt("ftpPort", d.ftpPort),
            pasvFrom = sp.getInt("pasvFrom", d.pasvFrom), pasvTo = sp.getInt("pasvTo", d.pasvTo),
            user = sp.getString("user", d.user) ?: d.user, pwHash = sp.getString("pwHash", "") ?: "", ha1 = sp.getString("ha1", "") ?: "",
            readOnly = sp.getBoolean("readOnly", d.readOnly), lanOnly = sp.getBoolean("lanOnly", d.lanOnly), guest = sp.getBoolean("guest", d.guest),
            discovery = sp.getBoolean("discovery", d.discovery), bootStart = sp.getBoolean("bootStart", d.bootStart), theme = sp.getString("theme", d.theme) ?: d.theme,
            upnp = sp.getBoolean("upnp", d.upnp),
        ).let(::sane)
    }

    private fun save(c: Config) {
        sp.edit().putString("root", c.root).putBoolean("dav", c.dav).putInt("davPort", c.davPort).putBoolean("ftp", c.ftp).putInt("ftpPort", c.ftpPort)
            .putInt("pasvFrom", c.pasvFrom).putInt("pasvTo", c.pasvTo).putString("user", c.user).putString("pwHash", c.pwHash).putString("ha1", c.ha1)
            .putBoolean("readOnly", c.readOnly).putBoolean("lanOnly", c.lanOnly).putBoolean("guest", c.guest).putBoolean("discovery", c.discovery)
            .putBoolean("bootStart", c.bootStart).putString("theme", c.theme).putBoolean("upnp", c.upnp).apply()
    }

    /** UPnP 는 비밀번호가 있고 손님 접속이 꺼져 있고 '같은 네트워크에서만' 이 꺼져 있을 때만 (아니면 열어 봐야 막히거나 위험) */
    private fun sane(c: Config) = if (c.upnp && (c.lanOnly || c.guest || !c.hasPassword)) c.copy(upnp = false) else c

    fun saveLang(v: String) { lang = v; sp.edit().putString("lang", v).apply() }
    /** 첫 실행 설정을 '본 것' 으로 (중간에 닫아도) */
    fun markFirstRunSeen() { sp.edit().putBoolean("firstRunDone", true).apply() }

    /** 설정 바꾸기. 포트 · 폴더처럼 서버를 다시 켜야 하는 것이 바뀌면 실행 중인 서버를 다시 켬 */
    fun update(ctx: Context, f: (Config) -> Config) {
        val old = Hub.cfg
        val n = sane(f(old))
        save(n); Hub.cfg = n; ui = n
        val restart = old.root != n.root || old.dav != n.dav || old.davPort != n.davPort || old.ftp != n.ftp || old.ftpPort != n.ftpPort ||
            old.pasvFrom != n.pasvFrom || old.pasvTo != n.pasvTo || old.discovery != n.discovery
        if (Hub.running && restart) ServerService.reload(ctx)
        else if (old.upnp != n.upnp || (n.upnp && old.davPort != n.davPort)) Upnp.sync()
    }
}

object Storage {
    fun hasAll(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun internal(): File = Environment.getExternalStorageDirectory()
    fun appDir(ctx: Context): File = (ctx.getExternalFilesDir(null) ?: ctx.filesDir).also { it.mkdirs() }

    fun under(f: File, base: File): Boolean {
        val a = runCatching { f.canonicalPath }.getOrNull() ?: return false
        val b = runCatching { base.canonicalPath }.getOrNull() ?: return false
        return a == b || a.startsWith("$b/")
    }

    /** 실제로 공유할 폴더: 권한이 없으면 앱 전용 폴더(Android/data/…) */
    fun effectiveRoot(ctx: Context): File {
        val app = appDir(ctx)
        val c = Hub.cfg.root
        if (c.isNotEmpty()) {
            val f = File(c)
            if (f.isDirectory && (hasAll(ctx) || under(f, app))) return f
        }
        return if (hasAll(ctx)) internal() else app
    }

    fun fallback(ctx: Context) = !hasAll(ctx) && under(effectiveRoot(ctx), appDir(ctx))

    fun label(ctx: Context, f: File): String {
        val i = internal().path
        val app = appDir(ctx).path
        return when {
            f.path == app || f.path.startsWith("$app/") -> t("앱 폴더", "App folder") + f.path.removePrefix(app)
            f.path == i -> t("내장 저장소", "Internal storage")
            f.path.startsWith("$i/") -> t("내장 저장소", "Internal storage") + f.path.removePrefix(i)
            else -> f.path
        }
    }
}

object Addr {
    /** 이 폰의 IPv4 주소 (Wi-Fi · 핫스팟 · VPN), 같은 네트워크 주소를 앞으로 */
    fun list(): List<String> {
        val res = ArrayList<Pair<String, String>>()
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (a in ni.inetAddresses) if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) res.add(ni.name to (a.hostAddress ?: continue))
            }
        }
        fun rank(p: Pair<String, String>): Int {
            val (n, ip) = p
            return when {
                n.startsWith("wlan") && ip.startsWith("192.168.") -> 0
                n.startsWith("wlan") -> 1
                n.startsWith("swlan") || n.startsWith("ap") -> 2
                ip.startsWith("192.168.") || ip.startsWith("10.") -> 3
                ip.startsWith("100.") -> 4   // Tailscale 등
                else -> 5
            }
        }
        return res.sortedBy { rank(it) }.map { it.second }.distinct()
    }
}
