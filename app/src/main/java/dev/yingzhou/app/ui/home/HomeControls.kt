package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val legibleInk = remember(configuredInk, background) {
        configuredInk.legibleOn(background)
    }
    // 点分类动态进入：选中底色/字色平滑过渡（系统减少动画直接落位），
    // 与下方卡片错峰入场同节奏，不再瞬变跳色。
    val reducedMotion = dev.yingzhou.app.ui.rememberYzReducedMotion()
    val animatedFill by androidx.compose.animation.animateColorAsState(
        fill, dev.yingzhou.app.ui.YzMotion.selection(reducedMotion),
        label = "categoryPillFill")
    val ink by androidx.compose.animation.animateColorAsState(
        legibleInk, dev.yingzhou.app.ui.YzMotion.selection(reducedMotion),
        label = "categoryPillInk")
    // 夜航：分类胶囊船头形（主题半径派生对角一大一小）。
    val shape = remember(d) { nightSailShape(d.n("tagRadiusDp").dp) }
    Surface(onClick=onClick, modifier=Modifier.widthIn(min=48.dp,max=240.dp)
        .semantics {
            this.selected = selected
            contentDescription = displayLabel
        }, shape=shape,
        color=animatedFill,contentColor=ink,shadowElevation=d.n("tagShadowDp").dp,
        border=if(width>0.dp && style!="underline") androidx.compose.foundation.BorderStroke(width,edge) else null) {
        Box(Modifier.heightIn(min=maxOf(48f,d.n("tagHeightDp")).dp).padding(horizontal=d.n("tagPaddingDp").dp),contentAlignment=Alignment.Center) {
            // 选中实心/描边之外带 ✓（主题 underline 档也一眼可辨）。
            Text(dev.yingzhou.app.ui.medialist.InnerPageRules.selectedLabel(displayLabel, selected),
                Modifier.padding(vertical=5.dp),fontSize=d.n("tagSp").sp,lineHeight=(d.n("tagSp")*1.35f).sp,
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
 * 首页船舱菜单（大升级 32）：旧七键快捷行（筛选/搜索/推送/接口/刷新/
 * 收藏/历史）整行占首屏，是「工具占首屏、片目被推后」的元凶之一。
 * 新骨架里搜索恒在分类轨右端、站源压大图下沿，其余低频动作收进
 * 分类轨右端的功能区面板一处（动作宫格+分类显示快捷调节），深滑后仍可达（分类轨吸顶）。
 * 菜单项与旧快捷行一一对应，功能一个不丢；筛选只在分类模式有
 * 筛选维度时出现，文案随展开状态切换。预览模式按钮可见但禁用，
 * 保证布局预览与真首页同构。
 */
@Composable
fun HomeCabinButton(
    source: String,
    group: String,
    filterVisible: Boolean,
    hasFilters: Boolean,
    onToggleFilter: () -> Unit,
    onSite: () -> Unit,
    onInterface: () -> Unit,
    onPush: () -> Unit,
    onHistory: () -> Unit,
    onFavorites: () -> Unit,
    onRefresh: () -> Unit,
    // 插件中心入口：装中心插件才传非空，未装菜单里不摆（重置路A）。
    onPluginCenter: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val sourceName = dev.yingzhou.app.data.FriendlySourceName.label(source, "未命名站源")
    val groupName = dev.yingzhou.app.data.FriendlySourceName.label(group, "当前接口")
    Box(modifier) {
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .background(c.surfaceContainerHigh.copy(alpha = .92f))
                .border(1.dp, c.outlineVariant.copy(alpha = .45f), CircleShape)
                .clickable(role = Role.Button, enabled = enabled) { expanded = true }
                .semantics { contentDescription =
                    if (onPluginCenter != null)
                        "功能区：插件中心、站源、接口、推送、刷新、收藏、历史、分类显示"
                    else "功能区：站源、接口、推送、刷新、收藏、历史、分类显示" },
            contentAlignment = Alignment.Center,
        ) {
            SvgIcon("more", null, tint = c.onSurface, size = 20.dp)
        }
        if (expanded) HomeFunctionSheet(
            sourceName = sourceName, groupName = groupName,
            filterVisible = filterVisible, hasFilters = hasFilters,
            onDismiss = { expanded = false },
            onToggleFilter = { expanded = false; onToggleFilter() },
            onSite = { expanded = false; onSite() },
            onInterface = { expanded = false; onInterface() },
            onPush = { expanded = false; onPush() },
            onHistory = { expanded = false; onHistory() },
            onFavorites = { expanded = false; onFavorites() },
            onRefresh = { expanded = false; onRefresh() },
            onPluginCenter = onPluginCenter?.let { open ->
                { expanded = false; open() }
            },
        )
    }
}

/**
 * 首页功能区（船舱菜单升级）：旧下拉菜单一列文字行，现为底部面板——
 * 当前站源/接口真值置顶，动作宫格（站源/接口/推送/刷新/收藏/历史/
 * 筛选/插件中心与旧菜单一一对应不丢），下接分类显示快捷调节
 * （进分类几卡一行、动态效果档位、分类小显示开关，与设置页
 * 「分类显示」同一真源，改完首页/分类页即时生效）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeFunctionSheet(
    sourceName: String,
    groupName: String,
    filterVisible: Boolean,
    hasFilters: Boolean,
    onDismiss: () -> Unit,
    onToggleFilter: () -> Unit,
    onSite: () -> Unit,
    onInterface: () -> Unit,
    onPush: () -> Unit,
    onHistory: () -> Unit,
    onFavorites: () -> Unit,
    onRefresh: () -> Unit,
    onPluginCenter: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember(context) { CategoryDisplayStore.get(context) }
    val prefs by store.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = dev.yingzhou.app.ui.YzShape.prowSheet,
        containerColor = c.surfaceContainerHigh,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("功能区", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, color = c.onSurface)
                Text("站源 $sourceName · 接口 $groupName",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            val actions = buildList {
                if (onPluginCenter != null) add(
                    Triple(dev.yingzhou.app.plugin.PluginCenterRules.ENTRY_ICON,
                        dev.yingzhou.app.plugin.PluginCenterRules.ENTRY_LABEL,
                        onPluginCenter))
                if (hasFilters) add(Triple("filter",
                    if (filterVisible) "收起筛选" else "展开筛选", onToggleFilter))
                add(Triple("source", "切换站源", onSite))
                add(Triple("interfaces", "切换接口", onInterface))
                add(Triple("push", "推送播放", onPush))
                add(Triple("refresh", "刷新站源", onRefresh))
                add(Triple("heart", "收藏", onFavorites))
                add(Triple("history", "历史", onHistory))
            }
            actions.chunked(4).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (icon, label, action) ->
                        Column(
                            Modifier.weight(1f).heightIn(min = 72.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface.copy(alpha = .55f))
                                .border(1.dp, c.outlineVariant.copy(alpha = .45f),
                                    RoundedCornerShape(16.dp))
                                .clickable(role = Role.Button) { action() }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SvgIcon(icon, null, tint = c.primary, size = 22.dp)
                            Text(label, fontSize = 12.sp, color = c.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(c.surface.copy(alpha = .55f))
                    .border(1.dp, c.outlineVariant.copy(alpha = .45f),
                        RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("分类显示", style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, color = c.onSurface)
                    Spacer(Modifier.weight(1f))
                    Text(prefs.statusLabel(), fontSize = 11.sp,
                        color = c.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                Text("进分类几卡一行", fontSize = 12.sp, color = c.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "跟随主题", 2 to "2 卡", 3 to "3 卡", 4 to "4 卡")
                        .forEach { (value, label) ->
                            FunctionChoiceChip(label, prefs.columnsPerRow == value,
                                Modifier.weight(1f)) {
                                store.update { it.copy(columnsPerRow = value) }
                            }
                        }
                }
                Text("动态效果", fontSize = 12.sp, color = c.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryMotionTier.entries.forEach { tier ->
                        FunctionChoiceChip(tier.label, prefs.motionTier == tier,
                            Modifier.weight(1f)) {
                            store.update { it.copy(motionTier = tier) }
                        }
                    }
                    FunctionChoiceChip(
                        if (prefs.showMiniCategories) "小显示开" else "小显示关",
                        prefs.showMiniCategories, Modifier.weight(1f)) {
                        store.update {
                            it.copy(showMiniCategories = !it.showMiniCategories)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FunctionChoiceChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.heightIn(min = 48.dp).clip(shape)
            .background(if (selected) c.primary else c.surfaceVariant.copy(alpha = .55f))
            .border(1.dp,
                if (selected) c.primary else c.outlineVariant.copy(alpha = .5f), shape)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton) { onClick() }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) c.onPrimary else c.onSurfaceVariant)
    }
}
