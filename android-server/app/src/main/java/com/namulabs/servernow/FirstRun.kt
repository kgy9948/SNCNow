// 첫 실행 설정 (6단계): 모양 → 시작 → 폴더 · 계정 → 서버 · 네트워크 → 실험실 → 끝
//   처음 켤 때(firstRunDone 이 없을 때) 한 번 보이고, 보이는 순간 '본 것' 으로 저장 (중간에 닫아도). 설정 › '처음 설정 다시' 로 다시 엶.
//   단계마다 고친 값은 이 화면에만 들고 있다가 '다음' 을 누를 때 저장 · '건너뛰기' 는 그 단계를 바꾸지 않고 넘어감
//   → 아무것도 고르지 않으면 앱 동작이 바뀌지 않음.
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.namulabs.servernow

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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

/** 단계마다 고치는 값 (처음 값 = 지금 설정) */
private class Draft {
    var theme by mutableStateOf(""); var lang by mutableStateOf("")
    var boot by mutableStateOf(false)
    var root by mutableStateOf(""); var user by mutableStateOf(""); var pw by mutableStateOf(""); var pw2 by mutableStateOf("")
    var readOnly by mutableStateOf(false); var guest by mutableStateOf(false)
    var dav by mutableStateOf(true); var ftp by mutableStateOf(true); var davPort by mutableStateOf(""); var ftpPort by mutableStateOf("")
    var discovery by mutableStateOf(true); var lanOnly by mutableStateOf(true); var upnp by mutableStateOf(false)

    fun reset(step: Int) {
        val c = Prefs.ui
        when (step) {
            0 -> { theme = c.theme; lang = Prefs.lang }
            1 -> boot = c.bootStart
            2 -> { root = c.root; user = c.user; pw = ""; pw2 = ""; readOnly = c.readOnly; guest = c.guest }
            3 -> { dav = c.dav; ftp = c.ftp; davPort = c.davPort.toString(); ftpPort = c.ftpPort.toString(); discovery = c.discovery; lanOnly = c.lanOnly; upnp = c.upnp }
        }
    }
    init { (0..3).forEach(::reset) }
}

private val STEPS get() = listOf(t("모양", "Appearance"), t("시작", "Startup"), t("폴더 · 계정", "Folder & account"), t("서버 · 네트워크", "Servers & network"), t("실험실", "Labs"), t("끝", "All set"))

@Composable
fun FirstRunWizard() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    val d = remember { Draft() }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val done = remember { mutableStateListOf<String>() }   // 끝 단계 요약
    LaunchedEffect(Unit) { Prefs.markFirstRunSeen() }
    fun close() { Prefs.firstRun = false }
    fun go(n: Int) { err = null; if (n in STEPS.indices) step = n }
    BackHandler { if (step > 0) go(step - 1) else close() }

    fun next() {
        err = null
        val c = Prefs.ui
        when (step) {
            0 -> {
                if (d.theme != c.theme) { Prefs.update(ctx) { it.copy(theme = d.theme) }; done.add(t("테마", "Theme")) }
                if (d.lang != Prefs.lang) { Prefs.saveLang(d.lang); done.add(t("언어", "Language")) }
            }
            1 -> if (d.boot != c.bootStart) { Prefs.update(ctx) { it.copy(bootStart = d.boot) }; done.add(t("부팅 자동 시작", "Start on boot")) }
            2 -> {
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
                    val n = Prefs.ui
                    if (d.root != n.root || d.readOnly != n.readOnly || d.guest != n.guest) {
                        Prefs.update(ctx) { it.copy(root = d.root, readOnly = d.readOnly, guest = d.guest, lanOnly = if (d.guest) true else it.lanOnly) }
                        done.add(t("공유 폴더 · 권한", "Shared folder & access"))
                    }
                    d.reset(3)   // 손님 접속이 '같은 네트워크에서만' 을 켰을 수 있음
                    go(3)
                }
                if (d.pw.isEmpty()) { rest(); return }
                busy = true
                val w = d.pw
                Thread {
                    val h = Auth.hash(w); val ha1 = Auth.ha1(u, w)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Prefs.update(ctx) { it.copy(user = u, pwHash = h, ha1 = ha1) }
                        d.pw = ""; d.pw2 = ""; busy = false
                        done.add(t("계정 · 비밀번호", "Account & password"))
                        rest()
                    }
                }.start()
                return
            }
            3 -> {
                val dp = d.davPort.toIntOrNull() ?: 0; val fp = d.ftpPort.toIntOrNull() ?: 0
                fun ok(x: Int) = x in 1024..65535
                err = when {
                    !ok(dp) || !ok(fp) -> t("포트는 1024 ~ 65535 (Android 앱은 1024 아래를 열 수 없음)", "Ports must be 1024–65535 (apps can't open ports below 1024)")
                    dp == fp -> t("웹과 FTP 포트가 같습니다", "Web and FTP ports are the same")
                    dp in c.pasvFrom..c.pasvTo || fp in c.pasvFrom..c.pasvTo -> t("수동 포트 범위(${c.pasvFrom}~${c.pasvTo})와 겹칩니다", "Overlaps the passive range (${c.pasvFrom}–${c.pasvTo})")
                    else -> null
                }
                if (err != null) return
                val n = c.copy(dav = d.dav, ftp = d.ftp, davPort = dp, ftpPort = fp, discovery = d.discovery, lanOnly = d.lanOnly, upnp = d.upnp,
                    guest = if (d.upnp) false else c.guest)
                if (n != c) { Prefs.update(ctx) { n }; done.add(t("서버 · 네트워크", "Servers & network")) }
            }
            STEPS.size - 1 -> { close(); return }
        }
        go(step + 1)
    }
    fun skip() { if (step in 0..3) d.reset(step); go(step + 1) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        // ── 머리: n / N 단계 · 제목 · 진행 ──
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("${step + 1} / ${STEPS.size} 단계", "Step ${step + 1} of ${STEPS.size}"), fontSize = 13.sp, color = p.sub, modifier = Modifier.weight(1f))
                IconButton(onClick = { close() }) { Icon(Icons.Rounded.Close, t("닫기", "Close"), tint = p.sub) }
            }
            Text(STEPS[step], fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.text)
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(progress = { (step + 1f) / STEPS.size }, Modifier.fillMaxWidth().padding(end = 12.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                0 -> StepLook(d)
                1 -> StepStart(d)
                2 -> StepAccount(d)
                3 -> StepNet(d)
                4 -> StepLabs()
                else -> StepDone(done)
            }
            err?.let { Sub(it, p.bad) }
        }
        // ── 바닥: 건너뛰기 · 이전 · 다음 ──
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (step < STEPS.size - 1) TextButton(onClick = { skip() }, enabled = !busy) { Text(t("건너뛰기", "Skip")) }
            Spacer(Modifier.weight(1f))
            if (step > 0) OutlinedButton(onClick = { go(step - 1) }, enabled = !busy, shape = Btn) { Text(t("이전", "Back")) }
            Button(onClick = { next() }, enabled = !busy, shape = Btn) {
                Text(when { busy -> t("저장 중…", "Saving…"); step == STEPS.size - 1 -> t("시작하기", "Get started"); else -> t("다음", "Next") })
            }
        }
    }
}

@Composable
private fun Chips(options: List<Pair<String, String>>, sel: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { (k, l) -> FilterChip(sel == k, { onPick(k) }, label = { Text(l) }) } }
}

@Composable
private fun StepLook(d: Draft) {
    Sub(t("ServerNow 는 이 폰의 폴더를 같은 네트워크의 PC · 기기에 웹 · WebDAV · FTP 로 내줍니다. 꼭 필요한 것만 몇 단계로 정합니다 — 어느 단계든 건너뛸 수 있고, 나중에 설정에서 언제든 바꿀 수 있습니다.",
        "ServerNow shares a folder of this phone with PCs and devices on your network over Web, WebDAV and FTP. Let's set the essentials in a few steps — skip any step, and change anything later in Settings."))
    Card {
        Title(t("테마", "Theme"))
        Chips(listOf("system" to t("자동", "Auto"), "light" to t("심플 라이트", "Simple light"), "dark" to t("심플 다크", "Simple dark")), d.theme) { d.theme = it }
        Title(t("언어", "Language"))
        Chips(listOf("auto" to t("자동 (폰 언어)", "Auto (phone language)"), "ko" to "한국어", "en" to "English"), d.lang) { d.lang = it }
        Sub(t("'다음' 을 누르면 적용됩니다.", "Applied when you tap Next."))
    }
}

@Composable
private fun StepStart(d: Draft) {
    Card {
        Toggle(t("부팅하면 자동 시작", "Start when the phone boots"), t("휴대폰을 켜면 서버도 켭니다 (비밀번호가 있어야 함)", "Starts the server after the phone restarts (needs a password)"), d.boot) { d.boot = it }
        Sub(t("일부 폰은 배터리 절약 때문에 서버를 멈춥니다. 그럴 때는 5단계 실험실의 '배터리 최적화 예외' 를 켜 보세요.",
            "Some phones pause servers to save battery. If that happens, try 'Battery optimization exemption' in step 5 (Labs)."))
    }
}

@Composable
private fun StepAccount(d: Draft) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val st = Prefs.storageTick
    val all = Storage.hasAll(ctx)
    val app = Storage.appDir(ctx)
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { Prefs.storageTick++ }
    val internal = Storage.internal().path
    val cur = if (d.root.isEmpty()) (if (all) internal else app.path) else d.root
    Card {
        Title(t("공유 폴더", "Shared folder"))
        Chips(buildList {
            add(internal to t("내장 저장소 전체", "All internal storage"))
            add(app.path to t("앱 폴더만", "App folder only"))
            if (cur != internal && cur != app.path) add(cur to Storage.label(ctx, java.io.File(cur)))
        }, cur) { d.root = it }
        Sub(Storage.label(ctx, java.io.File(cur)) + " · " + cur)
        if (!all) {
            Sub(t("내장 저장소(사진 · Download 등)를 내주려면 Android 의 '모든 파일 접근' 이 필요합니다. 허용하지 않으면 앱 폴더만 공유합니다. 다른 폴더는 '공유 폴더' 탭에서 고릅니다.",
                "Sharing internal storage (photos, Download …) needs Android's 'All files access'. Without it only the app folder is shared. Pick other folders in the Folder tab."), if (cur == internal) p.warn else null)
            OutlinedButton(onClick = {
                if (Build.VERSION.SDK_INT >= 30) {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))) }
                        .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
                } else legacy.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
            }, shape = Btn) { Text(t("'모든 파일 접근' 허용…", "Allow 'All files access'…")) }
        }
    }
    Card {
        val c = Prefs.ui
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
        text = { Text(t("공유기 포트 포워딩 · 공용 Wi-Fi 등을 통해 인터넷의 누구나 이 폰에 접속을 시도할 수 있습니다. 이 서버는 암호화(HTTPS · FTPS)를 쓰지 않아 비밀번호와 파일이 그대로 전달됩니다. 꼭 필요할 때만 켜세요.",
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
        Toggle(t("ClientNow 가 이 폰을 찾을 수 있게", "Let ClientNow discover this phone"), t("UDP 7981 '네트워크에서 찾기'에 응답", "Answers 'Find on network' on UDP 7981"), d.discovery) { d.discovery = it }
    }
    Card {
        Title(t("네트워크", "Network"))
        val guest = Prefs.ui.guest
        Toggle(t("같은 네트워크(LAN · VPN)에서만", "Local network (LAN · VPN) only"),
            t("집 · 회사 공유기, 핫스팟, Tailscale 같은 VPN 주소만 받습니다", "Accepts only private addresses: home/office routers, hotspot, VPNs like Tailscale"), d.lanOnly) { v ->
            if (v) { d.lanOnly = true; d.upnp = false } else if (!guest) warnLan = true
        }
        if (guest) Sub(t("손님 접속을 켜 두면 같은 네트워크에서만 받습니다", "With guest access on, only the local network is allowed"))
        HorizontalDivider(color = p.border)
        UpnpToggle(d.upnp, davOn = d.dav) { v -> d.upnp = v; if (v) d.lanOnly = false }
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
    val c = Prefs.ui
    Card {
        Title(t("준비됐습니다", "You're all set"))
        if (done.isNotEmpty()) Sub(t("바꾼 것: ", "Changed: ") + done.distinct().joinToString(", "), p.good)
        Sub(t("공유 폴더: ", "Shared folder: ") + Storage.label(ctx, Storage.effectiveRoot(ctx)) + (if (c.readOnly) t(" · 읽기 전용", " · read-only") else ""))
        Sub(t("계정: ", "Account: ") + (if (c.hasPassword) c.user else t("아직 비밀번호 없음 — 서버를 켜기 전에 설정에서 정하세요", "no password yet — set one in Settings before starting")),
            if (c.hasPassword || c.guest) null else p.warn)
        Sub(t("서버: ", "Servers: ") + listOfNotNull(if (c.dav) t("웹 · WebDAV :", "Web/WebDAV :") + c.davPort else null, if (c.ftp) "FTP :" + c.ftpPort else null).ifEmpty { listOf(t("모두 꺼짐", "all off")) }.joinToString(" · "))
        Sub(t("네트워크: ", "Network: ") + (if (c.lanOnly) t("같은 네트워크에서만", "local network only") else t("모든 네트워크", "any network")) + (if (c.upnp) " · UPnP" else "") +
            (if (c.bootStart) t(" · 부팅 때 자동 시작", " · starts on boot") else ""))
        Sub(t("'서버' 탭의 큰 단추로 켜고 끕니다. 설정에서 언제든 바꿀 수 있고, 설정 › 화면 › '처음 설정 다시' 로 이 화면을 다시 열 수 있습니다.",
            "Use the big button on the Server tab to start and stop. Change anything in Settings any time; Settings › Appearance › 'Run first-time setup again' reopens this."))
    }
}

/** UPnP 켜기 · 끄기 + 상태 (설정 › 네트워크 · 첫 실행 4단계). 켤 때 경고 · 비밀번호가 없으면 거절 */
@Composable
internal fun UpnpToggle(value: Boolean, davOn: Boolean = Prefs.ui.dav, onChange: (Boolean) -> Unit) {
    val p = LocalPal.current
    var warn by remember { mutableStateOf(false) }
    var noPw by remember { mutableStateOf(false) }
    if (warn) AlertDialog(
        onDismissRequest = { warn = false },
        title = { Text(t("인터넷에서 이 폰에 접속할 수 있게 됩니다", "This phone becomes reachable from the internet")) },
        text = { Text(t(
            "UPnP 로 공유기에 웹 · WebDAV 포트(TCP)를 열어, 인터넷의 누구나 이 폰의 서버에 접속을 시도할 수 있게 됩니다.\n\n• 이 서버는 암호화(HTTPS)를 쓰지 않아 비밀번호와 파일이 그대로 전달됩니다 — 공용 망에서는 엿볼 수 있습니다.\n• 손님 접속(비밀번호 없이)과 '같은 네트워크에서만' 이 꺼집니다. 로그인을 계속 틀린 주소는 자동으로 막습니다.\n• FTP 는 열지 않습니다 (수동 포트 · 암호화 없음).\n• 서버를 끄거나 이 항목을 끄면 공유기 포트를 닫습니다. 끄지 않고 앱을 지우면 공유기가 1시간(임대 시간) 안에 스스로 닫습니다.\n• 통신사 공유기 뒤(CGNAT)이거나 UPnP 가 꺼진 공유기면 동작하지 않습니다.\n\n꼭 필요할 때만 켜고, 쓰지 않을 때는 끄세요.",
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
        else if (!Prefs.ui.hasPassword) noPw = true
        else warn = true
    }
    if (value) {
        Sub(t("⚠ 이 폰이 인터넷에 열립니다 (암호화 없음)", "⚠ This phone is open to the internet (unencrypted)"), p.bad)
        if (!davOn) Sub(t("웹 · WebDAV 가 꺼져 있어 열 포트가 없습니다", "Web/WebDAV is off, so there's no port to open"), p.warn)
    }
    Upnp.status?.let { Sub(it, if (Upnp.ok) p.good else p.warn) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { Upnp.probe() }, enabled = !Upnp.busy, shape = Btn) { Text(if (Upnp.busy) t("확인 중…", "Checking…") else t("공유기 확인", "Check router")) }
        Sub(t("포트를 열지 않고 UPnP 지원만 확인", "Checks UPnP support without opening anything"))
    }
}
