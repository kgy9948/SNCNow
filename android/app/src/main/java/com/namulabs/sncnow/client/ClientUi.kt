// 파일 전송 화면 (사이트 · 열린 서버 · 전송 목록)과 설정의 파일 전송 칸들
package com.namulabs.sncnow.client

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.core.content.ContextCompat
import com.namulabs.sncnow.Btn
import com.namulabs.sncnow.Card
import com.namulabs.sncnow.CardShape
import com.namulabs.sncnow.Header
import com.namulabs.sncnow.IconTile
import com.namulabs.sncnow.LocalPal
import com.namulabs.sncnow.Segments
import com.namulabs.sncnow.Sub
import com.namulabs.sncnow.Title
import com.namulabs.sncnow.Ui
import com.namulabs.sncnow.rememberTick
import com.namulabs.sncnow.Roles
import com.namulabs.sncnow.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** 열린 서버 · 연결 중인 사이트 · 띄울 창 (홈에서도 연결 · 추가 · 찾기를 부름) */
object Sessions {
    private val scope = MainScope()   // 다른 화면으로 옮겨도 연결을 계속
    var browser by mutableStateOf<Browser?>(null)
    var connecting by mutableStateOf<String?>(null); private set
    var edit by mutableStateOf<Pair<Site, Boolean>?>(null)   // (사이트, 새로 만드는지)
    var discover by mutableStateOf(false)

    fun connect(s: Site) {
        if (connecting != null || !Roles.client) return
        browser?.let { if (it.site.copy(last = 0) == s.copy(last = 0)) { Ui.files(0); return } }
        connecting = s.id
        scope.launch {
            val br = Browser(s)
            val err = br.start()
            connecting = null
            if (!Roles.client) { br.close(); return@launch }   // 연결하는 사이에 클라이언트 기능을 껐음
            if (err != null) { Ui.toast = s.title() + "\n\n" + err; return@launch }
            browser?.close()
            browser = br
            Store.touch(s)
            Ui.files(0)
        }
    }
    fun leave() { browser?.close(); browser = null }
    /** 클라이언트 기능을 끌 때: 연결 · 열린 창을 모두 닫음 (저장한 사이트는 그대로) */
    fun shut() { leave(); edit = null; discover = false }
    /** 추가 · 찾기 창은 열린 서버가 있어도 그 위에 뜨므로 끊지 않음 */
    fun add() { Ui.files(0); edit = Site(name = "") to true }
    fun find() { Ui.files(0); discover = true }
}

@Composable
fun FilesScreen() {
    val b = Sessions.browser
    val active = Transfers.activeCount
    Column(Modifier.fillMaxSize()) {
        if (b == null || Ui.filesSeg == 1) Header(t("파일 전송", "File transfer"), t("PC · NAS · 다른 휴대폰과 파일을 주고받습니다", "Exchange files with PCs, NAS boxes and other phones"))
        else if (!Roles.server) Header(b.site.title())
        if (Roles.server) Segments(listOf(if (b != null) b.site.title() else t("사이트", "Sites"), t("전송 목록", "Queue") + (if (active > 0) " ($active)" else "")), Ui.filesSeg) { Ui.filesSeg = it }   // 클라이언트만 쓰면 아래쪽 탭이 대신함
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                Ui.filesSeg == 1 -> TransfersScreen()
                b != null -> BrowserScreen(b)
                else -> SitesScreen()
            }
        }
    }
    if (Sessions.discover) DiscoverDialog(onClose = { Sessions.discover = false }, onPick = { Sessions.discover = false; Sessions.edit = it to true })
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

fun protoIcon(proto: String): ImageVector = when (proto) {
    "sftp" -> Icons.Outlined.Terminal; "ftp", "ftpes", "ftps" -> Icons.Outlined.Storage; "dav", "davs" -> Icons.Outlined.Language
    "smb" -> Icons.Outlined.Computer; "now" -> Icons.Outlined.Bolt; else -> Icons.Outlined.Dns
}

/** 사이트 추가 · 편집 (화면 전체를 덮음 — 창(Dialog)으로 띄우면 새 Android 에서 아래 단추가 잘려서, 화면 위에 직접 얹음) */
@Composable
fun EditorLayer() {
    val (s, isNew) = Sessions.edit ?: return
    BackHandler { Sessions.edit = null }
    key(s.id) { SiteEditor(s, isNew, onClose = { Sessions.edit = null }, onConnect = { Sessions.edit = null; Sessions.connect(it) }) }
}

// ═══════════ 사이트 ═══════════
/** 사이트 한 줄 (사이트 목록 · 홈). '이 휴대폰' 은 고칠 것이 없어 연필이 없음 */
@Composable
fun SiteRow(s: Site, action: @Composable () -> Unit) {
    val p = LocalPal.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(if (s.local) Icons.Outlined.PhoneAndroid else protoIcon(s.proto), p.accent)
        Column(Modifier.weight(1f)) {
            Text(s.title(), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (s.local) t("공유 중인 폴더 · 자동 연결", "Shared folder · automatic") else Site.short(s.proto) + " · " + s.url().substringAfter("://"),
                fontSize = 13.sp, color = p.sub, maxLines = if (s.local) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
        if (Sessions.connecting == s.id) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else action()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SitesScreen() {
    val p = LocalPal.current
    rememberTick()   // 이 휴대폰의 서버가 켜지고 꺼지는 것을 따라감
    val here = ThisPhone.site()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ Sessions.add() }, shape = Btn) { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("사이트 추가", "Add site")) }
                OutlinedButton({ Sessions.find() }, shape = Btn) { Icon(Icons.Outlined.Radar, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("네트워크에서 찾기", "Find on network")) }
            }
        }
        if (here != null) item(key = here.id) {
            Card(Modifier.clickable(enabled = Sessions.connecting == null) { Sessions.connect(here) }) { SiteRow(here) { Icon(Icons.Outlined.ChevronRight, null, tint = p.sub) } }
        }
        if (Store.sites.isEmpty()) item {
            Card {
                Title(t("저장된 사이트가 없습니다", "No saved sites"))
                Text(t("'사이트 추가'로 서버를 저장하거나, 같은 Wi-Fi 의 SyncPier · ServerNow (PC · Android) 를 '네트워크에서 찾기'로 찾으세요.",
                    "Save a server with 'Add site', or find SyncPier · ServerNow (PC · Android) on the same Wi-Fi with 'Find on network'."), color = p.sub, fontSize = 14.sp)
            }
        }
        items(Store.sites, key = { it.id }) { s ->
            Card(Modifier.clickable(enabled = Sessions.connecting == null) { Sessions.connect(s) }) {
                SiteRow(s) { IconButton({ Sessions.edit = s to false }) { Icon(Icons.Outlined.Edit, t("편집", "Edit"), tint = p.sub) } }
            }
        }
        item {
            Card(Modifier.clickable { Sessions.add() }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(Icons.Outlined.FlashOn, p.warn)
                    Column(Modifier.weight(1f)) {
                        Text(t("빠른 연결", "Quick connect"), fontWeight = FontWeight.Bold, color = p.text)
                        Sub(t("저장하지 않고 바로 연결 (편집 화면에서 '연결만')", "Connect without saving ('Connect only' in the editor)"))
                    }
                }
            }
        }
    }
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
                if (proto == "now") Text(t("PC 의 SyncPier · ServerNow 와 쓰는 가장 빠른 방식입니다 (TLS 암호화). 그 PC 의 서버 설정에 있는 사용자 이름 · 비밀번호로 로그인합니다.", "The fastest way to reach SyncPier · ServerNow on a PC (TLS encrypted). Sign in with a user from that PC's server settings."), fontSize = 13.sp, color = p.sub)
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
        title = { Text(t("네트워크에서 찾기", "Find on network")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val f = found
                when {
                    f == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text(t("찾는 중… (UDP 7981)", "Searching… (UDP 7981)"), color = p.sub)
                    }
                    f.isEmpty() -> Text(t("찾지 못했습니다. 같은 Wi-Fi 인지, 그 기기의 SyncPier · ServerNow 서버가 켜져 있고 '네트워크에서 찾기'를 허용했는지 확인하세요.",
                        "Nothing found. Check that you are on the same Wi-Fi and that SyncPier · ServerNow on the other device is running and allows discovery."), color = p.sub)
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
                                        val label = Site.short(pr) + " :" + port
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
fun TrustDialog() {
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
                } else Text(t("서버의 지문이 서버 쪽 (SyncPier · ServerNow 설정 등) 에 보이는 것과 같은지 확인하세요. 받아들이면 기억하고, 바뀌면 경고합니다.",
                    "Check that this fingerprint matches the one shown on the server (e.g. SyncPier · ServerNow settings). It will be remembered and you will be warned if it changes."), fontSize = 14.sp, color = p.sub)
                Text((if (changed) t("지금: ", "New: ") else "") + a.fp, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = p.text)
            }
        },
        confirmButton = { TextButton({ Trust.pending = null; a.answer(true) }) { Text(if (changed) t("그래도 믿고 바꾸기", "Trust the new key") else t("믿고 연결", "Trust & connect"), color = if (changed) p.bad else p.accent) } },
        dismissButton = { TextButton({ Trust.pending = null; a.answer(false) }) { Text(t("연결 안 함", "Don't connect")) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClashDialog() {
    val p = LocalPal.current
    val q = Transfers.question ?: return
    var all by remember(q) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = {},
        title = { Text(t("같은 이름이 있습니다", "The name already exists")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(q.job.name, fontWeight = FontWeight.Bold, color = p.text)
                Text((if (q.job.up) t("서버에 있는 것: ", "On the server: ") else t("휴대폰에 있는 것: ", "On the phone: ")) + q.existing, fontSize = 13.sp, color = p.sub)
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

// ═══════════ 설정 › 파일 전송 ═══════════
/** 폴더 고르기 창 (고른 폴더를 계속 쓸 수 있게 권한을 기억) */
@Composable
fun rememberTreePicker(onPick: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val l = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) {}
            onPick(uri.toString())
        }
    }
    return { l.launch(null) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadCard() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val pick = rememberTreePicker { Store.saveDownloadTree(it) }
    Card {
        Title(t("받을 곳", "Download folder"))
        Text(Locals.label(ctx), color = p.sub, fontSize = 14.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ pick() }, shape = Btn) { Text(t("폴더 고르기", "Choose folder")) }
            if (Store.downloadTree.isNotEmpty()) TextButton({ Store.saveDownloadTree("") }) { Text(t("기본 (Download/SyncPier)", "Default (Download/SyncPier)")) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QueueCard() {
    Card {
        Title(t("동시 전송", "Simultaneous transfers"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..4).forEach { n -> FilterChip(Store.parallel == n, { Store.saveParallel(n) }, label = { Text("$n") }) }
        }
        Title(t("같은 이름이 있을 때 (기본)", "When the name exists (default)"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Clash.entries.forEach { c -> FilterChip(Store.clash == c.name, { Store.saveClash(c.name) }, label = { Text(c.label) }) }
        }
    }
}

@Composable
fun TrustedCard() {
    val p = LocalPal.current
    var trusted by remember { mutableStateOf(Trust.all()) }
    Card {
        Title(t("믿는 서버 키 · 인증서", "Trusted server keys · certificates"))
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
