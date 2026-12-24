// 홈: 서버 켜기 · 주소 · 접속한 기기와, 연결할 곳을 한눈에
package com.namulabs.sncnow

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namulabs.sncnow.client.Sessions
import com.namulabs.sncnow.client.Site
import com.namulabs.sncnow.client.SiteRow
import com.namulabs.sncnow.client.Store
import com.namulabs.sncnow.client.ThisPhone
import com.namulabs.sncnow.client.Transfers
import com.namulabs.sncnow.server.ServerPrefs
import com.namulabs.sncnow.server.Snap
import com.namulabs.sncnow.server.Storage
import com.namulabs.sncnow.server.rememberPower
import com.namulabs.sncnow.server.rememberSnap

@Composable
fun HomeScreen() {
    val p = LocalPal.current
    val s = rememberSnap()
    Column(Modifier.fillMaxSize()) {
        Header("SyncPier", t("이 휴대폰을 서버로 쓰고, 다른 서버와 파일을 주고받습니다", "Use this phone as a server and exchange files with others"))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { ServerCard(s) }
            val active = Transfers.activeCount
            if (active > 0) item {
                Card(Modifier.clickable { Ui.files(1) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconTile(Icons.Outlined.SwapVert, p.good)
                        Column(Modifier.weight(1f)) {
                            Title(t("전송 중 ${active}개", "$active transferring"))
                            Sub(t("눌러서 전송 목록 보기", "Tap to see the queue"))
                        }
                        Icon(Icons.Outlined.ChevronRight, null, tint = p.sub)
                    }
                }
            }
            item { SitesCard(s) }
        }
    }
}

@Composable
private fun ServerCard(s: Snap) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val cfg = ServerPrefs.ui
    @Suppress("UNUSED_VARIABLE") val st = ServerPrefs.storageTick
    val power = rememberPower(s.running)
    val clip = LocalClipboardManager.current
    Card {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(Icons.Outlined.Dns, if (s.running) p.accent else p.sub)
            Column(Modifier.weight(1f)) {
                Title(t("이 휴대폰의 서버", "Server on this phone"))
                Sub(when {
                    power.pending -> t("켜는 중…", "Starting…")
                    s.running -> t("켜짐", "On") + if (s.devices > 0) t(" · ${s.devices}대 접속", " · ${s.devices} connected") else ""
                    else -> t("꺼짐", "Off")
                }, if (s.running) p.good else null)
            }
            if (power.pending) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else Switch(s.running, { power.toggle() }, enabled = s.running || power.canStart)
        }
        if (!s.running) s.errors.forEach { Sub(it, p.bad) }
        when {
            s.running -> {
                val ip = s.ips.firstOrNull()
                if (ip == null) Sub(t("네트워크 주소가 없습니다. Wi-Fi 에 연결하거나 핫스팟을 켜세요.", "No network address. Connect to Wi-Fi or turn on the hotspot."), p.warn)
                else listOfNotNull(if (s.dav) "http://$ip:${cfg.davPort}" else null, if (s.ftp) "ftp://$ip:${cfg.ftpPort}" else null).forEach { url ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(url, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                        IconButton({ clip.setText(AnnotatedString(url)) }, Modifier.size(36.dp)) { Icon(Icons.Outlined.ContentCopy, t("복사", "Copy"), Modifier.size(18.dp), tint = p.sub) }
                    }
                }
                Sub(t("공유 폴더: ", "Shared folder: ") + Storage.label(ctx, Storage.effectiveRoot(ctx)) + (if (cfg.readOnly) t(" · 읽기 전용", " · read-only") else ""))
                HorizontalDivider(color = p.border)
                Text(t("접속한 기기", "Connected devices"), color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (s.others.isEmpty()) Sub(t("아직 접속한 기기가 없습니다", "No devices connected yet"))
                val groups = s.others.groupBy { it.ip to it.user }
                groups.entries.take(5).forEach { (k, l) ->
                    Sub("• " + k.first + " · " + l.map { it.proto }.distinct().joinToString(" · ") + (if (k.second.isNotEmpty()) " · ${k.second}" else "") +
                        (l.firstNotNullOfOrNull { it.transfer }?.let { "  $it" } ?: ""), p.text)
                }
                if (groups.size > 5) Sub(t("…외 ${groups.size - 5}대", "…and ${groups.size - 5} more"))
            }
            !power.canStart -> {
                Sub(t("켜기 전에, 다른 기기가 접속할 때 쓸 사용자 이름과 비밀번호를 정하세요.", "Before turning it on, set the user name and password other devices will sign in with."))
                Button({ Ui.settings(1) }, shape = Btn) { Text(t("비밀번호 정하기", "Set password")) }
            }
            else -> Sub(t("켜면 같은 네트워크의 PC · 기기가 이 휴대폰의 폴더를 열 수 있습니다.", "Turn it on to let PCs and devices on your network open this phone's folder."))
        }
        if (s.running) OutlinedButton({ Ui.server(0) }, shape = Btn) { Icon(Icons.Outlined.QrCode2, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("QR 코드 · 자세히", "QR code & details")) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SitesCard(s: Snap) {
    val p = LocalPal.current
    val here = if (s.running) ThisPhone.site() else null
    val sites = listOfNotNull(here) + Store.recent().take(5)
    Card {
        Title(t("연결할 곳", "Connect to"))
        if (sites.isEmpty()) Sub(t("아직 저장한 사이트가 없습니다. PC · NAS · 서버 주소를 추가하거나, 같은 Wi-Fi 의 SyncPier · ServerNow 를 찾아보세요.",
            "No saved sites yet. Add a PC, NAS or server address, or find SyncPier · ServerNow on the same Wi-Fi."))
        sites.forEachIndexed { i, x ->
            if (i > 0) HorizontalDivider(color = p.border)
            SiteRow(x) { ConnectButton(x) }
        }
        if (Store.sites.size > 5) TextButton({ Ui.files(0) }) { Text(t("모두 보기 (${Store.sites.size})", "Show all (${Store.sites.size})")) }
        Spacer(Modifier.height(2.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ Sessions.add() }, shape = Btn) { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("사이트 추가", "Add site")) }
            OutlinedButton({ Sessions.find() }, shape = Btn) { Icon(Icons.Outlined.Radar, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("네트워크에서 찾기", "Find on network")) }
        }
    }
}

@Composable
private fun ConnectButton(x: Site) {
    val opened = Sessions.browser?.site?.id == x.id
    if (opened) FilledTonalButton({ Ui.files(0) }, shape = Btn) { Text(t("열기", "Open")) }
    else Button({ Sessions.connect(x) }, enabled = Sessions.connecting == null, shape = Btn) { Text(t("연결", "Connect")) }
}
