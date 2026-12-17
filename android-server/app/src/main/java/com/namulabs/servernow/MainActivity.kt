@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.namulabs.servernow

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.delay
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Now 앱 공통 '심플 라이트 · 심플 다크' (포인트 색만 ServerNow 남청색) */
class Pal(val dark: Boolean, val window: Color, val surface: Color, val border: Color, val text: Color, val sub: Color, val accent: Color, val good: Color, val warn: Color, val bad: Color)
private fun c(rgb: Long) = Color(0xFF000000 or rgb)
private val Light = Pal(false, c(0xF5F6FA), c(0xFFFFFF), c(0xE3E5EC), c(0x15171C), c(0x6A6F7E), c(0x6F83B8), c(0x2EA043), c(0xD68C00), c(0xD64545))
private val Dark = Pal(true, c(0x111215), c(0x1B1C21), c(0x2E3038), c(0xECECF1), c(0x9A9CAA), c(0x8C9DD0), c(0x46D17E), c(0xFFC14D), c(0xFF6B6B))
private val LocalPal = staticCompositionLocalOf { Dark }
private val Shape = RoundedCornerShape(16.dp)
private val Btn = RoundedCornerShape(11.dp)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = when (Prefs.ui.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
            DisposableEffect(dark) {
                enableEdgeToEdge(statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark })
                onDispose {}
            }
            val p = if (dark) Dark else Light
            CompositionLocalProvider(LocalPal provides p) {
                val scheme = if (dark) darkColorScheme(primary = p.accent, onPrimary = Color.White, background = p.window, surface = p.window, onSurface = p.text, outline = p.border, secondaryContainer = p.accent.copy(alpha = 0.22f))
                             else lightColorScheme(primary = p.accent, onPrimary = Color.White, background = p.window, surface = p.window, onSurface = p.text, outline = p.border, secondaryContainer = p.accent.copy(alpha = 0.18f))
                MaterialTheme(colorScheme = scheme) { Surface(Modifier.fillMaxSize(), color = p.window) { Root() } }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Prefs.storageTick++   // '모든 파일 접근' 설정에서 돌아오면 다시 봄
    }
}

@Composable
private fun rememberTick(): Int {
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); n++ } }
    return n
}

@Composable
private fun Root() {
    val p = LocalPal.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (tab) { 0 -> StatusScreen { tab = it }; 1 -> FolderScreen(); else -> SettingsScreen() }
        }
        NavigationBar(containerColor = p.surface) {
            NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Rounded.Dns, null) }, label = { Text(t("서버", "Server")) })
            NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Rounded.Folder, null) }, label = { Text(t("공유 폴더", "Folder")) })
            NavigationBarItem(tab == 2, { tab = 2 }, icon = { Icon(Icons.Rounded.Settings, null) }, label = { Text(t("설정", "Settings")) })
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPal.current
    Surface(Modifier.fillMaxWidth(), shape = Shape, color = p.surface, border = if (p.dark) null else BorderStroke(1.dp, p.border)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable private fun Title(s: String) = Text(s, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = LocalPal.current.text)
@Composable private fun Sub(s: String, color: Color? = null) = Text(s, fontSize = 13.sp, color = color ?: LocalPal.current.sub)

@Composable
private fun Header(title: String, sub: String) {
    val p = LocalPal.current
    Column {
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.text)
        Text(sub, fontSize = 13.sp, color = p.sub)
    }
}

// ───────────────────────── 서버 (상태) ─────────────────────────

private class Snap(
    val running: Boolean, val dav: Boolean, val ftp: Boolean, val ips: List<String>, val clients: List<Client>, val logs: List<LogEntry>,
    val sent: Long, val recv: Long, val errors: List<String>, val blocked: List<Pair<String, Long>>,
)

@Composable
private fun StatusScreen(go: (Int) -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val tick = rememberTick()
    val cfg = Prefs.ui
    @Suppress("UNUSED_VARIABLE") val st = Prefs.storageTick
    val ips = remember(tick / 5) { Addr.list() }   // 네트워크 목록은 5초마다
    val s = remember(tick, cfg) {
        Snap(Hub.running, Hub.davRunning, Hub.ftpRunning, ips, Hub.clients.values.sortedBy { it.since }, Hub.logs(),
            Hub.sent.get(), Hub.recv.get(), Hub.errors, Hub.guard.blockedIps())
    }
    var pendingSince by remember { mutableLongStateOf(0L) }
    if (pendingSince > 0 && (s.running || System.currentTimeMillis() - pendingSince > 6000)) pendingSince = 0
    val canStart = cfg.hasPassword || cfg.guest
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ServerService.start(ctx) }
    fun toggle() {
        if (s.running) { ServerService.stop(ctx); return }
        if (!canStart) { go(2); return }
        pendingSince = System.currentTimeMillis()
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notif.launch(Manifest.permission.POST_NOTIFICATIONS)
        else ServerService.start(ctx)
    }
    var showAllLog by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Header("ServerNow", t("이 폰의 폴더를 같은 네트워크의 PC · 기기에 내줍니다", "Share a folder of this phone with PCs and devices on your network")) }
        if (!canStart) item {
            Card {
                Title(t("먼저 비밀번호를 정하세요", "Set a password first"))
                Sub(t("다른 기기가 접속할 때 쓸 사용자 이름과 비밀번호가 필요합니다.", "Other devices sign in with a user name and password."))
                Button(onClick = { go(2) }, shape = Btn) { Text(t("설정에서 정하기", "Open settings")) }
            }
        }
        if (Storage.fallback(ctx)) item {
            Card {
                Title(t("앱 폴더만 공유 중", "Sharing the app folder only"))
                Sub(t("'모든 파일 접근'을 허용하지 않아 Android/data/com.namulabs.servernow 폴더만 내줍니다.", "Without 'All files access' only Android/data/com.namulabs.servernow is shared."))
                OutlinedButton(onClick = { go(1) }, shape = Btn) { Text(t("공유 폴더 바꾸기", "Change folder")) }
            }
        }
        item { Power(s.running, pendingSince > 0, canStart) { toggle() } }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val users = s.clients.map { it.ip }.distinct().size
                Text(when { pendingSince > 0 -> t("켜는 중…", "Starting…"); s.running -> t("켜짐", "Running") + (if (users > 0) t(" · ${users}대 접속", " · $users connected") else ""); else -> t("꺼짐", "Stopped") },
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
                        Text("${k.first} · ${k.second}" + (if (k.third.isNotEmpty()) " · ${k.third}" else "") + (if (list.size > 1) " ×${list.size}" else ""), color = p.text, fontSize = 14.sp)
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
                        Sub(t("이 폰에만 남고 (최근 ${Hub.MAX_LOG}개) 어디에도 보내지 않습니다", "Kept on this phone only (last ${Hub.MAX_LOG}), never sent anywhere"))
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
                Icon(Icons.Rounded.PowerSettingsNew, null, Modifier.size(64.dp), tint = if (on) Color.White else p.accent)
                Text(if (on) t("끄기", "Stop") else t("켜기", "Start"), color = if (on) Color.White else p.accent, fontWeight = FontWeight.Bold)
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
        if (s.ips.size > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                IconButton(onClick = { clip.setText(AnnotatedString(url)) }) { Icon(Icons.Rounded.ContentCopy, t("복사", "Copy"), tint = p.sub) }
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
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = LocalPal.current.sub)
        }
        if (open) {
            Sub(t("• Windows 탐색기: 내 PC › 마우스 오른쪽 › '네트워크 위치 추가' › http://$ip:${cfg.davPort} › 사용자 이름 · 비밀번호",
                "• Windows Explorer: This PC › right-click › 'Add a network location' › http://$ip:${cfg.davPort} › user name and password"))
            Sub(t("• ClientNow (PC): '네트워크에서 찾기' 에 이 폰이 보이면 WebDAV 로 연결 (FTPS 는 이 폰에서 지원 안 함)",
                "• ClientNow (PC): this phone appears under 'Find on network' — connect with WebDAV (FTPS isn't available on the phone)"))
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
    @Suppress("UNUSED_VARIABLE") val st = Prefs.storageTick
    val cfg = Prefs.ui
    val all = Storage.hasAll(ctx)
    val app = Storage.appDir(ctx)
    val root = Storage.effectiveRoot(ctx)
    val limit = if (all) Storage.internal() else app
    var cur by remember(all) { mutableStateOf(root) }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { Prefs.storageTick++ }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Header(t("공유 폴더", "Shared folder"), t("이 폴더와 그 안의 것만 보입니다. 바깥으로는 못 나갑니다.", "Only this folder and what's inside are visible — nothing outside it.")) }
        if (!all) item {
            Card {
                Title(t("'모든 파일 접근' 허용", "Allow 'All files access'"))
                Sub(t("PC 에서 사진(DCIM) · Download 같은 폴더를 보고 올리려면 Android 의 '모든 파일 접근' 권한이 필요합니다. ServerNow 는 이 권한으로 고른 폴더만 네트워크에 내주며, 파일을 어디로도 보내지 않습니다.",
                    "To browse and upload to folders like DCIM or Download from a PC, Android requires 'All files access'. ServerNow only serves the folder you choose and never sends files anywhere on its own."))
                Sub(t("허용하지 않으면 앱 폴더(Android/data/com.namulabs.servernow/files)만 공유합니다.", "Without it, only the app folder (Android/data/com.namulabs.servernow/files) is shared."), p.warn)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (Build.VERSION.SDK_INT >= 30) {
                            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))) }
                                .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
                        } else legacy.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
                    }, shape = Btn) { Text(if (Build.VERSION.SDK_INT >= 30) t("설정 열기", "Open settings") else t("허용", "Allow")) }
                    if (!Storage.under(root, app)) OutlinedButton(onClick = { Prefs.update(ctx) { it.copy(root = app.path) } }, shape = Btn) { Text(t("앱 폴더만 쓰기", "Use app folder")) }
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
                        Icon(Icons.Rounded.ArrowUpward, t("위로", "Up"))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(Storage.label(ctx, cur), color = p.text, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                val isRoot = runCatching { cur.canonicalPath == root.canonicalPath }.getOrDefault(false)
                Button(onClick = { Prefs.update(ctx) { it.copy(root = cur.path) } }, enabled = !isRoot && cur.isDirectory, shape = Btn, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isRoot) t("이 폴더를 공유 중", "This folder is shared") else t("이 폴더를 공유", "Share this folder"))
                }
                val dirs = remember(cur, st) { (cur.listFiles() ?: emptyArray()).filter { it.isDirectory }.sortedWith(compareBy({ it.name.startsWith(".") }, { it.name.lowercase() })) }
                if (dirs.isEmpty()) Sub(if (cur.canRead()) t("하위 폴더 없음", "No subfolders") else t("열 수 없음", "Cannot open"))
                dirs.take(300).forEach { d ->
                    Row(Modifier.fillMaxWidth().clip(Btn).clickable { cur = d }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Folder, null, tint = p.accent, modifier = Modifier.size(22.dp))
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

// ───────────────────────── 설정 ─────────────────────────

@Composable
private fun Toggle(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPal.current
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 15.sp)
            if (sub != null) Sub(sub)
        }
        Switch(value, onChange)
    }
}

@Composable
private fun SettingsScreen() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val cfg = Prefs.ui
    var user by remember { mutableStateOf(cfg.user) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var accMsg by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var davPort by remember { mutableStateOf(cfg.davPort.toString()) }
    var ftpPort by remember { mutableStateOf(cfg.ftpPort.toString()) }
    var pasvFrom by remember { mutableStateOf(cfg.pasvFrom.toString()) }
    var pasvTo by remember { mutableStateOf(cfg.pasvTo.toString()) }
    var portMsg by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var warnLan by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    if (warnLan) AlertDialog(
        onDismissRequest = { warnLan = false },
        title = { Text(t("모든 네트워크에서 접속 허용?", "Allow connections from any network?")) },
        text = { Text(t("공유기 포트 포워딩 · 공용 Wi-Fi 등을 통해 인터넷의 누구나 이 폰에 접속을 시도할 수 있습니다. 이 서버는 암호화(HTTPS · FTPS)를 쓰지 않아 비밀번호와 파일이 그대로 전달됩니다. 꼭 필요할 때만 켜세요.",
            "Anyone on the internet could try to connect through port forwarding or public Wi-Fi. This server doesn't use encryption (HTTPS/FTPS), so passwords and files travel in plain text. Only turn this on if you really need it.")) },
        confirmButton = { TextButton(onClick = { warnLan = false; Prefs.update(ctx) { it.copy(lanOnly = false) } }) { Text(t("허용", "Allow"), color = p.bad) } },
        dismissButton = { TextButton(onClick = { warnLan = false }) { Text(t("취소", "Cancel")) } },
    )

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Header(t("설정", "Settings"), t("바뀐 내용은 바로 저장됩니다", "Changes are saved right away")) }
        item {
            Card {
                Title(t("계정", "Account"))
                Sub(if (cfg.hasPassword) t("비밀번호가 정해져 있습니다 (PBKDF2 로 저장 · 이 폰에서도 다시 볼 수 없음)", "A password is set (stored as a PBKDF2 hash — it can't be shown again)")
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
                                Prefs.update(ctx) { it.copy(user = u, pwHash = h, ha1 = ha1) }
                                pw = ""; pw2 = ""; saving = false
                                accMsg = t("저장했습니다", "Saved") to true
                            }
                        }.start()
                    }
                }, shape = Btn) { Text(if (saving) t("저장 중…", "Saving…") else t("계정 저장", "Save account")) }
                HorizontalDivider(color = p.border)
                Toggle(t("읽기 전용", "Read-only"), t("켜면 다른 기기는 보고 받기만 (올리기 · 지우기 · 바꾸기 불가)", "Other devices can only browse and download"), cfg.readOnly) { v -> Prefs.update(ctx) { it.copy(readOnly = v) } }
                Toggle(t("비밀번호 없이 (같은 네트워크에서만)", "Without password (local network only)"),
                    t("손님은 읽기 전용. FTP 는 anonymous, 웹 · WebDAV 는 로그인 없이", "Guests are read-only. FTP: anonymous, Web/WebDAV: no sign-in"), cfg.guest) { v ->
                    Prefs.update(ctx) { it.copy(guest = v, lanOnly = if (v) true else it.lanOnly) }
                }
            }
        }
        item {
            Card {
                Title(t("서버", "Servers"))
                Toggle(t("웹 · WebDAV (HTTP)", "Web · WebDAV (HTTP)"), t("브라우저 · Windows 탐색기 · rclone · 파일 앱", "Browsers, Windows Explorer, rclone, file apps"), cfg.dav) { v -> Prefs.update(ctx) { it.copy(dav = v) } }
                Toggle("FTP", t("FileZilla 등 (수동 모드, 암호화 없음)", "FileZilla etc. (passive mode, no TLS)"), cfg.ftp) { v -> Prefs.update(ctx) { it.copy(ftp = v) } }
                Toggle(t("ClientNow 가 이 폰을 찾을 수 있게", "Let ClientNow discover this phone"), t("UDP 7981 '네트워크에서 찾기'에 응답", "Answers 'Find on network' on UDP 7981"), cfg.discovery) { v -> Prefs.update(ctx) { it.copy(discovery = v) } }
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
                        else -> { Prefs.update(ctx) { it.copy(davPort = d, ftpPort = f, pasvFrom = a, pasvTo = b) }; t("저장했습니다", "Saved") to true }
                    }
                }, shape = Btn) { Text(t("포트 저장", "Save ports")) }
            }
        }
        item {
            Card {
                Title(t("네트워크", "Network"))
                Toggle(t("같은 네트워크(LAN · VPN)에서만", "Local network (LAN · VPN) only"),
                    t("집 · 회사 공유기, 핫스팟, Tailscale 같은 VPN 주소만 받습니다", "Accepts only private addresses: home/office routers, hotspot, VPNs like Tailscale"), cfg.lanOnly) { v ->
                    if (v) Prefs.update(ctx) { it.copy(lanOnly = true) } else if (!cfg.guest) warnLan = true
                }
                if (!cfg.lanOnly) Sub(t("주의: 모든 네트워크에서 접속을 받습니다 (암호화 없음)", "Warning: accepting connections from any network (unencrypted)"), p.bad)
                if (cfg.guest) Sub(t("손님 접속을 켜 두면 같은 네트워크에서만 받습니다", "With guest access on, only the local network is allowed"))
            }
        }
        item {
            Card {
                Title(t("실행", "Startup"))
                Toggle(t("부팅하면 자동 시작", "Start when the phone boots"), t("휴대폰을 켜면 서버도 켭니다", "Starts the server after the phone restarts"), cfg.bootStart) { v -> Prefs.update(ctx) { it.copy(bootStart = v) } }
            }
        }
        item {
            Card {
                Title(t("화면", "Appearance"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to t("자동", "Auto"), "light" to t("심플 라이트", "Simple light"), "dark" to t("심플 다크", "Simple dark")).forEach { (k, l) ->
                        FilterChip(cfg.theme == k, { Prefs.update(ctx) { it.copy(theme = k) } }, label = { Text(l) })
                    }
                }
            }
        }
        item {
            Card {
                Title(t("정보", "About"))
                Text("ServerNow for Android " + Hub.appVersion, color = p.text)
                Sub("NAMU.LABS · MIT License")
                Sub(t("SFTP 는 다음 버전에 넣을 예정입니다.", "SFTP is planned for a later version."))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { open(ctx, "https://kgy9948.github.io/ServerNow/") }, shape = Btn) { Text(t("사이트", "Website")) }
                    OutlinedButton(onClick = { open(ctx, "https://github.com/kgy9948/ServerNow") }, shape = Btn) { Text("GitHub") }
                    OutlinedButton(onClick = { open(ctx, "mailto:kgy9948@naver.com?subject=" + Uri.encode("[ServerNow Android]")) }, shape = Btn) { Text(t("문의", "Contact")) }
                }
            }
        }
    }
}

private fun open(ctx: android.content.Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
