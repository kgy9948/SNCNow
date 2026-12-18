// 실험실 (Labs): 기본 꺼짐, SharedPreferences "labs" 의 lab.<이름>. 꺼져 있으면 아무 영향 없음.
//   시스템을 건드리는 것은 켜기 전에 경고 · 바꾸기 전 값을 bak.<이름> 에 저장해 끄면 그대로 복원
package com.namulabs.servernow

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

object Labs {
    const val NOTIFY = "notify"
    const val BATT = "battopt"
    const val STAY = "stayon"
    private const val CH = "labs"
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
        nm.createNotificationChannel(NotificationChannel(CH, t("실험실 · 접속 알림", "Labs · sign-in alerts"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(app, 2, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val who = if (user == "guest") t("손님", "Guest") else user
        val n = Notification.Builder(app, CH).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(t("$who 님이 접속했습니다", "$who signed in"))
            .setContentText("$ip · $proto").setContentIntent(open).setAutoCancel(true).setColor(0xFF6F83B8.toInt()).build()
        runCatching { nm.notify(("$user|$ip").hashCode() and 0x7FFFFFF or 0x10000, n) }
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
        if (on(NOTIFY)) set(NOTIFY, false)
        return errs
    }
}
