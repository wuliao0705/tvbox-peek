package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.VodFilter
import androidx.compose.ui.graphics.Color
import dev.yingzhou.app.ui.SvgIcon

/** Compact category pill with a quiet selected fill; visual size stays independent of M3 defaults. */
@Composable
fun HomeCategoryPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val d = LocalHomeLayout.current.detail
    val style = d.s("tagStyle")
    val plain = d.tint("tagFill",c.surfaceVariant.copy(alpha = .55f))
    val accent = d.tint("activeFill", c.onSurface)
    val fill = if(selected && style=="fill") accent else plain
    val stroke = d.tint("tagStroke", c.outlineVariant.copy(alpha = 0f))
    val configuredWidth = d.n("tagBorderDp").dp
    val width = if (selected && style == "outline") {
        maxOf(1.dp, configuredWidth)
    } else {
        configuredWidth
    }
    val edge = if(selected && style=="outline") accent else stroke
    val displayLabel = label.trim().ifBlank { "未命名分类" }
    val configuredInk = if (selected) {
        d.tint("activeInk", if (style == "fill") c.surface else c.onSurface)
    } else {
        d.tint("tagInk", c.onSurfaceVariant)
    }
    val background = fill.compositeOver(c.surface)
    val ink = remember(configuredInk, background) {
        configuredInk.legibleOn(background)
    }
    // 夜航：分类胶囊船头形（主题半径派生对角一大一小）。
    val shape = remember(d) { nightSailShape(d.n("tagRadiusDp").dp) }
    Surface(onClick=onClick, modifier=Modifier.widthIn(min=48.dp,max=240.dp)
        .semantics {
            this.selected = selected
            contentDescription = displayLabel
        }, shape=shape,
        color=fill,contentColor=ink,shadowElevation=d.n("tagShadowDp").dp,
        border=if(width>0.dp && style!="underline") androidx.compose.foundation.BorderStroke(width,edge) else null) {
        Box(Modifier.heightIn(min=maxOf(48f,d.n("tagHeightDp")).dp).padding(horizontal=d.n("tagPaddingDp").dp),contentAlignment=Alignment.Center) {
            Text(displayLabel, Modifier.padding(vertical=5.dp),fontSize=d.n("tagSp").sp,lineHeight=(d.n("tagSp")*1.35f).sp,
                fontWeight=if(selected) FontWeight.SemiBold else FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
            if (style=="underline" && selected) {
                Spacer(
                    Modifier.align(Alignment.BottomCenter)
                        .width(22.dp)
                        .height(maxOf(2.dp, width + 1.dp))
                        .background(accent, RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}

/** Compatibility entry for older homepage callers. */
@Composable
fun InlineFilterPanel(filters: List<VodFilter>, selected: Map<String, String>,
    onPick: (String, String) -> Unit, onReset: () -> Unit) {
    VideoFilterPanel(filters, selected, onPick, onReset)
}

/**
 * 在视口边缘提示还有快捷操作可以横滑查看。
 * 滚动状态只在绘制阶段读取，手势过程中无需重组整排按钮。
 */
private fun Modifier.homeToolbarScrollHint(
    scroll: ScrollState,
    background: Color,
): Modifier = drawWithCache {
    val band = minOf(14.dp.toPx(), size.width / 3f).coerceAtLeast(1f)
    val transparent = background.copy(alpha = 0f)
    val edgeColor = background.copy(alpha = .88f)
    val left = Brush.horizontalGradient(
        colors = listOf(edgeColor, transparent),
        startX = 0f,
        endX = band,
    )
    val right = Brush.horizontalGradient(
        colors = listOf(transparent, edgeColor),
        startX = size.width - band,
        endX = size.width,
    )
    val rtl = layoutDirection == LayoutDirection.Rtl
    onDrawWithContent {
        drawContent()
        val backward = scroll.canScrollBackward
        val forward = scroll.canScrollForward
        if (if (rtl) forward else backward) {
            drawRect(brush = left)
        }
        if (if (rtl) backward else forward) {
            drawRect(brush = right)
        }
    }
}

/**
 * 首页快捷入口：右靠胶囊聚簇（筛选/历史/收藏/接口/刷新/直播/推送），全部可见、不用猜图标。
 * 用户定：下方功能键多位于右方、不要平铺——不再整宽等分拉开，每键自然宽收进
 * 右侧一枚胶囊，左侧水痕索引；搜索只留页眉宽胶囊一处，键序低频左、高频右，
 * 筛选在分类模式下占簇尾（最右拇指位）并带选中态。
 */
@Composable
fun HomeSourceToolbar(source: String, group: String, count: Int,
    filterVisible: Boolean, hasFilters: Boolean,
    onToggleFilter: () -> Unit, onSite: () -> Unit, onInterface: () -> Unit,
    onSearch: () -> Unit, onPush: () -> Unit, onHistory: () -> Unit,
    onFavorites: () -> Unit, onRefresh: () -> Unit, onLive: () -> Unit = {},
    showSource: Boolean = true) {
    val d = LocalHomeLayout.current.detail
    val liveVisible = dev.yingzhou.app.convenience.ZoneVisibilityStore(
        androidx.compose.ui.platform.LocalContext.current)
        .visible(dev.yingzhou.app.convenience.Zones.LIVE)
    val sourceName = dev.yingzhou.app.data.FriendlySourceName.label(source, "未命名站源")
    val groupName = dev.yingzhou.app.data.FriendlySourceName.label(group, "当前接口")
    val displayCount = count.coerceAtLeast(0)
    val c = MaterialTheme.colorScheme
    val toolbarFill = c.surfaceVariant.copy(alpha = .38f)
    val toolbarBackground = toolbarFill.compositeOver(c.surface)
    val toolbarScroll = key(hasFilters, liveVisible) {
        rememberScrollState()
    }
    Column(Modifier.fillMaxWidth()) {
        if (showSource) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(
                role = Role.Button,
                onClickLabel = "切换站源并查看完整名称",
                onClick = onSite,
            )
                .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(sourceName, modifier = Modifier.semantics { contentDescription = "当前站源：$sourceName，点击切换并查看完整名称" },
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = d.n("sourceSp").sp, lineHeight = (d.n("sourceSp") * 1.32f).sp),
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("切换站源 · $displayCount 部", style = MaterialTheme.typography.labelSmall.copy(fontSize = d.n("sourceMetaSp").sp, lineHeight = (d.n("sourceMetaSp") * 1.36f).sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                SvgIcon("down", null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
        }
        // 右靠聚簇：自然格宽不超过 52dp，窄屏保持 48dp 触控区并允许横滑。
        // 按键重排（拇指热区）：低频靠左、高频靠右——推送/直播/接口/刷新在左，
        // 收藏/历史贴右端，分类模式下「筛选」占最右（当下最高频）。
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val keyCount = 5 + (if (hasFilters) 1 else 0) + (if (liveVisible) 1 else 0)
            val cell = minOf(52.dp, (maxWidth - 8.dp) / keyCount).coerceAtLeast(48.dp)
            val actionModifier = Modifier.width(cell).heightIn(min = 48.dp)
            // 左侧留白不再空着：水痕斜线 + 「快捷」索引小字，与货架编号同源。
            Column(Modifier.align(Alignment.CenterStart).padding(start = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("快捷", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                    color = c.onSurfaceVariant)
                NightWake(Modifier.width(40.dp).height(8.dp), color = c.primary.copy(alpha = .7f))
            }
            Row(Modifier.align(Alignment.CenterEnd)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 8.dp))
                .background(toolbarFill)
                .homeToolbarScrollHint(toolbarScroll, toolbarBackground)
                .horizontalScroll(toolbarScroll)
                .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically) {
                // 左→右：推送（最低频）→ 直播 → 接口 → 刷新 → 收藏 → 历史 → 筛选（最右拇指位）。
                dev.yingzhou.app.ui.YzQuickAction("push", "推送", onPush, actionModifier,
                    description = "推送播放", compact = true)
                if (liveVisible) dev.yingzhou.app.ui.YzQuickAction("live", "直播", onLive, actionModifier,
                    description = "直播专区", compact = true)
                dev.yingzhou.app.ui.YzQuickAction("interfaces", "接口", onInterface, actionModifier,
                    description = "切换接口：$groupName", compact = true)
                dev.yingzhou.app.ui.YzQuickAction("refresh", "刷新", onRefresh, actionModifier,
                    description = "刷新当前站源", compact = true)
                dev.yingzhou.app.ui.YzQuickAction("heart", "收藏", onFavorites, actionModifier, compact = true)
                dev.yingzhou.app.ui.YzQuickAction("history", "历史", onHistory, actionModifier, compact = true)
                if (hasFilters) dev.yingzhou.app.ui.YzQuickAction(
                    "filter", "筛选", onToggleFilter, actionModifier.semantics {
                        selected = filterVisible
                    }, selected = filterVisible,
                    description = if (filterVisible) "收起二级分类" else "展开二级分类", compact = true)
            }
        }
    }
}
