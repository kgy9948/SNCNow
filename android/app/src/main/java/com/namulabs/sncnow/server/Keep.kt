// 덮어쓰는 동안 앞의 파일을 지킴 (PC 판 src/Server/Keep.cs 와 같은 규칙):
// 옆에 숨겨 두었다가 새 것을 다 받으면 지우고, 끊긴 채 3분 안에 이어지지 않으면 'name (2)' 로 보이게 함
package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import java.io.File
import java.io.IOException
import java.util.Timer
import java.util.TimerTask
import java.util.UUID

object Keep {
    const val EXT = ".syncpier~"
    @Volatile var graceMs = 180_000L
    /** 무엇을 어디에 두었는지 적는 폴더 (앱 안). 앱이 도중에 꺼져도 다음에 마저 처리. null 이면 적지 않음 (단위 시험) */
    @Volatile var journal: File? = null

    class Rec(val real: File, val aside: File, internal val note: File?) { internal var size = -1L; internal var time = 0L; internal var wait: TimerTask? = null }
    private val waiting = HashMap<String, Rec>()
    private val timer by lazy { Timer("keep", true) }

    fun hidden(f: File) = f.name.endsWith(EXT) || f.name.endsWith(".snpart")
    fun free(f: File): File {
        val dot = f.name.lastIndexOf('.').let { if (it <= 0) f.name.length else it }
        var i = 2
        while (true) { val q = File(f.parentFile, f.name.substring(0, dot) + " (" + i++ + ")" + f.name.substring(dot)); if (!q.exists()) return q }
    }

    private fun aside(real: File): Rec {
        val id = UUID.randomUUID().toString().substring(0, 8)
        val a = File(real.parentFile, ".$id$EXT")
        val n = journal?.let { d -> d.mkdirs(); File(d, id).also { f -> f.outputStream().use { o -> o.write((real.path + "\n" + a.path).toByteArray()); o.fd.sync() } } }
        if (!real.renameTo(a)) { n?.delete(); throw IOException("cannot set the current file aside") }
        return Rec(real, a, n)
    }

    /** 처음부터 새로 쓰기 전에. 지킬 것이 없으면 null */
    fun over(real: File): Rec? {
        resume(real)?.let { return it }   // 조금 전에 끊긴 조각: 지킬 것은 이미 옆에 있음
        return if (real.isFile && real.length() > 0) aside(real) else null
    }
    /** 이어 쓰기 전에: 끊긴 올리기를 잇는 것이면 그 기록 */
    fun resume(real: File): Rec? {
        val r = synchronized(waiting) { waiting.remove(real.path)?.also { it.wait?.cancel() } } ?: return null
        if (real.isFile && real.length() == r.size && real.lastModified() == r.time) return r
        settle(r); return null
    }
    fun done(r: Rec?) { if (r != null) { r.aside.delete(); r.note?.delete() } }
    fun cut(r: Rec?) {
        r ?: return
        r.size = r.real.length(); r.time = r.real.lastModified()
        val task = object : TimerTask() { override fun run() { val mine = synchronized(waiting) { if (waiting[r.real.path] === r) { waiting.remove(r.real.path); true } else false }; if (mine) settle(r) } }
        r.wait = task
        val old = synchronized(waiting) { waiting.put(r.real.path, r) }
        if (old != null && old !== r) { old.wait?.cancel(); settle(old) }
        timer.schedule(task, graceMs)
    }
    private fun settle(r: Rec) {
        if (r.aside.exists()) {
            val to = if (r.real.exists()) free(r.real) else r.real
            if (!r.aside.renameTo(to)) return   // 다음에 켤 때 다시
            Hub.log("info", t("올리기가 끊겨 앞의 파일을 남김: ${to.name}", "Upload was cut off; the previous file was kept: ${to.name}"))
        }
        r.note?.delete()
    }
    fun settleAll() { val l = synchronized(waiting) { waiting.values.toList().also { waiting.clear() } }; l.forEach { it.wait?.cancel(); settle(it) } }
    /** 지난번에 도중에 꺼진 것 (서버를 켤 때) */
    fun recover() { journal?.listFiles()?.forEach { n -> runCatching { val l = n.readText().split('\n'); if (l.size == 2 && l[1].endsWith(EXT)) settle(Rec(File(l[0]), File(l[1]), n)) else n.delete() } } }

    /** 덮일 파일 · 폴더를 잠깐 옆으로 두고 work. 안 되면 되돌려 놓음 */
    fun replacing(d: File, work: () -> Unit) {
        val r = aside(d); var ok = false
        try { work(); ok = true } finally {
            if (ok) { deleteTree(r.aside); r.note?.delete() }
            else { deleteTree(d); if (r.aside.renameTo(d)) r.note?.delete() }
        }
    }
}
