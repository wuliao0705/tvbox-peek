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

/** 「映舟·夜航」短剧顶栏私有船头形。 */
private val dramaTopBow = RoundedCornerShape(
    topStart = 18.dp, topEnd = 7.dp, bottomEnd = 18.dp, bottomStart = 7.dp)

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
        IconButton({ onClean(false) }, Modifier.align(Alignment.TopEnd).statusBarsPadding().size(48.dp)) {
            Icon(dev.yingzhou.app.ui.appGlyph("fullscreen-exit"), "恢复控件", Modifier.size(22.dp), tint = Color.White.copy(.9f))
        }
        return
    }
    Row(root.background(Brush.verticalGradient(listOf(
            shade, Color.Black.copy(.38f), Color.Transparent)))
        .statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 22.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (singleTitle != null) {
            IconButton(onBack, Modifier.size(48.dp).clip(dramaTopBow).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), dramaTopBow)) { Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回短剧列表", Modifier.size(22.dp), tint = Color.White) }
            Text(singleTitle, Modifier.weight(1f).padding(start = 10.dp), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ onClean(true) }, Modifier.size(48.dp).clip(dramaTopBow).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), dramaTopBow)) { Icon(dev.yingzhou.app.ui.appGlyph("fullscreen"), "清屏", Modifier.size(22.dp), tint = Color.White) }
        } else {
            IconButton(onRefresh, Modifier.size(48.dp).clip(dramaTopBow).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), dramaTopBow)) { Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新推荐", Modifier.size(22.dp), tint = Color.White) }
            Row(Modifier.weight(1f).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("短剧", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-.3).sp)
                Row(Modifier.heightIn(min = 48.dp).clip(dramaTopBow)
                    .background(Color.White.copy(.13f))
                    .border(1.dp, Color.White.copy(.18f), dramaTopBow)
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
            // 搜索比清屏高频：清屏靠内、搜索最右落拇指热区。
            IconButton({ onClean(true) }, Modifier.size(48.dp).clip(dramaTopBow).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), dramaTopBow)) { Icon(dev.yingzhou.app.ui.appGlyph("fullscreen"), "清屏", Modifier.size(22.dp), tint = Color.White) }
            IconButton(onSearch, Modifier.size(48.dp).clip(dramaTopBow).background(Color.Black.copy(.32f)).border(1.dp, Color.White.copy(.16f), dramaTopBow)) { Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索短剧", Modifier.size(22.dp), tint = Color.White) }
        }
    }
}
