// UPnP (IGD) 로 공유기에 웹 · WebDAV 포트를 여는 기능 — 기본 꺼짐.
//   SSDP 로 공유기를 찾고 → 장치 설명 XML 에서 WANIPConnection / WANPPPConnection 의 controlURL → SOAP AddPortMapping (1시간 임대, 20분마다 갱신)
//   서버를 끄거나 UPnP 를 끄면 DeletePortMapping. 만든 매핑은 prefs "upnp" 에 적어 두어 앱이 죽어도 다음에 지움.
//   앱을 지우면 지우는 코드를 돌릴 수 없으므로 임대(1시간)가 끝나면 공유기가 스스로 지움.
//   FTP 는 열지 않음 (수동 포트 범위 + 암호화 없음).
package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object Upnp {
    const val LEASE = 3600
    const val DESC = "SyncPier (Android)"
    private val SEARCH = listOf(
        "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
        "urn:schemas-upnp-org:device:InternetGatewayDevice:2",
        "urn:schemas-upnp-org:service:WANIPConnection:1",
        "urn:schemas-upnp-org:service:WANIPConnection:2",
        "urn:schemas-upnp-org:service:WANPPPConnection:1",
    )
    private val SERVICES = listOf("WANIPConnection:2", "WANIPConnection:1", "WANPPPConnection:1")

    /** 공유기 하나 (제어 주소 · 서비스 종류 · 이 휴대폰의 LAN 주소) */
    data class Igd(val ctl: String, val st: String, val lanIp: String)
    class SoapError(val code: Int, msg: String) : Exception(msg)

    /** 화면에 보일 상태 한 줄 (null = 꺼짐) · 좋은 상태인지 */
    var status by mutableStateOf<String?>(null)
    var ok by mutableStateOf(false)
    var busy by mutableStateOf(false)

    private lateinit var sp: SharedPreferences
    private val ex = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "upnp").apply { isDaemon = true } }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences("upnp", Context.MODE_PRIVATE)
        // 앱이 죽었을 때 남은 매핑 정리 · 켜져 있으면 20분마다 다시 등록 (임대 1시간)
        ex.execute { syncNow() }
        ex.scheduleWithFixedDelay({ syncNow() }, 20, 20, TimeUnit.MINUTES)
    }

    /** 지금 설정 · 서버 상태에 맞춰 열거나 닫음 (백그라운드) */
    fun sync() { if (::sp.isInitialized) ex.execute { syncNow() } }

    /** 공유기만 확인 (매핑하지 않음): 찾으면 바깥 주소를 알려 줌 */
    fun probe() {
        if (!::sp.isInitialized) return
        ui(busy = true)
        ex.execute {
            try {
                val g = discover() ?: run { ui(t("공유기가 UPnP 를 지원하지 않거나 꺼져 있습니다", "The router doesn't support UPnP or has it turned off"), false); return@execute }
                val ip = runCatching { externalIp(g) }.getOrNull()
                ui(t("UPnP 공유기를 찾았습니다", "Found a UPnP router") + (if (!ip.isNullOrEmpty()) t(" · 바깥 주소 ", " · public address ") + ip else ""), true)
            } catch (e: Exception) { ui(t("확인 실패: ", "Check failed: ") + (e.message ?: e.javaClass.simpleName), false) }
        }
    }

    @Synchronized private fun syncNow() {
        val c = Hub.cfg
        val want = c.upnp && c.dav && Hub.running && Hub.davRunning
        val recCtl = sp.getString("ctl", null)
        val recSt = sp.getString("st", null)
        val recPort = sp.getInt("port", 0)
        // 다른 포트로 바뀌었거나 꺼야 하면 적어 둔 매핑을 지움
        if (recCtl != null && recSt != null && recPort > 0 && (!want || recPort != c.davPort)) {
            runCatching { delete(recCtl, recSt, recPort) }.onFailure { Hub.log("error", "UPnP: " + t("매핑을 지우지 못함 — ", "could not remove the mapping — ") + it.message) }
            sp.edit().clear().apply()
            Hub.log("info", "UPnP: " + t("공유기 포트 $recPort 닫음", "closed router port $recPort"))
        }
        if (!want) { ui(if (c.upnp) t("서버가 켜지면 공유기 포트를 엽니다", "Opens the router port when the server starts") else null, false); return }
        ui(busy = true)
        try {
            val g = discover() ?: throw Exception(t("공유기가 UPnP 를 지원하지 않거나 꺼져 있습니다", "The router doesn't support UPnP or has it turned off"))
            val fresh = sp.getString("ctl", null) == null
            add(g, c.davPort)
            sp.edit().putString("ctl", g.ctl).putString("st", g.st).putInt("port", c.davPort).apply()
            val ip = runCatching { externalIp(g) }.getOrNull().orEmpty()
            if (fresh) Hub.log("info", "UPnP: " + t("공유기 포트 ${c.davPort} 열음", "opened router port ${c.davPort}") + (if (ip.isNotEmpty()) " ($ip)" else ""))
            ui(t("열림 — 바깥 주소 ", "Open — public address ") + (if (ip.isNotEmpty()) "http://$ip:${c.davPort}" else "?") + t(" → 이 휴대폰 ", " → this phone ") + g.lanIp + ":" + c.davPort, true)
        } catch (e: SoapError) {
            val m = if (e.code == 718) t("다른 기기가 이미 공유기의 포트 ${c.davPort} 를 쓰고 있습니다", "Another device already uses router port ${c.davPort}") else "UPnP ${e.code}: ${e.message}"
            ui(m, false); Hub.log("error", "UPnP: $m")
        } catch (e: Exception) {
            val m = e.message ?: e.javaClass.simpleName
            ui(m, false); Hub.log("error", "UPnP: $m")
        }
    }

    private fun ui(s: String? = status, good: Boolean = ok, busy: Boolean = false) = main.post { status = s; ok = good; this.busy = busy }

    // ───────── 공유기 찾기 · SOAP ─────────

    fun discover(waitMs: Int = 3000): Igd? {
        val locs = LinkedHashSet<String>()
        DatagramSocket().use { s ->
            s.soTimeout = 400
            val dst = InetSocketAddress(InetAddress.getByName("239.255.255.250"), 1900)
            for (st in SEARCH) {
                val m = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n".toByteArray(Charsets.US_ASCII)
                runCatching { s.send(DatagramPacket(m, m.size, dst)) }
            }
            val end = System.currentTimeMillis() + waitMs
            val buf = ByteArray(2048)
            while (System.currentTimeMillis() < end) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    parseLocation(String(p.data, 0, p.length, Charsets.ISO_8859_1))?.let { locs.add(it) }
                    if (locs.isNotEmpty() && System.currentTimeMillis() > end - waitMs + 1200) break   // 첫 응답 뒤 조금만 더 기다림
                } catch (_: SocketTimeoutException) { if (locs.isNotEmpty()) break }
            }
        }
        for (loc in locs) {
            val xml = runCatching { http(loc, null, null) }.getOrNull() ?: continue
            val (ctl, st) = parseService(xml, loc) ?: continue
            val u = URL(ctl)
            val lan = runCatching { Socket().use { so -> so.connect(InetSocketAddress(u.host, if (u.port > 0) u.port else 80), 2000); so.localAddress.hostAddress } }.getOrNull() ?: continue
            return Igd(ctl, st, lan)
        }
        return null
    }

    fun add(g: Igd, port: Int) {
        fun go(lease: Int) = soap(g.ctl, g.st, "AddPortMapping", listOf(
            "NewRemoteHost" to "", "NewExternalPort" to "$port", "NewProtocol" to "TCP", "NewInternalPort" to "$port",
            "NewInternalClient" to g.lanIp, "NewEnabled" to "1", "NewPortMappingDescription" to DESC, "NewLeaseDuration" to "$lease"))
        try { go(LEASE) } catch (e: SoapError) { if (e.code == 725) go(0) else throw e }   // 725 = 영구 임대만 지원
    }

    fun delete(ctl: String, st: String, port: Int) {
        try { soap(ctl, st, "DeletePortMapping", listOf("NewRemoteHost" to "", "NewExternalPort" to "$port", "NewProtocol" to "TCP")) }
        catch (e: SoapError) { if (e.code != 714) throw e }   // 714 = 이미 없음
    }

    fun externalIp(g: Igd): String? = tag(soap(g.ctl, g.st, "GetExternalIPAddress", emptyList()), "NewExternalIPAddress")

    private fun soap(ctl: String, st: String, action: String, args: List<Pair<String, String>>): String {
        val body = soapBody(st, action, args)
        return http(ctl, body, "\"$st#$action\"")
    }

    private fun http(url: String, body: String?, action: String?): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 5000
        try {
            if (body != null) {
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                c.setRequestProperty("SOAPAction", action)
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val text = stream?.use { s -> ByteArrayOutputStream().also { s.copyTo(it) }.toString("UTF-8") }.orEmpty()
            if (code >= 400) {
                val e = parseSoapError(text)
                throw if (e != null) SoapError(e.first, e.second) else Exception("HTTP $code")
            }
            return text
        } finally { c.disconnect() }
    }

    // ───────── 순수 함수 (단위 시험) ─────────

    /** SSDP 응답에서 LOCATION 헤더 */
    fun parseLocation(resp: String): String? = resp.lineSequence()
        .firstOrNull { it.startsWith("location:", ignoreCase = true) }?.substringAfter(':')?.trim()?.takeIf { it.startsWith("http") }

    /** 장치 설명 XML 에서 WAN 연결 서비스의 (절대 controlURL, serviceType) */
    fun parseService(xml: String, location: String): Pair<String, String>? {
        val base = tag(xml, "URLBase")?.takeIf { it.isNotBlank() } ?: location
        val blocks = Regex("<(?:\\w+:)?service>(.*?)</(?:\\w+:)?service>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { it.groupValues[1] }.toList()
        for (want in SERVICES) for (b in blocks) {
            val st = tag(b, "serviceType")?.trim() ?: continue
            if (!st.endsWith(want)) continue
            val ctl = tag(b, "controlURL")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            return runCatching { URL(URL(base), ctl).toString() }.getOrNull()?.let { it to st }
        }
        return null
    }

    fun soapBody(st: String, action: String, args: List<Pair<String, String>>): String =
        "<?xml version=\"1.0\"?>\r\n<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$action xmlns:u=\"$st\">" + args.joinToString("") { (k, v) -> "<$k>${esc(v)}</$k>" } + "</u:$action></s:Body></s:Envelope>"

    /** SOAP 오류 (errorCode, errorDescription) */
    fun parseSoapError(xml: String): Pair<Int, String>? {
        val code = tag(xml, "errorCode")?.trim()?.toIntOrNull() ?: return null
        return code to (tag(xml, "errorDescription")?.trim() ?: "")
    }

    /** 이름공간 접두사를 무시하고 첫 <name>…</name> 의 글 */
    fun tag(xml: String, name: String): String? =
        Regex("<(?:\\w+:)?$name(?:\\s[^>]*)?>(.*?)</(?:\\w+:)?$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.let(::unesc)

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun unesc(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
