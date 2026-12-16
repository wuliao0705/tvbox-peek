package dev.yingzhou.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.appearance.bottomBarSpec

/** Shared navigation for all three workspaces. System inset is supplied once by the owning screen. */
@Composable
fun GlassBottomBar(selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
    style: String = "liquid", reading: Boolean = false, drama: Boolean = false, rootFive: Boolean = false,
    hiddenRoot: Set<String> = emptySet()) {
    val rootItems = listOf(
        "home" to ("首页" to "home"), "recommend" to ("推荐" to "library"),
        "drama" to ("短剧" to "film"), "reading" to ("阅读" to "book"),
        "music" to ("音乐" to "headphones"),
        "settings" to ("设置" to "settings"))
    val items = if (drama) listOf("推荐" to "library", "剧场" to "film", "追剧" to "bookmark", "返回主页" to "arrow")
        else if (reading) listOf("书架" to "bookmark", "发现" to "library", "搜索" to "search", "书源" to "book", "返回主页" to "arrow")
        else if (rootFive) NavTabs.visible(hiddenRoot).map { key -> rootItems.first { it.first == key }.second }
        else listOf("首页" to "home", "短剧" to "film", "阅读" to "book", "设置" to "settings")
    val c = MaterialTheme.colorScheme
    val spec = bottomBarSpec(style)
    val shape = RoundedCornerShape(spec.radiusDp.dp)
    val wallpaper = dev.yingzhou.app.ui.appearance.LocalWallpaperActive.current
    val base = when (style) {
        "minimal" -> c.surface.copy(alpha = if (wallpaper) .79f else .98f)
        "frosted" -> c.surfaceContainerHigh.copy(alpha = if (wallpaper) .83f else .97f)
        else -> c.surface.copy(alpha = if (wallpaper) .76f else .97f)
    }
    BoxWithConstraints(modifier.fillMaxWidth().padding(bottom = NavLift.dp), contentAlignment = Alignment.Center) {
        val width = (maxWidth - 24.dp).coerceIn(8.dp, 528.dp)
        val cell = (width - 8.dp) / items.size
        val scale = LocalDensity.current.fontScale
        val horizontal = cell >= 74.dp * scale.coerceAtLeast(1f)
        val height = navigationHeight(scale).coerceAtLeast(spec.heightDp).dp
        val index = selectedIndex.coerceIn(items.indices)
        val x by animateDpAsState(cell * index, spring(dampingRatio = .94f, stiffness = 520f), label = "navSelection")
        Box(Modifier.width(width).height(height).shadow(spec.elevationDp.dp, shape, clip = false)
            .clip(shape).background(base).border(spec.borderDp.dp, c.outlineVariant.copy(alpha = .65f), shape)
            .padding(horizontal = 4.dp, vertical = spec.insetDp.dp)) {
            if (style == "minimal") Box(Modifier.align(Alignment.BottomStart).offset(x + (cell - 18.dp) / 2)
                .width(18.dp).height(2.dp).background(c.primary, RoundedCornerShape(2.dp)))
            else if (style == "frosted") Box(Modifier.offset(x).width(cell).fillMaxHeight().padding(horizontal = 3.dp)
                .background(c.primary.copy(alpha = .14f), RoundedCornerShape(14.dp)))
            else NavigationGlassSelection(Modifier.offset(x).width(cell).fillMaxHeight().padding(horizontal = 3.dp),
                tint = c.primary, dark = LocalThemeDark.current,
                motion = if (cell.value > 0f) (index - x.value / cell.value).coerceIn(-1f, 1f) else 0f)
            Row(Modifier.fillMaxSize().selectableGroup()) {
                items.forEachIndexed { itemIndex, (title, name) ->
                    val selected = itemIndex == index
                    val color by animateColorAsState(if (selected) c.primary else c.onSurfaceVariant, label = "navInk")
                    val returnHome = (drama && itemIndex == 3) || (reading && itemIndex == 4)
                    val displayTitle = if (returnHome && drama) "返回" else title
                    val glyphName = if (returnHome) "arrow" else if (selected) "$name-filled" else name
                    val glyph: @Composable () -> Unit = {
                        // 悬浮胶囊选中圆盘：图标落在强调色圆内，未选中保持安静。
                        if (selected && style == "liquid") Box(
                            Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                .background(c.primaryContainer),
                            contentAlignment = Alignment.Center) {
                            Icon(appGlyph(glyphName), if (returnHome) "返回主页" else null,
                                Modifier.size(23.dp), tint = c.onPrimaryContainer)
                        } else Icon(appGlyph(glyphName),
                            if (returnHome) "返回主页" else null, Modifier.size(24.dp), tint = color)
                    }
                    val text: @Composable () -> Unit = { Text(displayTitle, color = color,
                        fontSize = if (returnHome) 12.5.sp else if (horizontal) 15.sp else 13.sp,
                        lineHeight = 19.sp, style = MaterialTheme.typography.labelLarge.copy(shadow = null),
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1) }
                    val slot: @Composable () -> Unit = {
                        if (returnHome) {
                            if (horizontal) Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)) { glyph(); text() }
                            else Column(horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(1.dp)) { glyph(); text() }
                        } else if (horizontal) Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)) { glyph(); text() }
                        else Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)) { glyph(); text() }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(itemIndex) }),
                        contentAlignment = Alignment.Center) { slot() }
                }
            }
        }
    }
}
