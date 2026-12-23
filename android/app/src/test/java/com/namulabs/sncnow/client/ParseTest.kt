package com.namulabs.sncnow.client

import com.namulabs.sncnow.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseTest {
    private val propfind = """<?xml version="1.0" encoding="utf-8"?>
<d:multistatus xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">
 <d:response><d:href>/dav/files/me/</d:href>
  <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype><d:getlastmodified>Tue, 15 Dec 2026 10:00:00 GMT</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
 </d:response>
 <d:response><d:href>/dav/files/me/%EC%82%AC%EC%A7%84/</d:href>
  <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
  <d:propstat><d:prop><d:getcontentlength/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat>
 </d:response>
 <d:response><d:href>http://host:8080/dav/files/me/a%20b%2Bc.txt</d:href>
  <d:propstat><d:prop><d:resourcetype/><d:getcontentlength>1234</d:getcontentlength><d:getlastmodified>Wed, 16 Dec 2026 01:02:03 GMT</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
 </d:response>
</d:multistatus>"""

    @Test fun propfind() {
        val r = DavRemote.parsePropfind(propfind.byteInputStream(), "/dav/files/me")
        assertEquals(3, r.size)
        assertEquals("/", r[0].first); assertTrue(r[0].second.isDir)
        assertEquals("/사진", r[1].first); assertEquals("사진", r[1].second.name); assertTrue(r[1].second.isDir)
        val f = r[2].second
        assertEquals("/a b+c.txt", r[2].first); assertEquals("a b+c.txt", f.name); assertFalse(f.isDir); assertEquals(1234L, f.size)
        assertEquals(1797382923000L, f.mtime)
    }

    @Test fun propfindNoBase() {
        val xml = """<D:multistatus xmlns:D="DAV:"><D:response><D:href>/x/</D:href><D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>"""
        val r = DavRemote.parsePropfind(xml.byteInputStream(), "")
        assertEquals("/x", r[0].first); assertTrue(r[0].second.isDir)
    }

    @Test fun discoveryPc() {
        val f = Discover.parse("""{"name":"STUDIO-PC","host":"STUDIO-PC","ver":"1.4.0","now":7980.0,"sftp":22.0,"ftp":21.0,"dav":0.0,"davTls":false}""", "192.168.0.10")!!
        assertEquals("STUDIO-PC", f.name); assertEquals(22, f.sftp); assertEquals(7980, f.now); assertEquals(0, f.dav)
        assertEquals("sftp", f.options()[0].first); assertFalse(f.isAndroid)
    }

    @Test fun discoveryAndroidUnknownFields() {
        val f = Discover.parse("""{"name":"Pixel","ver":"1.0.0","now":0,"sftp":0,"ftp":"2121","dav":8080,"davTls":true,"os":"android","extra":{"x":1}}""", "192.168.0.31")!!
        assertEquals("davs", f.options()[0].first); assertEquals(8080, f.options()[0].second); assertEquals(2121, f.ftp); assertTrue(f.isAndroid)
        assertNull(Discover.parse("not json", "1.2.3.4"))
        assertNotNull(Discover.parse("{}", "1.2.3.4"))
    }

    @Test fun mergePrefersLan() {
        val l = ArrayList<Discover.Found>()
        Discover.merge(l, Discover.parse("""{"name":"A","host":"A","sftp":22}""", "100.70.1.2")!!)
        Discover.merge(l, Discover.parse("""{"name":"A","host":"A","sftp":22}""", "192.168.1.5")!!)
        assertEquals(1, l.size); assertEquals("192.168.1.5", l[0].address)
    }

    @Test fun paths() {
        assertEquals("/a/c", RPath.norm("a/b/../c/"))
        assertEquals("/", RPath.parent("/a")); assertEquals("/a", RPath.parent("/a/b/"))
        assertEquals("b", RPath.name("/a/b"))
        assertEquals("/a%20b/%EC%82%AC", DavRemote.encodePath("/a b/사"))
    }
}
