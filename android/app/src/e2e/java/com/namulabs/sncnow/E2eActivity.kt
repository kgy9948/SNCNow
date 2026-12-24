// 시험용 빌드(-Pe2e)에만: 앱의 실제 연결 코드로 목록 · 올리기 · 받기 · SHA-256 비교 · 이름 바꾸기 · 지우기를 하고 결과를 로그(E2E)로
//   adb shell am start -n com.namulabs.sncnow/.E2eActivity --es urls "now://user@10.0.2.2:7980,sftp://…" --es pw 비밀번호
package com.namulabs.sncnow

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.util.Log
import com.namulabs.sncnow.client.Crypto
import com.namulabs.sncnow.client.RPath
import com.namulabs.sncnow.client.Remotes
import com.namulabs.sncnow.client.Site
import com.namulabs.sncnow.client.Trust
import java.io.File
import java.util.Random
import kotlin.concurrent.thread

class E2eActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val urls = (intent.getStringExtra("urls") ?: "").split(','); val pw = intent.getStringExtra("pw") ?: ""; val root = intent.getStringExtra("root") ?: ""
        // 쓸 기능 시험: --es crash SERVER|CLIENT = 저장만 하고 멈추기 전에 갑자기 죽음, --es job url = 느린 서버의 첫 폴더를 받기 시작
        intent.getStringExtra("crash")?.let { if (Roles.now.name == it) { finish(); return }   // 시스템이 이 화면을 되살린 것
            Roles.save(Role.valueOf(it)); android.os.Process.killProcess(android.os.Process.myPid()) }
        thread(isDaemon = true) { while (true) { Trust.pending?.let { Log.i("E2E", "TRUST ${it.host} ${it.fp}"); it.answer(true) }; Thread.sleep(100) } }
        intent.getStringExtra("job")?.let { j ->
            thread {
                val u = Uri.parse(j); val site = Site(name = "느린 곳", proto = u.scheme!!, host = u.host!!, port = u.port, user = u.userInfo ?: "", passEnc = Crypto.encrypt(pw))
                com.namulabs.sncnow.client.Store.saveSite(site)
                val items = Remotes.connect(site).use { r -> r.list("/").take(1) }
                com.namulabs.sncnow.client.Transfers.download(site, "/", items, com.namulabs.sncnow.client.FileDir(File(getExternalFilesDir(null), "job").apply { deleteRecursively(); mkdirs() }))
                Log.i("E2E", "JOB started"); finish()
            }
            return
        }
        thread { urls.forEach { one(Uri.parse(it), pw, root) }; Log.i("E2E", "DONE") }
    }

    private fun one(u: Uri, pw: String, root: String) {
        val dir = File(cacheDir, "e2e").apply { deleteRecursively(); mkdirs() }
        fun log(s: String) { Log.i("E2E", "${u.scheme} $s") }
        try {
            fun open(p: String) = Remotes.connect(Site(proto = u.scheme!!, host = u.host!!, port = u.port, user = u.userInfo ?: "", passEnc = Crypto.encrypt(p)))
            try { open("wrong-password").use { it.list(it.home) }; log("FAIL wrong password accepted") } catch (e: Exception) { log("OK wrong password: ${e.message}") }
            open(pw).use { r ->
                val base = RPath.join(root.ifEmpty { r.home }, "e2e 시험 " + u.scheme)
                r.mkdir(base)
                val rnd = Random(7)
                for ((name, size) in listOf("큰 파일.bin" to 12_345_678, "작은 것.txt" to 777, "빈 파일" to 0)) {
                    val src = File(dir, "src"); src.outputStream().use { o -> val b = ByteArray(65536); var n = size; while (n > 0) { rnd.nextBytes(b); val k = minOf(n, b.size); o.write(b, 0, k); n -= k } }
                    val path = RPath.join(base, name); val out = File(dir, "out")
                    src.inputStream().use { r.upload(it, path, 0, src.length(), src.lastModified()) { true } }
                    val it0 = r.list(base).firstOrNull { it.name == name }
                    out.outputStream().use { o -> r.download(path, o, 0) { true } }
                    val same = UpdateCore.sha256(src) == UpdateCore.sha256(out)
                    log((if (same && it0?.size == size.toLong()) "OK" else "FAIL") + " $name $size list=${it0?.size} sha=${UpdateCore.sha256(out).take(12)}")
                }
                r.rename(RPath.join(base, "작은 것.txt"), RPath.join(base, "바꾼 것.txt"))
                val names = r.list(base).map { it.name }.sorted(); log((if (names == listOf("바꾼 것.txt", "빈 파일", "큰 파일.bin").sorted()) "OK" else "FAIL") + " rename list=$names")
                if (!intent.getBooleanExtra("keep", false)) { r.delete(base, true); log((if (r.list(root.ifEmpty { r.home }).none { it.name == RPath.name(base) }) "OK" else "FAIL") + " delete") }
            }
        } catch (e: Throwable) { log("FAIL ${e.javaClass.simpleName}: ${e.message}"); Log.w("E2E", e) }
    }
}
