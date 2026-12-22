package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
    val stroke = d.tint("tagStroke", c.outlineVariant.copy(alpha = .55f))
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
 * 首页功能键簇（优化清单 04，2026-12-19 用户定）：整簇紧凑靠右、框体贴合内容
 * 不横贯；顺序 筛选｜搜索 推送 接口 刷新 收藏 历史——筛选靠在搜索旁边（簇的
 * 最左一个），不是贴屏幕最左；与搜索之间一道细分隔，选中填充态区分。搜索键
 * 2026-12-22 优化08 加入推送之前：顶部搜索胶囊滑下去就够不着，快捷行补同
 * 入口（同一搜索页/同一范围口径）。直播键已从本排删除（底栏直播区块保留）；
 * 「快捷」索引字删除（截断且冗余）。无筛选时（精选）筛选位以水痕占位，簇宽
 * 与各键位置不变，切换不跳版。
 */
@Composable
fun HomeSourceToolbar(source: String, group: String, count: Int,
    filterVisible: Boolean, hasFilters: Boolean,
    onToggleFilter: () -> Unit, onSite: () -> Unit, onInterface: () -> Unit,
    onPush: () -> Unit, onHistory: () -> Unit,
    onFavorites: () -> Unit, onRefresh: () -> Unit,
    onSearch: () -> Unit = {},
    showSource: Boolean = true) {
    val d = LocalHomeLayout.current.detail
    val sourceName = dev.yingzhou.app.data.FriendlySourceName.label(source, "未命名站源")
    val groupName = dev.yingzhou.app.data.FriendlySourceName.label(group, "当前接口")
    val displayCount = count.coerceAtLeast(0)
    val c = MaterialTheme.colorScheme
    val toolbarFill = c.surfaceVariant.copy(alpha = .38f)
    val toolbarBackground = toolbarFill.compositeOver(c.surface)
    val toolbarScroll = rememberScrollState()
    // 窄屏横滑后切回分类：筛选在簇最左可能被滑出视口，最小幅度滚回可见；
    // 正常宽度 scroll 恒 0，此效不触发、右簇不跳。
    LaunchedEffect(hasFilters) {
        if (hasFilters && toolbarScroll.value > 0) toolbarScroll.animateScrollTo(0)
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
        // 紧凑靠右聚簇：恒 7 格（含筛选占位），格宽上限 50dp、触控不低于 44dp
        // （360dp 屏内容宽约 328dp，七格约 44.5dp 刚好一排；更窄屏允许横滑，
        // 边缘渐隐提示）；框体夜航不对称圆弧（与分类胶囊同语言）+细描边+水痕。
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cell = minOf(50.dp, (maxWidth - 16.dp) / 7).coerceAtLeast(44.dp)
            val actionModifier = Modifier.width(cell).heightIn(min = 48.dp)
            val clusterShape = remember(d) { nightSailShape(14.dp) }
            Box(Modifier.align(Alignment.CenterEnd).widthIn(max = maxWidth)
                .clip(clusterShape)
                .background(toolbarFill)
                .border(1.dp, c.outlineVariant.copy(alpha = .55f), clusterShape)
                .homeToolbarScrollHint(toolbarScroll, toolbarBackground)) {
                // 水痕沉框底左下，与货架头/分类胶囊同源；纯装饰不挡触摸（先绘制）。
                NightWake(Modifier.align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 4.dp).width(46.dp).height(8.dp),
                    color = c.primary.copy(alpha = .45f))
                Row(Modifier.horizontalScroll(toolbarScroll)
                    .padding(horizontal = 5.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    // 左→右：筛选（簇最左、靠搜索）｜搜索 → 推送 → 接口 → 刷新 → 收藏 → 历史。
                    if (hasFilters) dev.yingzhou.app.ui.YzQuickAction(
                        "filter", "筛选", onToggleFilter, actionModifier.semantics {
                            selected = filterVisible
                        }, selected = filterVisible,
                        description = if (filterVisible) "收起二级分类" else "展开二级分类", compact = true)
                    else Box(actionModifier, contentAlignment = Alignment.Center) {
                        // 精选无筛选：水痕占位保簇宽与键位，右簇不跳。
                        NightWake(Modifier.width(26.dp).height(8.dp),
                            color = c.primary.copy(alpha = .32f))
                    }
                    // 筛选与搜索相邻略分隔。
                    Spacer(Modifier.width(2.dp))
                    Box(Modifier.width(1.dp).height(34.dp)
                        .background(c.outlineVariant.copy(alpha = .65f)))
                    Spacer(Modifier.width(2.dp))
                    dev.yingzhou.app.ui.YzQuickAction("search", "搜索", onSearch, actionModifier,
                        description = "搜索影片", compact = true)
                    dev.yingzhou.app.ui.YzQuickAction("push", "推送", onPush, actionModifier,
                        description = "推送播放", compact = true)
                    dev.yingzhou.app.ui.YzQuickAction("interfaces", "接口", onInterface, actionModifier,
                        description = "切换接口：$groupName", compact = true)
                    dev.yingzhou.app.ui.YzQuickAction("refresh", "刷新", onRefresh, actionModifier,
                        description = "刷新当前站源", compact = true)
                    dev.yingzhou.app.ui.YzQuickAction("heart", "收藏", onFavorites, actionModifier, compact = true)
                    dev.yingzhou.app.ui.YzQuickAction("history", "历史", onHistory, actionModifier, compact = true)
                }
            }
        }
    }
}
