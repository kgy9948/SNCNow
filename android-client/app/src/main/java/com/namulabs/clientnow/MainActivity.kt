package com.namulabs.clientnow

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Now 앱 공통 '심플 라이트 · 심플 다크' (포인트 색만 ClientNow 하늘색) */
class Pal(val dark: Boolean, val window: Color, val surface: Color, val border: Color, val text: Color, val sub: Color, val accent: Color, val good: Color, val warn: Color, val bad: Color)
private fun c(rgb: Long) = Color(0xFF000000 or rgb)
private val Light = Pal(false, c(0xF5F6FA), c(0xFFFFFF), c(0xE3E5EC), c(0x15171C), c(0x6A6F7E), c(0x1C9BE0), c(0x2EA043), c(0xD68C00), c(0xD64545))
private val Dark = Pal(true, c(0x111215), c(0x1B1C21), c(0x2E3038), c(0xECECF1), c(0x9A9CAA), c(0x38BBFF), c(0x46D17E), c(0xFFC14D), c(0xFF6B6B))
val LocalPal = staticCompositionLocalOf { Dark }
val CardShape = RoundedCornerShape(16.dp)
val Btn = RoundedCornerShape(11.dp)

/** 화면 상태 (탭 · 열린 서버) */
object Ui {
    var tab by mutableStateOf(0)            // 0 사이트 · 1 전송 · 2 설정
    var browser by mutableStateOf<Browser?>(null)
    var toast by mutableStateOf<String?>(null)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getIntExtra("tab", -1) == 1) Ui.tab = 1
        setContent {
            val dark = when (Store.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
            DisposableEffect(dark) {
                enableEdgeToEdge(statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark })
                window.decorView.setBackgroundColor(if (dark) 0xFF111215.toInt() else 0xFFF5F6FA.toInt())
                onDispose {}
            }
            val p = if (dark) Dark else Light
            CompositionLocalProvider(LocalPal provides p) {
                val scheme = if (dark) darkColorScheme(primary = p.accent, onPrimary = Color(0xFF00121F), background = p.window, surface = p.window, surfaceContainer = p.surface,
                        surfaceContainerHigh = p.surface, surfaceContainerHighest = p.surface, onSurface = p.text, onSurfaceVariant = p.sub, outline = p.border, secondaryContainer = p.accent.copy(alpha = 0.22f), error = p.bad)
                             else lightColorScheme(primary = p.accent, onPrimary = Color.White, background = p.window, surface = p.window, surfaceContainer = p.surface,
                        surfaceContainerHigh = p.surface, surfaceContainerHighest = p.surface, onSurface = p.text, onSurfaceVariant = p.sub, outline = p.border, secondaryContainer = p.accent.copy(alpha = 0.16f), error = p.bad)
                MaterialTheme(colorScheme = scheme) { Surface(Modifier.fillMaxSize(), color = p.window) { if (Store.firstRun) FirstRunWizard() else Root() } }
            }
        }
        NowBoot.play(this, savedInstanceState, when (Store.theme) { "dark" -> true; "light" -> false; else -> NowBoot.systemDark(this) })
    }

    override fun onResume() {
        super.onResume()
        Labs.tick++   // 배터리 최적화 화면에서 돌아오면 다시 봄
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getIntExtra("tab", -1) == 1) Ui.tab = 1
    }
}

/** 전송 넣기 전에: 알림 권한 (13+), Android 10 이하 기본 폴더면 저장소 권한 */
@Composable
fun rememberTransferPermissions(): (needStorage: Boolean, then: () -> Unit) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val denied = res.filter { !it.value }.keys
        if (Manifest.permission.WRITE_EXTERNAL_STORAGE in denied) Ui.toast = t("저장소 권한이 없어 Download 폴더에 받을 수 없습니다. 설정에서 받을 폴더를 고르세요.", "No storage permission — pick a download folder in Settings.")
        else pending?.invoke()
        pending = null
    }
    return { needStorage, then ->
        val want = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && Store.get("askedNotif") != "1") {
            want.add(Manifest.permission.POST_NOTIFICATIONS); Store.put("askedNotif", "1")
        }
        if (needStorage && Build.VERSION.SDK_INT <= 29 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
            want.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (want.isEmpty()) then() else { pending = then; launcher.launch(want.toTypedArray()) }
    }
}

@Composable
private fun Root() {
    val p = LocalPal.current
    val b = Ui.browser
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                Ui.tab == 0 && b != null -> BrowserScreen(b)
                Ui.tab == 0 -> SitesScreen()
                Ui.tab == 1 -> TransfersScreen()
                else -> SettingsScreen()
            }
        }
        val active = Transfers.activeCount
        NavigationBar(containerColor = p.surface, tonalElevation = 0.dp) {
            NavigationBarItem(Ui.tab == 0, { Ui.tab = 0 }, icon = { Icon(if (b != null) Icons.Outlined.FolderOpen else Icons.Outlined.Dns, null) },
                label = { Text(if (b != null) b.site.title() else t("사이트", "Sites"), maxLines = 1, overflow = TextOverflow.Ellipsis) })
            NavigationBarItem(Ui.tab == 1, { Ui.tab = 1 }, icon = {
                BadgedBox(badge = { if (active > 0) Badge { Text("$active") } }) { Icon(Icons.Outlined.SwapVert, null) }
            }, label = { Text(t("전송", "Transfers")) })
            NavigationBarItem(Ui.tab == 2, { Ui.tab = 2 }, icon = { Icon(Icons.Outlined.Settings, null) }, label = { Text(t("설정", "Settings")) })
        }
    }
    if (Ui.tab != 0 || b == null) BackHandler(Ui.tab != 0) { Ui.tab = 0 }
    TrustDialog()
    ClashDialog()
    Ui.toast?.let { msg ->
        AlertDialog(onDismissRequest = { Ui.toast = null }, confirmButton = { TextButton({ Ui.toast = null }) { Text(t("확인", "OK")) } }, text = { Text(msg) })
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPal.current
    Surface(modifier.fillMaxWidth(), shape = CardShape, color = p.surface, border = if (p.dark) null else BorderStroke(1.dp, p.border)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
fun Header(title: String, sub: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val p = LocalPal.current
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, fontSize = 13.sp, color = p.sub)
        }
        actions()
    }
}

fun protoIcon(proto: String): ImageVector = when (proto) {
    "sftp" -> Icons.Outlined.Terminal; "ftp", "ftpes", "ftps" -> Icons.Outlined.Storage; "dav", "davs" -> Icons.Outlined.Language
    "smb" -> Icons.Outlined.Computer; "now" -> Icons.Outlined.Bolt; else -> Icons.Outlined.Dns
}

@Composable
fun IconTile(icon: ImageVector, tint: Color, size: Int = 44) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.55).dp))
    }
}

// ═══════════ 사이트 ═══════════
@Composable
private fun SitesScreen() {
    val p = LocalPal.current
    val scope = rememberCoroutineScope()
    var edit by remember { mutableStateOf<Pair<Site, Boolean>?>(null) }   // (사이트, 새로 만드는지)
    var discover by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf<String?>(null) }

    fun connect(s: Site) {
        connecting = s.id
        scope.launch {
            val br = Browser(s)
            val err = br.start()
            connecting = null
            if (err == null) Ui.browser = br else Ui.toast = s.title() + "\n\n" + err
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Header("ClientNow", t("SFTP · FTP(S) · WebDAV · SMB · ServerNow 파일 전송", "File transfer for SFTP · FTP(S) · WebDAV · SMB · ServerNow")) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ edit = Site(name = "") to true }, shape = Btn) { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("사이트 추가", "Add site")) }
                OutlinedButton({ discover = true }, shape = Btn) { Icon(Icons.Outlined.Radar, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("네트워크에서 찾기", "Find on network")) }
            }
        }
        if (Store.sites.isEmpty()) item {
            Card {
                Text(t("저장된 사이트가 없습니다", "No saved sites"), fontWeight = FontWeight.Bold, color = p.text)
                Text(t("'사이트 추가'로 서버를 저장하거나, 같은 Wi-Fi 의 ServerNow (PC · Android) 를 '네트워크에서 찾기'로 찾으세요.",
                    "Save a server with 'Add site', or find ServerNow (PC · Android) on the same Wi-Fi with 'Find on network'."), color = p.sub, fontSize = 14.sp)
            }
        }
        items(Store.sites, key = { it.id }) { s ->
            Card(Modifier.clickable(enabled = connecting == null) { connect(s) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(protoIcon(s.proto), p.accent)
                    Column(Modifier.weight(1f)) {
                        Text(s.title(), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Site.label(s.proto) + " · " + s.url(), fontSize = 13.sp, color = p.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (connecting == s.id) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else IconButton({ edit = s to false }) { Icon(Icons.Outlined.Edit, t("편집", "Edit"), tint = p.sub) }
                }
            }
        }
        item {
            Card(Modifier.clickable { edit = Site(name = "") to true }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(Icons.Outlined.FlashOn, p.warn)
                    Column(Modifier.weight(1f)) {
                        Text(t("빠른 연결", "Quick connect"), fontWeight = FontWeight.Bold, color = p.text)
                        Text(t("저장하지 않고 바로 연결 (편집 화면에서 '연결만')", "Connect without saving ('Connect only' in the editor)"), fontSize = 13.sp, color = p.sub)
                    }
                }
            }
        }
    }

    edit?.let { (s, isNew) ->
        SiteEditor(s, isNew, onClose = { edit = null }, onConnect = { edit = null; connect(it) })
    }
    if (discover) DiscoverDialog(onClose = { discover = false }, onPick = { discover = false; edit = it to true })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SiteEditor(orig: Site, isNew: Boolean, onClose: () -> Unit, onConnect: (Site) -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(orig.name) }
    var proto by remember { mutableStateOf(orig.proto) }
    var host by remember { mutableStateOf(orig.host) }
    var port by remember { mutableStateOf(if (orig.port > 0) orig.port.toString() else "") }
    var user by remember { mutableStateOf(orig.user) }
    var pass by remember { mutableStateOf(orig.password) }
    var path by remember { mutableStateOf(orig.path) }
    var keyFile by remember { mutableStateOf(orig.keyFile) }
    var showPass by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val keyPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) try {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            if (bytes.size > 64 * 1024 || !String(bytes, 0, minOf(bytes.size, 200)).contains("PRIVATE KEY")) Ui.toast = t("개인 키 파일(OpenSSH · PEM)이 아닌 것 같습니다.", "This does not look like a private key (OpenSSH · PEM).")
            else { val n = "key-" + UUID.randomUUID().toString().take(8); Store.keyDir().resolve(n).writeBytes(bytes); keyFile = n }
        } catch (e: Exception) { Ui.toast = e.message }
    }

    fun build() = orig.copy(name = name.trim(), proto = proto, host = host.trim().removePrefix("\\\\").trimEnd('/', '\\'), port = port.trim().toIntOrNull()?.coerceIn(0, 65535) ?: 0,
        user = user.trim(), passEnc = Crypto.encrypt(pass), path = path.trim(), keyFile = if (proto == "sftp") keyFile else "")

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = p.window) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose) { Icon(Icons.Outlined.Close, t("닫기", "Close")) }
                    Text(if (isNew) t("사이트 추가", "Add site") else t("사이트 편집", "Edit site"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
                    if (!isNew) IconButton({ confirmDelete = true }) { Icon(Icons.Outlined.Delete, t("삭제", "Delete"), tint = p.bad) }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(t("프로토콜", "Protocol"), color = p.sub, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Site.Protos.forEach { pr -> FilterChip(proto == pr, { proto = pr }, label = { Text(Site.label(pr)) }) }
                    }
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(t("이름 (비우면 주소)", "Name (optional)")) }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(host, { host = it }, Modifier.weight(1f), label = { Text(t("서버 주소", "Host")) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        OutlinedTextField(port, { port = it.filter { ch -> ch.isDigit() }.take(5) }, Modifier.width(100.dp), label = { Text(t("포트", "Port")) }, singleLine = true,
                            placeholder = { Text(Site.defaultPort(proto).toString()) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text(if (proto == "smb") t("사용자 (DOMAIN\\user 가능)", "User (DOMAIN\\user ok)") else t("사용자 이름", "User name")) }, singleLine = true)
                    OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text(if (proto == "sftp" && keyFile.isNotEmpty()) t("비밀번호 / 키 암호", "Password / key passphrase") else t("비밀번호", "Password")) }, singleLine = true,
                        visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = { IconButton({ showPass = !showPass }) { Icon(if (showPass) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null) } })
                    OutlinedTextField(path, { path = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(when (proto) { "smb" -> t("공유 이름/폴더 (필수, 예: Public/사진)", "Share/folder (required, e.g. Public/Photos)"); "dav", "davs" -> t("WebDAV 경로 (예: /remote.php/dav/files/me)", "WebDAV path (e.g. /remote.php/dav/files/me)"); else -> t("시작 폴더 (비우면 홈)", "Start folder (empty = home)") }) })
                    if (proto == "sftp") Card {
                        Text(t("개인 키 로그인 (선택)", "Private key login (optional)"), fontWeight = FontWeight.Bold, color = p.text)
                        Text(if (keyFile.isEmpty()) t("키 없음 — 비밀번호로 로그인", "No key — password login") else t("키 파일 있음 · 키가 암호로 잠겨 있으면 위 비밀번호 칸에 암호를", "Key imported · if it is encrypted, put its passphrase in the password field"), fontSize = 13.sp, color = p.sub)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ keyPick.launch(arrayOf("*/*")) }, shape = Btn) { Text(t("키 파일 가져오기", "Import key file")) }
                            if (keyFile.isNotEmpty()) TextButton({ keyFile = "" }) { Text(t("키 빼기", "Remove key")) }
                        }
                    }
                    if (proto == "now") Text(t("ServerNow 전용 고속 연결 (TLS). ServerNow 설정의 사용자 이름 · 비밀번호로 로그인합니다.", "ServerNow's fast TLS protocol. Log in with a ServerNow user."), fontSize = 13.sp, color = p.sub)
                    if (proto == "ftp" || proto == "dav") Text(t("암호화되지 않은 연결입니다. 가능하면 SFTP · FTPS · HTTPS 를 쓰세요.", "This connection is not encrypted. Prefer SFTP · FTPS · HTTPS."), fontSize = 13.sp, color = p.warn)
                    Spacer(Modifier.height(8.dp))
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    OutlinedButton({ if (host.isBlank()) Ui.toast = t("서버 주소를 적어 주세요.", "Enter the host.") else onConnect(build()) }, shape = Btn) { Text(t("연결만", "Connect only")) }
                    Button({
                        if (host.isBlank()) Ui.toast = t("서버 주소를 적어 주세요.", "Enter the host.")
                        else { val s = build(); Store.saveSite(s); onConnect(s) }
                    }, shape = Btn) { Text(t("저장하고 연결", "Save & connect")) }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text(t("사이트 삭제", "Delete site")) }, text = { Text(t("'${orig.title()}' 사이트를 지울까요? (서버의 파일은 그대로입니다)", "Delete '${orig.title()}'? (Files on the server are not touched)")) },
        confirmButton = { TextButton({ Store.deleteSite(orig); confirmDelete = false; onClose() }) { Text(t("삭제", "Delete"), color = p.bad) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(t("취소", "Cancel")) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoverDialog(onClose: () -> Unit, onPick: (Site) -> Unit) {
    val p = LocalPal.current
    var found by remember { mutableStateOf<List<Discover.Found>?>(null) }
    var round by remember { mutableStateOf(0) }
    LaunchedEffect(round) {
        found = null
        found = withContext(Dispatchers.IO) { try { Discover.run() } catch (_: Exception) { emptyList() } }
    }
    AlertDialog(onDismissRequest = onClose,
        title = { Text(t("네트워크에서 ServerNow 찾기", "Find ServerNow on the network")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val f = found
                when {
                    f == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text(t("찾는 중… (UDP 7981)", "Searching… (UDP 7981)"), color = p.sub)
                    }
                    f.isEmpty() -> Text(t("찾지 못했습니다. 같은 Wi-Fi 인지, ServerNow 의 '네트워크에서 찾기 허용'이 켜져 있는지 확인하세요.",
                        "Nothing found. Check that you are on the same Wi-Fi and ServerNow allows discovery."), color = p.sub)
                    else -> f.forEach { s ->
                        Surface(shape = CardShape, color = p.surface, border = BorderStroke(1.dp, p.border)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    IconTile(if (s.isAndroid) Icons.Outlined.PhoneAndroid else Icons.Outlined.Computer, p.accent, 36)
                                    Column(Modifier.weight(1f)) {
                                        Text(s.name, fontWeight = FontWeight.Bold, color = p.text)
                                        Text(s.address + (if (s.host.isNotEmpty() && s.host != s.name) " · " + s.host else "") + (if (s.version.isNotEmpty()) " · v" + s.version else ""), fontSize = 12.sp, color = p.sub)
                                    }
                                }
                                val opts = s.options()
                                if (opts.isEmpty()) Text(t("열린 서비스가 없습니다.", "No services running."), fontSize = 12.sp, color = p.warn)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    opts.forEachIndexed { i, (pr, port) ->
                                        val label = Site.label(pr) + " :" + port
                                        if (i == 0) Button({ onPick(fromFound(s, pr, port)) }, shape = Btn, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(label, fontSize = 13.sp) }
                                        else OutlinedButton({ onPick(fromFound(s, pr, port)) }, shape = Btn, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(label, fontSize = 13.sp) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(t("닫기", "Close")) } },
        dismissButton = { TextButton({ round++ }, enabled = found != null) { Text(t("다시 찾기", "Search again")) } })
}

internal fun fromFound(f: Discover.Found, proto: String, port: Int) =
    Site(name = f.name, proto = proto, host = f.address, port = if (port == Site.defaultPort(proto)) 0 else port)

// ═══════════ 확인 창 ═══════════
@Composable
private fun TrustDialog() {
    val p = LocalPal.current
    val a = Trust.pending ?: return
    val changed = a.old != null
    AlertDialog(onDismissRequest = {},
        icon = { Icon(if (changed) Icons.Outlined.GppBad else Icons.Outlined.Key, null, tint = if (changed) p.bad else p.accent) },
        title = { Text(if (changed) t("⚠ 서버 키가 바뀌었습니다!", "⚠ The server key has CHANGED!") else t("처음 보는 서버", "New server"), color = if (changed) p.bad else p.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(a.host, fontWeight = FontWeight.Bold, color = p.text)
                if (changed) {
                    Text(t("전에 기억한 지문과 다릅니다. 서버를 다시 설치했거나 인증서를 바꾼 것이 아니라면 누군가 연결을 가로채고 있을 수 있습니다. 확실하지 않으면 연결하지 마세요.",
                        "This differs from the remembered fingerprint. Unless the server was reinstalled or its certificate replaced, someone may be intercepting the connection. If unsure, do not connect."), color = p.bad, fontSize = 14.sp)
                    Text(t("전: ", "Old: ") + a.old, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = p.sub)
                } else Text(t("서버의 지문이 서버 쪽 (ServerNow 설정 등) 에 보이는 것과 같은지 확인하세요. 받아들이면 기억하고, 바뀌면 경고합니다.",
                    "Check that this fingerprint matches the one shown on the server (e.g. ServerNow settings). It will be remembered and you will be warned if it changes."), fontSize = 14.sp, color = p.sub)
                Text((if (changed) t("지금: ", "New: ") else "") + a.fp, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = p.text)
            }
        },
        confirmButton = { TextButton({ Trust.pending = null; a.answer(true) }) { Text(if (changed) t("그래도 믿고 바꾸기", "Trust the new key") else t("믿고 연결", "Trust & connect"), color = if (changed) p.bad else p.accent) } },
        dismissButton = { TextButton({ Trust.pending = null; a.answer(false) }) { Text(t("연결 안 함", "Don't connect")) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClashDialog() {
    val p = LocalPal.current
    val q = Transfers.question ?: return
    var all by remember(q) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = {},
        title = { Text(t("같은 이름이 있습니다", "The name already exists")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(q.job.name, fontWeight = FontWeight.Bold, color = p.text)
                Text((if (q.job.up) t("서버에 있는 것: ", "On the server: ") else t("폰에 있는 것: ", "On the phone: ")) + q.existing, fontSize = 13.sp, color = p.sub)
                Text((if (q.job.up) t("올릴 것: ", "To upload: ") else t("받을 것: ", "To download: ")) + fmtSize(q.job.size) +
                    (if (q.job.mtime > 0) " · " + java.text.DateFormat.getDateTimeInstance().format(q.job.mtime) else ""), fontSize = 13.sp, color = p.sub)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf(Clash.OVERWRITE, Clash.RESUME, Clash.SKIP, Clash.NEWER, Clash.RENAME).forEach { c ->
                        OutlinedButton({ Transfers.question = null; q.answer(c, all) }, shape = Btn, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(c.label) }
                    }
                }
                Row(Modifier.clickable { all = !all }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(all, { all = it }); Text(t("남은 것 모두 적용", "Apply to all remaining"), color = p.text)
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton({ Transfers.question = null; Transfers.cancel(q.job) }) { Text(t("이 파일 취소", "Cancel this file")) } })
}

// ═══════════ 설정 ═══════════
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsScreen() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var trusted by remember { mutableStateOf(Trust.all()) }
    val treePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) {}
            Store.saveDownloadTree(uri.toString())
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Header(t("설정", "Settings")) }
        item {
            Card {
                Text(t("화면", "Appearance"), fontWeight = FontWeight.Bold, color = p.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to t("자동 (시스템)", "Auto (system)"), "light" to t("심플 라이트", "Simple light"), "dark" to t("심플 다크", "Simple dark")).forEach { (k, l) ->
                        FilterChip(Store.theme == k, { Store.saveTheme(k) }, label = { Text(l) })
                    }
                }
                Text(t("언어", "Language"), color = p.sub, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("auto" to t("자동", "Auto"), "ko" to "한국어", "en" to "English").forEach { (k, l) ->
                        FilterChip(Store.lang == k, { Store.saveLang(k) }, label = { Text(l) })
                    }
                }
                var boot by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(NowBoot.wanted(ctx)) }
                LabToggle(t("앱을 켤 때 부팅 애니메이션 보기", "Play the startup animation when the app opens"), t("화면을 누르면 건너뜁니다", "Tap the screen to skip it"), boot) { boot = it; NowBoot.setWanted(ctx, it) }
                OutlinedButton({ Store.firstRun = true }, shape = Btn) { Text(t("처음 설정 다시", "Run first-time setup again")) }
            }
        }
        item {
            Card {
                Text(t("받을 곳", "Download folder"), fontWeight = FontWeight.Bold, color = p.text)
                Text(Locals.label(ctx), color = p.sub, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ treePick.launch(null) }, shape = Btn) { Text(t("폴더 고르기", "Choose folder")) }
                    if (Store.downloadTree.isNotEmpty()) TextButton({ Store.saveDownloadTree("") }) { Text(t("기본 (Download/ClientNow)", "Default (Download/ClientNow)")) }
                }
            }
        }
        item {
            Card {
                Text(t("동시 전송", "Simultaneous transfers"), fontWeight = FontWeight.Bold, color = p.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..4).forEach { n -> FilterChip(Store.parallel == n, { Store.saveParallel(n) }, label = { Text("$n") }) }
                }
                Text(t("같은 이름이 있을 때 (기본)", "When the name exists (default)"), fontWeight = FontWeight.Bold, color = p.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Clash.entries.forEach { c -> FilterChip(Store.clash == c.name, { Store.saveClash(c.name) }, label = { Text(c.label) }) }
                }
            }
        }
        item {
            Card {
                Text(t("믿는 서버 키 · 인증서", "Trusted server keys · certificates"), fontWeight = FontWeight.Bold, color = p.text)
                if (trusted.isEmpty()) Text(t("아직 없습니다.", "None yet."), color = p.sub, fontSize = 14.sp)
                trusted.forEach { (k, v) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(k, fontSize = 13.sp, color = p.text)
                            Text(v, fontSize = 11.sp, color = p.sub, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton({ Trust.remove(k); trusted = Trust.all() }) { Icon(Icons.Outlined.Delete, t("잊기", "Forget"), tint = p.sub) }
                    }
                }
            }
        }
        item { LabsCard() }
        item {
            Card {
                Text(t("정보", "About"), fontWeight = FontWeight.Bold, color = p.text)
                Text("NAMU.LABS · ClientNow for Android · v" + BuildConfig.VERSION_NAME + " · MIT", color = p.sub, fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ open(ctx, "https://kgy9948.github.io/ServerNow/client/") }, shape = Btn) { Text(t("사이트", "Website")) }
                    OutlinedButton({ open(ctx, "https://github.com/kgy9948/ServerNow") }, shape = Btn) { Text("GitHub") }
                    OutlinedButton({ open(ctx, "mailto:kgy9948@naver.com?subject=" + Uri.encode("[ClientNow Android]")) }, shape = Btn) { Text(t("문의", "Contact")) }
                }
            }
        }
    }
}

fun open(ctx: android.content.Context, url: String) {
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}

// ═══════════ 실험실 ═══════════
@Composable
private fun LabToggle(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPal.current
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 15.sp)
            Text(sub, color = p.sub, fontSize = 13.sp)
        }
        Switch(value, onChange)
    }
}

/** 실험실: 모두 기본 꺼짐. ⚠ 는 Android 시스템 설정을 바꾸는 것 — 경고를 읽고 '이해했고 켭니다' 를 눌러야 켜짐 */
@Composable
internal fun LabsCard() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val tick = Labs.tick
    var warn by remember { mutableStateOf(false) }
    var askAll by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    if (warn) AlertDialog(
        onDismissRequest = { warn = false },
        title = { Text(t("시스템 설정을 바꿉니다", "This changes a system setting")) },
        text = { Text(t(
            "바꾸는 것:\n• Android 배터리 최적화(도즈 · 앱 대기) 예외 목록에 ClientNow 를 넣습니다 (시스템 창에서 직접 허용)\n\n생길 수 있는 문제:\n• 전송이 없을 때도 백그라운드 제한을 덜 받아 배터리가 조금 더 닳을 수 있음\n\n되돌리기: 이 항목을 끄거나 '실험실 › 모두 되돌리기' → 원래 예외가 아니었다면 배터리 최적화 화면을 열어 드립니다. ClientNow 를 '최적화' 로 바꾸세요 (PC 에서는 adb shell dumpsys deviceidle whitelist -com.namulabs.clientnow). 앱을 지우면 예외도 함께 사라집니다.",
            "What changes:\n• Adds ClientNow to Android's battery optimization (Doze / App Standby) exemption list (you allow it in a system dialog)\n\nPossible problems:\n• Background limits apply less even without transfers, so the battery may drain a little faster\n\nUndo: turn this item off or use 'Labs › Revert all' — if it wasn't exempt before, the battery optimization screen opens; set ClientNow back to 'Optimize' (from a PC: adb shell dumpsys deviceidle whitelist -com.namulabs.clientnow). Uninstalling the app also removes the exemption."), fontSize = 13.sp) },
        confirmButton = { TextButton({ warn = false; Labs.battOn(ctx) }) { Text(t("이해했고 켭니다", "I understand, turn it on"), color = p.bad) } },
        dismissButton = { TextButton({ warn = false }) { Text(t("취소", "Cancel")) } },
    )
    if (askAll) AlertDialog(
        onDismissRequest = { askAll = false },
        title = { Text(t("모두 되돌리기", "Revert all")) },
        text = { Text(t("모든 실험 기능을 끄고, 실험실이 바꾼 시스템 설정을 되돌릴까요?", "Turn off every lab feature and restore the system settings Labs changed?")) },
        confirmButton = { TextButton({ askAll = false; Labs.revertAll(ctx); msg = t("실험실을 모두 되돌렸습니다.", "Labs have been fully reverted.") }) { Text(t("모두 되돌리기", "Revert all"), color = p.bad) } },
        dismissButton = { TextButton({ askAll = false }) { Text(t("취소", "Cancel")) } },
    )
    Card {
        Text(t("실험실", "Labs"), fontWeight = FontWeight.Bold, color = p.text)
        Text("⚠ " + t("실험 기능은 불안정하거나 예고 없이 바뀌거나 빠질 수 있습니다. 문제가 생기면 끄세요.", "Lab features may be unstable and may change or disappear without notice. Turn them off if something goes wrong."), color = p.bad, fontSize = 13.sp)
        LabToggle("🧪 " + t("전송 중 Wi-Fi 고성능 유지", "Keep Wi-Fi at full speed during transfers"),
            t("전송하는 동안 Wi-Fi 절전 · CPU 잠듦을 막아 화면을 꺼도 속도가 덜 떨어집니다 (배터리를 더 씀)", "Blocks Wi-Fi power saving and CPU sleep while transferring, so speed drops less with the screen off (uses more battery)"), Labs.on(Labs.WIFI)) { Labs.set(Labs.WIFI, it) }
        LabToggle("🧪 " + t("전송이 끝나면 알림", "Notify when transfers finish"),
            t("대기열이 모두 끝나면 완료 · 실패 개수를 알림으로 보여 줍니다", "Shows a notification with the done / failed counts when the queue is finished"), Labs.on(Labs.DONE)) { Labs.set(Labs.DONE, it) }
        val batt = Labs.on(Labs.BATT)
        LabToggle("🧪 ⚠ " + t("배터리 최적화 예외 (시스템)", "Battery optimization exemption (system)"),
            t("도즈 · 앱 대기가 긴 전송을 멈추거나 늦추지 않게 예외로 둡니다", "Keeps Doze / App Standby from pausing or delaying long transfers") +
                if (batt) " · " + (if (Labs.exempt(ctx)) t("예외 상태", "exempt") else t("아직 허용 안 됨", "not allowed yet")) else "", batt) { v ->
            if (v) warn = true
            else if (Labs.battOff(ctx)) msg = t("배터리 최적화 화면을 열었습니다. ClientNow 를 '최적화' 로 바꾸면 원래대로 돌아갑니다.", "Opened the battery optimization screen. Set ClientNow back to 'Optimize' to restore.")
        }
        if (Labs.battRevertPending(ctx)) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("아직 배터리 최적화 예외입니다 — '최적화' 로 바꿔야 원래대로", "Still exempt — set it to 'Optimize' to restore"), color = p.warn, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton({ Labs.openBattList(ctx) }) { Text(t("열기", "Open")) }
        }
        msg?.let { Text(it, color = p.good, fontSize = 13.sp) }
        OutlinedButton({ askAll = true }, shape = Btn) { Text(t("모두 되돌리기", "Revert all"), color = p.bad) }
        Text(t("모든 실험 기능을 끄고 바꾼 시스템 값을 원래대로", "Turns off every lab feature and restores changed system values"), color = p.sub, fontSize = 13.sp)
    }
}
