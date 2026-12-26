package com.namulabs.sncnow.client

import com.namulabs.sncnow.t
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong

/** 같은 이름이 있을 때: 묻기 · 덮어쓰기 · 이어서 · 건너뛰기 · 더 새 것만 · 새 이름으로 */
enum class Clash(val ko: String, val en: String) {
    ASK("묻기", "Ask"), OVERWRITE("덮어쓰기", "Overwrite"), RESUME("이어서", "Resume"), SKIP("건너뛰기", "Skip"), NEWER("더 새 것만", "If newer"), RENAME("새 이름으로", "Rename");
    val label get() = t(ko, en)
}

enum class JState { QUEUED, RUNNING, DONE, FAILED, CANCELLED, SKIPPED }

class Job(
    val id: Long,
    val site: Site,
    val up: Boolean,
    val folder: Boolean,          // 폴더 (펼쳐서 파일 작업을 더함)
    val name: String,
    val remote: String,           // 내려받기: 원본 경로 · 올리기: 넣을 경로
    val localDir: LocalDir?,      // 내려받기: 넣을 폴더
    val src: Src?,                // 올리기: 파일
    val srcTree: DocumentFile?,   // 올리기: 폴더
    size: Long,
    val mtime: Long,
) {
    var state by mutableStateOf(JState.QUEUED)
    var done by mutableStateOf(0L)
    var size by mutableStateOf(size)
    var speed by mutableStateOf(0L)        // B/s
    var error by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)
    @Volatile var cancelled = false
    @Volatile var active: Remote? = null
    /** 이 작업이 만든 (덜 받은) 파일 — 다시 시도하면 이어받기 */
    @Volatile var partial = false
    /** 정해 둔 자리 ('새 이름으로' 를 다시 시도해도 같은 곳에) · 있던 것을 덮어쓰는 중 · 다 받을 때까지 쓰는 임시 파일 */
    internal var target: String? = null; internal var over = false; internal var tmp: LocalFile? = null
    val eta get() = if (speed > 0 && size > 0) (size - done) / speed else -1
    val finished get() = state == JState.DONE || state == JState.SKIPPED || state == JState.CANCELLED || state == JState.FAILED
}

object Transfers {
    private lateinit var app: Context
    /** 이번에 받은 이름: 대소문자만 다른 두 파일이 이 휴대폰(구별하지 않음)에서 서로 덮지 않게 */
    private val made = java.util.concurrent.ConcurrentHashMap<String, String>()
    val jobs = mutableStateListOf<Job>()
    private val ids = AtomicLong(1)
    private val lock = Object()
    private var workers = 0

    /** 같은 이름일 때 질문 (UI 가 answer) */
    class Question(val job: Job, val existing: String) {
        internal val latch = CountDownLatch(1)
        @Volatile internal var choice = Clash.SKIP
        @Volatile internal var all = false
        fun answer(c: Clash, applyAll: Boolean) { choice = c; all = applyAll; latch.countDown() }
    }
    var question by mutableStateOf<Question?>(null)
    /** "모두 적용" 으로 정한 방식 (대기열이 빌 때까지) */
    @Volatile var applyAll: Clash? = null
    private val askLock = Object()

    fun init(ctx: Context) { app = ctx.applicationContext }

    val activeCount get() = jobs.count { it.state == JState.QUEUED || it.state == JState.RUNNING }

    // ─────────── 넣기 ───────────
    fun download(site: Site, dir: String, items: List<RItem>, target: LocalDir) {
        for (it in items) add(Job(ids.getAndIncrement(), site, false, it.isDir, it.name, RPath.join(dir, it.name), target, null, null, if (it.isDir) 0 else it.size, it.mtime))
        kick()
    }
    fun uploadFiles(site: Site, dir: String, srcs: List<Src>) {
        for (s in srcs) add(Job(ids.getAndIncrement(), site, true, false, s.name, RPath.join(dir, s.name), null, s, null, s.size, s.mtime))
        kick()
    }
    fun uploadFolder(site: Site, dir: String, tree: DocumentFile) {
        val name = tree.name ?: "folder"
        add(Job(ids.getAndIncrement(), site, true, true, name, RPath.join(dir, name), null, null, tree, 0, 0))
        kick()
    }
    private fun add(j: Job) = synchronized(lock) { jobs.add(j) }

    fun cancel(j: Job) {
        if (j.finished) return
        j.cancelled = true
        if (j.state == JState.QUEUED) { j.state = JState.CANCELLED; if (j.tmp != null) { j.tmp!!.delete(); j.tmp = null; j.partial = false } }
        j.active?.abort()
        question?.let { if (it.job === j) it.answer(Clash.SKIP, false) }
    }
    fun cancelAll() { jobs.toList().forEach { cancel(it) } }
    fun retry(j: Job) {
        if (j.state != JState.FAILED && j.state != JState.CANCELLED) return
        j.cancelled = false; j.error = null; j.note = null; j.speed = 0; j.state = JState.QUEUED
        kick()
    }
    fun clearFinished() = synchronized(lock) { jobs.removeAll { it.state == JState.DONE || it.state == JState.SKIPPED || it.state == JState.CANCELLED } }

    // ─────────── 실행 ───────────
    fun kick() {
        synchronized(lock) {
            val want = Store.parallel
            while (workers < want && jobs.count { it.state == JState.QUEUED } > workers) {
                workers++
                Thread({ worker() }, "transfer").apply { isDaemon = true }.start()
            }
        }
        if (activeCount > 0 && !TransferService.running) try { ContextCompat.startForegroundService(app, Intent(app, TransferService::class.java)) } catch (_: Exception) {}
    }

    private fun next(): Job? = synchronized(lock) {
        jobs.firstOrNull { it.state == JState.QUEUED }?.also { it.state = JState.RUNNING }
    }

    private fun worker() {
        val conns = HashMap<String, Remote>()
        try {
            while (true) {
                val j = next() ?: break
                var r: Remote? = null
                try {
                    if (j.cancelled) { j.state = JState.CANCELLED; continue }
                    r = conns[j.site.id]?.takeIf { it.alive }
                    if (r == null) { conns.remove(j.site.id)?.close(); j.note = t("연결 중…", "Connecting…"); r = Remotes.connect(j.site); conns[j.site.id] = r }
                    j.note = null
                    j.active = r
                    run(j, r)
                    if (j.state == JState.RUNNING) j.state = JState.DONE
                } catch (e: Throwable) {
                    // 오류 · 취소 뒤의 연결은 상태를 알 수 없으므로 버림
                    conns.remove(j.site.id)?.let { try { it.close() } catch (_: Exception) {} }
                    if (j.cancelled) { j.state = JState.CANCELLED; if (j.tmp != null) { j.tmp!!.delete(); j.tmp = null; j.partial = false } }
                    else { j.error = if (e is Exception) Remotes.friendly(e) else e.toString(); j.state = JState.FAILED }
                } finally { j.active = null; j.speed = 0 }
            }
        } finally {
            conns.values.forEach { try { it.close() } catch (_: Exception) {} }
            synchronized(lock) {
                workers--
                if (workers == 0 && jobs.none { it.state == JState.QUEUED }) { applyAll = null; made.clear() }
            }
            // 일하는 동안 새로 들어온 작업
            if (jobs.any { it.state == JState.QUEUED }) kick()
        }
    }

    private fun run(j: Job, r: Remote) {
        if (j.folder) { if (j.up) expandUpload(j, r) else expandDownload(j, r); return }
        if (j.up) uploadFile(j, r) else downloadFile(j, r)
    }

    private fun progress(j: Job): Progress {
        var last = System.currentTimeMillis(); var lastBytes = j.done; var acc = 0L
        return Progress { n ->
            acc += n
            val now = System.currentTimeMillis()
            if (now - last >= 250) {
                j.done += acc; acc = 0
                val inst = (j.done - lastBytes) * 1000 / (now - last).coerceAtLeast(1)
                j.speed = if (j.speed == 0L) inst else (j.speed * 7 + inst * 3) / 10
                last = now; lastBytes = j.done
            }
            !j.cancelled
        }.also { lastFlush[j.id] = { if (acc > 0) { j.done += acc; acc = 0 } } }
    }
    private val lastFlush = java.util.concurrent.ConcurrentHashMap<Long, () -> Unit>()
    private fun flush(j: Job) { lastFlush.remove(j.id)?.invoke() }

    private fun expandDownload(j: Job, r: Remote) {
        j.note = t("폴더 살펴보는 중…", "Scanning folder…")
        // 먼저 끝까지 살펴본 뒤 폴더를 만듦: '이 휴대폰' 에서 받을 곳을 품은 폴더를 받아도 새로 만든 폴더를 또 따라 들어가지 않게
        class Dir(val name: String, val files: ArrayList<Pair<String, RItem>> = ArrayList(), val subs: ArrayList<Dir> = ArrayList())
        fun scan(path: String, name: String): Dir {
            if (j.cancelled) throw Cancelled()
            val d = Dir(name)
            for (c in r.list(path).sortedBy { it.name.lowercase() }) {
                val cp = RPath.join(path, c.name)
                if (c.isDir && c.link) continue
                if (c.isDir) d.subs.add(scan(cp, c.name)) else d.files.add(cp to c)
            }
            return d
        }
        val add = ArrayList<Job>()
        fun make(d: Dir, parent: LocalDir) {
            if (j.cancelled) throw Cancelled()
            val dir = parent.subdir(d.name)
            d.files.forEach { (cp, c) -> add.add(Job(ids.getAndIncrement(), j.site, false, false, c.name, cp, dir, null, null, c.size, c.mtime)) }
            d.subs.forEach { make(it, dir) }
        }
        make(scan(j.remote, j.name), j.localDir!!)
        insertAfter(j, add)
        j.note = t("파일 ${add.size}개", "${add.size} files")
    }

    private fun expandUpload(j: Job, r: Remote) {
        j.note = t("폴더 살펴보는 중…", "Scanning folder…")
        val add = ArrayList<Job>()
        fun mk(path: String) { val st = r.stat(path); if (st == null) r.mkdir(path) else if (!st.isDir) throw RemoteException(t("같은 이름의 파일이 있습니다: ", "A file has the same name: ") + path) }
        // 받을 때와 같은 까닭으로, 먼저 끝까지 살펴본 뒤 서버에 폴더를 만듦
        val dirs = ArrayList<String>()
        fun walk(d: DocumentFile, path: String) {
            if (j.cancelled) throw Cancelled()
            dirs.add(path)
            for (c in d.listFiles().sortedBy { (it.name ?: "").lowercase() }) {
                val n = c.name ?: continue
                val cp = RPath.join(path, n)
                if (c.isDirectory) walk(c, cp)
                else { val s = Src.of(c); add.add(Job(ids.getAndIncrement(), j.site, true, false, n, cp, null, s, null, s.size, s.mtime)) }
            }
        }
        walk(j.srcTree!!, j.remote)
        for (d in dirs) { if (j.cancelled) throw Cancelled(); mk(d) }
        insertAfter(j, add)
        j.note = t("파일 ${add.size}개", "${add.size} files")
    }

    private fun insertAfter(j: Job, add: List<Job>) {
        synchronized(lock) { val i = jobs.indexOf(j); if (i >= 0) jobs.addAll(i + 1, add) else jobs.addAll(add) }
        kick()
    }

    /** 같은 이름이 있을 때 정할 방식 */
    private fun decide(j: Job, existing: String): Clash {
        applyAll?.let { return it }
        val def = try { Clash.valueOf(Store.clash) } catch (_: Exception) { Clash.ASK }
        if (def != Clash.ASK) return def
        synchronized(askLock) {
            applyAll?.let { return it }
            if (j.cancelled) throw Cancelled()
            val q = Question(j, existing)
            question = q
            j.note = t("같은 이름이 있습니다 — 앱에서 정해 주세요", "Name exists — choose in the app")
            q.latch.await()
            if (question === q) question = null
            j.note = null
            if (j.cancelled) throw Cancelled()
            if (q.all) applyAll = q.choice
            return q.choice
        }
    }

    private fun newName(name: String, exists: (String) -> Boolean): String {
        val dot = name.lastIndexOf('.').let { if (it <= 0) name.length else it }
        val base = name.substring(0, dot); val ext = name.substring(dot)
        var i = 1
        while (true) { val n = "$base ($i)$ext"; if (!exists(n)) return n; i++ }
    }

    /** '이 휴대폰' 에서 원본과 받을(올릴) 파일이 같은 파일이면 true — 덮어쓰면 원본이 지워지므로 건너뜀 */
    private fun sameFile(j: Job, local: File?): Boolean {
        if (!j.site.local || local == null) return false
        val there = ThisPhone.provider?.file(j.remote) ?: return false
        return try { there.canonicalPath == local.canonicalPath } catch (_: Exception) { false }
    }
    private fun sameSkip(j: Job) { j.state = JState.SKIPPED; j.note = t("같은 파일입니다", "It's the same file") }

    internal fun downloadFile(j: Job, r: Remote) {
        val dir = j.localDir!!
        var offset = 0L
        var out: LocalFile? = null
        if (j.partial && r.canResumeDownload) {   // 끊긴 뒤 다시: 우리가 만든 것에만 이어서 (있던 파일에 이어 붙이지 않게)
            out = j.tmp ?: dir.find(j.target!!)
            val have = out?.size ?: 0
            if (out != null && (j.size <= 0 || have <= j.size)) offset = have
        }
        if (out == null) {
            var name = j.name
            val first = made.putIfAbsent(dir.label + "/" + name.lowercase(), j.site.id + j.remote)
            val ex = dir.find(name)
            if (first != null && first != j.site.id + j.remote) name = newName(name) { dir.find(it) != null || made.containsKey(dir.label + "/" + it.lowercase()) }.also { made[dir.label + "/" + it.lowercase()] = j.site.id + j.remote }
            else if (ex != null) {
                val exSize = ex.size
                when (decide(j, fmtSize(exSize) + (if (ex.mtime > 0) " · " + java.text.DateFormat.getDateTimeInstance().format(ex.mtime) else ""))) {
                    Clash.SKIP -> { j.state = JState.SKIPPED; return }
                    Clash.NEWER -> if (j.mtime in 1..ex.mtime) { j.state = JState.SKIPPED; return }
                    Clash.RESUME -> if (r.canResumeDownload) {
                        if (exSize == j.size) { j.done = j.size; j.state = JState.SKIPPED; j.note = t("이미 다 받음", "Already complete"); return }
                        if (exSize < j.size) { offset = exSize; out = ex }
                    }
                    Clash.RENAME -> name = newName(name) { dir.find(it) != null }
                    else -> {}
                }
            }
            j.target = name
            if (name == j.name && ex != null) {
                if (sameFile(j, ex.path)) { sameSkip(j); return }
                if (out == null) { out = dir.create("$name.${j.id}.syncpart"); j.tmp = out; j.over = true }   // 있던 파일은 다 받은 뒤에 바꿈
            }
            if (out == null) out = dir.create(name)
        }
        j.done = offset
        out.open(offset > 0).use { o ->
            j.partial = true
            val p = progress(j)
            try { r.download(j.remote, o, offset, p) } finally { flush(j) }
        }
        if (j.cancelled) throw Cancelled()
        var f: LocalFile = out
        if (j.tmp != null) {
            if (j.size > 0 && out.size != j.size) throw RemoteException(t("받은 크기가 다릅니다. 다시 시도하세요.", "The received size is different. Try again."))
            val old = dir.find(j.target!!)
            f = if (old != null) out.replace(old) else { val n = dir.create(j.target!!); out.replace(n) }
            j.tmp = null
        }
        j.partial = false
        f.setMtime(j.mtime)
        if (j.size <= 0 || j.done > j.size) j.size = j.done
    }

    internal fun uploadFile(j: Job, r: Remote) {
        val s = j.src!!
        var path = j.target ?: j.remote
        var offset = 0L
        if (j.partial) {
            // 끊긴 뒤 다시: 새로 만들던 파일이면 있는 만큼 이어서, 덮어쓰던 것이면 처음부터 (서버에 있는 것이 앞의 파일일 수 있음)
            if (!j.over && r.canResumeUpload && s.size >= 0) r.stat(path)?.let { if (!it.isDir && it.size <= minOf(s.size, j.done)) offset = it.size }
        } else {
            val ex = r.stat(path)
            if (ex != null) {
                if (ex.isDir) throw RemoteException(t("같은 이름의 폴더가 있습니다.", "A folder has the same name."))
                when (decide(j, fmtSize(ex.size) + (if (ex.mtime > 0) " · " + java.text.DateFormat.getDateTimeInstance().format(ex.mtime) else ""))) {
                    Clash.SKIP -> { j.state = JState.SKIPPED; return }
                    Clash.NEWER -> if (s.mtime in 1..ex.mtime) { j.state = JState.SKIPPED; return }
                    Clash.RESUME -> if (r.canResumeUpload && s.size >= 0) {
                        if (ex.size == s.size) { j.done = s.size; j.state = JState.SKIPPED; j.note = t("이미 다 올림", "Already complete"); return }
                        if (ex.size < s.size) offset = ex.size
                    }
                    Clash.OVERWRITE -> if (sameFile(j, s.uri?.let { Locals.fileOf(it) }) || (j.site.local && s.size == ex.size && kotlin.math.abs(s.mtime - ex.mtime) < 2000)) { sameSkip(j); return }
                    Clash.RENAME -> { val dir = RPath.parent(path); val names = r.list(dir).map { it.name }.toSet(); path = RPath.join(dir, newName(j.name) { it in names }) }
                    else -> {}
                }
                j.over = path == j.remote && offset == 0L
            }
            j.target = path
        }
        j.done = offset
        s.open(if (this::app.isInitialized) app else null).use { ins ->
            j.partial = true
            val p = progress(j)
            try { r.upload(ins, path, offset, s.size, s.mtime, p) } finally { flush(j) }
        }
        if (j.cancelled) throw Cancelled()
        j.partial = false
        if (j.size <= 0) j.size = j.done
    }
}
