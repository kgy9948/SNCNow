// 첫 실행 설정: 무엇으로 쓸지 → 모양 → 공유 폴더 · 계정 → 서버 · 네트워크 → 파일 전송 → 다른 기기 찾기 → 실험실 → 끝
//   처음 켤 때(firstRunDone 이 없을 때) 한 번 보이고, 보이는 순간 '본 것' 으로 저장 (중간에 닫아도). 설정 › '처음 설정 다시' 로 다시 엶.
//   단계마다 고친 값은 이 화면에만 들고 있다가 '다음' 을 누를 때 저장 · '건너뛰기' 는 그 단계를 바꾸지 않고 넘어감
//   → 아무것도 고르지 않으면 앱 동작이 바뀌지 않음. 고른 기능의 단계만 보임. 고르지 않고 건너뛰면 둘 다 (서버는 켜지 않음).
package com.namulabs.sncnow

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namulabs.sncnow.RoleCore.ACCOUNT
import com.namulabs.sncnow.RoleCore.DONE
import com.namulabs.sncnow.RoleCore.FILES
import com.namulabs.sncnow.RoleCore.FIND
import com.namulabs.sncnow.RoleCore.LABS
import com.namulabs.sncnow.RoleCore.LOOK
import com.namulabs.sncnow.RoleCore.NET
import com.namulabs.sncnow.RoleCore.ROLE
import com.namulabs.sncnow.client.Clash
import com.namulabs.sncnow.client.Discover
import com.namulabs.sncnow.client.Locals
import com.namulabs.sncnow.client.Site
import com.namulabs.sncnow.client.Store
import com.namulabs.sncnow.client.fromFound
import com.namulabs.sncnow.client.rememberTreePicker
import com.namulabs.sncnow.server.Auth
import com.namulabs.sncnow.server.DISCOVER_SUB
import com.namulabs.sncnow.server.DISCOVER_TITLE
import com.namulabs.sncnow.server.ServerPrefs
import com.namulabs.sncnow.server.Storage
import com.namulabs.sncnow.server.UpnpToggle
import com.namulabs.sncnow.server.rememberAllFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val STEPS get() = listOf(t("무엇으로 쓸까요?", "What will you use it for?"), t("모양", "Appearance"), t("공유 폴더 · 계정", "Shared folder & account"), t("서버 · 네트워크", "Servers & network"), t("파일 전송", "File transfer"),
    t("다른 기기 찾기", "Find other devices"), t("실험실", "Labs"), t("끝", "All set"))

/** 단계마다 고치는 값 (처음 값 = 지금 설정) */
private class Draft {
    var theme by mutableStateOf(""); var lang by mutableStateOf("")
    var root by mutableStateOf(""); var user by mutableStateOf(""); var pw by mutableStateOf(""); var pw2 by mutableStateOf("")
    var readOnly by mutableStateOf(false); var guest by mutableStateOf(false)
    var dav by mutableStateOf(true); var ftp by mutableStateOf(true); var davPort by mutableStateOf(""); var ftpPort by mutableStateOf("")
    var discovery by mutableStateOf(true); var lanOnly by mutableStateOf(true); var upnp by mutableStateOf(false); var boot by mutableStateOf(false)
    var tree by mutableStateOf(""); var parallel by mutableIntStateOf(2); var clash by mutableStateOf("ASK")

    fun reset(step: Int) {
        val c = ServerPrefs.ui
        when (step) {
            LOOK -> { theme = AppPrefs.theme; lang = AppPrefs.lang }
            ACCOUNT -> { root = c.root; user = c.user; pw = ""; pw2 = ""; readOnly = c.readOnly; guest = c.guest }
            NET -> { dav = c.dav; ftp = c.ftp; davPort = c.davPort.toString(); ftpPort = c.ftpPort.toString(); discovery = c.discovery; lanOnly = c.lanOnly; upnp = c.upnp; boot = c.bootStart }
            FILES -> { tree = Store.downloadTree; parallel = Store.parallel; clash = Store.clash }
        }
    }
    init { (LOOK..FILES).forEach(::reset) }
}

@Composable
fun FirstRunWizard() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    val d = remember { Draft() }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val done = remember { mutableStateListOf<String>() }   // 끝 단계 요약
    LaunchedEffect(Unit) { AppPrefs.markFirstRunSeen() }
    var sel by rememberSaveable { mutableStateOf(if (Roles.asking) null else Roles.now.name) }   // 처음에는 아무것도 골라 두지 않음
    fun close() { Roles.asked(); AppPrefs.firstRun = false; Ui.start() }
    fun go(n: Int) { err = null; if (n in STEPS.indices) step = n }
    // 쓰는 기능의 단계만
    val steps = RoleCore.steps(Roles.now)
    fun fwd(from: Int = step) = go(RoleCore.steps(Roles.now).firstOrNull { it > from } ?: DONE)
    fun back() = go(RoleCore.steps(Roles.now).lastOrNull { it < step } ?: ROLE)
    BackHandler { if (step > 0) back() else close() }

    fun next() {
        err = null
        val c = ServerPrefs.ui
        when (step) {
            ROLE -> {
                val r = sel?.let { Role.valueOf(it) }
                if (r == null) { err = t("하나를 고르거나 '건너뛰기' 를 누르세요.", "Choose one or tap Skip."); return }
                val first = Roles.asking; val was = Roles.now
                Roles.request(ctx, r) { Roles.asked(); if (first || r != was) { done.removeAll { it in roleNames() }; done.add(roleName(r)) }; fwd(ROLE) }
                return
            }
            LOOK -> {
                if (d.theme != AppPrefs.theme) { AppPrefs.saveTheme(d.theme); done.add(t("테마", "Theme")) }
                if (d.lang != AppPrefs.lang) { AppPrefs.saveLang(d.lang); done.add(t("언어", "Language")) }
            }
            ACCOUNT -> {
                val u = d.user.trim()
                err = when {
                    u.isEmpty() || u.length > 64 || u.any { it == ':' || it.isWhitespace() } -> t("사용자 이름은 1~64자, 공백 · ':' 없이", "User name: 1–64 characters, no spaces or ':'")
                    d.pw.isNotEmpty() && d.pw.length < 8 -> t("비밀번호는 8자 이상", "Password must be at least 8 characters")
                    d.pw != d.pw2 -> t("두 비밀번호가 다릅니다", "Passwords don't match")
                    u != c.user && d.pw.isEmpty() && c.hasPassword -> t("사용자 이름을 바꾸려면 비밀번호도 새로 적으세요", "Enter a new password to change the user name")
                    else -> null
                }
                if (err != null) return
                fun rest() {
                    val n = ServerPrefs.ui
                    if (d.root != n.root || d.readOnly != n.readOnly || d.guest != n.guest) {
                        ServerPrefs.update(ctx) { it.copy(root = d.root, readOnly = d.readOnly, guest = d.guest, lanOnly = if (d.guest) true else it.lanOnly) }
                        done.add(t("공유 폴더 · 권한", "Shared folder & access"))
                    }
                    d.reset(NET)   // 손님 접속이 '같은 네트워크에서만' 을 켰을 수 있음
                    fwd(ACCOUNT)
                }
                if (d.pw.isEmpty()) { rest(); return }
                busy = true
                val w = d.pw
                Thread {
                    val h = Auth.hash(w); val ha1 = Auth.ha1(u, w)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        ServerPrefs.update(ctx) { it.copy(user = u, pwHash = h, ha1 = ha1) }
                        d.pw = ""; d.pw2 = ""; busy = false
                        done.add(t("계정 · 비밀번호", "Account & password"))
                        rest()
                    }
                }.start()
                return
            }
            NET -> {
                val dp = d.davPort.toIntOrNull() ?: 0; val fp = d.ftpPort.toIntOrNull() ?: 0
                fun ok(x: Int) = x in 1024..65535
                err = when {
                    !ok(dp) || !ok(fp) -> t("포트는 1024 ~ 65535 (Android 앱은 1024 아래를 열 수 없음)", "Ports must be 1024–65535 (apps can't open ports below 1024)")
                    dp == fp -> t("웹과 FTP 포트가 같습니다", "Web and FTP ports are the same")
                    dp in c.pasvFrom..c.pasvTo || fp in c.pasvFrom..c.pasvTo -> t("수동 포트 범위(${c.pasvFrom}~${c.pasvTo})와 겹칩니다", "Overlaps the passive range (${c.pasvFrom}–${c.pasvTo})")
                    else -> null
                }
                if (err != null) return
                val n = c.copy(dav = d.dav, ftp = d.ftp, davPort = dp, ftpPort = fp, discovery = d.discovery, lanOnly = d.lanOnly, upnp = d.upnp, bootStart = d.boot,
                    guest = if (d.upnp) false else c.guest)
                if (n != c) { ServerPrefs.update(ctx) { n }; done.add(t("서버 · 네트워크", "Servers & network")) }
            }
            FILES -> {
                if (d.tree != Store.downloadTree) { Store.saveDownloadTree(d.tree); done.add(t("받을 곳", "Download folder")) }
                if (d.parallel != Store.parallel) { Store.saveParallel(d.parallel); done.add(t("동시 전송", "Simultaneous transfers")) }
                if (d.clash != Store.clash) { Store.saveClash(d.clash); done.add(t("같은 이름일 때", "When the name exists")) }
            }
            DONE -> { close(); return }
        }
        fwd()
    }
    fun skip() { if (step in LOOK..FILES) d.reset(step); if (step == ROLE) { Roles.asked(); sel = Roles.now.name }; fwd() }

    Roles.Dialogs()
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        // ── 머리: n / N 단계 · 제목 · 진행 ──
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text((steps.indexOf(step) + 1).let { n -> t("$n / ${steps.size} 단계", "Step $n of ${steps.size}") }, fontSize = 13.sp, color = p.sub, modifier = Modifier.weight(1f))
                IconButton(onClick = { close() }) { Icon(Icons.Outlined.Close, t("닫기", "Close"), tint = p.sub) }
            }
            Text(STEPS[step], fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.text)
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(progress = { (steps.indexOf(step) + 1f) / steps.size }, Modifier.fillMaxWidth().padding(end = 12.dp))
        }
        key(step) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                ROLE -> StepRole(sel) { sel = it; err = null }
                LOOK -> StepLook(d)
                ACCOUNT -> StepAccount(d)
                NET -> StepNet(d)
                FILES -> StepFiles(d)
                FIND -> StepFind(done)
                LABS -> StepLabs()
                else -> StepDone(done)
            }
            err?.let { Sub(it, p.bad) }
        } }
        // ── 바닥: 건너뛰기 · 이전 · 다음 ──
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (step < STEPS.size - 1) TextButton(onClick = { skip() }, enabled = !busy) { Text(t("건너뛰기", "Skip")) }
            Spacer(Modifier.weight(1f))
            if (step > 0) OutlinedButton(onClick = { back() }, enabled = !busy, shape = Btn) { Text(t("이전", "Back")) }
            Button(onClick = { next() }, enabled = !busy, shape = Btn) {
                Text(when { busy -> t("저장 중…", "Saving…"); step == STEPS.size - 1 -> t("시작하기", "Get started"); else -> t("다음", "Next") })
            }
        }
    }
}

private fun roleName(r: Role) = when (r) { Role.CLIENT -> t("클라이언트로 쓰기", "Use as client"); Role.SERVER -> t("서버로 쓰기", "Use as server"); Role.BOTH -> t("둘 다 쓰기", "Use both") }
private fun roleNames() = Role.entries.map(::roleName)

@Composable
private fun StepRole(sel: String?, pick: (String) -> Unit) {
    val p = LocalPal.current
    Sub(t("고른 쪽의 화면과 설정만 보입니다. 나중에 설정 맨 위에서 바꿀 수 있습니다.", "Only the screens and settings for your choice are shown. You can change it later at the top of Settings."))
    listOf(
        Triple(Role.CLIENT, Icons.Outlined.SwapVert, t("PC · NAS · 다른 서버에 접속해 파일을 주고받습니다.", "Connect to PCs, NAS and other servers to exchange files.")),
        Triple(Role.SERVER, Icons.Outlined.Dns, t("다른 기기가 이 휴대폰의 폴더에 접속해 파일을 가져가고 올립니다.", "Other devices connect to this phone's folder to download and upload files.")),
        Triple(Role.BOTH, Icons.Outlined.DoneAll, t("이 휴대폰의 폴더도 내주고, 다른 서버에도 접속합니다.", "Share this phone's folder and connect to other servers too.")),
    ).forEach { (r, icon, what) ->
        val on = sel == r.name
        Surface(shape = CardShape, color = p.surface, border = BorderStroke(if (on) 2.dp else 1.dp, if (on) p.accent else p.border),
            modifier = Modifier.fillMaxWidth().selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { pick(r.name) }) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(icon, if (on) p.accent else p.sub)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { Title(roleName(r)); Sub(what) }
                RadioButton(on, null)
            }
        }
    }
    Sub(t("건너뛰면 둘 다 쓰고, 서버는 켜지 않습니다.", "Skipping uses both, without turning the server on."))
}

@Composable
private fun StepLook(d: Draft) {
    Sub(t("꼭 필요한 것만 몇 단계로 정합니다 — 어느 단계든 건너뛸 수 있고, 나중에 설정에서 언제든 바꿀 수 있습니다.",
        "Let's set the essentials in a few steps — skip any step, and change anything later in Settings."))
    Card {
        Title(t("테마", "Theme"))
        Chips(themeOptions(), d.theme) { d.theme = it }
        Title(t("언어", "Language"))
        Chips(langOptions(), d.lang) { d.lang = it }
        Sub(t("'다음' 을 누르면 적용됩니다.", "Applied when you tap Next."))
    }
}

@Composable
private fun StepAccount(d: Draft) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val st = ServerPrefs.storageTick
    val all = Storage.hasAll(ctx)
    val app = Storage.appDir(ctx)
    val allFiles = rememberAllFiles()
    val internal = Storage.internal().path
    val cur = if (d.root.isEmpty()) (if (all) internal else app.path) else d.root
    if (Roles.client) Sub(t("이 휴대폰을 서버로 쓸 때만 필요합니다. 파일 전송만 쓰려면 건너뛰세요.", "Only needed to use this phone as a server. Skip it if you just want to transfer files."))
    Card {
        Title(t("공유 폴더", "Shared folder"))
        Chips(buildList {
            add(internal to t("내장 저장소 전체", "All internal storage"))
            add(app.path to t("앱 폴더만", "App folder only"))
            if (cur != internal && cur != app.path) add(cur to Storage.label(ctx, java.io.File(cur)))
        }, cur) { d.root = it }
        Sub(Storage.label(ctx, java.io.File(cur)) + " · " + cur)
        if (!all) {
            Sub(t("내장 저장소(사진 · Download 등)를 내주려면 Android 의 '모든 파일 접근' 이 필요합니다. 허용하지 않으면 앱 폴더만 공유합니다. 다른 폴더는 나중에 '서버 › 공유 폴더' 에서 고릅니다.",
                "Sharing internal storage (photos, Download …) needs Android's 'All files access'. Without it only the app folder is shared. Pick other folders later under Server › Shared folder."), if (cur == internal) p.warn else null)
            OutlinedButton(onClick = allFiles, shape = Btn) { Text(t("'모든 파일 접근' 허용…", "Allow 'All files access'…")) }
        }
    }
    Card {
        val c = ServerPrefs.ui
        Title(t("계정", "Account"))
        Sub(if (c.hasPassword) t("비밀번호가 정해져 있습니다 — 바꿀 때만 새로 적으세요", "A password is set — fill in only to change it")
            else t("다른 기기가 접속할 때 쓸 이름 · 비밀번호 (8자 이상). 비워 두면 나중에 설정에서 정합니다.", "Name and password other devices sign in with (8+ characters). Leave empty to set it later in Settings."),
            if (c.hasPassword) p.good else p.warn)
        OutlinedTextField(d.user, { d.user = it.trim() }, label = { Text(t("사용자 이름", "User name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(d.pw, { d.pw = it }, label = { Text(t("새 비밀번호 (8자 이상)", "New password (8+ characters)")) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(d.pw2, { d.pw2 = it }, label = { Text(t("비밀번호 확인", "Confirm password")) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        HorizontalDivider(color = p.border)
        Toggle(t("읽기 전용", "Read-only"), t("켜면 다른 기기는 보고 받기만 (올리기 · 지우기 · 바꾸기 불가)", "Other devices can only browse and download"), d.readOnly) { d.readOnly = it }
        Toggle(t("비밀번호 없이 (같은 네트워크에서만)", "Without password (local network only)"),
            t("손님은 읽기 전용. 켜면 '같은 네트워크에서만' 도 켜집니다", "Guests are read-only. Also turns on 'Local network only'"), d.guest) { d.guest = it }
    }
}

@Composable
private fun StepNet(d: Draft) {
    val p = LocalPal.current
    var warnLan by remember { mutableStateOf(false) }
    if (warnLan) AlertDialog(
        onDismissRequest = { warnLan = false },
        title = { Text(t("모든 네트워크에서 접속 허용?", "Allow connections from any network?")) },
        text = { Text(t("공유기 포트 포워딩 · 공용 Wi-Fi 등을 통해 인터넷의 누구나 이 휴대폰에 접속을 시도할 수 있습니다. 이 서버는 암호화(HTTPS · FTPS)를 쓰지 않아 비밀번호와 파일이 그대로 전달됩니다. 꼭 필요할 때만 켜세요.",
            "Anyone on the internet could try to connect through port forwarding or public Wi-Fi. This server doesn't use encryption (HTTPS/FTPS), so passwords and files travel in plain text. Only turn this on if you really need it.")) },
        confirmButton = { TextButton(onClick = { warnLan = false; d.lanOnly = false }) { Text(t("허용", "Allow"), color = p.bad) } },
        dismissButton = { TextButton(onClick = { warnLan = false }) { Text(t("취소", "Cancel")) } },
    )
    Card {
        Title(t("서버", "Servers"))
        Toggle(t("웹 · WebDAV (HTTP)", "Web · WebDAV (HTTP)"), t("브라우저 · Windows 탐색기 · rclone · 파일 앱", "Browsers, Windows Explorer, rclone, file apps"), d.dav) { d.dav = it; if (!it) d.upnp = false }
        Toggle("FTP", t("FileZilla 등 (수동 모드, 암호화 없음)", "FileZilla etc. (passive mode, no TLS)"), d.ftp) { d.ftp = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(d.davPort, { d.davPort = it.filter(Char::isDigit).take(5) }, label = { Text(t("웹 · WebDAV 포트", "Web/WebDAV port")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            OutlinedTextField(d.ftpPort, { d.ftpPort = it.filter(Char::isDigit).take(5) }, label = { Text(t("FTP 포트", "FTP port")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
        }
        Toggle(DISCOVER_TITLE, DISCOVER_SUB, d.discovery) { d.discovery = it }
    }
    Card {
        Title(t("네트워크", "Network"))
        val guest = ServerPrefs.ui.guest
        Toggle(t("같은 네트워크(LAN · VPN)에서만", "Local network (LAN · VPN) only"),
            t("집 · 회사 공유기, 핫스팟, Tailscale 같은 VPN 주소만 받습니다", "Accepts only private addresses: home/office routers, hotspot, VPNs like Tailscale"), d.lanOnly) { v ->
            if (v) { d.lanOnly = true; d.upnp = false } else if (!guest) warnLan = true
        }
        if (guest) Sub(t("손님 접속을 켜 두면 같은 네트워크에서만 받습니다", "With guest access on, only the local network is allowed"))
        HorizontalDivider(color = p.border)
        UpnpToggle(d.upnp, davOn = d.dav) { v -> d.upnp = v; if (v) d.lanOnly = false }
    }
    Card {
        Toggle(t("부팅하면 자동 시작", "Start when the phone boots"), t("휴대폰을 켜면 서버도 켭니다 (비밀번호가 있어야 함)", "Starts the server after the phone restarts (needs a password)"), d.boot) { d.boot = it }
        Sub(t("일부 휴대폰은 배터리 절약 때문에 서버를 멈춥니다. 그럴 때는 실험실의 '배터리 최적화 예외' 를 켜 보세요.",
            "Some phones pause servers to save battery. If that happens, try 'Battery optimization exemption' in Labs."))
    }
}

@Composable
private fun StepFiles(d: Draft) {
    val ctx = LocalContext.current
    val p = LocalPal.current
    val pick = rememberTreePicker { d.tree = it }
    var notifTick by remember { mutableIntStateOf(0) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifTick++ }
    Card {
        Title(t("받을 곳", "Download folder"))
        Sub(Locals.labelOf(d.tree))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ pick() }, shape = Btn) { Text(t("폴더 고르기", "Choose folder")) }
            if (d.tree.isNotEmpty()) TextButton({ d.tree = "" }) { Text(t("기본으로", "Use default")) }
        }
    }
    Card {
        Title(t("동시 전송", "Simultaneous transfers"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { (1..4).forEach { n -> FilterChip(d.parallel == n, { d.parallel = n }, label = { Text("$n") }) } }
        Title(t("같은 이름이 있을 때 (기본)", "When the name exists (default)"))
        Chips(Clash.entries.map { it.name to it.label }, d.clash) { d.clash = it }
    }
    if (Build.VERSION.SDK_INT >= 33) Card {
        val granted = remember(notifTick) { ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED }
        Title(t("알림", "Notifications"))
        Sub(t("앱을 닫아도 전송 진행 상황과 서버 주소를 알림으로 보여 줍니다.", "Shows transfer progress and the server address in notifications while the app is in the background."))
        if (granted) Sub(t("허용됨", "Allowed"), p.good)
        else OutlinedButton({ Store.put("askedNotif", "1"); notif.launch(Manifest.permission.POST_NOTIFICATIONS) }, shape = Btn) { Text(t("알림 허용…", "Allow notifications…")) }
    }
}

@Composable
private fun StepFind(done: MutableList<String>) {
    val p = LocalPal.current
    var found by remember { mutableStateOf<List<Discover.Found>?>(null) }
    var round by remember { mutableIntStateOf(0) }
    val saved = remember { mutableStateListOf<String>() }
    LaunchedEffect(round) {
        if (round == 0) return@LaunchedEffect
        found = null
        found = withContext(Dispatchers.IO) { try { Discover.run() } catch (_: Exception) { emptyList() } }
    }
    Card {
        Title(t("같은 네트워크에서 찾기", "Find on the same network"))
        Sub(t("같은 Wi-Fi 에서 켜져 있는 SyncPier · ServerNow (PC · Android) 를 찾아 사이트로 저장합니다 (선택).", "Finds SyncPier · ServerNow (PC · Android) running on the same Wi-Fi and saves it as a site (optional)."))
        Button({ round++ }, enabled = round == 0 || found != null, shape = Btn) { Text(if (round == 0) t("찾기", "Search") else t("다시 찾기", "Search again")) }
        val f = found
        when {
            round == 0 -> {}
            f == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text(t("찾는 중… (UDP 7981)", "Searching… (UDP 7981)"), color = p.sub)
            }
            f.isEmpty() -> Sub(t("찾지 못했습니다. 같은 Wi-Fi 인지, 그 기기의 SyncPier · ServerNow 서버가 켜져 있는지 확인하세요.",
                "Nothing found. Check that you are on the same Wi-Fi and that SyncPier · ServerNow on the other device is running."))
            else -> f.forEach { s ->
                Surface(shape = CardShape, color = p.surface, border = BorderStroke(1.dp, p.border)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            IconTile(if (s.isAndroid) Icons.Outlined.PhoneAndroid else Icons.Outlined.Computer, p.accent, 36)
                            Column(Modifier.weight(1f)) {
                                Text(s.name, fontWeight = FontWeight.Bold, color = p.text)
                                Text(s.address + (if (s.version.isNotEmpty()) " · v" + s.version else ""), fontSize = 12.sp, color = p.sub)
                            }
                        }
                        val o = s.options().firstOrNull()
                        val key = s.address
                        when {
                            o == null -> Sub(t("열린 서비스가 없습니다.", "No services running."), p.warn)
                            key in saved -> Sub(t("사이트로 저장했습니다 — '파일 전송' 에서 연필을 눌러 사용자 이름 · 비밀번호를 넣고 연결하세요.", "Saved as a site — tap the pencil under Transfer to add the user name and password, then connect."), p.good)
                            else -> OutlinedButton({
                                Store.saveSite(fromFound(s, o.first, o.second)); saved.add(key)
                                done.add(t("사이트 ", "Site ") + s.name)
                            }, shape = Btn) { Text(t("사이트로 저장", "Save as site") + " (" + Site.short(o.first) + ")") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepLabs() {
    Sub(t("실험실에는 아직 다듬는 중인 기능이 있습니다. 모두 꺼져 있으며, 시스템 설정을 바꾸는 것(⚠)은 켤 때 무엇을 바꾸는지 보여 주고 확인을 받습니다. 여기서 켠 것은 바로 적용됩니다.",
        "Labs holds features that are still being polished. All are off; the ones that change system settings (⚠) show what they change and ask first. Anything you turn on here applies right away."))
    LabsCard()
}

@Composable
private fun StepDone(done: List<String>) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val c = ServerPrefs.ui
    Card {
        Title(t("준비됐습니다", "You're all set"))
        if (done.isNotEmpty()) Sub(t("바꾼 것: ", "Changed: ") + done.distinct().joinToString(", "), p.good)
        else Sub(t("바꾼 것이 없습니다 — 지금 설정 그대로 씁니다.", "Nothing changed — your current settings stay as they are."))
        if (Roles.server) Sub(t("공유 폴더: ", "Shared folder: ") + Storage.label(ctx, Storage.effectiveRoot(ctx)) + (if (c.readOnly) t(" · 읽기 전용", " · read-only") else ""))
        if (Roles.server) Sub(t("계정: ", "Account: ") + (if (c.hasPassword) c.user else t("아직 비밀번호 없음 — 서버를 켜기 전에 설정에서 정하세요", "no password yet — set one in Settings before starting")),
            if (c.hasPassword || c.guest) null else p.warn)
        if (Roles.server) Sub(t("서버: ", "Servers: ") + listOfNotNull(if (c.dav) t("웹 · WebDAV :", "Web/WebDAV :") + c.davPort else null, if (c.ftp) "FTP :" + c.ftpPort else null).ifEmpty { listOf(t("모두 꺼짐", "all off")) }.joinToString(" · "))
        if (Roles.server) Sub(t("네트워크: ", "Network: ") + (if (c.lanOnly) t("같은 네트워크에서만", "local network only") else t("모든 네트워크", "any network")) + (if (c.upnp) " · UPnP" else "") +
            (if (c.bootStart) t(" · 부팅 때 자동 시작", " · starts on boot") else ""))
        if (Roles.client) Sub(t("받을 곳: ", "Download folder: ") + Locals.label(ctx) + t(" · 저장한 사이트 ${Store.sites.size}개", " · ${Store.sites.size} saved sites"))
        if (Roles.now == Role.SERVER) Sub(t("'서버' 탭에서 서버를 켜고 끕니다. 설정에서 언제든 바꿀 수 있고, 설정 › 일반 › '처음 설정 다시' 로 이 화면을 다시 열 수 있습니다.",
            "Turn the server on or off on the Server tab. Change anything in Settings any time; Settings › General › 'Run first-time setup again' reopens this."))
        else if (Roles.now == Role.CLIENT) Sub(t("'파일' 탭에서 사이트를 추가해 연결합니다. 설정에서 언제든 바꿀 수 있고, 설정 › 일반 › '처음 설정 다시' 로 이 화면을 다시 열 수 있습니다.",
            "Add a site on the Files tab and connect. Change anything in Settings any time; Settings › General › 'Run first-time setup again' reopens this."))
        else Sub(t("'홈' 에서 서버를 켜고 끄거나, 저장한 곳에 바로 연결합니다. 설정에서 언제든 바꿀 수 있고, 설정 › 일반 › '처음 설정 다시' 로 이 화면을 다시 열 수 있습니다.",
            "Turn the server on or off and connect to saved sites from Home. Change anything in Settings any time; Settings › General › 'Run first-time setup again' reopens this."))
    }
}
