package com.namulabs.sncnow.client

import com.namulabs.sncnow.Labs
import com.namulabs.sncnow.MainActivity
import com.namulabs.sncnow.t
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/** 전송이 있는 동안 앱이 멈추지 않게 (dataSync 포그라운드 서비스 + 진행 알림) */
class TransferService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var started = false
    private var last = 0
    private var before: Set<Job> = emptySet()   // 이번에 시작하기 전에 이미 끝난 것 (완료 알림 셈에서 뺌)
    private val tick = object : Runnable {
        override fun run() {
            if (Transfers.activeCount == 0) { finish(); return }
            nm().notify(ID, build())
            h.postDelayed(this, 1000)
        }
    }

    companion object {
        const val ID = 7
        const val CH = "transfers"
        const val ACTION_CANCEL = "cancel_all"
        @Volatile var running = false
    }

    private fun nm() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        last = startId
        if (intent?.action == ACTION_CANCEL) Transfers.cancelAll()
        if (Build.VERSION.SDK_INT >= 26) nm().createNotificationChannel(NotificationChannel(CH, t("파일 전송", "File transfers"), NotificationManager.IMPORTANCE_LOW))
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try { ServiceCompat.startForeground(this, ID, build(), type) } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        running = true
        Labs.hold(this)
        if (!started) { started = true; before = Transfers.jobs.filter { it.state != JState.QUEUED && it.state != JState.RUNNING }.toHashSet(); h.post(tick) }
        return START_NOT_STICKY
    }

    /** Android 15: dataSync 시간 한도에 닿으면 */
    override fun onTimeout(startId: Int, fgsType: Int) { Transfers.cancelAll(); finish() }

    private fun finish() {
        h.removeCallbacks(tick); started = false; running = false
        Labs.release()
        val js = Transfers.jobs.toList().filter { it !in before }
        Labs.notifyDone(this, js.count { it.state == JState.DONE }, js.count { it.state == JState.FAILED })
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // 끝나는 순간에 새 전송이 시작됐으면 그 시작까지 멈추지 않게 (멈추면 Android 가 앱을 죽임)
        stopSelf(last)
        if (Transfers.activeCount > 0) Transfers.kick()
    }

    override fun onDestroy() { h.removeCallbacks(tick); running = false; Labs.release(); super.onDestroy() }

    private fun build(): Notification {
        val jobs = Transfers.jobs.toList()
        val act = jobs.filter { it.state == JState.RUNNING || it.state == JState.QUEUED }
        val run = act.filter { it.state == JState.RUNNING && !it.folder }
        val total = act.filter { !it.folder }.sumOf { it.size.coerceAtLeast(0) }
        val done = act.filter { !it.folder }.sumOf { it.done }
        val speed = run.sumOf { it.speed }
        val open = MainActivity.opener(this, MainActivity.TRANSFERS)
        val cancel = PendingIntent.getService(this, 1, Intent(this, TransferService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE)
        val title = if (Transfers.question != null) t("같은 이름이 있습니다 — 눌러서 정하기", "Name exists — tap to choose")
                    else t("전송 중 ${act.size}개", "Transferring ${act.size}") + (run.firstOrNull()?.let { " · " + it.name } ?: "")
        val text = fmtSize(done) + " / " + fmtSize(total) + (if (speed > 0) " · " + fmtSize(speed) + "/s · " + t("남은 시간 ", "") + fmtTime(if (speed > 0) (total - done) / speed else -1) + t("", " left") else "")
        val b = NotificationCompat.Builder(this, CH).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(title).setContentText(text)
            .setColor(0xFF1F5BD8.toInt()).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).setSilent(true)
            .addAction(0, t("모두 취소", "Cancel all"), cancel)
        if (total > 0) b.setProgress(1000, (done * 1000 / total).toInt().coerceIn(0, 1000), false) else b.setProgress(0, 0, true)
        return b.build()
    }
}
