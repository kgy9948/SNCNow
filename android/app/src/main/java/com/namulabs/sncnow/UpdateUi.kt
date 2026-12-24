// 업데이트 창과 설정 카드
package com.namulabs.sncnow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namulabs.sncnow.Updater.State
import com.namulabs.sncnow.client.Transfers
import com.namulabs.sncnow.server.Hub

@Composable
fun UpdateCard() {
    val s = Updater.state
    Card {
        Title(t("업데이트", "Updates"))
        Sub(when (s) {
            is State.Found -> t("새 버전 ${s.r.version} 이 나왔습니다", "Version ${s.r.version} is available")
            is State.Getting -> t("새 버전을 받는 중입니다", "Downloading the new version")
            is State.Ready -> t("새 버전 ${s.r.version} 을 받아 두었습니다", "Version ${s.r.version} is ready to install")
            else -> t("지금 버전 ", "Current version ") + BuildConfig.VERSION_NAME
        })
        Toggle(t("새 버전 자동 확인", "Check for new versions"), t("앱을 열 때 하루에 한 번만 봅니다", "Once a day at most, when you open the app"), Updater.auto) { Updater.saveAuto(it) }
        run { val cx = androidx.compose.ui.platform.LocalContext.current; val re = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(AfterUpdate.on(cx)) }; Toggle(t("업데이트한 뒤 다시 켜기", "Reopen after updating"), t("설치하는 동안 멈춘 서버도 다시 켜집니다. Android 가 막으면 알림이 뜹니다", "Brings back a server that stopped for the update. You get a notification if Android blocks it"), re.value) { re.value = it; AfterUpdate.setOn(cx, it) } }
        OutlinedButton({ if (s is State.Found || s is State.Getting || s is State.Ready) Updater.open = true else Updater.check() }, shape = Btn) {
            Text(if (s is State.Found || s is State.Getting || s is State.Ready) t("업데이트 보기", "Show update") else t("업데이트 확인", "Check for updates"))
        }
    }
}

private fun mb(n: Long) = "%.1f MB".format(java.util.Locale.US, n / 1048576f)

@Composable
fun UpdateDialog() {
    if (!Updater.open) return
    val s = Updater.state
    val p = LocalPal.current
    val ctx = LocalContext.current
    val busy = Transfers.activeCount > 0
    val close = { Updater.open = false }
    val title = when {
        Updater.needPermission -> t("설치를 허용해 주세요", "Allow installing")
        s is State.Found || s is State.Getting || s is State.Ready -> t("SyncPier 새 버전", "New SyncPier version")
        else -> t("업데이트", "Updates")
    }
    @Composable fun Notes(r: Release) {
        Text("${BuildConfig.VERSION_NAME} → ${r.version}" + (if (r.size > 0) " · " + mb(r.size) else ""), color = p.accent, fontSize = 15.sp)
        val n = UpdateCore.notes(r.notes, Lang.ko)
        Text(n.ifEmpty { t("이번에는 변경 내역을 불러오지 못했습니다.", "The change notes couldn't be loaded this time.") }, fontSize = 14.sp, color = p.text)
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title, fontSize = 20.sp) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (s) {
                    State.Idle, State.Checking -> { Text(t("새 버전이 있는지 보고 있습니다…", "Looking for a new version…")); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    State.Latest -> Text(t("지금 쓰는 ${BuildConfig.VERSION_NAME} 이 가장 새 버전입니다.", "You have the latest version, ${BuildConfig.VERSION_NAME}."))
                    is State.Failed -> Text(s.text)
                    is State.Found -> Notes(s.r)
                    is State.Getting -> {
                        val part = if (s.total > 0) (s.done.toFloat() / s.total).coerceIn(0f, 1f) else null
                        Text(t("${s.r.version} 을 받고 있습니다", "Downloading ${s.r.version}"))
                        if (part != null) LinearProgressIndicator({ part }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                        Sub(mb(s.done) + (if (s.total > 0) " / " + mb(s.total) + " · ${(part!! * 100).toInt()}%" else ""))
                        Sub(t("창을 닫아도 앱을 켜 두면 계속 받습니다.", "You can close this window; it keeps downloading while the app is open."))
                    }
                    is State.Ready -> if (Updater.needPermission) {
                        Text(t("Android 는 앱이 다른 앱을 설치하려면 먼저 허용하게 합니다. 다음 화면에서 SyncPier 의 '이 출처 허용' 을 켜고 돌아오세요. 앱이 다시 시작되면 받아 둔 업데이트를 이어서 설치할 수 있습니다.",
                            "Android asks you to allow installs first. On the next screen turn on 'Allow from this source' for SyncPier and come back. If the app restarts, the downloaded update is still here."))
                        Sub(t("SyncPier 는 이 권한을 자기 업데이트에만 씁니다.", "SyncPier uses this only for its own updates."))
                    } else {
                        Text(t("받은 파일을 확인했습니다. 설치하면 앱이 잠깐 닫힙니다. 사이트 · 비밀번호 · 설정은 그대로입니다.", "The file checked out. The app closes briefly while installing. Sites, passwords and settings are kept."))
                        if (busy) Text(t("파일을 주고받는 중입니다. 끝난 뒤에 설치할 수 있습니다.", "Files are still transferring. You can install when they finish."), color = p.warn)
                        else if (Hub.running) Text(t("서버가 꺼지고 접속한 기기의 연결이 끊깁니다. 설치한 뒤 앱을 열어 다시 켜세요.", "The server stops and connected devices are cut off. Open the app afterwards to turn it back on."), color = p.warn)
                        HorizontalDivider(color = p.border)
                        Notes(s.r)
                    }
                }
            }
        },
        confirmButton = {
            when (s) {
                is State.Found -> Button({ AfterUpdate.ask(ctx); Updater.download(s.r) }, shape = Btn) { Text(t("받기", "Download")) }
                is State.Getting -> OutlinedButton({ Updater.cancel() }, shape = Btn) { Text(t("멈추기", "Stop")) }
                is State.Ready -> if (Updater.needPermission) Button({ Updater.askPermission(ctx) }, shape = Btn) { Text(t("허용 화면 열기", "Open settings")) }
                    else Button({ Updater.install(ctx) }, enabled = !busy, shape = Btn) { Text(t("설치", "Install")) }
                is State.Failed -> Button({ s.again?.let { Updater.download(it) } ?: Updater.check() }, shape = Btn) { Text(t("다시", "Try again")) }
                else -> TextButton(close) { Text(t("닫기", "Close")) }
            }
        },
        dismissButton = {
            when (s) {
                is State.Found -> Row { TextButton({ Updater.skip(s.r) }) { Text(t("이 버전 건너뛰기", "Skip this version")) }; TextButton(close) { Text(t("나중에", "Later")) } }
                is State.Getting, is State.Ready, is State.Failed -> TextButton(close) { Text(t("닫기", "Close")) }
                else -> {}
            }
        })
}
