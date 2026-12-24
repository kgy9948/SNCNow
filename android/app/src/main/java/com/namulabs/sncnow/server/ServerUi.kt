// 서버 화면 (상태 · 공유 폴더)과 설정의 서버 칸들
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.namulabs.sncnow.server

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.namulabs.sncnow.Btn
import com.namulabs.sncnow.Card
import com.namulabs.sncnow.Header
import com.namulabs.sncnow.LocalPal
import com.namulabs.sncnow.Segments
import com.namulabs.sncnow.Sub
import com.namulabs.sncnow.Title
import com.namulabs.sncnow.Toggle
import com.namulabs.sncnow.Ui
import com.namulabs.sncnow.rememberTick
import com.namulabs.sncnow.Roles
import com.namulabs.sncnow.t
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun ServerScreen() {
    Column(Modifier.fillMaxSize()) {
        Header(t("서버", "Server"), t("이 휴대폰의 폴더를 같은 네트워크의 PC · 기기에 내줍니다", "Share a folder of this phone with PCs and devices on your network"))
        if (Roles.client) Segments(listOf(t("상태", "Status"), t("공유 폴더", "Shared folder")), Ui.serverSeg) { Ui.serverSeg = it }   // 서버만 쓰면 아래쪽 탭이 대신함
        if (Ui.serverSeg == 0) StatusScreen() else FolderScreen()
    }
}

// ───────────────────────── 상태 ─────────────────────────

/** 지금 서버 상태 (1초마다 새로 읽음) */
class Snap(
    val running: Boolean, val dav: Boolean, val ftp: Boolean, val ips: List<String>, val clients: List<Client>, val logs: List<LogEntry>,
    val sent: Long, val recv: Long, val errors: List<String>, val blocked: List<Pair<String, Long>>,
) {
    /** 다른 기기만 ('이 휴대폰' 자동 연결은 뺌) */
    val others get() = clients.filter { !it.local }
    val devices get() = others.map { it.ip }.distinct().size
}

@Composable
fun rememberSnap(): Snap {
    val tick = rememberTick()
    val ips = remember(tick / 5) { Addr.list() }   // 네트워크 목록은 5초마다
    return remember(tick, ServerPrefs.ui) {
        Snap(Hub.running, Hub.davRunning, Hub.ftpRunning, ips, Hub.clients.values.sortedBy { it.since }, Hub.logs(),
            Hub.sent.get(), Hub.recv.get(), Hub.errors, Hub.guard.blockedIps())
    }
}

/** 켜기 · 끄기 (홈과 서버 화면이 함께 씀) */
class PowerSwitch(val pending: Boolean, val canStart: Boolean, val toggle: () -> Unit)

@Composable
fun rememberPower(running: Boolean): PowerSwitch {
    val ctx = LocalContext.current
    rememberTick()   // 켜는 중 표시가 6초를 넘기면 스스로 풀리게
    var pendingSince by remember { mutableLongStateOf(0L) }
    val pending = pendingSince > 0 && !running && System.currentTimeMillis() - pendingSince < 6000
    val canStart = ServerPrefs.ui.hasPassword || ServerPrefs.ui.guest
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ServerService.start(ctx) }
    return PowerSwitch(pending, canStart) {
        when {
            running -> { pendingSince = 0; ServerService.stop(ctx) }
            !canStart -> Ui.settings(1)
            else -> {
                pendingSince = System.currentTimeMillis()
                if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                else ServerService.start(ctx)
            }
        }
    }
}

/** '모든 파일 접근' 을 허용하는 시스템 화면 열기 (Android 10 이하는 저장소 권한 묻기) */
@Composable
fun rememberAllFiles(): () -> Unit {
    val ctx = LocalContext.current
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ServerPrefs.storageTick++ }
    return {
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))) }
                .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
        } else legacy.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }
}

@Composable
private fun StatusScreen() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val cfg = ServerPrefs.ui
    @Suppress("UNUSED_VARIABLE") val st = ServerPrefs.storageTick
    val s = rememberSnap()
    val power = rememberPower(s.running)
    var showAllLog by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!power.canStart) item {
            Card {
                Title(t("먼저 비밀번호를 정하세요", "Set a password first"))
                Sub(t("다른 기기가 접속할 때 쓸 사용자 이름과 비밀번호가 필요합니다.", "Other devices sign in with a user name and password."))
                Button(onClick = { Ui.settings(1) }, shape = Btn) { Text(t("비밀번호 정하기", "Set password")) }
            }
        }
        if (Storage.fallback(ctx)) item {
            Card {
                Title(t("앱 폴더만 공유 중", "Sharing the app folder only"))
                Sub(t("'모든 파일 접근'을 허용하지 않아 Android/data/com.namulabs.sncnow 폴더만 내줍니다.", "Without 'All files access' only Android/data/com.namulabs.sncnow is shared."))
                OutlinedButton(onClick = { Ui.serverSeg = 1 }, shape = Btn) { Text(t("공유 폴더 바꾸기", "Change folder")) }
            }
        }
        item { Power(s.running, power.pending, power.canStart, power.toggle) }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val users = s.devices
                Text(when { power.pending -> t("켜는 중…", "Starting…"); s.running -> t("켜짐", "Running") + (if (users > 0) t(" · ${users}대 접속", " · $users connected") else ""); else -> t("꺼짐", "Stopped") },
                    fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (s.running) p.accent else p.text)
                Sub(Storage.label(ctx, Storage.effectiveRoot(ctx)) + (if (cfg.readOnly) t(" · 읽기 전용", " · read-only") else t(" · 읽기 · 쓰기", " · read-write")))
            }
        }
        if (s.errors.isNotEmpty() && !s.running) item { Card { s.errors.forEach { Sub(it, p.bad) } } }
        else if (s.errors.isNotEmpty()) item { Card { s.errors.forEach { Sub(it, p.warn) } } }
        if (s.running) item { Addresses(s, cfg) }
        if (s.running) item { HowTo(s, cfg) }
        item {
            Card {
                Title(t("주고받은 양", "Traffic"))
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column { Sub(t("보냄", "Sent")); Text(Hub.fmtSize(s.sent), color = p.text, fontWeight = FontWeight.SemiBold) }
                    Column { Sub(t("받음", "Received")); Text(Hub.fmtSize(s.recv), color = p.text, fontWeight = FontWeight.SemiBold) }
                    Column { Sub(t("연결", "Connections")); Text(s.clients.size.toString(), color = p.text, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        if (s.clients.isNotEmpty()) item {
            Card {
                Title(t("접속 중", "Connected"))
                s.clients.groupBy { Triple(it.ip, it.proto, it.user) }.forEach { (k, list) ->
                    val tr = list.firstOrNull { it.transfer != null }
                    Column {
                        Text((if (k.third == LocalLink.USER) t("이 휴대폰 (파일 전송)", "This phone (file transfer)") + " · ${k.second}" else "${k.first} · ${k.second}" + (if (k.third.isNotEmpty()) " · ${k.third}" else "")) + (if (list.size > 1) " ×${list.size}" else ""), color = p.text, fontSize = 14.sp)
                        if (tr != null) {
                            Sub((tr.transfer ?: "") + " · " + Hub.fmtSize(tr.done) + (if (tr.total > 0) " / " + Hub.fmtSize(tr.total) else ""))
                            if (tr.total > 0) LinearProgressIndicator(progress = { (tr.done.toFloat() / tr.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        if (s.blocked.isNotEmpty()) item {
            Card {
                Title(t("차단된 주소", "Blocked addresses"))
                s.blocked.forEach { (ip, until) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ip + t(" · ${((until - System.currentTimeMillis()) / 60000 + 1)}분 남음", " · ${((until - System.currentTimeMillis()) / 60000 + 1)} min left"), color = p.text, modifier = Modifier.weight(1f), fontSize = 14.sp)
                        TextButton(onClick = { Hub.guard.unblock(ip) }) { Text(t("풀기", "Unblock")) }
                    }
                }
            }
        }
        item {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Title(t("활동", "Activity"))
                        Sub(t("이 휴대폰에만 남고 (최근 ${Hub.MAX_LOG}개) 어디에도 보내지 않습니다", "Kept on this phone only (last ${Hub.MAX_LOG}), never sent anywhere"))
                    }
                    if (s.logs.isNotEmpty()) TextButton(onClick = { Hub.clearLog() }) { Text(t("지우기", "Clear")) }
                }
                if (s.logs.isEmpty()) Sub(t("아직 없음", "Nothing yet"))
                val fmt = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
                val shown = s.logs.asReversed().let { if (showAllLog) it else it.take(30) }
                shown.forEach { e ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(fmt.format(Date(e.time)), fontSize = 12.sp, color = p.sub, fontFamily = FontFamily.Monospace)
                        Text(e.text, fontSize = 13.sp, color = when (e.kind) { "blocked", "error" -> p.bad; "login" -> p.accent; "upload", "delete" -> p.warn; "download" -> p.good; else -> p.text })
                    }
                }
                if (!showAllLog && s.logs.size > 30) TextButton(onClick = { showAllLog = true }) { Text(t("모두 보기 (${s.logs.size})", "Show all (${s.logs.size})")) }
            }
        }
    }
}

@Composable
private fun Power(on: Boolean, pending: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPal.current
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(168.dp).clip(CircleShape)
                .background(if (on) p.accent else p.surface)
                .border(if (on) 0.dp else 2.dp, if (enabled) p.accent else p.border, CircleShape)
                .clickable(enabled = !pending) { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            if (pending) CircularProgressIndicator(Modifier.size(48.dp), color = p.accent, strokeWidth = 3.dp)
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.PowerSettingsNew, null, Modifier.size(64.dp), tint = if (on) p.onAccent else p.accent)
                Text(if (on) t("끄기", "Stop") else t("켜기", "Start"), color = if (on) p.onAccent else p.accent, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Addresses(s: Snap, cfg: Config) {
    val p = LocalPal.current
    val clip = LocalClipboardManager.current
    var pick by remember { mutableIntStateOf(0) }
    Card {
        Title(t("접속 주소", "Addresses"))
        if (s.ips.isEmpty()) { Sub(t("네트워크 주소가 없습니다. Wi-Fi 에 연결하거나 핫스팟을 켜세요.", "No network address. Connect to Wi-Fi or turn on the hotspot."), p.warn); return@Card }
        val ip = s.ips[pick.coerceIn(0, s.ips.size - 1)]
        if (s.ips.size > 1) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            s.ips.take(4).forEachIndexed { i, a -> FilterChip(pick == i, { pick = i }, label = { Text(a, fontSize = 12.sp) }) }
        }
        val web = "http://$ip:${cfg.davPort}"
        val ftp = "ftp://$ip:${cfg.ftpPort}"
        @Composable fun Line(label: String, url: String) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Sub(label)
                    Text(url, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                }
                IconButton(onClick = { clip.setText(AnnotatedString(url)) }) { Icon(Icons.Outlined.ContentCopy, t("복사", "Copy"), tint = p.sub) }
            }
        }
        if (s.dav) Line(t("웹 브라우저 · WebDAV", "Web browser · WebDAV"), web)
        if (s.ftp) Line("FTP", ftp)
        if (s.dav) {
            val bmp = remember(web) { qr(web) }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp)) {
                    Image(bmp.asImageBitmap(), web, Modifier.size(180.dp), filterQuality = FilterQuality.None)
                }
            }
            Sub(t("다른 휴대폰 카메라로 찍으면 브라우저로 열립니다.", "Scan with another phone's camera to open it in a browser."))
        }
        Sub(t("사용자 ", "User ") + (if (cfg.hasPassword) cfg.user else "—") + (if (cfg.guest) t(" · 손님 접속 허용(읽기 전용)", " · guest access on (read-only)") else ""))
    }
}

@Composable
private fun HowTo(s: Snap, cfg: Config) {
    val ip = s.ips.firstOrNull() ?: return
    var open by remember { mutableStateOf(false) }
    Card {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Title(t("PC 에서 연결하는 방법", "How to connect from a PC"))
            Spacer(Modifier.weight(1f))
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = LocalPal.current.sub)
        }
        if (open) {
            Sub(t("• Windows 탐색기: 내 PC › 마우스 오른쪽 › '네트워크 위치 추가' › http://$ip:${cfg.davPort} › 사용자 이름 · 비밀번호",
                "• Windows Explorer: This PC › right-click › 'Add a network location' › http://$ip:${cfg.davPort} › user name and password"))
            Sub(t("• SyncPier · ClientNow (PC): '네트워크에서 찾기' 에 이 휴대폰이 보이면 WebDAV 로 연결 (FTPS 는 이 휴대폰에서 지원 안 함)",
                "• SyncPier · ClientNow (PC): this phone appears under 'Find on network' — connect with WebDAV (FTPS isn't available on the phone)"))
            Sub("• rclone: rclone config → webdav → url http://$ip:${cfg.davPort} · vendor other")
            Sub(t("• FTP 프로그램(FileZilla 등): ftp://$ip:${cfg.ftpPort} · 수동(Passive) 모드 · 암호화 없이",
                "• FTP apps (FileZilla etc.): ftp://$ip:${cfg.ftpPort} · passive mode · plain FTP (no TLS)"))
        }
    }
}

private fun qr(text: String): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    val w = m.width; val h = m.height
    val px = IntArray(w * h) { if (m[it % w, it / w]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

// ───────────────────────── 공유 폴더 ─────────────────────────

@Composable
private fun FolderScreen() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val st = ServerPrefs.storageTick
    val cfg = ServerPrefs.ui
    val all = Storage.hasAll(ctx)
    val app = Storage.appDir(ctx)
    val root = Storage.effectiveRoot(ctx)
    val limit = if (all) Storage.internal() else app
    var cur by remember(all) { mutableStateOf(root) }
    val allFiles = rememberAllFiles()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Sub(t("이 폴더와 그 안의 것만 보입니다. 바깥으로는 못 나갑니다.", "Only this folder and what's inside are visible — nothing outside it.")) }
        if (!all) item {
            Card {
                Title(t("'모든 파일 접근' 허용", "Allow 'All files access'"))
                Sub(t("PC 에서 사진(DCIM) · Download 같은 폴더를 보고 올리려면 Android 의 '모든 파일 접근' 권한이 필요합니다. SyncPier 는 이 권한으로 고른 폴더만 네트워크에 내주며, 파일을 어디로도 보내지 않습니다.",
                    "To browse and upload to folders like DCIM or Download from a PC, Android requires 'All files access'. SyncPier only serves the folder you choose and never sends files anywhere on its own."))
                Sub(t("허용하지 않으면 앱 폴더(Android/data/com.namulabs.sncnow/files)만 공유합니다.", "Without it, only the app folder (Android/data/com.namulabs.sncnow/files) is shared."), p.warn)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = allFiles, shape = Btn) { Text(if (Build.VERSION.SDK_INT >= 30) t("설정 열기", "Open settings") else t("허용", "Allow")) }
                    if (!Storage.under(root, app)) OutlinedButton(onClick = { ServerPrefs.update(ctx) { it.copy(root = app.path) } }, shape = Btn) { Text(t("앱 폴더만 쓰기", "Use app folder")) }
                }
            }
        }
        item {
            Card {
                Title(t("지금 공유 중", "Currently shared"))
                Text(Storage.label(ctx, root), color = p.text, fontSize = 15.sp)
                Sub(root.path)
            }
        }
        item {
            Card {
                Title(t("바로 가기", "Shortcuts"))
                val sc = buildList {
                    if (all) {
                        val i = Storage.internal()
                        add(t("내장 저장소", "Internal storage") to i)
                        listOf(Environment2.DOWNLOADS, Environment2.DCIM, Environment2.PICTURES, Environment2.MOVIES, Environment2.DOCUMENTS, Environment2.MUSIC).forEach { add(it to File(i, it)) }
                    }
                    add(t("앱 폴더", "App folder") to app)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sc.forEach { (n, f) -> if (f.isDirectory) AssistChip(onClick = { cur = f }, label = { Text(n) }) }
                }
            }
        }
        item {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { cur.parentFile?.let { if (Storage.under(it, limit)) cur = it } }, enabled = cur.path != limit.path && Storage.under(cur, limit)) {
                        Icon(Icons.Outlined.ArrowUpward, t("위로", "Up"))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(Storage.label(ctx, cur), color = p.text, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                val isRoot = runCatching { cur.canonicalPath == root.canonicalPath }.getOrDefault(false)
                Button(onClick = { ServerPrefs.update(ctx) { it.copy(root = cur.path) } }, enabled = !isRoot && cur.isDirectory, shape = Btn, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isRoot) t("이 폴더를 공유 중", "This folder is shared") else t("이 폴더를 공유", "Share this folder"))
                }
                val dirs = remember(cur, st) { (cur.listFiles() ?: emptyArray()).filter { it.isDirectory }.sortedWith(compareBy({ it.name.startsWith(".") }, { it.name.lowercase() })) }
                if (dirs.isEmpty()) Sub(if (cur.canRead()) t("하위 폴더 없음", "No subfolders") else t("열 수 없음", "Cannot open"))
                dirs.take(300).forEach { d ->
                    Row(Modifier.fillMaxWidth().clip(Btn).clickable { cur = d }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Folder, null, tint = p.accent, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(d.name, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (dirs.size > 300) Sub(t("…외 ${dirs.size - 300}개", "…and ${dirs.size - 300} more"))
            }
        }
        if (Hub.running) item { Sub(t("폴더를 바꾸면 서버가 잠깐 다시 켜집니다 (연결이 끊길 수 있음).", "Changing the folder restarts the server briefly (connections may drop)."), p.sub) }
    }
}

private object Environment2 {
    const val DOWNLOADS = "Download"; const val DCIM = "DCIM"; const val PICTURES = "Pictures"; const val MOVIES = "Movies"; const val DOCUMENTS = "Documents"; const val MUSIC = "Music"
}

// ───────────────────────── 설정 › 서버 ─────────────────────────

val DISCOVER_TITLE get() = t("다른 기기가 이 휴대폰을 찾을 수 있게", "Let other devices find this phone")
val DISCOVER_SUB get() = t("SyncPier · ClientNow 의 '네트워크에서 찾기' 에 답합니다 (UDP 7981)", "Answers 'Find on network' in SyncPier and ClientNow (UDP 7981)")

/** 접속할 때 쓸 이름 · 비밀번호, 읽기 전용, 손님 접속 */
@Composable
fun AccountCard() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val cfg = ServerPrefs.ui
    var user by remember { mutableStateOf(cfg.user) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var accMsg by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var saving by remember { mutableStateOf(false) }
    Card {
        Title(t("계정", "Account"))
        Sub(if (cfg.hasPassword) t("비밀번호가 정해져 있습니다 (PBKDF2 로 저장 · 이 휴대폰에서도 다시 볼 수 없음)", "A password is set (stored as a PBKDF2 hash — it can't be shown again)")
            else t("아직 비밀번호가 없습니다", "No password yet"), if (cfg.hasPassword) p.good else p.warn)
        OutlinedTextField(user, { user = it.trim() }, label = { Text(t("사용자 이름", "User name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pw, { pw = it }, label = { Text(t("새 비밀번호 (8자 이상)", "New password (8+ characters)")) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pw2, { pw2 = it }, label = { Text(t("비밀번호 확인", "Confirm password")) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        accMsg?.let { Sub(it.first, if (it.second) p.good else p.bad) }
        Button(enabled = !saving, onClick = {
            accMsg = when {
                user.isEmpty() || user.length > 64 || user.any { it == ':' || it.isWhitespace() } -> t("사용자 이름은 1~64자, 공백 · ':' 없이", "User name: 1–64 characters, no spaces or ':'") to false
                pw.length < 8 -> t("비밀번호는 8자 이상", "Password must be at least 8 characters") to false
                pw != pw2 -> t("두 비밀번호가 다릅니다", "Passwords don't match") to false
                else -> null
            }
            if (accMsg == null) {
                saving = true
                val u = user; val w = pw
                Thread {
                    val h = Auth.hash(w); val ha1 = Auth.ha1(u, w)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        ServerPrefs.update(ctx) { it.copy(user = u, pwHash = h, ha1 = ha1) }
                        pw = ""; pw2 = ""; saving = false
                        accMsg = t("저장했습니다", "Saved") to true
                    }
                }.start()
            }
        }, shape = Btn) { Text(if (saving) t("저장 중…", "Saving…") else t("계정 저장", "Save account")) }
        HorizontalDivider(color = p.border)
        Toggle(t("읽기 전용", "Read-only"), t("켜면 다른 기기는 보고 받기만 (올리기 · 지우기 · 바꾸기 불가)", "Other devices can only browse and download"), cfg.readOnly) { v -> ServerPrefs.update(ctx) { it.copy(readOnly = v) } }
        Toggle(t("비밀번호 없이 (같은 네트워크에서만)", "Without password (local network only)"),
            t("손님은 읽기 전용. FTP 는 anonymous, 웹 · WebDAV 는 로그인 없이", "Guests are read-only. FTP: anonymous, Web/WebDAV: no sign-in"), cfg.guest) { v ->
            ServerPrefs.update(ctx) { it.copy(guest = v, lanOnly = if (v) true else it.lanOnly) }
        }
    }
}

/** 웹 · WebDAV · FTP 켜기와 포트, 찾기 응답 */
@Composable
fun PortsCard() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val cfg = ServerPrefs.ui
    var davPort by remember { mutableStateOf(cfg.davPort.toString()) }
    var ftpPort by remember { mutableStateOf(cfg.ftpPort.toString()) }
    var pasvFrom by remember { mutableStateOf(cfg.pasvFrom.toString()) }
    var pasvTo by remember { mutableStateOf(cfg.pasvTo.toString()) }
    var portMsg by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    Card {
        Title(t("서버 종류 · 포트", "Servers & ports"))
        Toggle(t("웹 · WebDAV (HTTP)", "Web · WebDAV (HTTP)"), t("브라우저 · Windows 탐색기 · rclone · 파일 앱", "Browsers, Windows Explorer, rclone, file apps"), cfg.dav) { v -> ServerPrefs.update(ctx) { it.copy(dav = v) } }
        Toggle("FTP", t("FileZilla 등 (수동 모드, 암호화 없음)", "FileZilla etc. (passive mode, no TLS)"), cfg.ftp) { v -> ServerPrefs.update(ctx) { it.copy(ftp = v) } }
        Toggle(DISCOVER_TITLE, DISCOVER_SUB, cfg.discovery) { v -> ServerPrefs.update(ctx) { it.copy(discovery = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(davPort, { davPort = it.filter(Char::isDigit).take(5) }, label = { Text(t("웹 · WebDAV 포트", "Web/WebDAV port")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            OutlinedTextField(ftpPort, { ftpPort = it.filter(Char::isDigit).take(5) }, label = { Text(t("FTP 포트", "FTP port")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(pasvFrom, { pasvFrom = it.filter(Char::isDigit).take(5) }, label = { Text(t("수동 포트 시작", "Passive from")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            OutlinedTextField(pasvTo, { pasvTo = it.filter(Char::isDigit).take(5) }, label = { Text(t("수동 포트 끝", "Passive to")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
        }
        portMsg?.let { Sub(it.first, if (it.second) p.good else p.bad) }
        OutlinedButton(onClick = {
            val d = davPort.toIntOrNull() ?: 0; val f = ftpPort.toIntOrNull() ?: 0; val a = pasvFrom.toIntOrNull() ?: 0; val b = pasvTo.toIntOrNull() ?: 0
            fun ok(x: Int) = x in 1024..65535
            portMsg = when {
                !ok(d) || !ok(f) || !ok(a) || !ok(b) -> t("포트는 1024 ~ 65535 (Android 앱은 1024 아래를 열 수 없음)", "Ports must be 1024–65535 (apps can't open ports below 1024)") to false
                d == f -> t("웹과 FTP 포트가 같습니다", "Web and FTP ports are the same") to false
                a > b || b - a > 1000 -> t("수동 포트 범위가 이상합니다 (최대 1000개)", "Bad passive range (max 1000 ports)") to false
                d in a..b || f in a..b -> t("수동 포트 범위가 다른 포트와 겹칩니다", "Passive range overlaps another port") to false
                else -> { ServerPrefs.update(ctx) { it.copy(davPort = d, ftpPort = f, pasvFrom = a, pasvTo = b) }; t("저장했습니다", "Saved") to true }
            }
        }, shape = Btn) { Text(t("포트 저장", "Save ports")) }
    }
}

/** 같은 네트워크만 · UPnP */
@Composable
fun NetworkCard() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val cfg = ServerPrefs.ui
    var warnLan by remember { mutableStateOf(false) }
    if (warnLan) AlertDialog(
        onDismissRequest = { warnLan = false },
        title = { Text(t("모든 네트워크에서 접속 허용?", "Allow connections from any network?")) },
        text = { Text(t("공유기 포트 포워딩 · 공용 Wi-Fi 등을 통해 인터넷의 누구나 이 휴대폰에 접속을 시도할 수 있습니다. 이 서버는 암호화(HTTPS · FTPS)를 쓰지 않아 비밀번호와 파일이 그대로 전달됩니다. 꼭 필요할 때만 켜세요.",
            "Anyone on the internet could try to connect through port forwarding or public Wi-Fi. This server doesn't use encryption (HTTPS/FTPS), so passwords and files travel in plain text. Only turn this on if you really need it.")) },
        confirmButton = { TextButton(onClick = { warnLan = false; ServerPrefs.update(ctx) { it.copy(lanOnly = false) } }) { Text(t("허용", "Allow"), color = p.bad) } },
        dismissButton = { TextButton(onClick = { warnLan = false }) { Text(t("취소", "Cancel")) } },
    )

    Card {
        Title(t("네트워크", "Network"))
        Toggle(t("같은 네트워크(LAN · VPN)에서만", "Local network (LAN · VPN) only"),
            t("집 · 회사 공유기, 핫스팟, Tailscale 같은 VPN 주소만 받습니다", "Accepts only private addresses: home/office routers, hotspot, VPNs like Tailscale"), cfg.lanOnly) { v ->
            if (v) ServerPrefs.update(ctx) { it.copy(lanOnly = true) } else if (!cfg.guest) warnLan = true
        }
        if (!cfg.lanOnly) Sub(t("주의: 모든 네트워크에서 접속을 받습니다 (암호화 없음)", "Warning: accepting connections from any network (unencrypted)"), p.bad)
        if (cfg.guest) Sub(t("손님 접속을 켜 두면 같은 네트워크에서만 받습니다", "With guest access on, only the local network is allowed"))
        HorizontalDivider(color = p.border)
        UpnpToggle(cfg.upnp) { v -> ServerPrefs.update(ctx) { it.copy(upnp = v, lanOnly = if (v) false else it.lanOnly, guest = if (v) false else it.guest) } }
    }
}

/** 부팅하면 자동 시작 */
@Composable
fun StartupCard() {
    val ctx = LocalContext.current
    val cfg = ServerPrefs.ui
    Card {
        Title(t("실행", "Startup"))
        Toggle(t("부팅하면 자동 시작", "Start when the phone boots"), t("휴대폰을 켜면 서버도 켭니다", "Starts the server after the phone restarts"), cfg.bootStart) { v -> ServerPrefs.update(ctx) { it.copy(bootStart = v) } }
    }
}

/** UPnP 켜기 · 끄기 + 상태 (설정 › 서버 · 처음 설정). 켤 때 경고 · 비밀번호가 없으면 거절 */
@Composable
fun UpnpToggle(value: Boolean, davOn: Boolean = ServerPrefs.ui.dav, onChange: (Boolean) -> Unit) {
    val p = LocalPal.current
    var warn by remember { mutableStateOf(false) }
    var noPw by remember { mutableStateOf(false) }
    if (warn) AlertDialog(
        onDismissRequest = { warn = false },
        title = { Text(t("인터넷에서 이 휴대폰에 접속할 수 있게 됩니다", "This phone becomes reachable from the internet")) },
        text = { Text(t(
            "UPnP 로 공유기에 웹 · WebDAV 포트(TCP)를 열어, 인터넷의 누구나 이 휴대폰의 서버에 접속을 시도할 수 있게 됩니다.\n\n• 이 서버는 암호화(HTTPS)를 쓰지 않아 비밀번호와 파일이 그대로 전달됩니다 — 공용 망에서는 엿볼 수 있습니다.\n• 손님 접속(비밀번호 없이)과 '같은 네트워크에서만' 이 꺼집니다. 로그인을 계속 틀린 주소는 자동으로 막습니다.\n• FTP 는 열지 않습니다 (수동 포트 · 암호화 없음).\n• 서버를 끄거나 이 항목을 끄면 공유기 포트를 닫습니다. 끄지 않고 앱을 지우면 공유기가 1시간(임대 시간) 안에 스스로 닫습니다.\n• 통신사 공유기 뒤(CGNAT)이거나 UPnP 가 꺼진 공유기면 동작하지 않습니다.\n\n꼭 필요할 때만 켜고, 쓰지 않을 때는 끄세요.",
            "UPnP opens the Web/WebDAV port (TCP) on your router so anyone on the internet can try to connect to this phone's server.\n\n• This server has no encryption (HTTPS): passwords and files travel in plain text and can be read on public networks.\n• Guest access (no password) and 'Local network only' are turned off. Addresses that keep failing to sign in are blocked automatically.\n• FTP is not opened (passive ports, no encryption).\n• Stopping the server or turning this off closes the router port. If the app is uninstalled without turning it off, the router closes it by itself within 1 hour (lease time).\n• Doesn't work behind carrier-grade NAT or on routers with UPnP turned off.\n\nOnly turn it on when you really need it, and turn it off when you're done."), fontSize = 13.sp) },
        confirmButton = { TextButton(onClick = { warn = false; onChange(true) }) { Text(t("이해했고 켭니다", "I understand, turn it on"), color = p.bad) } },
        dismissButton = { TextButton(onClick = { warn = false }) { Text(t("취소", "Cancel")) } },
    )
    if (noPw) AlertDialog(
        onDismissRequest = { noPw = false },
        text = { Text(t("먼저 비밀번호를 정하세요. 비밀번호 없이 인터넷에 열 수는 없습니다.", "Set a password first. The server can't be opened to the internet without one.")) },
        confirmButton = { TextButton(onClick = { noPw = false }) { Text(t("확인", "OK")) } },
    )
    Toggle("UPnP — " + t("공유기 포트 자동으로 열기", "Open the router port automatically"),
        t("밖(인터넷)에서 웹 · WebDAV 로 접속할 때만. 기본 꺼짐", "Only for reaching Web/WebDAV from outside (the internet). Off by default"), value) { v ->
        if (!v) onChange(false)
        else if (!ServerPrefs.ui.hasPassword) noPw = true
        else warn = true
    }
    if (value) {
        Sub(t("⚠ 이 휴대폰이 인터넷에 열립니다 (암호화 없음)", "⚠ This phone is open to the internet (unencrypted)"), p.bad)
        if (!davOn) Sub(t("웹 · WebDAV 가 꺼져 있어 열 포트가 없습니다", "Web/WebDAV is off, so there's no port to open"), p.warn)
    }
    Upnp.status?.let { Sub(it, if (Upnp.ok) p.good else p.warn) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { Upnp.probe() }, enabled = !Upnp.busy, shape = Btn) { Text(if (Upnp.busy) t("확인 중…", "Checking…") else t("공유기 확인", "Check router")) }
        Sub(t("포트를 열지 않고 UPnP 지원만 확인", "Checks UPnP support without opening anything"))
    }
}
