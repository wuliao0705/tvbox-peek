package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import dev.yingzhou.app.ui.yzEnterStagger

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
        Box(Modifier.heightIn(min=40.dp).padding(horizontal=d.n("tagPaddingDp").coerceIn(8.0,14.0).dp),contentAlignment=Alignment.Center) {
            // 选中实心/描边之外带 ✓（主题 underline 档也一眼可辨）。
            Text(dev.yingzhou.app.ui.medialist.InnerPageRules.selectedLabel(displayLabel, selected),
                Modifier.padding(vertical=5.dp),fontSize=d.n("tagSp").coerceIn(12.0,13.5).sp,lineHeight=(d.n("tagSp").coerceIn(12.0,13.5)*1.35f).sp,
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
 * 首页功能区右靠横滑条（2026-12-25 哥哥定：大部分往右边
 * 靠，左右滑动后使用更里面的功能，按使用频率排）：条子贴右
 * 占宽八成，高频键先露——搜索/筛选/历史/收藏/刷新，
 * 左滑露出接口/推送/py书架，边缘渐隐提示还能滑、滑到头
 * 消失，吸附惯性自然。点哪个进哪个功能页面；筛选展开/收起
 * 下方二级分类，展开时选中态（主题 primary 填充，粉色主题
 * 下即截图的红底白图标）。py 书架独立键，不放历史里。
 * 图标适配（2026-12-25 哥哥定）：每键彩色渐变圆角图标块+白色
 * 图形（YzFunctionKey/YzIconKind 固定配色），全行同一键框
 * （[HomeFunctionSheetRules.KEY_TILE_DP]），图形等比不拉伸；
 * 选中态图标块光晕+标签主色加粗，禁用降饱和，不与文字挤压。
 */
@Composable
fun HomeFunctionRow(
    filterVisible: Boolean,
    hasFilters: Boolean,
    onToggleFilter: () -> Unit,
    onSearch: () -> Unit,
    onPush: () -> Unit,
    onInterface: () -> Unit,
    onRefresh: () -> Unit,
    onFavorites: () -> Unit,
    onHistory: () -> Unit,
    onPyShelf: () -> Unit = {},
    // 左侧当前源显示（哥哥定）：当前站源名/接口名 + 下拉箭头，
    // 点击进站源选择可选不同站源；长名省略，不挤功能键。
    sourceName: String = "",
    sourceGroup: String = "",
    onOpenSource: () -> Unit = {},
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val actionOf: (HomeFunctionSheetRules.Action) -> () -> Unit = { action ->
        when (action) {
            HomeFunctionSheetRules.Action.FILTER -> onToggleFilter
            HomeFunctionSheetRules.Action.SEARCH -> onSearch
            HomeFunctionSheetRules.Action.PUSH -> onPush
            HomeFunctionSheetRules.Action.INTERFACE -> onInterface
            HomeFunctionSheetRules.Action.REFRESH -> onRefresh
            HomeFunctionSheetRules.Action.FAVORITES -> onFavorites
            HomeFunctionSheetRules.Action.HISTORY -> onHistory
            HomeFunctionSheetRules.Action.PY_SHELF -> onPyShelf
        }
    }
    val listState = rememberLazyListState()
    val canScrollBackward by remember {
        derivedStateOf { listState.canScrollBackward }
    }
    val canScrollForward by remember {
        derivedStateOf { listState.canScrollForward }
    }
    // 左侧当前源胶囊 + 右靠横滑条：源槽固定 88dp，功能条占余宽
    // （上限八成），键槽恒 48 不被源名挤小，高频键仍先露。
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val stripWidth = HomeFunctionSheetRules
            .stripWidthDp(maxWidth.value.toInt()).dp
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(
                HomeFunctionSheetRules.SOURCE_GAP_DP.dp),
        ) {
            FunctionRowSourceCapsule(
                sourceName = sourceName,
                sourceGroup = sourceGroup,
                enabled = enabled,
                onClick = onOpenSource,
                modifier = Modifier.width(
                    HomeFunctionSheetRules.SOURCE_SLOT_DP.dp),
            )
        Box(
            Modifier.width(stripWidth)
                .clip(RoundedCornerShape(12.dp))
                .background(c.surfaceContainerHigh.copy(alpha = .72f))
                .border(1.dp, c.outlineVariant.copy(alpha = .4f),
                    RoundedCornerShape(12.dp)),
        ) {
            LazyRow(
                state = listState,
                flingBehavior = dev.yingzhou.app.ui.rememberYzSnapFling(listState),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalAlignment = Alignment.Top,
            ) {
                itemsIndexed(HomeFunctionSheetRules.rowActions(),
                    key = { _, action -> action.name }) { index, action ->
                    val selected = action == HomeFunctionSheetRules.Action.FILTER &&
                        HomeFunctionSheetRules.filterSelected(hasFilters, filterVisible)
                    val keyEnabled = enabled &&
                        (action != HomeFunctionSheetRules.Action.FILTER ||
                            HomeFunctionSheetRules.filterEnabled(hasFilters))
                    // 八键彩色渐变图标块（每键固定配色）+ 入场错峰；
                    // 筛选展开=选中态（图标块光晕+标签主色加粗）。
                    dev.yingzhou.app.ui.YzFunctionKey(
                        kind = action.kind, glyph = action.icon,
                        label = action.label, a11y = action.a11y,
                        selected = selected, enabled = keyEnabled,
                        tileSize = HomeFunctionSheetRules.KEY_TILE_DP.dp,
                        modifier = Modifier.width(
                            HomeFunctionSheetRules.KEY_SLOT_DP.dp)
                            .yzEnterStagger(index),
                    ) { actionOf(action)() }
                }
            }
            // 边缘渐隐提示还能滑：右渐隐=里面还有低频键，
            // 左渐隐=已滑过高频区能往回滑；滑到头对应侧消失。
            val fadeColor = c.surfaceContainerHigh.copy(alpha = .92f)
            if (HomeFunctionSheetRules.showStartFade(canScrollBackward)) {
                Box(Modifier.align(Alignment.CenterStart)
                    .width(HomeFunctionSheetRules.EDGE_FADE_DP.dp)
                    .height(62.dp)
                    .background(Brush.horizontalGradient(
                        listOf(fadeColor, Color.Transparent))))
            }
            if (HomeFunctionSheetRules.showEndFade(canScrollForward)) {
                Box(Modifier.align(Alignment.CenterEnd)
                    .width(HomeFunctionSheetRules.EDGE_FADE_DP.dp)
                    .height(62.dp)
                    .background(Brush.horizontalGradient(
                        listOf(Color.Transparent, fadeColor))))
            }
        }
        }
    }
}

/**
 * 功能行左侧当前源胶囊（紧凑版站源胶囊）：首字座 + 当前站源名/
 * 接口名两行省略 + 下拉箭头，高与功能条齐平（62dp），
 * 点击进站源选择页可选不同站源。样式与顶部站源胶囊同语言、
 * 与功能条同面同圆角，真机与预览一致。
 */
@Composable
private fun FunctionRowSourceCapsule(
    sourceName: String,
    sourceGroup: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val displaySite = sourceName.trim().ifBlank { "选择站源" }
    val meta = HomeRules.siteCapsuleMeta(displaySite, sourceGroup)
        .ifBlank { "当前源" }
    val shape = RoundedCornerShape(12.dp)
    // 88dp 窄槽竖排：首字座+下拉箭头一行，源名/接口名两行省略，
    // 横排会把源名挤到只剩两字。
    Column(
        modifier.height(62.dp).clip(shape)
            .background(c.surfaceContainerHigh.copy(alpha = .72f))
            .border(1.dp, c.outlineVariant.copy(alpha = .4f), shape)
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .semantics {
                contentDescription =
                    "当前站源：$displaySite，$meta，点击选择不同站源"
            }
            .padding(start = 7.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(22.dp).clip(RoundedCornerShape(8.dp))
                    .background(Brush.linearGradient(listOf(
                        Color.hsl(dev.yingzhou.app.ui.YzIconKind.INTERFACE.startHue, .78f, .55f),
                        Color.hsl(dev.yingzhou.app.ui.YzIconKind.INTERFACE.endHue, .78f, .46f)))),
                contentAlignment = Alignment.Center,
            ) {
                Text(displaySite.take(1), color = Color.White,
                    fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                    maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            SvgIcon("down", null, Modifier.size(16.dp),
                tint = c.onSurfaceVariant)
        }
        Text(displaySite, fontSize = 11.5.sp, lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold, color = c.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(meta, fontSize = 10.sp, lineHeight = 12.sp,
            color = c.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 三点（···）溢出键：首页已有功能行，三点不再重复弹功能区，
 * 只留真正溢出项——分类显示调节（几卡一行/动态效果/
 * 分类小显示），与设置页同一真源即时生效。
 */
@Composable
fun HomeCategoryDisplayButton(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                .background(c.surfaceContainerHigh.copy(alpha = .92f))
                .border(1.dp, c.outlineVariant.copy(alpha = .45f), RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, enabled = enabled) { expanded = true }
                .semantics { contentDescription = "分类显示：几卡一行、动态效果、分类小显示" },
            contentAlignment = Alignment.Center,
        ) {
            dev.yingzhou.app.ui.YzGlassIconTile(
                kind = dev.yingzhou.app.ui.YzIconKind.MORE,
                size = dev.yingzhou.app.ui.YzIconTileSize.standard)
        }
        if (expanded) HomeCategoryDisplaySheet { expanded = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeCategoryDisplaySheet(onDismiss: () -> Unit) {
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
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("分类显示", fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    color = c.onSurface)
                Spacer(Modifier.weight(1f))
                Text(prefs.statusLabel(), fontSize = 11.sp,
                    color = c.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            FunctionSegmentRow("几卡一行") {
                HomeFunctionSheetRules.columnOptions.forEach { (value, label) ->
                    FunctionSegment(label, prefs.columnsPerRow == value,
                        Modifier.weight(1f)) {
                        store.update { it.copy(columnsPerRow = value) }
                    }
                }
            }
            FunctionSegmentRow("动态效果") {
                HomeFunctionSheetRules.motionOptions.forEach { (tier, label) ->
                    FunctionSegment(label, prefs.motionTier == tier,
                        Modifier.weight(1f)) {
                        store.update { it.copy(motionTier = tier) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("分类小显示", fontSize = 12.sp,
                    fontWeight = FontWeight.Medium, color = c.onSurface)
                Spacer(Modifier.width(8.dp))
                Text("首页大图下方小图块", fontSize = 11.sp,
                    color = c.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                dev.yingzhou.app.ui.YzSwitch(
                    checked = HomeFunctionSheetRules
                        .miniCategoriesDefaultOn(prefs),
                    onCheckedChange = { on ->
                        store.update { it.copy(showMiniCategories = on) }
                    })
            }
        }
    }
}

/** 分类显示一行：左侧行名固定宽，右侧分段控件占满。 */
@Composable
private fun FunctionSegmentRow(
    label: String,
    content: @Composable RowScope.() -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            color = c.onSurface, modifier = Modifier.width(58.dp), maxLines = 1)
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .background(c.surfaceVariant.copy(alpha = .45f))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            content = content,
        )
    }
}

/** 分段控件的一段：选中主色填充，未选透明，小高紧凑。 */
@Composable
private fun FunctionSegment(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.heightIn(min = 40.dp).clip(shape)
            .background(if (selected) c.primary else c.surface.copy(alpha = 0f))
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton) { onClick() }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) c.onPrimary else c.onSurfaceVariant)
    }
}
