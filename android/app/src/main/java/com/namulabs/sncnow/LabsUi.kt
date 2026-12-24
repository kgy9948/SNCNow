// 실험실 화면 (설정 › 실험실 · 처음 설정)
package com.namulabs.sncnow

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namulabs.sncnow.server.ServerPrefs

/** 실험실: 모두 기본 꺼짐. ⚠ 는 Android 시스템 설정을 바꾸는 것 — 경고를 읽고 '이해했고 켭니다' 를 눌러야 켜짐 */
@Composable
fun LabsCard() {
    val p = LocalPal.current
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val tick = Labs.tick + ServerPrefs.storageTick
    var warn by remember { mutableStateOf<String?>(null) }      // 경고를 띄울 항목
    var needPerm by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var askAll by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current

    warn?.let { key ->
        val (title, body) = when (key) {
            Labs.STAY -> t("시스템 설정을 바꿉니다", "This changes a system setting") to t(
                "바꾸는 것:\n• Settings.Global stay_on_while_plugged_in (개발자 옵션 › '화면 켜짐 상태 유지') → 전원 어댑터 · USB · 무선 충전 중 켜짐 (값 7)\n\n생길 수 있는 문제:\n• 충전하는 동안 화면이 꺼지지 않아 OLED 화면 잔상 · 발열 · 전기 사용이 늘 수 있음 (밝기를 낮추고 화면을 가려 두세요)\n• 다른 앱도 이 설정의 영향을 받음\n\n되돌리기: 이 항목을 끄거나 '실험실 › 모두 되돌리기' → 바꾸기 전 값으로 정확히 돌아갑니다. 앱을 지우기 전에 끄세요. 이미 지웠다면 개발자 옵션 › '화면 켜짐 상태 유지' 를 끄면 됩니다.\n\n필요한 권한: WRITE_SECURE_SETTINGS (PC 에서 adb 로 한 번 줌)",
                "What changes:\n• Settings.Global stay_on_while_plugged_in (Developer options › 'Stay awake') → on while on AC, USB or wireless charging (value 7)\n\nPossible problems:\n• The screen stays on while charging: OLED burn-in, heat and power use may increase (lower the brightness and cover the screen)\n• Other apps are affected by this setting too\n\nUndo: turn this item off or use 'Labs › Revert all' to restore the exact previous value. Turn it off before uninstalling; if already uninstalled, turn off Developer options › 'Stay awake'.\n\nPermission needed: WRITE_SECURE_SETTINGS (granted once from a PC with adb)")
            else -> t("시스템 설정을 바꿉니다", "This changes a system setting") to t(
                "바꾸는 것:\n• Android 배터리 최적화(도즈 · 앱 대기) 예외 목록에 SyncPier 를 넣습니다 (시스템 창에서 직접 허용)\n\n생길 수 있는 문제:\n• 서버를 켜 두거나 전송하는 동안은 물론, 쉬는 동안에도 배터리가 조금 더 빨리 닳을 수 있음\n\n되돌리기: 이 항목을 끄거나 '실험실 › 모두 되돌리기' → 원래 예외가 아니었다면 배터리 최적화 화면을 열어 드립니다. SyncPier 를 '최적화' 로 바꾸세요 (PC 에서는 adb shell dumpsys deviceidle whitelist -com.namulabs.sncnow). 앱을 지우면 예외도 함께 사라집니다.",
                "What changes:\n• Adds SyncPier to Android's battery optimization (Doze / App Standby) exemption list (you allow it in a system dialog)\n\nPossible problems:\n• The battery may drain faster, mostly while the server is running or files are transferring, and a little while idle\n\nUndo: turn this item off or use 'Labs › Revert all' — if it wasn't exempt before, the battery optimization screen opens; set SyncPier back to 'Optimize' (from a PC: adb shell dumpsys deviceidle whitelist -com.namulabs.sncnow). Uninstalling the app also removes the exemption.")
        }
        AlertDialog(
            onDismissRequest = { warn = null },
            title = { Text(title) },
            text = { Text(body, fontSize = 13.sp) },
            confirmButton = { TextButton(onClick = {
                warn = null
                if (key == Labs.STAY) {
                    if (!Labs.canWriteSecure(ctx)) needPerm = true
                    else msg = Labs.stayOn(ctx)?.let { it to false } ?: (t("바꿨습니다. 끄면 원래 값으로 돌아갑니다.", "Changed. Turning it off restores the original value.") to true)
                } else Labs.battOn(ctx)
            }) { Text(t("이해했고 켭니다", "I understand, turn it on"), color = p.bad) } },
            dismissButton = { TextButton(onClick = { warn = null }) { Text(t("취소", "Cancel")) } },
        )
    }
    if (needPerm) AlertDialog(
        onDismissRequest = { needPerm = false },
        title = { Text(t("권한이 필요합니다", "Permission needed")) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("이 설정은 앱이 스스로 얻을 수 없는 WRITE_SECURE_SETTINGS 권한이 필요합니다. 휴대폰을 USB 디버깅으로 PC 에 연결하고 아래 명령을 한 번 실행한 뒤 다시 켜세요.",
                "This needs the WRITE_SECURE_SETTINGS permission, which an app can't get by itself. Connect the phone to a PC with USB debugging, run the command below once, then turn this on again."), fontSize = 13.sp)
            Text(Labs.grantCmd(ctx), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = p.text)
        } },
        confirmButton = { TextButton(onClick = { clip.setText(AnnotatedString(Labs.grantCmd(ctx))); needPerm = false }) { Text(t("명령 복사", "Copy command")) } },
        dismissButton = { TextButton(onClick = { needPerm = false }) { Text(t("닫기", "Close")) } },
    )
    if (askAll) AlertDialog(
        onDismissRequest = { askAll = false },
        title = { Text(t("모두 되돌리기", "Revert all")) },
        text = { Text(t("모든 실험 기능을 끄고, 실험실이 바꾼 시스템 설정을 바꾸기 전 값으로 되돌릴까요?", "Turn off every lab feature and restore the system settings Labs changed?")) },
        confirmButton = { TextButton(onClick = {
            askAll = false
            val e = Labs.revertAll(ctx)
            msg = when {
                e.isNotEmpty() -> e.joinToString("\n") to false
                Labs.battRevertPending(ctx) -> t("실험실을 껐습니다. 배터리 최적화만 방금 연 화면에서 SyncPier 를 '최적화' 로 바꾸면 됩니다.", "Labs are off. One thing left: set SyncPier back to 'Optimize' on the battery screen that just opened.") to true
                else -> t("실험실을 모두 되돌렸습니다.", "Labs have been fully reverted.") to true
            }
        }) { Text(t("모두 되돌리기", "Revert all"), color = p.bad) } },
        dismissButton = { TextButton(onClick = { askAll = false }) { Text(t("취소", "Cancel")) } },
    )

    Card {
        Title(t("실험실", "Labs"))
        Sub("⚠ " + t("실험 기능은 불안정하거나 예고 없이 바뀌거나 빠질 수 있습니다. 문제가 생기면 끄세요.", "Lab features may be unstable and may change or disappear without notice. Turn them off if something goes wrong."), p.bad)
        if (Roles.server) Toggle("🧪 " + t("접속 알림", "Sign-in alerts"), t("누가 로그인하면 알림을 띄웁니다 (같은 주소 · 사용자는 30분에 한 번)", "Shows a notification when someone signs in (once per address and user every 30 minutes)"), Labs.on(Labs.NOTIFY)) { v ->
            Labs.setPlain(Labs.NOTIFY, v)
        }
        if (Roles.client) Toggle("🧪 " + t("전송 중 Wi-Fi 고성능 유지", "Keep Wi-Fi at full speed during transfers"),
            t("전송하는 동안 Wi-Fi 절전 · CPU 잠듦을 막아 화면을 꺼도 속도가 덜 떨어집니다 (배터리를 더 씀)", "Blocks Wi-Fi power saving and CPU sleep while transferring, so speed drops less with the screen off (uses more battery)"), Labs.on(Labs.WIFI)) { Labs.setPlain(Labs.WIFI, it) }
        if (Roles.client) Toggle("🧪 " + t("전송이 끝나면 알림", "Notify when transfers finish"),
            t("대기열이 모두 끝나면 완료 · 실패 개수를 알림으로 보여 줍니다", "Shows a notification with the done / failed counts when the queue is finished"), Labs.on(Labs.DONE)) { Labs.setPlain(Labs.DONE, it) }
        val battOn = Labs.on(Labs.BATT)
        Toggle("🧪 ⚠ " + t("배터리 최적화 예외 (시스템)", "Battery optimization exemption (system)"),
            t("도즈 · 앱 대기가 서버나 긴 전송을 멈추거나 늦추지 않게 예외로 둡니다", "Keeps Doze / App Standby from pausing or slowing the server and long transfers") +
                if (battOn) " · " + (if (Labs.exempt(ctx)) t("예외 상태", "exempt") else t("아직 허용 안 됨", "not allowed yet")) else "", battOn) { v ->
            if (v) warn = Labs.BATT
            else if (Labs.battOff(ctx)) msg = t("배터리 최적화 화면을 열었습니다. SyncPier 를 '최적화' 로 바꾸면 원래대로 돌아갑니다.", "Opened the battery optimization screen. Set SyncPier back to 'Optimize' to restore.") to true
        }
        if (Labs.battRevertPending(ctx)) Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Sub(t("아직 배터리 최적화 예외입니다 — '최적화' 로 바꿔야 원래대로", "Still exempt — set it to 'Optimize' to restore"), p.warn) }
            TextButton(onClick = { Labs.openBattList(ctx) }) { Text(t("열기", "Open")) }
        }
        val stay = Labs.on(Labs.STAY)
        if (Roles.server || stay) Toggle("🧪 ⚠ " + t("충전 중 화면 켜 두기 (시스템)", "Stay awake while charging (system)"),
            t("충전기에 꽂혀 있으면 화면 · Wi-Fi 가 잠들지 않아, 일부 휴대폰이 서버를 멈추거나 끊는 일을 줄입니다", "While plugged in, the screen and Wi-Fi never sleep, so phones that pause or cut off servers do so less") +
                (Labs.stayBackup()?.let { " · " + t("원래 값 ", "original ") + it } ?: ""), stay) { v ->
            if (v) warn = Labs.STAY
            else msg = Labs.stayOff(ctx)?.let { it to false } ?: (t("원래 값으로 되돌렸습니다.", "Restored the original value.") to true)
        }
        msg?.let { Sub(it.first, if (it.second) p.good else p.bad) }
        OutlinedButton(onClick = { askAll = true }, shape = Btn) { Text(t("모두 되돌리기", "Revert all"), color = p.bad) }
        Sub(t("모든 실험 기능을 끄고 바꾼 시스템 값을 원래대로", "Turns off every lab feature and restores changed system values"))
    }
}
