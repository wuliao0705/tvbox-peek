package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.reader.InkReaderRules
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/** Sparse, stationary fibres. No texture bitmap or draw-time allocation while turning pages. */
internal fun Modifier.inkPaper(enabled: Boolean): Modifier = if (!enabled) this else drawWithCache {
    val light = Brush.linearGradient(listOf(Color(0x10A6773E), Color(0x38FFFAE8), Color(0x09BF8D4A)))
    val fibres = Path()
    val random = Random(839)
    repeat(1300) {
        val x = random.nextFloat() * size.width
        val y = random.nextFloat() * size.height
        fibres.moveTo(x, y)
        fibres.lineTo(x + density * (random.nextFloat() - .5f) * 4, y + density * random.nextFloat() * 11)
    }
    val hairline = Stroke(width = .46.dp.toPx())
    onDrawBehind {
        drawRect(light)
        drawPath(fibres, Color(0x0F88643A), style = hairline)
    }
}

@Composable
internal fun InkChapterHeading(title: String, height: Dp, dark: Boolean) {
    val (number, name) = remember(title) { InkReaderRules.chapter(title) }
    // 微信读书式章名：安静左对齐，序号作小眉标，标题与正文同色系，
    // 不再居中红字大标题抢正文首屏（去 Archive 装饰）。
    val accent = if (dark) Color(0xFFE59B89) else Color(0xFF942B20)
    val compact = height < 128.dp
    val showNumber = !compact && number.isNotEmpty()
    Column(Modifier.fillMaxWidth().height(height), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start) {
        if (showNumber) Text(number, color = accent, fontFamily = FontFamily.Serif,
            fontSize = ReaderHierarchy.META_SP.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (showNumber) name else title,
            color = MaterialTheme.colorScheme.onBackground, fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold,
            fontSize = (if (compact) ReaderHierarchy.CHAPTER_TITLE_COMPACT_SP
                else ReaderHierarchy.CHAPTER_TITLE_SP).sp,
            letterSpacing = .4.sp, lineHeight = ReaderHierarchy.CHAPTER_TITLE_LINE_SP.sp,
            maxLines = if (height >= 184.dp || (!compact && !showNumber)) 2 else 1,
            textAlign = TextAlign.Start, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun InkFolio(page: Int, pages: Int, fraction: Float, incomplete: Boolean, scrolling: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val time by produceState("") {
        while (true) {
            val now = System.currentTimeMillis()
            val battery = try {
                val intent = context.registerReceiver(null,
                    android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
                val level = intent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
                if (level >= 0 && scale > 0) " · 电量 ${level * 100 / scale}%" else ""
            } catch (_: Exception) { "" }
            value = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(now)) + battery
            delay(60_000L - now % 60_000L)
        }
    }
    val palette = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelSmall.copy(color = palette.onSurfaceVariant, letterSpacing = .25.sp)
    Column(Modifier.fillMaxWidth().height(dev.yingzhou.app.reader.TextPagination.FOLIO_DP.dp)) {
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(time, style = style)
            Text(when { incomplete -> "本章不完整"; scrolling -> "自动滚屏"; else -> "" },
                Modifier.weight(1f).padding(horizontal = 6.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = style, color = palette.primary)
            Text("$page / $pages", style = style)
            Text(String.format(Locale.ROOT, "%.1f%%", fraction * 100f), Modifier.padding(start = 14.dp), style = style)
        }
    }
}
