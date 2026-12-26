// 앱 전체: 공통 설정(화면 · 언어 · 첫 실행)과, 서버 쪽 · 파일 전송 쪽을 잇는 곳.
//   server 와 client 패키지는 서로를 모름 — 둘을 아는 것은 이 패키지(껍데기)뿐이라 한쪽 없이도 다른 쪽이 그대로 동작함
package com.namulabs.sncnow

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.namulabs.sncnow.client.Site
import com.namulabs.sncnow.client.Store
import com.namulabs.sncnow.client.ThisPhone
import com.namulabs.sncnow.client.Transfers
import com.namulabs.sncnow.server.Hub
import com.namulabs.sncnow.server.LocalLink
import com.namulabs.sncnow.server.ServerPrefs
import com.namulabs.sncnow.server.Upnp

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppPrefs.init(this)
        ServerPrefs.init(this)
        Roles.init(this)          // 서버 알림 채널 · 부팅 수신기도 여기서 (서버를 쓸 때만)
        Store.init(this)
        Transfers.init(this)
        com.namulabs.sncnow.server.Keep.journal = java.io.File(filesDir, "aside")
        Labs.init(this)
        Updater.init(this)
        Upnp.init(this)
        ThisPhone.provider = PhoneLink
        Ui.start()
    }
}

/** 이 휴대폰의 서버가 켜져 있으면 파일 전송 쪽에 '이 휴대폰' 으로 보여 줌 (메모리에만, 루프백으로만) */
private object PhoneLink : ThisPhone.Provider {
    override fun site(): Site? {
        if (!Hub.running) return null
        val c = Hub.cfg
        return when {
            Hub.davRunning -> Site(id = ThisPhone.ID, proto = "dav", host = "127.0.0.1", port = c.davPort, user = LocalLink.USER)
            Hub.ftpRunning -> Site(id = ThisPhone.ID, proto = "ftp", host = "127.0.0.1", port = c.ftpPort, user = LocalLink.USER)
            else -> null
        }
    }
    override fun secret() = LocalLink.secret
    override fun file(path: String) = Hub.vfs?.resolve(path)
}

object AppPrefs {
    private lateinit var sp: SharedPreferences
    /** 화면 (system · light · dark) */
    var theme by mutableStateOf("system"); private set
    /** 화면 언어 (auto · ko · en) */
    var lang by mutableStateOf("auto"); private set
    /** 첫 실행 설정 화면을 보여 줄지 (설정 › '처음 설정 다시' 로도 켬) */
    var firstRun by mutableStateOf(false)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
        theme = sp.getString("theme", "system") ?: "system"
        lang = sp.getString("lang", "auto") ?: "auto"
        Lang.pick = { lang }
        firstRun = !sp.getBoolean("firstRunDone", false)
    }
    fun saveTheme(v: String) { theme = v; sp.edit().putString("theme", v).apply() }
    fun saveLang(v: String) { lang = v; sp.edit().putString("lang", v).apply() }
    /** 첫 실행 설정을 '본 것' 으로 (중간에 닫아도) */
    fun markFirstRunSeen() { sp.edit().putBoolean("firstRunDone", true).apply() }
}

/** 지금 보고 있는 화면 */
object Ui {
    const val HOME = 0; const val SERVER = 1; const val FILES = 2; const val SETTINGS = 3
    var tab by mutableIntStateOf(HOME)
    var serverSeg by mutableIntStateOf(0)     // 0 상태 · 1 공유 폴더
    var filesSeg by mutableIntStateOf(0)      // 0 사이트(열린 서버) · 1 전송 목록
    var setSeg by mutableIntStateOf(0)        // 0 일반 · 1 서버 · 2 파일 전송 · 3 실험실
    var toast by mutableStateOf<String?>(null)

    // 꺼 둔 기능의 화면으로는 가지 않음 (남아 있던 알림을 눌렀을 때 등)
    fun server(seg: Int = 0) { if (Roles.server) { serverSeg = seg; tab = SERVER } }
    fun files(seg: Int = 0) { if (Roles.client) { filesSeg = seg; tab = FILES } }
    fun settings(seg: Int = 0) { setSeg = if (seg in RoleCore.settings(Roles.now)) seg else 0; tab = SETTINGS }
    /** 쓰는 기능의 첫 화면 */
    fun start() = go(RoleCore.tabs(Roles.now).first())
    fun go(x: Tab) { tab = x.screen; if (x.seg >= 0) { if (x.screen == SERVER) serverSeg = x.seg else filesSeg = x.seg } }
    fun at(x: Tab) = tab == x.screen && (x.seg < 0 || x.seg == if (x.screen == SERVER) serverSeg else filesSeg)
}
