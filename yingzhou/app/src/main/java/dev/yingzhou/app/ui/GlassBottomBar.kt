package dev.yingzhou.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.appearance.bottomBarSpec

/**
 * Shared navigation for all three workspaces. System inset is supplied once by the owning screen.
 * 居中紧凑 dock（用户定：底部导航栏居中，阅读/短剧/主页共用）：不再整宽等分，
 * 每键取自然格宽聚簇居中，两侧留白透出内容；项数越少 dock 越窄、仍居中。
 */
@Composable
fun GlassBottomBar(selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
    style: String = "liquid", reading: Boolean = false, drama: Boolean = false, rootFive: Boolean = false,
    hiddenRoot: Set<String> = emptySet()) {
    val rootItems = listOf(
        "home" to ("首页" to "home"), "recommend" to ("推荐" to "library"),
        "drama" to ("短剧" to "film"), "reading" to ("阅读" to "book"),
        "music" to ("音乐" to "headphones"), "html" to ("HTML" to "globe"),
        "settings" to ("设置" to "settings"))
    val items = if (drama) listOf("推荐" to "compass", "剧场" to "film", "追剧" to "bookmark", "返回主页" to "arrow")
        // 阅读搜索不在底栏：点搜索进独立搜索界面（无底栏），底栏只留书架/发现/书源/返回主页。
        else if (reading) listOf("书架" to "bookmark", "发现" to "compass", "书源" to "source", "返回主页" to "arrow")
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
    BoxWithConstraints(modifier.fillMaxWidth()
        // 两侧挖孔/曲面屏安全区：dock 居中后仍避开 displayCutout，两侧对称留边。
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .padding(start = 12.dp, end = 12.dp, bottom = NavLift.dp), contentAlignment = Alignment.Center) {
        val scale = LocalDensity.current.fontScale
        val cell = navDockCellDp(maxWidth.value, items.size, scale).dp
        val width = cell * items.size + 8.dp
        val height = navigationHeight(scale).coerceAtLeast(spec.heightDp).dp
        val index = selectedIndex.coerceIn(items.indices)
        val x by animateDpAsState(cell * index, spring(dampingRatio = .94f, stiffness = 520f), label = "navSelection")
        Box(Modifier.width(width).height(height).shadow(spec.elevationDp.dp, shape, clip = false)
            .clip(shape).background(base).border(spec.borderDp.dp, c.outlineVariant.copy(alpha = .45f), shape)
            .padding(horizontal = 4.dp, vertical = spec.insetDp.dp)) {
            if (style == "minimal") Box(Modifier.align(Alignment.BottomStart).offset(x + (cell - 18.dp) / 2)
                .width(18.dp).height(2.dp).background(c.primary, RoundedCornerShape(2.dp)))
            else if (style == "frosted") Box(Modifier.offset(x).width(cell).fillMaxHeight().padding(horizontal = 3.dp)
                .background(c.primary.copy(alpha = .14f), RoundedCornerShape(14.dp)))
            else NavigationGlassSelection(Modifier.offset(x).width(cell).fillMaxHeight().padding(horizontal = 3.dp),
                tint = c.primary, dark = LocalThemeDark.current,
                motion = if (cell.value > 0f) (index - x.value / cell.value).coerceIn(-1f, 1f) else 0f)
            // 顶部高光线：玻璃质感靠这一道，不靠加深描边。
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth(.92f).height(1.dp)
                .background(c.onSurface.copy(alpha = .07f), RoundedCornerShape(1.dp)))
            Row(Modifier.fillMaxSize().selectableGroup()) {
                items.forEachIndexed { itemIndex, (title, name) ->
                    val selected = itemIndex == index
                    val color by animateColorAsState(if (selected) c.primary else c.onSurfaceVariant, label = "navInk")
                    val returnHome = (drama && itemIndex == 3) || (reading && itemIndex == 3)
                    val displayTitle = if (returnHome && drama) "返回" else title
                    val glyphName = if (returnHome) "arrow"
                        else if (selected && "$name-filled" in YingzhouGlyphs.names) "$name-filled" else name
                    val glyphScale by animateFloatAsState(if (selected) 1.08f else 1f,
                        spring(dampingRatio = .8f, stiffness = 520f), label = "navGlyph")
                    val glyph: @Composable () -> Unit = {
                        Icon(appGlyph(glyphName), null,
                            Modifier.size(22.dp).scale(glyphScale), tint = color)
                    }
                    // 紧凑竖排：图标上、标签下，每键同宽聚簇，不再横排平铺拉长。
                    val slot: @Composable () -> Unit = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            glyph()
                            Text(displayTitle, color = color, fontSize = 11.sp, lineHeight = 14.sp,
                                style = MaterialTheme.typography.labelLarge.copy(shadow = null),
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1)
                        }
                    }
                    // 「返回主页」是退出动作不是页签：细分隔线与前三键分开，避免误触当页签。
                    if (returnHome) Box(Modifier.width(1.dp).fillMaxHeight(.52f)
                        .align(Alignment.CenterVertically)
                        .background(c.outlineVariant.copy(alpha = .5f), RoundedCornerShape(1.dp)))
                    Box(Modifier.width(if (returnHome) cell - 1.dp else cell).fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .semantics { contentDescription = if (returnHome) "返回主页" else title }
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(itemIndex) }),
                        contentAlignment = Alignment.Center) { slot() }
                }
            }
        }
    }
}
