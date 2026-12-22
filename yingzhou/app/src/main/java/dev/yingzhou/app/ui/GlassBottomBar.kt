package dev.yingzhou.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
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
 * 按键频率权重（夜航拇指热区）：高频入口格宽放大、低频收窄靠边。
 * 首页/导入源/阅读是主界面最高频，加宽到 1.14–1.22 倍；设置低频
 * 收窄到 .94 倍（常规屏仍 ≥48 触摸宽）；专区内同理（书架/剧场最宽）。
 * 「返回主页」标签四字需宽且是退出逃生口，贴右缘（右拇指落点）不收窄。
 * 逻辑顺序与索引不变（肌肉记忆 + 调用方 index 映射），只重排格宽与落位。
 */
private val NAV_FREQUENCY_WEIGHT = mapOf(
    "home" to 1.22f, "drama" to 1.14f, "reading" to 1.14f,
    "music" to 1.04f, "live" to .98f,
    "settings" to .94f,
    "书架" to 1.18f, "发现" to 1.10f, "书源" to .98f,
    "剧场" to 1.20f, "追剧" to 1.06f, "推荐" to 1.06f,
    "榜单" to 1.02f, "歌单" to 1.08f, "我的" to 1.00f,
    "返回主页" to 1.10f, "返回" to .96f,
)

/**
 * Shared navigation for all workspaces. System inset is supplied once by the owning screen.
 * 居中紧凑 dock（用户定：底部导航栏居中，主页/阅读/导入源/音乐共用同一组件）：
 * 船头形 dock + 频率加权格宽 + 选中航迹线，高频键更宽更好落、低频键收窄靠边，
 * 两侧留白透出内容；项数越少 dock 越窄、仍居中。与页头编号同源
 * （首页 01…设置 07，见 SectionChrome），底栏位置与页头编号一眼对位。
 */
@Composable
fun GlassBottomBar(selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
    style: String = "liquid", reading: Boolean = false, drama: Boolean = false,
    music: Boolean = false, rootFive: Boolean = false,
    hiddenRoot: Set<String> = emptySet()) {
    val rootItems = listOf(
        "home" to ("首页" to "home"), "drama" to ("导入源" to "film"), "live" to ("直播" to "live"),
        "reading" to ("阅读" to "book"),
        "music" to ("音乐" to "headphones"),
        "settings" to ("设置" to "settings"))
    // 三元组：频率权重 key / 标签 / 图标。专区项以标签为 key 查权重。
    val items: List<Triple<String, String, String>> = when {
        drama -> listOf(
            Triple("推荐", "精选", "compass"), Triple("剧场", "浏览", "film"),
            Triple("追剧", "收藏", "bookmark"), Triple("返回", "返回主页", "arrow"))
        // 阅读搜索不在底栏：点搜索进独立搜索界面（无底栏），底栏只留书架/发现/书源/返回主页。
        reading -> listOf(
            Triple("书架", "书架", "bookmark"), Triple("发现", "发现", "compass"),
            Triple("书源", "书源", "source"), Triple("返回主页", "返回主页", "arrow"))
        // 音乐与主页同 dock：四页签取 MusicZoneTab 的标签/图标（顺序即 ordinal），
        // 末位「返回主页」与阅读/导入源同口径（分隔线 + 箭头，退出动作不是页签）。
        music -> dev.yingzhou.app.music.MusicZoneTab.entries.map {
            Triple(it.label, it.label, it.icon)
        } + Triple("返回主页", "返回主页", "arrow")
        rootFive -> NavTabs.visible(hiddenRoot).map { key ->
            val (label, icon) = rootItems.first { it.first == key }.second
            Triple(key, label, icon)
        }
        else -> listOf(
            Triple("home", "首页", "home"), Triple("drama", "导入源", "film"),
            Triple("reading", "阅读", "book"), Triple("settings", "设置", "settings"))
    }
    val c = MaterialTheme.colorScheme
    // 系统关动画时底栏不滑行/回弹：指示器与图标直接落位（HIG 减少动效
    // 口径，位移去掉、选中信号靠面色/描边保留），颜色淡入保留。
    val reducedMotion = rememberYzReducedMotion()
    val spec = bottomBarSpec(style)
    // 船头 dock：左上大圆角、右下小切角，样式基准圆角派生（liquid 最张扬）。
    val shape = YzShape.prowDock(spec.radiusDp)
    val wallpaper = dev.yingzhou.app.ui.appearance.LocalWallpaperActive.current
    val dark = LocalThemeDark.current
    val treat = dev.yingzhou.app.ui.appearance.bottomBarTreatment(dark, style, wallpaper)
    // liquid 用 container 级（比卡片 surface 高一档），dock 浮在内容上分得开；
    // minimal 保持 surface 平贴。frosted 最高一档。
    val baseColor = when (style) {
        "frosted" -> c.surfaceContainerHigh
        "minimal" -> c.surface
        else -> c.surfaceContainer
    }
    // 沉浸玻璃：旧版近乎不透明（.98–1.0），dock 像一块实色板压在页面上。
    // 现在 liquid/frosted 真正透出氛围背景与滚动内容（无 backdrop blur，
    // 透度封顶在可读线内，靠底部暗角 + 描边 + 高光兜底）；minimal 仍实色平贴。
    val glassAlpha = when (style) {
        "minimal" -> treat.baseAlpha
        "frosted" -> if (dark) YzAlpha.frostedDark else YzAlpha.frostedLight
        else -> if (dark) YzAlpha.glassDark else YzAlpha.glassLight
    }
    val glass = yzGlassBrush(baseColor, c.primary, dark, glassAlpha)
    BoxWithConstraints(modifier.fillMaxWidth()
        // 两侧挖孔/曲面屏安全区：dock 居中后仍避开 displayCutout，两侧对称留边。
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .padding(start = YzChromeSpec.dockSideDp.dp, end = YzChromeSpec.dockSideDp.dp, bottom = NavLift.dp), contentAlignment = Alignment.Center) {
        val scale = LocalDensity.current.fontScale
        val baseCell = navDockCellDp(maxWidth.value, items.size, scale)
        // 频率加权格宽：总宽按权重和放大（高频键真实变宽），超可用宽时等比收窄不溢出。
        val weights = items.map { NAV_FREQUENCY_WEIGHT[it.first] ?: 1f }
        val desiredCells = baseCell * weights.sum()
        val availableCells = (maxWidth.value - 24f - 8f).coerceAtLeast(0f)
        val shrink = if (desiredCells > availableCells && desiredCells > 0f)
            availableCells / desiredCells else 1f
        val cellWidths = weights.map { (baseCell * it * shrink).dp }
        val width = cellWidths.fold(8.dp) { acc, w -> acc + w }
        val height = navigationHeight(scale).coerceAtLeast(spec.heightDp).dp
        // R9：「返回主页」是退出动作不是页签，不参与选中——专区模式末位
        // 永不作选中位，调用方误传末位索引时指示器钳到最后一个真页签。
        val selectableLast = if (drama || reading || music) items.lastIndex - 1 else items.lastIndex
        val index = selectedIndex.coerceIn(0, selectableLast)
        val targetX = cellWidths.take(index).fold(0.dp) { acc, w -> acc + w }
        // 优化17：选中指示器动画值只在布局阶段读（offset/layout lambda）。
        // 此前 `by` 在组合阶段读，切页弹簧逐帧重组整个底栏，与新页入场抢帧。
        val xState = animateDpAsState(targetX,
            if (reducedMotion) snap() else spring(dampingRatio = .94f, stiffness = 520f),
            label = "navSelection")
        val selWidthState = animateDpAsState(cellWidths[index],
            if (reducedMotion) snap() else spring(dampingRatio = .94f, stiffness = 520f),
            label = "navSelectionWidth")
        val lift = if (style == "minimal") spec.elevationDp else spec.elevationDp + 8
        Box(Modifier.width(width).height(height)
            .shadow(lift.dp, shape, clip = false,
                ambientColor = c.primary.copy(alpha = if (dark) .45f else .30f),
                spotColor = c.primary.copy(alpha = if (dark) .40f else .26f))
            .clip(shape).background(glass)
            // 渐变描边：顶缘受光白→底缘主色，dock 是玻璃件不是色板。
            .border(1.dp, yzEdgeBrush(dark, c.primary, c.outlineVariant), shape)
            .padding(horizontal = 4.dp, vertical = spec.insetDp.dp)) {
            if (style == "minimal") Box(Modifier.align(Alignment.BottomStart)
                .offset { IntOffset((xState.value + (selWidthState.value - 22.dp) / 2).roundToPx(), 0) }
                .width(22.dp).height(3.dp)
                .shadow(5.dp, YzShape.prowBadge, clip = false,
                    ambientColor = c.primary.copy(alpha = YzAlpha.glow),
                    spotColor = c.primary.copy(alpha = YzAlpha.glow))
                .clip(YzShape.prowBadge)
                .background(Brush.horizontalGradient(
                    listOf(c.primary, c.tertiary.copy(alpha = .30f)))))
            else if (style == "frosted") Box(Modifier.offset { IntOffset(xState.value.roundToPx(), 0) }.navAnimatedWidth(selWidthState).fillMaxHeight()
                .padding(horizontal = 3.dp)
                .shadow(YzElevation.selected, YzShape.prowControl, clip = false,
                    ambientColor = c.primary.copy(alpha = YzAlpha.glow),
                    spotColor = c.primary.copy(alpha = YzAlpha.glow))
                .clip(YzShape.prowControl)
                .background(Brush.linearGradient(listOf(
                    c.primary.copy(alpha = (treat.selectedContainerAlpha + .10f)
                        .coerceAtMost(1f)),
                    c.primary.copy(alpha = treat.selectedContainerAlpha * .72f))))
                .border(1.dp, yzSelectedEdgeBrush(c.primary), YzShape.prowControl))
            else {
                NavigationGlassSelection(Modifier.offset { IntOffset(xState.value.roundToPx(), 0) }.navAnimatedWidth(selWidthState).fillMaxHeight().padding(horizontal = 3.dp),
                    tint = c.primary, dark = dark,
                    motion = { if (cellWidths[index].value > 0f)
                        ((targetX - xState.value).value / cellWidths[index].value).coerceIn(-1f, 1f) else 0f })
                // 选中船头描边：玻璃透镜外再套签名形边框，选中位形状可读。
                Box(Modifier.offset { IntOffset(xState.value.roundToPx(), 0) }.navAnimatedWidth(selWidthState).fillMaxHeight()
                    .padding(horizontal = 3.dp)
                    .border(1.dp, c.primary.copy(alpha = if (dark) .42f else .34f),
                        YzShape.prowControl))
            }
            // 顶部水痕高光：船头侧起笔向右渐隐（旧版居中对称白线），
            // 玻璃更透后高光同步加强，dock 上沿的受光感才立得住。
            val highlight = if (style == "minimal") 0f
                else maxOf(treat.highlightAlpha, if (dark) .30f else .78f)
            if (highlight > 0f) Box(Modifier.align(Alignment.TopStart)
                .padding(start = 30.dp).fillMaxWidth(.42f).height(1.dp)
                .clip(YzShape.prowBadge)
                .background(Brush.horizontalGradient(listOf(
                    Color.White.copy(alpha = highlight), Color.Transparent))))
            // 斜向光泽带 + 底缘回落暗角：dock 上半受光、下半沉底，选中透镜在其上再亮一档。
            if (style != "minimal") {
                Box(Modifier.matchParentSize().background(yzSheenBrush(dark)))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .fillMaxHeight(.42f).background(Brush.verticalGradient(listOf(
                        Color.Transparent,
                        c.primary.copy(alpha = if (dark) .14f else .07f)))))
                // 船头水痕段锚在 dock 左上大圆角侧，与页头/卡片同识别点。
                Box(Modifier.align(Alignment.TopStart)
                    .padding(start = 18.dp, top = 3.dp).width(30.dp).height(3.dp)
                    .clip(YzShape.prowBadge)
                    .background(Brush.horizontalGradient(listOf(
                        c.primary.copy(alpha = .65f), Color.Transparent))))
            }
            Row(Modifier.fillMaxSize().selectableGroup()) {
                items.forEachIndexed { itemIndex, (_, title, name) ->
                    val returnHome = itemIndex == items.lastIndex && (drama || reading || music)
                    val selected = !returnHome && itemIndex == index
                    // 「返回主页」是退出动作不是页签：斜切水痕分隔与前键分开，
                    // 贴右缘拇指落点，避免误触当页签又方便逃生。
                    if (returnHome) Box(Modifier.width(2.dp).fillMaxHeight(.52f)
                        .align(Alignment.CenterVertically).rotate(12f)
                        .clip(YzShape.prowBadge)
                        .background(Brush.verticalGradient(listOf(
                            Color.Transparent,
                            c.outlineVariant.copy(alpha = (treat.borderAlpha + .18f).coerceAtMost(1f)),
                            Color.Transparent))))
                    // 优化17：每格独立组合，颜色/缩放动画只重组本格，
                    // 不再拖整个底栏逐帧重组。
                    GlassNavItem(
                        title = title,
                        displayTitle = if (returnHome && drama) "返回" else title,
                        glyphName = if (returnHome) "arrow"
                            else if (selected && "$name-filled" in YingzhouGlyphs.names) "$name-filled" else name,
                        selected = selected,
                        returnHome = returnHome,
                        width = if (returnHome) cellWidths[itemIndex] - 2.dp else cellWidths[itemIndex],
                        style = style,
                        reducedMotion = reducedMotion,
                        unselectedAlpha = treat.unselectedAlpha,
                        onClick = { onSelect(itemIndex) },
                    )
                }
            }
        }
    }
}

/** 选中指示器动画宽：只在测量阶段读动画值，不逐帧重组（优化17）。 */
private fun Modifier.navAnimatedWidth(state: State<Dp>): Modifier = layout { measurable, constraints ->
    val width = state.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
    val placeable = measurable.measure(
        constraints.copy(minWidth = width, maxWidth = width))
    layout(width, placeable.height) { placeable.place(0, 0) }
}

/**
 * 底栏单格（优化17 从 GlassBottomBar 抽出）：颜色/图标缩放/按压缩放
 * 动画在本格组合内读，逐帧只重组本格；缩放值再下沉图层阶段。
 */
@Composable
private fun GlassNavItem(
    title: String,
    displayTitle: String,
    glyphName: String,
    selected: Boolean,
    returnHome: Boolean,
    width: Dp,
    style: String,
    reducedMotion: Boolean,
    unselectedAlpha: Float,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val color by animateColorAsState(
        if (selected) c.primary else c.onSurface.copy(alpha = unselectedAlpha),
        label = "navInk")
    val glyphScale = animateFloatAsState(if (selected) 1.12f else 1f,
        if (reducedMotion) snap() else spring(dampingRatio = .8f, stiffness = 520f),
        label = "navGlyph")
    // 按压反馈：整格弹性收缩（与选中放大叠加），手指落点有回应。
    val itemSource = remember { MutableInteractionSource() }
    val itemPressed by itemSource.collectIsPressedAsState()
    // 焦点态（遥控/键盘）：落点格浮起+主色环，与选中指示器分开认。
    val itemFocused by itemSource.collectIsFocusedAsState()
    val itemScale = animateFloatAsState(
        when { itemPressed && !reducedMotion -> .90f; itemFocused && !reducedMotion -> 1.04f; else -> 1f },
        if (reducedMotion) snap() else spring(dampingRatio = .62f, stiffness = 640f),
        label = "navPress")
    Box(Modifier.width(width).fillMaxHeight()
        .graphicsLayer { scaleX = itemScale.value; scaleY = itemScale.value }
        .clip(YzShape.prowControl)
        .then(if (itemFocused) Modifier.border(2.dp, c.primary,
            YzShape.prowControl) else Modifier)
        .semantics { contentDescription = if (returnHome) "返回主页" else title }
        // R9：返回主页用 Role.Button 且无 selected 语义，
        // 读屏不会报「已选中页签」；真页签仍 Role.Tab+selected。
        .then(if (returnHome) Modifier.clickable(
            interactionSource = itemSource, indication = null,
            role = Role.Button, onClick = onClick)
        else Modifier.selectable(selected = selected,
            interactionSource = itemSource,
            indication = null, role = Role.Tab,
            onClick = onClick)),
        contentAlignment = Alignment.Center) {
        // 紧凑竖排：图标上、标签下、航迹线托底（预留高，切换不跳动）。
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(appGlyph(glyphName), null,
                Modifier.size(YzChromeSpec.dockIconDp.dp).graphicsLayer {
                    scaleX = glyphScale.value; scaleY = glyphScale.value
                }, tint = color)
            Text(displayTitle, color = color,
                style = MaterialTheme.typography.labelSmall.copy(
                    shadow = null,
                    letterSpacing = if (selected) .6.sp else .2.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Box(Modifier.width(20.dp).height(3.dp)
                .clip(YzShape.prowBadge)
                .then(if (selected && style != "minimal")
                    Modifier.background(Brush.horizontalGradient(
                        listOf(c.primary, c.tertiary.copy(alpha = .25f))))
                    else Modifier))
        }
    }
}
