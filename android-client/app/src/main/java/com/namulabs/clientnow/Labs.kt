// 실험실 (Labs): 기본 꺼짐, SharedPreferences "labs" 의 lab.<이름>. 꺼져 있으면 아무 영향 없음.
//   시스템을 건드리는 것(배터리 최적화 예외)은 켜기 전에 경고 · 원래 상태를 bak.<이름> 에 저장해 끄면 되돌릴 화면을 엶
package com.namulabs.clientnow

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat

object Labs {
    const val WIFI = "wifilock"
    const val DONE = "done"
    const val BATT = "battopt"
    private const val CH = "labs"

    private lateinit var sp: SharedPreferences
    var tick by mutableIntStateOf(0)

    fun init(ctx: Context) { sp = ctx.applicationContext.getSharedPreferences("labs", Context.MODE_PRIVATE) }
    fun on(key: String) = sp.getBoolean("lab.$key", false)
    fun set(key: String, v: Boolean) { sp.edit().putBoolean("lab.$key", v).commit(); tick++ }

    // ── 전송 중 Wi-Fi 고성능 · CPU 깨우기 잠금 (TransferService 가 전송 동안만 잡음) ──
    private var wake: PowerManager.WakeLock? = null
    private val wifi = ArrayList<WifiManager.WifiLock>()
    @Suppress("DEPRECATION")
    fun hold(ctx: Context) {
        if (!on(WIFI)) return
        runCatching {
            if (wake == null) wake = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClientNow:transfer")
                .apply { setReferenceCounted(false); acquire(6 * 60 * 60_000L) }   // 길어도 6시간이면 풀림
            if (wifi.isEmpty()) {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                // 고성능(화면이 꺼져도) + 저지연(앱이 앞에 있을 때, Android 10+)
                val modes = if (Build.VERSION.SDK_INT >= 29) listOf(WifiManager.WIFI_MODE_FULL_HIGH_PERF, WifiManager.WIFI_MODE_FULL_LOW_LATENCY) else listOf(WifiManager.WIFI_MODE_FULL_HIGH_PERF)
                modes.forEach { m -> wifi.add(wm.createWifiLock(m, "ClientNow:transfer$m").apply { setReferenceCounted(false); acquire() }) }
            }
        }
    }
    fun release() {
        runCatching { wake?.release() }; wake = null
        wifi.forEach { runCatching { it.release() } }; wifi.clear()
    }

    // ── 전송이 모두 끝나면 알림 ──
    fun notifyDone(ctx: Context, ok: Int, failed: Int) {
        if (!on(DONE) || ok + failed == 0) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, t("실험실 · 전송 완료", "Labs · transfers finished"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 3, Intent(ctx, MainActivity::class.java).putExtra("tab", 1).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(if (failed == 0) t("전송을 모두 마쳤습니다", "All transfers finished") else t("전송이 끝났습니다 (실패 $failed 개)", "Transfers finished ($failed failed)"))
            .setContentText(t("완료 $ok 개", "$ok done") + if (failed > 0) t(" · 실패 $failed 개", " · $failed failed") else "")
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { nm.notify(8, n) }
    }

    // ── 배터리 최적화 예외 (시스템 창에서 사용자가 허용 · 되돌리기도 설정 화면에서) ──
    fun exempt(ctx: Context) = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
    @SuppressLint("BatteryLife")
    fun battOn(ctx: Context) {
        val was = exempt(ctx)
        sp.edit().putBoolean("bak.$BATT", was).remove("revert.$BATT").commit()
        set(BATT, true)
        if (!was) runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))) }
            .onFailure { openBattList(ctx) }
    }
    /** 우리가 예외로 만든 것이면 되돌릴 화면을 열고 true */
    fun battOff(ctx: Context): Boolean {
        val wasExempt = sp.getBoolean("bak.$BATT", true)
        sp.edit().remove("bak.$BATT").commit()
        set(BATT, false)
        if (!wasExempt && exempt(ctx)) { sp.edit().putBoolean("revert.$BATT", true).commit(); openBattList(ctx); return true }
        return false
    }
    fun battRevertPending(ctx: Context) = sp.getBoolean("revert.$BATT", false) && exempt(ctx)
    fun openBattList(ctx: Context) { runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }

    /** 실험실 › 모두 되돌리기 */
    fun revertAll(ctx: Context) {
        if (on(BATT)) battOff(ctx)
        set(WIFI, false); set(DONE, false)
        release()
    }
}
