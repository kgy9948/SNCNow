// 서버 켜기 · 끄기 + '네트워크에서 찾기' 응답 (UDP 7981) — Android 의존 없음
package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketException

object Discovery {
    const val PORT = 7981
    const val MAGIC = "NOWDISCOVER1"

    private fun js(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").filter { it >= ' ' } + "\""

    /**
     * PC SNCNow · ServerNow 와 같은 모양의 JSON (찾는 쪽이 읽는 키: name · host · ver · now · sftp · ftp · dav · davTls).
     * 휴대폰에는 NOW 고속 연결(now) · SFTP 가 없으므로 0 → 찾는 쪽은 WebDAV · FTP 단추만 보여 줌.
     * 추가 키(os · ftpTls · web · app)는 예전 ClientNow 가 무시함.
     */
    fun reply(name: String, host: String, ver: String, davPort: Int, ftpPort: Int): String =
        "{\"name\":${js(name)},\"host\":${js(host)},\"ver\":${js(ver)},\"now\":0,\"sftp\":0," +
            "\"ftp\":$ftpPort,\"dav\":$davPort,\"davTls\":false,\"ftpTls\":false,\"web\":$davPort,\"os\":\"android\",\"app\":\"SyncPier\"}"

    @Volatile private var sock: DatagramSocket? = null

    fun start() {
        if (sock != null) return
        val s = DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(PORT)) }
        sock = s
        Thread({
            val buf = ByteArray(512)
            while (true) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    if (String(p.data, 0, p.length, Charsets.US_ASCII) != MAGIC) continue
                    val c = Hub.cfg
                    if (c.lanOnly && !Net.isPrivate(p.address)) continue
                    if (!c.discovery || !Hub.running) continue
                    val r = reply(Hub.deviceName, Hub.host, Hub.appVersion + " (Android)",
                        if (Hub.davRunning) c.davPort else 0, if (Hub.ftpRunning) c.ftpPort else 0).toByteArray(Charsets.UTF_8)
                    s.send(DatagramPacket(r, r.size, p.socketAddress))
                } catch (e: SocketException) { if (sock !== s) break }
                catch (_: Exception) { }
            }
        }, "discovery").apply { isDaemon = true }.start()
    }

    fun stop() { val s = sock; sock = null; runCatching { s?.close() } }
}

object Servers {
    private var http: HttpServer? = null
    private var ftp: FtpServer? = null

    /** 설정대로 켬. 실패한 것은 이유 목록으로 */
    @Synchronized fun start(root: File): List<String> {
        stopInternal()
        val c = Hub.cfg
        val errs = ArrayList<String>()
        Hub.vfs = Vfs(root)
        Keep.recover()
        if (!root.isDirectory) errs.add(t("공유 폴더를 열 수 없습니다: ", "Cannot open the shared folder: ") + root.path)
        if (c.dav) runCatching { HttpServer(c.davPort).also { it.start(); http = it }; Hub.davRunning = true }
            .onFailure { errs.add(t("WebDAV · 웹 (포트 ${c.davPort}) 을 켜지 못함: ", "Could not start WebDAV/Web on port ${c.davPort}: ") + it.message) }
        if (c.ftp) runCatching { FtpServer(c.ftpPort, c.pasvFrom, c.pasvTo).also { it.start(); ftp = it }; Hub.ftpRunning = true }
            .onFailure { errs.add(t("FTP (포트 ${c.ftpPort}) 를 켜지 못함: ", "Could not start FTP on port ${c.ftpPort}: ") + it.message) }
        Hub.running = Hub.davRunning || Hub.ftpRunning
        if (Hub.running && c.discovery) runCatching { Discovery.start() }
            .onFailure { errs.add(t("네트워크 찾기(UDP ${Discovery.PORT}) 를 켜지 못함: ", "Could not start discovery on UDP ${Discovery.PORT}: ") + it.message) }
        Hub.errors = errs
        if (Hub.running) Hub.log("info", t("서버 켬 — ", "Server started — ") + root.path)
        errs.forEach { Hub.log("error", it) }
        return errs
    }

    private fun stopInternal() {
        http?.stop(); http = null
        ftp?.stop(); ftp = null
        Discovery.stop()
        Hub.davRunning = false; Hub.ftpRunning = false
    }

    @Synchronized fun stop() {
        val was = Hub.running
        stopInternal()
        Hub.running = false
        Hub.clients.clear()
        if (was) Hub.log("info", t("서버 끔", "Server stopped"))
    }
}
