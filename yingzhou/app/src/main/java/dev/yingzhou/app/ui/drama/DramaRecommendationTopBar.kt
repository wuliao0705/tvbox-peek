package dev.yingzhou.app.ui.drama

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    val shade = Color.Black.copy(.82f)
    val root = Modifier.fillMaxWidth().align(Alignment.TopCenter)
    if (clean) {
        IconButton({ onClean(false) }, Modifier.align(Alignment.TopEnd).statusBarsPadding()) {
            Icon(dev.yingzhou.app.ui.appGlyph("fullscreen-exit"), "恢复控件", tint = Color.White.copy(.9f))
        }
        return
    }
    Row(root.background(Brush.verticalGradient(listOf(
            shade, Color.Black.copy(.38f), Color.Transparent)))
        .statusBarsPadding().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 22.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (singleTitle != null) {
            IconButton(onBack, Modifier.clip(CircleShape).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), CircleShape)) { Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回短剧列表", tint = Color.White) }
            Text(singleTitle, Modifier.weight(1f).padding(start = 10.dp), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ onClean(true) }, Modifier.clip(CircleShape).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), CircleShape)) { Icon(dev.yingzhou.app.ui.appGlyph("fullscreen"), "清屏", tint = Color.White) }
        } else {
            IconButton(onRefresh, Modifier.clip(CircleShape).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), CircleShape)) { Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新推荐", tint = Color.White) }
            Row(Modifier.weight(1f).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("短剧", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip))
                    .background(Color.White.copy(.13f))
                    .border(1.dp, Color.White.copy(.18f), RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip))
                    .clickable(onClick = onSites)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(siteName.substringAfterLast('·'), Modifier.weight(1f, false),
                        color = Color.White.copy(.92f), style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(dev.yingzhou.app.ui.appGlyph("expand"), "选择来源", Modifier.size(16.dp), tint = Color.White.copy(.85f))
                }
            }
            IconButton(onSearch, Modifier.clip(CircleShape).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), CircleShape)) { Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索短剧", tint = Color.White) }
            IconButton({ onClean(true) }, Modifier.clip(CircleShape).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), CircleShape)) { Icon(dev.yingzhou.app.ui.appGlyph("fullscreen"), "清屏", tint = Color.White) }
        }
    }
}
