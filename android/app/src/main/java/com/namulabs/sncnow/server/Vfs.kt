// 공유 폴더 안의 경로만 허용 ("/a/../b" 정리, 루트 밖 · 바로가기로 빠져나가기 거절)
package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

class Vfs(rootDir: File) {
    val root: File = rootDir.canonicalFile

    companion object {
        /** "/a/./b//c/../d" → "/a/b/d". 루트 위로 올라가거나 이상한 글자가 있으면 null */
        fun normalize(path: String): String? {
            if (path.indexOf('\u0000') >= 0) return null
            val out = ArrayList<String>()
            for (seg in path.split('/', '\\')) {
                when (seg) {
                    "", "." -> {}
                    ".." -> { if (out.isEmpty()) return null; out.removeAt(out.size - 1) }
                    else -> out.add(seg)
                }
            }
            return "/" + out.joinToString("/")
        }

        /** 현재 폴더 기준 경로 (절대 경로면 그대로) */
        fun join(cwd: String, arg: String): String? = normalize(if (arg.startsWith("/") || arg.startsWith("\\")) arg else "$cwd/$arg")

        fun parent(v: String): String = if (v == "/" || !v.contains('/')) "/" else v.substringBeforeLast('/').ifEmpty { "/" }
        fun name(v: String): String = v.substringAfterLast('/')

        /** 올릴 때 받은 파일 이름 → 안전한 이름 (경로 부분 · 제어 문자 제거) */
        fun safeName(n: String): String? {
            val s = n.substringAfterLast('/').substringAfterLast('\\').filter { it >= ' ' }.trim()
            return if (s.isEmpty() || s == "." || s == "..") null else s.take(255)
        }
    }

    /** 가상 경로 → 실제 파일. 공유 폴더 밖이면 null */
    fun resolve(virtual: String): File? {
        val n = normalize(virtual) ?: return null
        val f = if (n == "/") root else File(root, n.substring(1))
        return if (inside(f)) f else null
    }

    fun virtualOf(f: File): String {
        val r = root.path
        val p = f.path
        if (p == r) return "/"
        val pre = if (r.endsWith(File.separator)) r else r + File.separator
        return if (p.startsWith(pre)) "/" + p.substring(pre.length).replace(File.separatorChar, '/') else "/"
    }

    /** 실제로 있는 가장 가까운 상위까지 따라가 진짜 위치(canonical)가 루트 안인지 */
    fun inside(f: File): Boolean {
        var p: File? = f
        while (p != null && !Files.exists(p.toPath(), LinkOption.NOFOLLOW_LINKS)) p = p.parentFile
        if (p == null) return false
        // 깨진 바로가기(가리키는 곳이 없음)를 통해 밖에 새 파일을 만드는 것을 막음
        if (Files.isSymbolicLink(p.toPath()) && !p.exists()) return false
        val c = runCatching { p.canonicalPath }.getOrNull() ?: return false
        val r = root.path
        return c == r || c.startsWith(if (r.endsWith(File.separator)) r else r + File.separator)
    }
}
