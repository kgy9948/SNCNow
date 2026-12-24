package com.namulabs.sncnow.client

import com.namulabs.sncnow.t
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/** 받을 곳 (폴더) — 앱 안 파일(Download/SNCNow) 또는 사용자가 고른 SAF 폴더 */
interface LocalDir {
    val label: String
    fun find(name: String): LocalFile?
    fun subdir(name: String): LocalDir
    fun create(name: String): LocalFile
}

interface LocalFile {
    val name: String
    val size: Long
    val mtime: Long
    /** 실제 파일 위치 (알 수 없으면 null) */
    val path: File? get() = null
    /** append = 이어 쓰기, 아니면 처음부터 (기존 내용 지움) */
    fun open(append: Boolean): OutputStream
    fun setMtime(ms: Long) {}
}

class FileDir(val dir: File) : LocalDir {
    override val label get() = dir.absolutePath.substringAfter("/emulated/0/")
    override fun find(name: String) = File(dir, name).takeIf { it.isFile }?.let { FileF(it) }
    override fun subdir(name: String): LocalDir {
        val d = File(dir, name)
        if (!d.isDirectory && !d.mkdirs()) throw RemoteException(t("폴더를 만들 수 없습니다: ", "Cannot create folder: ") + d.path)
        return FileDir(d)
    }
    override fun create(name: String): LocalFile {
        if (!dir.isDirectory) dir.mkdirs()
        return FileF(File(dir, name))
    }
    class FileF(val f: File) : LocalFile {
        override val name: String get() = f.name
        override val path get() = f
        override val size get() = f.length()
        override val mtime get() = f.lastModified()
        override fun open(append: Boolean): OutputStream = FileOutputStream(f, append)
        override fun setMtime(ms: Long) { if (ms > 0) try { f.setLastModified(ms) } catch (_: Exception) {} }
    }
}

class SafDir(private val ctx: Context, val doc: DocumentFile) : LocalDir {
    override val label get() = doc.name ?: doc.uri.lastPathSegment ?: "?"
    private var kids: MutableMap<String, DocumentFile>? = null
    private fun kids() = kids ?: synchronized(this) { kids ?: doc.listFiles().associateBy { it.name ?: "" }.toMutableMap().also { kids = it } }

    override fun find(name: String) = synchronized(this) { kids()[name]?.takeIf { it.isFile }?.let { SafF(ctx, it) } }
    override fun subdir(name: String): LocalDir = synchronized(this) {
        val d = kids()[name]?.takeIf { it.isDirectory } ?: doc.createDirectory(name)?.also { kids()[name] = it }
            ?: throw RemoteException(t("폴더를 만들 수 없습니다: ", "Cannot create folder: ") + name)
        SafDir(ctx, d)
    }
    override fun create(name: String): LocalFile = synchronized(this) {
        kids()[name]?.takeIf { it.isFile }?.let { return SafF(ctx, it) }
        val f = doc.createFile("application/octet-stream", name) ?: throw RemoteException(t("파일을 만들 수 없습니다: ", "Cannot create file: ") + name)
        kids()[f.name ?: name] = f
        SafF(ctx, f)
    }
    class SafF(val ctx: Context, val d: DocumentFile) : LocalFile {
        override val name get() = d.name ?: "?"
        override val path get() = Locals.fileOf(d.uri)
        override val size get() = d.length()
        override val mtime get() = d.lastModified()
        override fun open(append: Boolean): OutputStream {
            val modes = if (append) listOf("wa") else listOf("wt", "rwt", "w")
            for (m in modes) try { ctx.contentResolver.openOutputStream(d.uri, m)?.let { return it } } catch (_: Exception) {}
            throw RemoteException(t("파일을 열 수 없습니다: ", "Cannot open file: ") + name)
        }
    }
}

object Locals {
    /** 기본 받을 곳: 공용 Download/SNCNow (Android 11+ 는 권한 없이, 10 이하는 저장소 권한) */
    /** 옛 이름으로 받던 폴더가 이미 있으면 계속 그곳에 (받은 파일이 둘로 나뉘지 않게) */
    fun defaultDir() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).let { d -> FileDir(File(d, "SNCNow").takeIf { it.isDirectory } ?: File(d, "SyncPier")) }

    fun downloadRoot(ctx: Context): LocalDir {
        val tree = Store.downloadTree
        if (tree.isNotEmpty()) {
            val d = try { DocumentFile.fromTreeUri(ctx, Uri.parse(tree)) } catch (_: Exception) { null }
            if (d != null && d.canWrite()) return SafDir(ctx, d)
        }
        return defaultDir()
    }

    /** 파일 고르기 창이 준 주소 → 내장 저장소의 실제 파일 (다른 앱이 준 주소면 null) */
    fun fileOf(uri: Uri): File? = try {
        if (uri.authority != "com.android.externalstorage.documents") null
        else DocumentsContract.getDocumentId(uri).takeIf { it.startsWith("primary:") }?.let { File(Environment.getExternalStorageDirectory(), it.removePrefix("primary:")) }
    } catch (_: Exception) { null }

    fun label(@Suppress("UNUSED_PARAMETER") ctx: Context) = labelOf(Store.downloadTree)
    fun labelOf(tree: String): String {
        if (tree.isEmpty()) return "Download/SyncPier"
        return try { Uri.decode(Uri.parse(tree).lastPathSegment ?: tree).substringAfter(':').let { it.ifEmpty { "/" } } } catch (_: Exception) { tree }
    }
}

/** 올릴 파일 하나 */
class Src(val uri: Uri, val name: String, val size: Long, val mtime: Long) {
    fun open(ctx: Context): InputStream = ctx.contentResolver.openInputStream(uri) ?: throw RemoteException(t("파일을 열 수 없습니다: ", "Cannot open file: ") + name)

    companion object {
        fun of(ctx: Context, uri: Uri): Src {
            var name = uri.lastPathSegment ?: "file"; var size = -1L
            try {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.let { name = it }
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
            } catch (_: Exception) {}
            val mt = try { DocumentFile.fromSingleUri(ctx, uri)?.lastModified() ?: 0 } catch (_: Exception) { 0L }
            return Src(uri, name.substringAfterLast('/'), size, mt)
        }
        fun of(d: DocumentFile) = Src(d.uri, d.name ?: "file", d.length(), d.lastModified())
    }
}
