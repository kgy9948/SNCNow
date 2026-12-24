// 서버를 켜 두는 포그라운드 서비스 (알림에 주소 · 끄기, Wi-Fi 잠금 + CPU 깨우기 잠금)
package com.namulabs.sncnow.server

import com.namulabs.sncnow.MainActivity
import com.namulabs.sncnow.Roles
import com.namulabs.sncnow.t
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.util.concurrent.Executors

class ServerService : Service() {
    companion object {
        const val CHANNEL = "server"
        private const val ID = 7981
        private const val ACT_STOP = "com.namulabs.sncnow.STOP"
        private const val ACT_RELOAD = "com.namulabs.sncnow.RELOAD"

        fun start(ctx: Context) = if (!Roles.server) Result.success(null) else runCatching { ctx.startForegroundService(Intent(ctx, ServerService::class.java)) }
            .onFailure { Hub.log("error", t("서비스를 시작하지 못함: ", "Could not start the service: ") + it.message) }
        fun reload(ctx: Context) = runCatching { ctx.startForegroundService(Intent(ctx, ServerService::class.java).setAction(ACT_RELOAD)) }
        fun stop(ctx: Context) {
            runCatching { ctx.startService(Intent(ctx, ServerService::class.java).setAction(ACT_STOP)) }.onFailure { ctx.stopService(Intent(ctx, ServerService::class.java)) }
        }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var multicast: WifiManager.MulticastLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACT_STOP) {
            worker.execute { Servers.stop(); Upnp.sync(); main.post { releaseLocks(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } }
            return START_NOT_STICKY
        }
        if (intent == null && !Roles.server) { stopSelf(); return START_NOT_STICKY }   // 앱이 죽었다가 되살아났는데 그 사이 서버 기능을 껐음
        goForeground()
        if (!Roles.server) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        val c = Hub.cfg
        if (!c.hasPassword && !c.guest) {
            Hub.log("error", t("비밀번호를 먼저 정하세요 (설정 › 계정)", "Set a password first (Settings › Account)"))
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY
        }
        val root = Storage.effectiveRoot(this)
        worker.execute {
            if (Roles.server) Servers.start(root)
            Upnp.sync()   // UPnP 를 켰으면 공유기 포트를 열거나 (포트가 바뀌었으면) 다시 엶
            main.post {
                if (!Hub.running) { releaseLocks(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                else { acquireLocks(); goForeground() }
            }
        }
        return START_STICKY
    }

    private fun goForeground() {
        val n = notification()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, n)
    }

    private fun notification(): Notification {
        val c = Hub.cfg
        val ip = Addr.list().firstOrNull()
        val text = when {
            !Hub.running -> t("켜는 중…", "Starting…")
            ip == null -> t("Wi-Fi 에 연결하면 주소가 생깁니다", "Connect to Wi-Fi to get an address")
            else -> listOfNotNull(if (Hub.davRunning) "http://$ip:${c.davPort}" else null, if (Hub.ftpRunning) "ftp://$ip:${c.ftpPort}" else null).joinToString("  ·  ")
        }
        val open = MainActivity.opener(this, MainActivity.SERVER)
        val stop = PendingIntent.getService(this, 1, Intent(this, ServerService::class.java).setAction(ACT_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(com.namulabs.sncnow.R.drawable.ic_stat)
            .setContentTitle(t("서버 켜짐", "The server is running"))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setColor(0xFF1F5BD8.toInt())
            .addAction(Notification.Action.Builder(null, t("끄기", "Stop"), stop).build())
            .build()
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        if (wake == null) wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SyncPier:server").apply { setReferenceCounted(false); acquire() }
        val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        if (wifi == null) wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SyncPier:wifi").apply { setReferenceCounted(false); acquire() }
        if (multicast == null) multicast = wm.createMulticastLock("SyncPier:discovery").apply { setReferenceCounted(false); acquire() }
    }

    private fun releaseLocks() {
        runCatching { wake?.release() }; wake = null
        runCatching { wifi?.release() }; wifi = null
        runCatching { multicast?.release() }; multicast = null
    }

    override fun onDestroy() {
        releaseLocks()
        if (Hub.running) Thread { Servers.stop(); Upnp.sync() }.start()
        worker.shutdown()
        super.onDestroy()
    }
}

/** 부팅하면 자동 시작 (설정에서 켰을 때만) */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !Roles.server) return
        val c = Hub.cfg
        if (c.bootStart && (c.hasPassword || c.guest)) ServerService.start(ctx)
    }
}
