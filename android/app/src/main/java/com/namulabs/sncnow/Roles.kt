// 이 휴대폰에서 쓸 기능 (서버 · 클라이언트) 저장 · 바꾸기.
//   끌 때는 '꺼짐' 을 먼저 저장하고 그다음에 멈춤 → 중간에 앱이 죽어도 서비스 · 부팅 때 서버가 되살아나지 않음. 설정 · 사이트는 지우지 않음
package com.namulabs.sncnow

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.namulabs.sncnow.client.Sessions
import com.namulabs.sncnow.client.Transfers
import com.namulabs.sncnow.server.BootReceiver
import com.namulabs.sncnow.server.Hub
import com.namulabs.sncnow.server.ServerService
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object Roles {
    private lateinit var sp: SharedPreferences
    var now by mutableStateOf(Role.BOTH); private set
    /** 처음 설정에서 아직 고르지 않음 */
    var asking by mutableStateOf(false); private set
    val server get() = now.server
    val client get() = now.client

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("roles", Context.MODE_PRIVATE)
        val saved = if (sp.contains("server")) Role.of(sp.getBoolean("server", true), sp.getBoolean("client", true)) else null
        if (saved != null) { now = saved; asking = sp.getBoolean("ask", false) }
        else { val (r, ask) = RoleCore.first(!AppPrefs.firstRun); save(r, ask) }
        if (!server) runCatching { ctx.stopService(Intent(ctx, ServerService::class.java)) }   // 끄는 도중 죽었으면 시스템이 예약해 둔 서비스 되살리기도 취소
        components(ctx)
    }

    /** 바로 디스크까지 씀 (멈추기 전에 끝나야 함) */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun save(r: Role, ask: Boolean = false) {
        sp.edit().putBoolean("server", r.server).putBoolean("client", r.client).putBoolean("ask", ask).commit()
        now = r; asking = ask
    }
    fun asked() { if (asking) save(now) }

    /** 부팅 수신기 · 서버 알림 채널은 서버를 쓸 때만 */
    private fun components(ctx: Context) {
        runCatching {
            ctx.packageManager.setComponentEnabledSetting(ComponentName(ctx, BootReceiver::class.java),
                if (server) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (server) nm.createNotificationChannel(NotificationChannel(ServerService.CHANNEL, t("서버 실행 중", "Server running"), NotificationManager.IMPORTANCE_LOW).apply {
            description = t("서버가 켜져 있는 동안 주소를 보여 줍니다", "Shows the address while the server is running")
            setShowBadge(false)
        }) else if (!Hub.running) runCatching { nm.deleteNotificationChannel(ServerService.CHANNEL) }
    }

    private class Request(val next: Role, val okServer: Boolean, val okClient: Boolean, val ask: RoleCore.Ask, val devices: Int, val done: () -> Unit)
    private var pending by mutableStateOf<Request?>(null)
    private val scope = MainScope()
    private var waiting: Job? = null
    /** 전송이 끝나면 클라이언트를 끄기로 함 */
    var offWhenIdle by mutableStateOf(false); private set
    fun keepClient() { waiting?.cancel(); waiting = null; offWhenIdle = false }

    /** 바꾸기: 접속한 기기 · 진행 중인 전송이 있으면 먼저 물음 (RolesDialog). done 은 바꾼 뒤 (취소하면 부르지 않음) */
    fun request(ctx: Context, next: Role, okServer: Boolean = false, okClient: Boolean = false, done: () -> Unit = {}) {
        val devices = if (Hub.running) Hub.clients.values.filter { !it.local }.map { it.ip }.distinct().size else 0
        val ask = RoleCore.ask(now, next, devices, Transfers.activeCount, okServer, okClient)
        if (ask != RoleCore.Ask.NONE) { pending = Request(next, okServer, okClient, ask, devices, done); return }
        apply(ctx, next); done()
    }

    private fun apply(ctx: Context, next: Role) {
        keepClient()
        val old = now
        save(next)
        if (old.server && !next.server) ServerService.stop(ctx)
        if (old.client && !next.client) { Transfers.cancelAll(); Sessions.shut() }
        components(ctx)
        if (Ui.tab != Ui.SETTINGS) Ui.start()
        if (Ui.setSeg !in RoleCore.settings(next)) Ui.setSeg = 0
    }

    private fun later(ctx: Context, r: Request) {
        pending = null
        val app = ctx.applicationContext
        // 서버를 새로 쓰기로 했으면 그것은 바로
        if (r.next.server != server) request(app, Role.BOTH.takeIf { r.next.server } ?: now, r.okServer)
        offWhenIdle = true
        waiting = scope.launch { while (Transfers.activeCount > 0) delay(500); if (offWhenIdle) { offWhenIdle = false; if (now == Role.BOTH) apply(app, Role.SERVER) } }
        r.done()
    }

    @Composable
    fun Dialogs() {
        val r = pending ?: return
        val ctx = LocalContext.current
        val p = LocalPal.current
        fun no() { pending = null }
        when (r.ask) {
            RoleCore.Ask.CONNECTED -> AlertDialog(::no,
                title = { Text(t("서버 기능 끄기", "Turn off server features")) },
                text = { Text(t("지금 ${r.devices}대가 접속해 있습니다. 서버 기능을 끄면 바로 끊깁니다.", "Devices connected right now: ${r.devices}. Turning off the server features cuts them off immediately.")) },
                confirmButton = { TextButton({ pending = null; request(ctx, r.next, true, r.okClient, r.done) }) { Text(t("끊고 끄기", "Disconnect and turn off"), color = p.bad) } },
                dismissButton = { TextButton(::no) { Text(t("취소", "Cancel")) } })
            RoleCore.Ask.TRANSFERRING -> AlertDialog(::no,
                title = { Text(t("클라이언트 기능 끄기", "Turn off client features")) },
                text = { Text(t("아직 파일을 전송하는 중입니다 (${Transfers.activeCount}개).", "Files are still being transferred (${Transfers.activeCount}).")) },
                confirmButton = {
                    Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                        TextButton({ later(ctx, r) }) { Text(t("전송이 끝나면 끄기", "Turn off when finished")) }
                        TextButton({ pending = null; request(ctx, r.next, r.okServer, true, r.done) }) { Text(t("멈추고 끄기", "Stop and turn off"), color = p.bad) }
                        TextButton(::no) { Text(t("취소", "Cancel")) }
                    }
                })
            else -> {}
        }
    }
}

/** 설정 맨 위: 쓸 기능 켜고 끄기 */
@Composable
fun RolesCard() {
    val ctx = LocalContext.current
    val p = LocalPal.current
    var last by remember { mutableStateOf(false) }
    fun set(server: Boolean, client: Boolean) { val r = Role.of(server, client); last = r == null; if (r != null) Roles.request(ctx, r) }
    Card {
        Title(t("사용할 기능", "Features to use"))
        Toggle(t("서버 기능", "Server features"), t("다른 기기가 이 휴대폰의 폴더에 접속하게 합니다. 끄면 서버가 멈추고 부팅 때도 켜지 않습니다.", "Lets other devices open this phone's folder. Turning it off stops the server and it no longer starts on boot."), Roles.server) { set(it, Roles.client) }
        Toggle(t("클라이언트 기능", "Client features"), t("PC · NAS · 다른 서버에 접속해 파일을 주고받습니다. 끄면 열린 연결을 끊습니다.", "Connects to PCs, NAS and other servers to exchange files. Turning it off closes the open connection."), Roles.client) { set(Roles.server, it) }
        if (last) Sub(t("둘 중 하나는 켜 두어야 합니다.", "At least one of the two has to stay on."), p.bad)
        if (Roles.offWhenIdle) {
            Sub(t("전송이 끝나면 클라이언트 기능을 끕니다.", "The client features turn off when the transfers finish."), p.warn)
            OutlinedButton({ Roles.keepClient() }, shape = Btn) { Text(t("끄지 않기", "Keep them on")) }
        }
        Sub(t("끈 쪽은 화면에서 사라지고, 설정은 지워지지 않습니다.", "The side you turn off disappears from the app. Its settings are kept."))
    }
}
