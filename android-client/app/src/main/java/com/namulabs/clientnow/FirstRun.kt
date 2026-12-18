// 첫 실행 설정 (6단계): 모양 → 시작 → 전송 → 네트워크 → 실험실 → 끝
//   처음 켤 때(firstRunDone 이 없을 때) 한 번 보이고, 보이는 순간 '본 것' 으로 저장 (중간에 닫아도). 설정 › '처음 설정 다시' 로 다시 엶.
//   단계마다 고친 값은 이 화면에만 들고 있다가 '다음' 을 누를 때 저장 · '건너뛰기' 는 그 단계를 바꾸지 않고 넘어감
//   → 아무것도 고르지 않으면 앱 동작이 바뀌지 않음.
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.namulabs.clientnow

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 단계마다 고치는 값 (처음 값 = 지금 설정) */
private class Draft {
    var theme by mutableStateOf(""); var lang by mutableStateOf("")
    var tree by mutableStateOf("")
    var parallel by mutableStateOf(2); var clash by mutableStateOf("ASK")

    fun reset(step: Int) {
        when (step) {
            0 -> { theme = Store.theme; lang = Store.lang }
            1 -> tree = Store.downloadTree
            2 -> { parallel = Store.parallel; clash = Store.clash }
        }
    }
    init { (0..2).forEach(::reset) }
}

private val STEPS get() = listOf(t("모양", "Appearance"), t("시작", "Startup"), t("전송", "Transfers"), t("네트워크", "Network"), t("실험실", "Labs"), t("끝", "All set"))

@Composable
fun FirstRunWizard() {
    val p = LocalPal.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    val d = remember { Draft() }
    val done = remember { mutableStateListOf<String>() }   // 끝 단계 요약
    LaunchedEffect(Unit) { Store.markFirstRunSeen() }
    fun close() { Store.firstRun = false }
    fun go(n: Int) { if (n in STEPS.indices) step = n }
    BackHandler { if (step > 0) go(step - 1) else close() }

    fun next() {
        when (step) {
            0 -> {
                if (d.theme != Store.theme) { Store.saveTheme(d.theme); done.add(t("테마", "Theme")) }
                if (d.lang != Store.lang) { Store.saveLang(d.lang); done.add(t("언어", "Language")) }
            }
            1 -> if (d.tree != Store.downloadTree) { Store.saveDownloadTree(d.tree); done.add(t("받을 곳", "Download folder")) }
            2 -> {
                if (d.parallel != Store.parallel) { Store.saveParallel(d.parallel); done.add(t("동시 전송", "Simultaneous transfers")) }
                if (d.clash != Store.clash) { Store.saveClash(d.clash); done.add(t("같은 이름일 때", "When the name exists")) }
            }
            STEPS.size - 1 -> { close(); return }
        }
        go(step + 1)
    }
    fun skip() { if (step in 0..2) d.reset(step); go(step + 1) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("${step + 1} / ${STEPS.size} 단계", "Step ${step + 1} of ${STEPS.size}"), fontSize = 13.sp, color = p.sub, modifier = Modifier.weight(1f))
                IconButton(onClick = { close() }) { Icon(Icons.Outlined.Close, t("닫기", "Close"), tint = p.sub) }
            }
            Text(STEPS[step], fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.text)
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(progress = { (step + 1f) / STEPS.size }, Modifier.fillMaxWidth().padding(end = 12.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                0 -> StepLook(d)
                1 -> StepStart(d)
                2 -> StepTransfer(d)
                3 -> StepNet(done)
                4 -> StepLabs()
                else -> StepDone(done)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (step < STEPS.size - 1) TextButton(onClick = { skip() }) { Text(t("건너뛰기", "Skip")) }
            Spacer(Modifier.weight(1f))
            if (step > 0) OutlinedButton(onClick = { go(step - 1) }, shape = Btn) { Text(t("이전", "Back")) }
            Button(onClick = { next() }, shape = Btn) { Text(if (step == STEPS.size - 1) t("시작하기", "Get started") else t("다음", "Next")) }
        }
    }
}

@Composable private fun Title(s: String) = Text(s, fontWeight = FontWeight.Bold, color = LocalPal.current.text)
@Composable private fun Sub(s: String, color: androidx.compose.ui.graphics.Color? = null) = Text(s, fontSize = 13.sp, color = color ?: LocalPal.current.sub)

@Composable
private fun Chips(options: List<Pair<String, String>>, sel: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { (k, l) -> FilterChip(sel == k, { onPick(k) }, label = { Text(l) }) } }
}

@Composable
private fun StepLook(d: Draft) {
    Sub(t("ClientNow 는 PC · NAS · 서버와 SFTP · FTP · WebDAV · SMB · ServerNow 연결로 파일을 주고받습니다. 꼭 필요한 것만 몇 단계로 정합니다 — 어느 단계든 건너뛸 수 있고, 나중에 설정에서 언제든 바꿀 수 있습니다.",
        "ClientNow transfers files with PCs, NAS boxes and servers over SFTP, FTP, WebDAV, SMB and the ServerNow link. Let's set the essentials in a few steps — skip any step, and change anything later in Settings."))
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
    val ctx = LocalContext.current
    val p = LocalPal.current
    val treePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) {}
            d.tree = uri.toString()
        }
    }
    var notifTick by remember { mutableIntStateOf(0) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifTick++ }
    Card {
        Title(t("받을 곳", "Download folder"))
        Sub(if (d.tree.isEmpty()) t("기본 (Download/ClientNow)", "Default (Download/ClientNow)") else (android.net.Uri.parse(d.tree).lastPathSegment ?: d.tree))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ treePick.launch(null) }, shape = Btn) { Text(t("폴더 고르기", "Choose folder")) }
            if (d.tree.isNotEmpty()) TextButton({ d.tree = "" }) { Text(t("기본으로", "Use default")) }
        }
    }
    if (Build.VERSION.SDK_INT >= 33) Card {
        @Suppress("UNUSED_VARIABLE") val tick = notifTick
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        Title(t("전송 알림", "Transfer notifications"))
        Sub(t("앱을 닫아도 전송이 이어지는 동안 진행 상황을 알림으로 보여 줍니다.", "Shows progress in a notification while transfers continue in the background."))
        if (granted) Sub(t("허용됨", "Allowed"), p.good)
        else OutlinedButton({ Store.put("askedNotif", "1"); notif.launch(Manifest.permission.POST_NOTIFICATIONS) }, shape = Btn) { Text(t("알림 허용…", "Allow notifications…")) }
    }
}

@Composable
private fun StepTransfer(d: Draft) {
    Card {
        Title(t("동시 전송", "Simultaneous transfers"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { (1..4).forEach { n -> FilterChip(d.parallel == n, { d.parallel = n }, label = { Text("$n") }) } }
        Title(t("같은 이름이 있을 때 (기본)", "When the name exists (default)"))
        Chips(Clash.entries.map { it.name to it.label }, d.clash) { d.clash = it }
    }
}

@Composable
private fun StepNet(done: MutableList<String>) {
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
        Title(t("네트워크에서 ServerNow 찾기", "Find ServerNow on the network"))
        Sub(t("같은 Wi-Fi 에서 켜져 있는 ServerNow (PC · Android) 를 찾아 사이트로 저장합니다 (선택).", "Finds ServerNow (PC · Android) running on the same Wi-Fi and saves it as a site (optional)."))
        Button({ round++ }, enabled = round == 0 || found != null, shape = Btn) { Text(if (round == 0) t("찾기", "Search") else t("다시 찾기", "Search again")) }
        val f = found
        when {
            round == 0 -> {}
            f == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text(t("찾는 중… (UDP 7981)", "Searching… (UDP 7981)"), color = p.sub)
            }
            f.isEmpty() -> Sub(t("찾지 못했습니다. 같은 Wi-Fi 인지, ServerNow 의 '네트워크에서 찾기 허용'이 켜져 있는지 확인하세요.",
                "Nothing found. Check that you are on the same Wi-Fi and ServerNow allows discovery."))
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
                            key in saved -> Sub(t("사이트로 저장했습니다 — '사이트' 에서 사용자 이름 · 비밀번호를 넣고 연결하세요.", "Saved as a site — add the user name and password under Sites, then connect."), p.good)
                            else -> OutlinedButton({
                                Store.saveSite(fromFound(s, o.first, o.second)); saved.add(key)
                                done.add(t("사이트 ", "Site ") + s.name)
                            }, shape = Btn) { Text(t("사이트로 저장", "Save as site") + " (" + Site.label(o.first) + ")") }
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
    Card {
        Title(t("준비됐습니다", "You're all set"))
        Sub(if (done.isNotEmpty()) t("바꾼 것: ", "Changed: ") + done.distinct().joinToString(", ") else t("바꾼 것이 없습니다 — 지금까지의 설정 그대로 씁니다.", "Nothing changed — your current settings stay as they are."), if (done.isNotEmpty()) p.good else null)
        Sub(t("받을 곳: ", "Download folder: ") + Locals.label(ctx))
        Sub(t("동시 전송: ", "Simultaneous transfers: ") + Store.parallel + " · " + t("같은 이름일 때: ", "When the name exists: ") + (Clash.entries.firstOrNull { it.name == Store.clash }?.label ?: Store.clash))
        Sub(t("사이트: ", "Sites: ") + Store.sites.size)
        Sub(t("'사이트' 탭에서 서버를 추가하고 연결합니다. 설정에서 언제든 바꿀 수 있고, 설정 › 화면 › '처음 설정 다시' 로 이 화면을 다시 열 수 있습니다.",
            "Add and connect to servers on the Sites tab. Change anything in Settings any time; Settings › Appearance › 'Run first-time setup again' reopens this."))
    }
}
