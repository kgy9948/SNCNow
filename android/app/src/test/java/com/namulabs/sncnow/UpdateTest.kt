package com.namulabs.sncnow

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class UpdateTest {
    private val now = 1_800_000_000_000L
    private fun rel(v: String, names: List<String> = listOf("SyncPier-$v-Setup.exe", "SyncPier-$v.apk"), digest: String? = null, pre: Boolean = false) =
        """{"tag_name":"v$v","prerelease":$pre,"body":"notes $v","assets":[${names.joinToString(",") { """{"name":"$it","size":10,"browser_download_url":"https://x/$it"${if (digest != null) ",\"digest\":\"$digest\"" else ""}}""" }}]}"""
    private fun site(age: Long, vararg r: String) = """{"generated":${(now - age) / 1000},"repos":{"SyncPier":[${r.joinToString(",")}]}}"""

    @Test fun versions() {
        assertEquals("1.2.0", UpdateCore.versionOf("v1.2")); assertNull(UpdateCore.versionOf("latest"))
        assertTrue(UpdateCore.newer("1.10.0", "1.9.9")); assertTrue(UpdateCore.newer("2.0.0", "1.9")); assertFalse(UpdateCore.newer("1.0.0", "1.0.0")); assertFalse(UpdateCore.newer("0.9.9", "1.0.0"))
    }
    @Test fun siteJson() {
        val r = UpdateCore.fromSite(site(60_000, rel("1.1.0"), rel("1.3.0", pre = true), rel("1.2.0")), now)!!
        assertEquals("1.2.0", r.version); assertEquals("https://x/SyncPier-1.2.0.apk", r.url); assertEquals("", r.sha256)
        assertNull("3시간이 지난 것은 믿지 않음", UpdateCore.fromSite(site(3 * 3600_000L + 5000, rel("1.2.0")), now))
        assertNull("이 앱이 없으면", UpdateCore.fromSite("""{"generated":${now / 1000},"repos":{}}""", now))
    }
    @Test fun assetAndDigest() {
        assertEquals("ab12", UpdateCore.release(JSONObject(rel("1.1.0", digest = "sha256:AB12")))!!.sha256)
        assertNull("APK 가 없는 릴리스", UpdateCore.release(JSONObject(rel("1.1.0", listOf("SyncPier-1.1.0-Setup.exe")))))
        assertNull("다른 버전의 APK", UpdateCore.release(JSONObject(rel("1.1.0", listOf("SyncPier-1.0.0.apk")))))
    }
    @Test fun redirect() {
        val r = UpdateCore.fromRedirect("https://github.com/kgy9948/SyncPier/releases/tag/v1.4.0", "https://github.com")!!
        assertEquals("1.4.0", r.version); assertEquals("https://github.com/kgy9948/SyncPier/releases/download/v1.4.0/SyncPier-1.4.0.apk", r.url)
        assertNull(UpdateCore.fromRedirect("https://github.com/kgy9948/SyncPier/releases", "https://github.com"))
    }
    @Test fun notesByLanguage() {
        val b = "### 새 버전 · New\r\n- **하나** 더함\n\n---\n- **One** added, see [site](https://x)"
        assertEquals("새 버전 · New\n• 하나 더함", UpdateCore.notes(b, true)); assertEquals("• One added, see site", UpdateCore.notes(b, false)); assertEquals("• 만", UpdateCore.notes("- 만", false))
    }
    @Test fun fileCheck() {
        val f = File.createTempFile("snc", ".apk"); f.writeBytes("abc".toByteArray())
        val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        try {
            assertNull(UpdateCore.checkFile(f, Release("1", "", "", 3, sha))); assertNull(UpdateCore.checkFile(f, Release("1", "", "", 0, "")))
            assertEquals(UpdateCore.Bad.SIZE, UpdateCore.checkFile(f, Release("1", "", "", 4, sha))); assertEquals(UpdateCore.Bad.HASH, UpdateCore.checkFile(f, Release("1", "", "", 3, sha.replace('b', 'c'))))
        } finally { f.delete() }
    }
    @Test fun apkCheck() {
        val me = setOf("k1")
        assertNull(UpdateCore.checkApk("a", 2, me, "a", 1, me)); assertEquals(UpdateCore.Bad.NOT_APK, UpdateCore.checkApk(null, 2, me, "a", 1, me))
        assertEquals(UpdateCore.Bad.PACKAGE, UpdateCore.checkApk("b", 2, me, "a", 1, me)); assertEquals(UpdateCore.Bad.SIGNER, UpdateCore.checkApk("a", 2, setOf("k2"), "a", 1, me))
        assertEquals(UpdateCore.Bad.SIGNER, UpdateCore.checkApk("a", 2, emptySet(), "a", 1, emptySet())); assertEquals(UpdateCore.Bad.OLD, UpdateCore.checkApk("a", 1, me, "a", 1, me))
    }
}
