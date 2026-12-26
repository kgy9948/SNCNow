// 설정: 일반 · 서버 · 파일 전송 · 실험실
package com.namulabs.sncnow

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.namulabs.sncnow.client.DownloadCard
import com.namulabs.sncnow.client.QueueCard
import com.namulabs.sncnow.client.TrustedCard
import com.namulabs.sncnow.server.AccountCard
import com.namulabs.sncnow.server.NetworkCard
import com.namulabs.sncnow.server.PortsCard
import com.namulabs.sncnow.server.StartupCard

const val SITE = "https://kgy9948.github.io/SyncPier/"
const val REPO = "https://github.com/kgy9948/SyncPier"

@Composable
fun SettingsScreen() {
    Column(Modifier.fillMaxSize()) {
        Header(t("설정", "Settings"), t("바뀐 내용은 바로 저장됩니다", "Changes are saved right away"))
        val segs = RoleCore.settings(Roles.now)
        Segments(segs.map { when (it) { 0 -> t("일반", "General"); 1 -> t("서버", "Server"); 2 -> t("파일 전송", "Transfer"); else -> t("실험실", "Labs") } }, segs.indexOf(Ui.setSeg)) { Ui.setSeg = segs[it] }
        key(Ui.setSeg) {
            LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (Ui.setSeg) {
                    0 -> { item { RolesCard() }; item { LookCard() }; item { UpdateCard() }; item { AboutCard() } }
                    1 -> { item { AccountCard() }; item { PortsCard() }; item { NetworkCard() }; item { StartupCard() } }
                    2 -> { item { DownloadCard() }; item { QueueCard() }; item { TrustedCard() } }
                    else -> item { LabsCard() }
                }
            }
        }
    }
}

@Composable
private fun LookCard() {
    val ctx = LocalContext.current
    Card {
        Title(t("화면", "Appearance"))
        Chips(themeOptions(), AppPrefs.theme) { AppPrefs.saveTheme(it) }
        Title(t("언어", "Language"))
        Chips(langOptions(), AppPrefs.lang) { AppPrefs.saveLang(it) }
        var boot by remember { mutableStateOf(NowBoot.wanted(ctx)) }
        Toggle(t("앱을 켤 때 부팅 애니메이션 보기", "Play the startup animation when the app opens"), t("화면을 누르면 건너뜁니다", "Tap the screen to skip it"), boot) { boot = it; NowBoot.setWanted(ctx, it) }
        OutlinedButton({ AppPrefs.firstRun = true }, shape = Btn) { Text(t("처음 설정 다시", "Run first-time setup again")) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutCard() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    Card {
        Title(t("정보", "About"))
        Text("SyncPier for Android " + BuildConfig.VERSION_NAME, color = p.text)
        Sub("NAMU.LABS · MIT License")
        Sub(t("서버 · 파일 전송과 새 버전 확인(끌 수 있음) 말고는 어디에도 접속하지 않습니다.", "Connects nowhere except for serving and transferring your files and checking for new versions (can be turned off)."))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ open(ctx, SITE) }, shape = Btn) { Text(t("사이트", "Website")) }
            OutlinedButton({ open(ctx, REPO) }, shape = Btn) { Text("GitHub") }
            OutlinedButton({ open(ctx, "mailto:kgy9948@naver.com?subject=" + Uri.encode("[SyncPier Android " + BuildConfig.VERSION_NAME + "]")) }, shape = Btn) { Text(t("문의 · 버그 신고", "Contact · report a bug")) }
        }
        OutlinedButton({ FreeDroidWarn.again(ctx) { warnLook(ctx) } }, shape = Btn) { Text(t("'Android 개발자 확인' 안내 다시 보기", "Show the Android developer verification notice again")) }
        Sub(t("오픈소스: FreeDroidWarn (woheller69, Apache License 2.0) — 이 안내의 문장과 링크", "Open source: FreeDroidWarn (woheller69, Apache License 2.0) — text and links of that notice"))
    }
}
