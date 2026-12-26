package com.namulabs.sncnow.client

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files

/** 끊긴 전송: 있던 파일을 잃지 않고, 다시 시도할 때 엉뚱한 파일에 이어 붙이지 않음 */
class TransferTest {
    private val old = "OLD".repeat(1000).toByteArray(); private val new = ByteArray(9000) { (it * 7).toByte() }
    private lateinit var dir: File
    /** 메모리 서버. cutAt = 그만큼 보내고 끊음 (한 번) */
    class Fake(val files: HashMap<String, ByteArray> = HashMap(), var cutAt: Int = -1) : Remote {
        override val home = "/"; override val alive = true; override val canResumeUpload = true; override val canResumeDownload = true
        override fun list(path: String) = files.map { RItem(RPath.name(it.key), false, it.value.size.toLong(), 1000) }
        override fun stat(path: String) = files[path]?.let { RItem(RPath.name(path), false, it.size.toLong(), 1000) }
        override fun download(path: String, dst: OutputStream, offset: Long, p: Progress) {
            val b = files[path]!!; val end = if (cutAt >= 0) cutAt else b.size
            for (i in offset.toInt() until end) { dst.write(b[i].toInt()); p.add(1) }
            if (cutAt >= 0) { cutAt = -1; throw IOException("cut") }
        }
        override fun upload(src: InputStream, path: String, offset: Long, total: Long, mtime: Long, p: Progress) {
            src.skip(offset); val had = if (offset > 0) files[path]!!.copyOf(offset.toInt()) else ByteArray(0); val add = src.readBytes()
            val n = if (cutAt >= 0) cutAt else add.size
            files[path] = had + add.copyOf(n); p.add(n.toLong())
            if (cutAt >= 0) { cutAt = -1; throw IOException("cut") }
        }
        override fun mkdir(path: String) {}
        override fun delete(path: String, isDir: Boolean) { files.remove(path) }
        override fun rename(from: String, to: String) { files[to] = files.remove(from)!! }
        override fun close() {}
    }
    @Before fun up() { dir = Files.createTempDirectory("tr").toFile(); Transfers.applyAll = null }
    private val site = Site()
    private var ids = 100L
    private fun down(name: String, size: Int = new.size, remote: String = "/$name") = Job(ids++, site, false, false, name, remote, FileDir(dir), null, null, size.toLong(), 5000)
    private fun up(name: String) = Job(ids++, site, true, false, name, "/$name", null, Src(null, name, new.size.toLong(), 5000) { new.inputStream() }, null, new.size.toLong(), 5000)
    private fun cut(f: () -> Unit) { try { f(); fail("끊기지 않음") } catch (_: IOException) {} }

    @Test fun downloadOverwriteKeepsOldUntilDone() {
        val f = File(dir, "a.bin"); f.writeBytes(old); val r = Fake(hashMapOf("/a.bin" to new), 4000); Transfers.applyAll = Clash.OVERWRITE; val j = down("a.bin")
        cut { Transfers.downloadFile(j, r) }; assertArrayEquals(old, f.readBytes())
        Transfers.downloadFile(j, r); assertArrayEquals(new, f.readBytes()); assertEquals(listOf("a.bin"), dir.list()!!.toList())
    }
    @Test fun downloadRenameRetryLeavesOldAlone() {
        val f = File(dir, "b.bin"); f.writeBytes(old); val r = Fake(hashMapOf("/b.bin" to new), 4000); Transfers.applyAll = Clash.RENAME; val j = down("b.bin")
        cut { Transfers.downloadFile(j, r) }; Transfers.downloadFile(j, r); assertArrayEquals(old, f.readBytes()); assertArrayEquals(new, File(dir, "b (1).bin").readBytes())
    }
    @Test fun uploadRenameRetryLeavesOldAlone() {
        val r = Fake(hashMapOf("/c.bin" to old), 4000); Transfers.applyAll = Clash.RENAME; val j = up("c.bin")
        cut { Transfers.uploadFile(j, r) }; Transfers.uploadFile(j, r); assertArrayEquals(old, r.files["/c.bin"]); assertArrayEquals(new, r.files["/c (1).bin"])
    }
    @Test fun uploadOverwriteRetryStartsOver() {
        // 서버가 앞의 파일을 되돌려 놓은 경우: 그 뒤에 이어 붙이면 깨짐
        val r = Fake(hashMapOf("/d.bin" to old), 4000); Transfers.applyAll = Clash.OVERWRITE; val j = up("d.bin")
        cut { Transfers.uploadFile(j, r) }; r.files["/d.bin"] = old; Transfers.uploadFile(j, r); assertArrayEquals(new, r.files["/d.bin"])
    }
    @Test fun freshUploadResumes() { val r = Fake(cutAt = 4000); val j = up("e.bin"); cut { Transfers.uploadFile(j, r) }; Transfers.uploadFile(j, r); assertArrayEquals(new, r.files["/e.bin"]) }
    @Test fun namesDifferingOnlyInCase() {
        val r = Fake(hashMapOf("/A.txt" to old, "/a.txt" to new)); Transfers.applyAll = Clash.OVERWRITE
        Transfers.downloadFile(down("A.txt", old.size), r); Transfers.downloadFile(down("a.txt"), r)
        assertEquals(2, dir.list()!!.size); assertArrayEquals(old, File(dir, "A.txt").readBytes())
    }
    @Test fun linksAreNotFollowedWhenDeleting() {
        val gone = ArrayList<String>()
        val r = object : Remote by Fake() { override fun list(path: String) = if (path == "/d") listOf(RItem("l", true, 0, 0, true), RItem("f", false, 1, 0)) else listOf(RItem("inside", false, 1, 0)) }
        Remotes.deleteRecursive(r, "/d", { gone.add("rmdir $it") }, { gone.add("rm $it") }); assertEquals(listOf("rm /d/l", "rm /d/f", "rmdir /d"), gone)
    }
}
