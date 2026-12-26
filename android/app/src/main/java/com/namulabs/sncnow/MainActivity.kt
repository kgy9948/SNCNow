package com.namulabs.sncnow

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.namulabs.sncnow.client.ClashDialog
import com.namulabs.sncnow.client.EditorLayer
import com.namulabs.sncnow.client.FilesScreen
import com.namulabs.sncnow.client.Sessions
import com.namulabs.sncnow.client.Transfers
import com.namulabs.sncnow.client.TrustDialog
import com.namulabs.sncnow.server.ServerPrefs
import com.namulabs.sncnow.server.ServerScreen
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    companion object {
        const val SERVER = 1
        const val TRANSFERS = 2
        private const val EXTRA = "open"
        /** 알림을 눌렀을 때 열 화면. 요청 번호가 화면마다 달라야 서버 알림과 전송 알림이 섞이지 않음 */
        fun opener(ctx: Context, where: Int): PendingIntent = PendingIntent.getActivity(ctx, 100 + where,
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA, where).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun route(i: Intent?) = when (i?.getIntExtra(EXTRA, 0)) { SERVER -> Ui.server(); TRANSFERS -> Ui.files(1); else -> {} }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); AfterUpdate.korean = { Lang.ko }; AfterUpdate.seen(this)
        enableEdgeToEdge()
        if (savedInstanceState == null) route(intent)
        setContent {
            val dark = when (AppPrefs.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
            DisposableEffect(dark) {
                val s = SystemBarStyle.auto(AColor.TRANSPARENT, AColor.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = s, navigationBarStyle = s)
                window.decorView.setBackgroundColor(if (dark) 0xFF111215.toInt() else 0xFFF5F6FA.toInt())
                onDispose {}
            }
            SncTheme(dark) { Surface(Modifier.fillMaxSize(), color = LocalPal.current.window) { if (AppPrefs.firstRun) FirstRunWizard() else Root() } }
        }
        NowBoot.play(this, savedInstanceState, when (AppPrefs.theme) { "dark" -> true; "light" -> false; else -> NowBoot.systemDark(this) })
        FreeDroidWarn.korean = { Lang.ko }; FreeDroidWarn.attach(this, savedInstanceState, { warnLook(this) }, ready = { !AppPrefs.firstRun && Sessions.edit == null && !NowBoot.showing })
    }

    override fun onResume() {
        super.onResume()
        ServerPrefs.storageTick++   // '모든 파일 접근' 설정에서 돌아오면 다시 봄
        Updater.resumed(this)       // 설치 허용 화면에서 돌아오면 이어서
        Labs.tick++                 // 배터리 최적화 · 권한 화면에서 돌아오면 다시 봄
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); FreeDroidWarn.newIntent(this, intent)
        route(intent)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Root() {
    val p = LocalPal.current
    val tabs = RoleCore.tabs(Roles.now)
    BackHandler(!Ui.at(tabs.first())) { Ui.start() }
    // 편집 화면이 덮고 있는 동안 아래 화면은 화면 읽기에서 뺌
    Column(Modifier.fillMaxSize().imePadding().then(if (Sessions.edit != null) Modifier.clearAndSetSemantics {} else Modifier)) {
        // 안쪽 화면은 상태 표시줄을 신경 쓰지 않아도 됨
        Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
            when (Ui.tab) { Ui.HOME -> HomeScreen(); Ui.SERVER -> ServerScreen(); Ui.FILES -> FilesScreen(); else -> SettingsScreen() }
        }
        if (!WindowInsets.isImeVisible) NavigationBar(containerColor = p.surface, tonalElevation = 0.dp) {
            val active = Transfers.activeCount
            tabs.forEach { x ->
                val (icon, label) = when (x) {
                    Tab(Ui.HOME) -> Icons.Outlined.Home to t("홈", "Home")
                    Tab(Ui.SERVER), Tab(Ui.SERVER, 0) -> Icons.Outlined.Dns to t("서버", "Server")
                    Tab(Ui.SERVER, 1) -> Icons.Outlined.FolderShared to t("공유 폴더", "Shared folder")
                    Tab(Ui.FILES) -> Icons.Outlined.SwapVert to t("파일 전송", "Transfer")
                    Tab(Ui.FILES, 0) -> Icons.Outlined.Folder to t("파일", "Files")
                    Tab(Ui.FILES, 1) -> Icons.Outlined.SwapVert to t("전송 목록", "Queue")
                    else -> Icons.Outlined.Settings to t("설정", "Settings")
                }
                val count = if (x.screen == Ui.FILES && x.seg != 0) active else 0
                NavigationBarItem(Ui.at(x), { Ui.go(x) }, icon = { BadgedBox(badge = { if (count > 0) Badge { Text("$count") } }) { Icon(icon, null) } }, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) })
            }
        }
    }
    Roles.Dialogs()
    EditorLayer()
    TrustDialog()
    ClashDialog()
    LaunchedEffect(Unit) { delay(1500); Updater.quiet() }   // 하루 한 번 (끌 수 있음)
    UpdateDialog()
    Ui.toast?.let { msg ->
        AlertDialog(onDismissRequest = { Ui.toast = null }, confirmButton = { TextButton({ Ui.toast = null }) { Text(t("확인", "OK")) } }, text = { Text(msg) })
    }
}
