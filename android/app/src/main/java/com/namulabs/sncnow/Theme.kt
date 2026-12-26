// 화면 공통: 색 · 카드 · 제목 · 스위치 줄 · 구역 단추
package com.namulabs.sncnow

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Now 앱 공통 '심플 라이트 · 심플 다크' (포인트 색만 아이콘의 파랑) */
class Pal(val dark: Boolean, val window: Color, val surface: Color, val border: Color, val text: Color, val sub: Color, val accent: Color, val onAccent: Color, val good: Color, val warn: Color, val bad: Color)
private fun c(rgb: Long) = Color(0xFF000000 or rgb)
private val Light = Pal(false, c(0xF5F6FA), c(0xFFFFFF), c(0xE3E5EC), c(0x15171C), c(0x5F6473), c(0x1F5BD8), c(0xFFFFFF), c(0x23813A), c(0xA86A00), c(0xCB3A3A))
private val Dark = Pal(true, c(0x111215), c(0x1B1C21), c(0x2E3038), c(0xECECF1), c(0x9A9CAA), c(0x6993EA), c(0x101114), c(0x46D17E), c(0xFFC14D), c(0xFF6B6B))
/** 켤 때 나오는 'Android 개발자 확인' 안내의 색 (설정 '안내 다시 보기'도 같이 씀) */
internal fun warnLook(c: android.content.Context) = (if (when (AppPrefs.theme) { "dark" -> true; "light" -> false; else -> NowBoot.systemDark(c) }) Dark else Light).let { FreeDroidWarn.Look(it.surface.toArgb(), it.text.toArgb(), it.sub.toArgb(), it.border.toArgb(), it.accent.toArgb(), 16f) }
val LocalPal = staticCompositionLocalOf { Dark }
val CardShape = RoundedCornerShape(16.dp)
val Btn = RoundedCornerShape(11.dp)

@Composable
fun SncTheme(dark: Boolean, content: @Composable () -> Unit) {
    val p = if (dark) Dark else Light
    val on = p.accent.copy(alpha = if (dark) 0.24f else 0.16f)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent, background = p.window, surface = p.window, surfaceContainer = p.surface, surfaceContainerLow = p.surface,
        surfaceContainerHigh = p.surface, surfaceContainerHighest = p.surface, onBackground = p.text, onSurface = p.text, onSurfaceVariant = p.sub,
        outline = if (dark) c(0x5A5D6A) else c(0xB4B8C4), outlineVariant = p.border, secondaryContainer = on, onSecondaryContainer = p.text, primaryContainer = on, onPrimaryContainer = p.text, error = p.bad)
    CompositionLocalProvider(LocalPal provides p) { MaterialTheme(colorScheme = scheme, content = content) }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPal.current
    Surface(modifier.fillMaxWidth(), shape = CardShape, color = p.surface, border = if (p.dark) null else BorderStroke(1.dp, p.border)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable fun Title(s: String) = Text(s, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = LocalPal.current.text)
@Composable fun Sub(s: String, color: Color? = null) = Text(s, fontSize = 13.sp, color = color ?: LocalPal.current.sub)

/** 화면 맨 위 제목 (목록 밖에 고정) */
@Composable
fun Header(title: String, sub: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val p = LocalPal.current
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, fontSize = 13.sp, color = p.sub)
        }
        actions()
    }
}

/** 화면 안의 구역 고르기 */
@Composable
fun Segments(labels: List<String>, sel: Int, onPick: (Int) -> Unit) {
    // 네 칸이면 글자를 크게 키운 좁은 화면에서도 이름이 잘리지 않게 크기를 묶어 둠
    val font = if (labels.size > 3) with(LocalDensity.current) { minOf(13.sp.toPx(), 12.dp.toPx()).toSp() } else 13.sp
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        labels.forEachIndexed { i, l ->
            SegmentedButton(sel == i, { onPick(i) }, SegmentedButtonDefaults.itemShape(i, labels.size), icon = {},
                label = { Text(l, fontSize = font, letterSpacing = 0.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (sel == i) FontWeight.Bold else FontWeight.Normal) })
        }
    }
}

@Composable
fun Toggle(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPal.current
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 15.sp)
            if (sub != null) Sub(sub)
        }
        Switch(value, onChange)
    }
}

/** 고르는 알약 단추 묶음 (좁으면 다음 줄로) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Chips(options: List<Pair<String, String>>, sel: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { (k, l) -> FilterChip(sel == k, { onPick(k) }, label = { Text(l) }) } }
}
fun themeOptions() = listOf("system" to t("자동", "Auto"), "light" to t("심플 라이트", "Simple light"), "dark" to t("심플 다크", "Simple dark"))
fun langOptions() = listOf("auto" to t("자동 (휴대폰 언어)", "Auto (phone language)"), "ko" to "한국어", "en" to "English")

@Composable
fun IconTile(icon: ImageVector, tint: Color, size: Int = 44) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.55).dp))
    }
}

/** 1초마다 커지는 수 (서버 상태처럼 화면 밖에서 바뀌는 것을 다시 읽을 때) */
@Composable
fun rememberTick(): Int {
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); n++ } }
    return n
}

fun open(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
