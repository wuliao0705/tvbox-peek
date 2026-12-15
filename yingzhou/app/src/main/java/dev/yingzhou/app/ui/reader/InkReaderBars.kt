package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun InkTopBar(title: String, chapter: String, back: () -> Unit, reload: () -> Unit,
    loading: Boolean, directory: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(6.dp),
        color = dev.yingzhou.app.ui.appearance.pageAppearanceColor(true, MaterialTheme.colorScheme.surface), shadowElevation = 0.dp) {
        Row(Modifier.padding(end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回") }
            Column(Modifier.weight(1f).clickable(onClick = directory).padding(vertical = 3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(chapter, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = reload, enabled = !loading) { Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "重新加载") }
        }
    }
}

@Composable
private fun RowScope.InkTool(icon: ImageVector, label: String, action: () -> Unit, active: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val tint = if (active) colors.primary else colors.onSurface
    Column(Modifier.weight(1f).clickable(onClick = action).padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Text(label, Modifier.padding(top = 3.dp), color = tint, style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun InkBottomBar(images: Boolean, index: Int, count: Int, page: Int, pages: Int, progress: Float,
    paged: Boolean, night: Boolean, favorite: Boolean, fontSize: Float, onFontSize: (Float) -> Unit,
    previous: () -> Unit, select: (Int) -> Unit, seek: (Float) -> Unit,
    directory: (Boolean) -> Unit, theme: () -> Unit, auto: () -> Unit, type: () -> Unit, config: () -> Unit,
    switchMode: () -> Unit, star: () -> Unit, jump: () -> Unit,
    listen: (@Composable () -> Unit)? = null, touch: () -> Unit = {}, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
        color = colors.surface, shadowElevation = 2.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 8.dp)) {
            var chapter by remember(index, count) { mutableFloatStateOf(index.toFloat()) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = previous, enabled = index > 0) {
                    Icon(dev.yingzhou.app.ui.appGlyph("previous"), if (images) "上一话" else "上一章")
                }
                if (count > 1) Slider(chapter, { chapter = it }, Modifier.weight(1f),
                    valueRange = 0f..(count - 1).toFloat(), onValueChangeFinished = {
                        val target = chapter.roundToInt()
                        chapter = index.toFloat()
                        if (target != index) select(target)
                    })
                Text(if (count > 0) "${chapter.roundToInt() + 1} / $count" else "无目录",
                    (if (count > 1) Modifier else Modifier.weight(1f)).padding(horizontal = 6.dp),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, color = colors.primary)
                IconButton(onClick = { select(index + 1) }, enabled = index + 1 < count) {
                    Icon(dev.yingzhou.app.ui.appGlyph("next"), if (images) "下一话" else "下一章")
                }
            }
            var drag by remember { mutableStateOf<Float?>(null) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (images) "本话" else "本章", fontSize = 12.sp)
                Slider(drag ?: progress, { drag = it }, Modifier.padding(horizontal = 8.dp).weight(1f),
                    enabled = pages > 1, onValueChangeFinished = { drag?.let(seek); drag = null })
                val preview = drag?.let { "${(it * 100).roundToInt()}%" } ?: "$page / $pages"
                Text(preview, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            if (!images) Box(Modifier.padding(horizontal = 10.dp)) { ReaderFontSlider(fontSize, onFontSize) }
            HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), color = colors.outline.copy(alpha = .14f))
            Row(Modifier.fillMaxWidth()) {
                InkTool(dev.yingzhou.app.ui.appGlyph("list"), "目录", { directory(false) })
                if (images) {
                    InkTool(dev.yingzhou.app.ui.appGlyph("number"), "跳页", jump)
                    InkTool(dev.yingzhou.app.ui.appGlyph("settings"), "阅读方式", type)
                    InkTool(if (favorite) dev.yingzhou.app.ui.appGlyph("favorite-filled") else dev.yingzhou.app.ui.appGlyph("favorite"), if (favorite) "已收藏" else "收藏", star, favorite)
                } else {
                    InkTool(dev.yingzhou.app.ui.appGlyph("search"), "搜索", { directory(true) })
                    InkTool(if (night) dev.yingzhou.app.ui.appGlyph("sun") else dev.yingzhou.app.ui.appGlyph("moon"), if (night) "日间" else "夜间", theme)
                    InkTool(dev.yingzhou.app.ui.appGlyph("unfold"), "自动滚屏", auto)
                }
            }
            if (!images) Row(Modifier.fillMaxWidth()) {
                InkTool(dev.yingzhou.app.ui.appGlyph("font"), "排版", type)
                InkTool(dev.yingzhou.app.ui.appGlyph("palette"), "主题", config)
                InkTool(dev.yingzhou.app.ui.appGlyph("settings"), "触控", touch)
                InkTool(if (paged) dev.yingzhou.app.ui.appGlyph("order") else dev.yingzhou.app.ui.appGlyph("switch"),
                    if (paged) "改为滚动" else "改为翻页", switchMode)
                InkTool(if (favorite) dev.yingzhou.app.ui.appGlyph("favorite-filled") else dev.yingzhou.app.ui.appGlyph("favorite"),
                    if (favorite) "已收藏" else "收藏", star, favorite)
            }
            if (!images && listen != null) Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f).padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    listen()
                    Text("听书", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
