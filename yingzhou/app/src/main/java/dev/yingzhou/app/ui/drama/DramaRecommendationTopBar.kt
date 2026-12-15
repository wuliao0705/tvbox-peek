package dev.yingzhou.app.ui.drama

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One stable light header for recommendation, binding, clean playback and episode pages. */
@Composable
internal fun BoxScope.DramaRecommendationTopBar(
    siteName: String,
    onRefresh: () -> Unit,
    onSites: () -> Unit,
    onSearch: () -> Unit,
    onClean: (Boolean) -> Unit,
    clean: Boolean = false,
    singleTitle: String? = null,
    onBack: () -> Unit = {},
) {
    val shade = Color.Black.copy(.78f)
    val root = Modifier.fillMaxWidth().align(Alignment.TopCenter)
    if (clean) {
        IconButton({ onClean(false) }, Modifier.align(Alignment.TopEnd).statusBarsPadding()) {
            Icon(dev.yingzhou.app.ui.appGlyph("fullscreen-exit"), "恢复控件", tint = Color.White.copy(.9f))
        }
        return
    }
    Row(root.background(Brush.verticalGradient(listOf(shade, Color.Transparent)))
        .statusBarsPadding().padding(start = 4.dp, end = 5.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (singleTitle != null) {
            IconButton(onBack) { Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回短剧列表", tint = Color.White) }
            Text(singleTitle, Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ onClean(true) }) { Icon(dev.yingzhou.app.ui.appGlyph("fullscreen"), "清屏", tint = Color.White) }
        } else {
            IconButton(onRefresh) { Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新推荐", tint = Color.White) }
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClick = onSites),
                verticalAlignment = Alignment.CenterVertically) {
                Text("短剧", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                Text(siteName.substringAfterLast('·'), Modifier.padding(start = 10.dp).weight(1f, false),
                    color = Color.White.copy(.84f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(dev.yingzhou.app.ui.appGlyph("expand"), "选择来源", Modifier.size(18.dp), tint = Color.White.copy(.85f))
            }
            IconButton(onSearch) { Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索短剧", tint = Color.White) }
            IconButton({ onClean(true) }) { Icon(dev.yingzhou.app.ui.appGlyph("fullscreen"), "清屏", tint = Color.White) }
        }
    }
}
