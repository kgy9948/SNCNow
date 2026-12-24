// 실험실 (Labs): 기본 꺼짐, SharedPreferences "labs" 의 lab.<이름>. 꺼져 있으면 아무 영향 없음.
//   시스템을 건드리는 것은 켜기 전에 경고 · 바꾸기 전 값을 bak.<이름> 에 저장해 끄면 그대로 복원
package com.namulabs.sncnow

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import com.namulabs.sncnow.server.Hub

object Labs {
    const val NOTIFY = "notify"      // 서버: 접속 알림
    const val WIFI = "wifilock"      // 전송: 전송 중 Wi-Fi 고성능 · CPU 깨우기 잠금
    const val DONE = "done"          // 전송: 전송이 끝나면 알림
    const val BATT = "battopt"      // 함께: 배터리 최적화 예외 (시스템)
    const val STAY = "stayon"        // 서버: 충전 중 화면 켜 두기 (시스템)
    private const val CH_LOGIN = "labs_login"
    private const val CH_DONE = "labs_done"
    private const val ABSENT = "\u0000absent"
    const val WSS = "android.permission.WRITE_SECURE_SETTINGS"

    private lateinit var sp: SharedPreferences
    private lateinit var app: Context
    /** 화면 다시 그리기 */
    var tick by mutableIntStateOf(0)

    fun init(ctx: Context) {
        app = ctx.applicationContext
        sp = app.getSharedPreferences("labs", Context.MODE_PRIVATE)
        Hub.onLogin = { user, ip, proto -> if (on(NOTIFY)) notifyLogin(user, ip, proto) }
    }

    fun on(key: String) = sp.getBoolean("lab.$key", false)
    private fun set(key: String, v: Boolean) { sp.edit().putBoolean("lab.$key", v).commit(); tick++ }
    fun setPlain(key: String, v: Boolean) = set(key, v)

    // ── 접속 알림 (같은 주소 · 사용자는 Hub 가 30분에 한 번만 부름) ──
    private fun notifyLogin(user: String, ip: String, proto: String) {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_LOGIN, t("실험실 · 접속 알림", "Labs · sign-in alerts"), NotificationManager.IMPORTANCE_DEFAULT))
        val who = if (user == "guest") t("손님", "Guest") else user
        val n = Notification.Builder(app, CH_LOGIN).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(t("$who 님이 접속했습니다", "$who signed in"))
            .setContentText("$ip · $proto").setContentIntent(MainActivity.opener(app, MainActivity.SERVER)).setAutoCancel(true).setColor(0xFF1F5BD8.toInt()).build()
        runCatching { nm.notify(("$user|$ip").hashCode() and 0x7FFFFFF or 0x10000, n) }
    }

    // ── 전송 중 Wi-Fi 고성능 · CPU 깨우기 잠금 (TransferService 가 전송 동안만 잡음) ──
    private var wake: PowerManager.WakeLock? = null
    private val wifi = ArrayList<WifiManager.WifiLock>()
    @Suppress("DEPRECATION")
    fun hold(ctx: Context) {
        if (!on(WIFI)) return
        runCatching {
            if (wake == null) wake = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SyncPier:transfer")
                .apply { setReferenceCounted(false); acquire(6 * 60 * 60_000L) }   // 길어도 6시간이면 풀림
            if (wifi.isEmpty()) {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                // 고성능(화면이 꺼져도) + 저지연(앱이 앞에 있을 때, Android 10+)
                val modes = if (Build.VERSION.SDK_INT >= 29) listOf(WifiManager.WIFI_MODE_FULL_HIGH_PERF, WifiManager.WIFI_MODE_FULL_LOW_LATENCY) else listOf(WifiManager.WIFI_MODE_FULL_HIGH_PERF)
                modes.forEach { m -> wifi.add(wm.createWifiLock(m, "SyncPier:transfer$m").apply { setReferenceCounted(false); acquire() }) }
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
        nm.createNotificationChannel(NotificationChannel(CH_DONE, t("실험실 · 전송 완료", "Labs · transfers finished"), NotificationManager.IMPORTANCE_DEFAULT))
        val n = NotificationCompat.Builder(ctx, CH_DONE).setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(if (failed == 0) t("전송을 모두 마쳤습니다", "All transfers finished") else t("전송이 끝났습니다 (실패 $failed 개)", "Transfers finished ($failed failed)"))
            .setContentText(t("완료 $ok 개", "$ok done") + if (failed > 0) t(" · 실패 $failed 개", " · $failed failed") else "")
            .setContentIntent(MainActivity.opener(ctx, MainActivity.TRANSFERS)).setAutoCancel(true).setColor(0xFF1F5BD8.toInt()).build()
        runCatching { nm.notify(8, n) }
    }

    // ── 배터리 최적화 예외 (시스템 창에서 사용자가 허용 · 되돌리기도 설정 화면에서) ──
    fun exempt(ctx: Context) = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
    /** 켜기: 원래 예외였는지 저장하고, 아니면 허용 창을 띄움 */
    @SuppressLint("BatteryLife")
    fun battOn(ctx: Context) {
        val was = exempt(ctx)
        sp.edit().putBoolean("bak.$BATT", was).remove("revert.$BATT").commit()
        set(BATT, true)
        if (!was) runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))) }
            .onFailure { openBattList(ctx) }
    }
    /** 끄기: 우리가 예외로 만든 것이면 되돌릴 화면을 열고 true (사용자가 '최적화' 로 바꿔야 함) */
    fun battOff(ctx: Context): Boolean {
        val wasExempt = sp.getBoolean("bak.$BATT", true)
        sp.edit().remove("bak.$BATT").commit()
        set(BATT, false)
        if (!wasExempt && exempt(ctx)) { sp.edit().putBoolean("revert.$BATT", true).commit(); openBattList(ctx); return true }
        return false
    }
    fun battRevertPending(ctx: Context) = sp.getBoolean("revert.$BATT", false) && exempt(ctx)
    fun openBattList(ctx: Context) { runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }

    // ── 충전 중 화면 켜 두기: Settings.Global.STAY_ON_WHILE_PLUGGED_IN (WRITE_SECURE_SETTINGS 필요 — adb 로만 줄 수 있음) ──
    fun canWriteSecure(ctx: Context) = ctx.checkSelfPermission(WSS) == PackageManager.PERMISSION_GRANTED
    fun grantCmd(ctx: Context) = "adb shell pm grant ${ctx.packageName} $WSS"
    /** null 이면 성공 */
    fun stayOn(ctx: Context): String? {
        if (sp.contains("bak.$STAY")) { set(STAY, true); return null }
        if (!canWriteSecure(ctx)) return t("권한이 없습니다", "Permission missing")
        val cr = ctx.contentResolver
        val old = Settings.Global.getString(cr, Settings.Global.STAY_ON_WHILE_PLUGGED_IN)
        sp.edit().putString("bak.$STAY", old ?: ABSENT).commit()   // 먼저 저장
        return try {
            val cur = old?.toIntOrNull() ?: 0
            // 1 = 전원 어댑터, 2 = USB, 4 = 무선 충전 (원래 켜져 있던 것은 그대로)
            if (!Settings.Global.putInt(cr, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, cur or 7)) error("putInt false")
            Hub.log("info", t("실험실: 충전 중 화면 켜 두기 ($old → ${cur or 7})", "Labs: stay awake while charging ($old → ${cur or 7})"))
            set(STAY, true); null
        } catch (e: Exception) { sp.edit().remove("bak.$STAY").commit(); e.message ?: "error" }
    }
    /** 원래 값으로. null 이면 성공 */
    fun stayOff(ctx: Context): String? {
        val old = sp.getString("bak.$STAY", null) ?: run { set(STAY, false); return null }
        if (!canWriteSecure(ctx)) return t("권한이 없어 되돌리지 못했습니다. 개발자 옵션 › '화면 켜짐 상태 유지' 를 직접 끄세요.", "No permission to restore. Turn off Developer options › 'Stay awake' yourself.")
        return try {
            if (!Settings.Global.putString(ctx.contentResolver, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, if (old == ABSENT) null else old)) error("putString false")
            sp.edit().remove("bak.$STAY").commit()
            Hub.log("info", t("실험실: 충전 중 화면 켜 두기 되돌림 (→ ${if (old == ABSENT) "없음" else old})", "Labs: stay awake restored (→ ${if (old == ABSENT) "unset" else old})"))
            set(STAY, false); null
        } catch (e: Exception) { e.message ?: "error" }
    }
    fun stayBackup(): String? = sp.getString("bak.$STAY", null)?.let { if (it == ABSENT) "-" else it }

    /** 실험실 › 모두 되돌리기. 남은 문제 문구 목록 (배터리 예외는 설정 화면을 엶) */
    fun revertAll(ctx: Context): List<String> {
        val errs = ArrayList<String>()
        stayOff(ctx)?.let { errs.add(it) }
        if (on(BATT)) battOff(ctx)
        for (k in listOf(NOTIFY, WIFI, DONE)) if (on(k)) set(k, false)
        release()
        return errs
    }
}
