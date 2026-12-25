package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.themes.ThemeLibrary
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.home.*
import dev.yingzhou.app.ui.appearance.*
import kotlin.math.roundToInt

/** Controls and preview share a draft. Only explicit gestures commit to the home store. */
@Composable
internal fun HomeThemeScreen(nav: StudioNav, homeVm: HomeViewModel) {
    val context = LocalContext.current
    val store = remember(context) { HomeThemeStore.get(context) }
    val persisted by store.state.collectAsState()
    val library by remember(context) { ThemeLibrary.get(context) }.state.collectAsState()
    val current = library.themes.firstOrNull { it.key == library.active }
    val appearance by remember(context) { AppearanceStore.get(context) }.state.collectAsState()
    val actualDark = dev.yingzhou.app.ui.appearance.appearanceIsDarkAt(appearance.themeMode, isSystemInDarkTheme(), java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
    val snack = remember { SnackbarHostState() }
    var full by rememberSaveable { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf(LayoutSection.PLAN) }
    var zoom by rememberSaveable { mutableStateOf(false) }
    val initial = rememberSaveable(library.active) { persisted.toJson() }
    var editor by remember(initial) { mutableStateOf(LayoutEditor(HomeLayoutSpec.parse(initial), persisted, target = section.anchor)) }
    LaunchedEffect(persisted) {
        if (store.state.value == persisted && persisted != editor.saved)
            editor = LayoutEditor(editor.original, persisted, target = editor.target)
    }
    fun apply(next: LayoutEditor) {
        if (next.saved != editor.saved) store.update { next.saved }
        editor = next
    }
    fun update(next: HomeLayoutSpec, focus: String, commit: Boolean) {
        val moving = editor.move(next, focus)
        if (commit) apply(moving.commit()) else editor = moving
    }
    val edit = editor.current
    val c = MaterialTheme.colorScheme
    val banners by homeVm.banners.collectAsState()
    val filters by homeVm.filters.collectAsState()
    val mode by homeVm.mode.collectAsState()
    val previewPane: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.clipToBounds()) {
            LiveHomePreview(current, homeVm, actualDark, editor.shown, editor.target, compact = true)
        }
    }
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (editor.comparing) "进入时的布局" else if (editor.draft != null) "松手保存" else "实时预览",
                    Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold, color = c.primary)
                TextButton(onClick = { editor = editor.copy(comparing = !editor.comparing) },
                    enabled = editor.original != edit || editor.comparing) { Text(if (editor.comparing) "看调整后" else "看原样") }
                TextButton({ apply(editor.undo()) }, enabled = editor.history.isNotEmpty() || editor.draft != null) {
                    Icon(appGlyph("undo"), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("撤销")
                }
                TextButton({ resetting = true }, enabled = edit != HomeLayoutSpec()) { Text("恢复默认") }
            }
            // 状态一目了然：改没改、能撤销几步、是否已保存一行说清。
            Text(when {
                    editor.draft != null -> "调整中，松手自动保存"
                    edit == editor.original -> "与进入时布局相同 · 已保存"
                    else -> "已调整 · 自动保存" +
                        if (editor.history.isNotEmpty()) " · 可撤销 ${editor.history.size} 步" else ""
                },
                Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = if (edit == editor.original && editor.draft == null)
                    c.onSurfaceVariant else c.primary)
            Spacer(Modifier.height(2.dp))
            ScrollableTabRow(selectedTabIndex = section.ordinal, edgePadding = 0.dp,
                containerColor = Color.Transparent, contentColor = c.primary) {
                LayoutSection.entries.forEach { group ->
                    Tab(selected = section == group, onClick = {
                        section = group
                        editor = editor.copy(target = group.anchor, comparing = false, draft = null)
                    }, text = {
                        // 改过的节打点，扫标签就知道动过哪里。
                        Text(group.label + if (sectionModified(group, edit, editor.original)) " ·" else "",
                            maxLines = 1)
                    }, unselectedContentColor = c.onSurfaceVariant)
                }
            }
            key(section) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = SettingsVisualRules.PAGE_TOP_DP.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp)) {
                    if (section == LayoutSection.HERO && banners.isEmpty()) StudioNote("当前首页暂无轮播内容，设置会保留。")
                    if (section == LayoutSection.FILTERS && (mode != HomeViewModel.Mode.CATEGORY || filters.isEmpty()))
                        StudioNote("当前首页未展示二级筛选，可在首页进入带筛选的分类后预览。")
                    if (section == LayoutSection.FILTERS)
                        StudioNote("筛选位置/布局/列数在此调，颜色在配色节。")
                    if (section == LayoutSection.PLAN)
                        StudioNote("沉浸背景铺满主界面。")
                    if (section == LayoutSection.TAGS)
                        StudioNote("分类小显示在大图下方。")
                    LayoutControls(section, edit, current?.manifest?.name ?: "当前主题", ::update)
                    HomeFineTune(section, edit, ::update)
                    if (section != LayoutSection.PLAN &&
                        sectionModified(section, edit, editor.original)) {
                        TextButton(onClick = {
                            update(restoreSection(section, edit, editor.original),
                                section.anchor, true)
                        }) { Text("本节恢复进入时") }
                    }
                }
            }
        }
    }
    StudioFrame(nav, snack, actions = {
        IconButton({ zoom = !zoom }) {
            Icon(appGlyph(if (zoom) "collapse" else "expand"), if (zoom) "缩小预览" else "加大预览")
        }
        TextButton({ full = true }) {
            Icon(appGlyph("fullscreen"), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("全屏")
        }
    }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth >= 590.dp && (maxWidth > maxHeight || maxWidth >= 700.dp)) {
                Row(Modifier.fillMaxSize()) {
                    previewPane(Modifier.weight(if (zoom) 1.24f else 1f).fillMaxHeight())
                    Spacer(Modifier.width(2.dp))
                    controls(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                val height = (maxHeight * (if (zoom) .60f else .42f)).coerceAtMost(
                    (maxHeight - 216.dp).coerceAtLeast(maxHeight * .23f))
                Column(Modifier.fillMaxSize()) {
                    previewPane(Modifier.fillMaxWidth().height(height))
                    Spacer(Modifier.height(2.dp))
                    controls(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
    if (full) ThemePreviewDialog(current, homeVm, onDismiss = { full = false }, layout = editor.shown,
        focus = editor.target, initialDark = actualDark)
    if (resetting) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "恢复默认布局？",
        body = "将恢复默认叠层布局，保留主题。可撤销这次调整。",
        confirmLabel = "恢复默认",
        onConfirm = { resetting = false; update(HomeLayoutSpec(), "top", true) },
        onDismiss = { resetting = false })
}

// 功能设计升级（37H）：按节判断「相对进入时改过没有」，标签打点、
// 本节可一键恢复进入时，不必整页恢复默认。只读比较，不改数据逻辑。
private fun sectionModified(section: LayoutSection, edit: HomeLayoutSpec,
    original: HomeLayoutSpec): Boolean {
    val topLevel = when (section) {
        LayoutSection.PLAN -> edit.id != original.id ||
            edit.homeForm != original.homeForm ||
            edit.homeShowHistory != original.homeShowHistory ||
            edit.homeShowCategories != original.homeShowCategories
        LayoutSection.HERO -> edit.heroStyle != original.heroStyle ||
            edit.heroHeightDp != original.heroHeightDp
        LayoutSection.CARDS -> edit.cardStyle != original.cardStyle ||
            edit.gridColumns != original.gridColumns
        LayoutSection.TYPE -> edit.fontScale != original.fontScale ||
            edit.radiusDp != original.radiusDp || edit.borderWidthDp != original.borderWidthDp
        else -> false
    }
    if (topLevel) return true
    val a = edit.detail.json(); val b = original.detail.json()
    return section.keys.any { key -> a.opt(key)?.toString() != b.opt(key)?.toString() }
}

private fun restoreSection(section: LayoutSection, edit: HomeLayoutSpec,
    original: HomeLayoutSpec): HomeLayoutSpec {
    var detail = edit.detail
    val source = original.detail.json()
    section.keys.forEach { key ->
        detail = detail.edit(key, if (source.has(key)) source.opt(key) else null)
    }
    val base = edit.copy(detail = detail)
    return when (section) {
        LayoutSection.PLAN -> base.copy(homeForm = original.homeForm,
            homeShowHistory = original.homeShowHistory,
            homeShowCategories = original.homeShowCategories)
        LayoutSection.HERO -> base.copy(heroStyle = original.heroStyle,
            heroHeightDp = original.heroHeightDp)
        LayoutSection.CARDS -> base.copy(cardStyle = original.cardStyle,
            gridColumns = original.gridColumns)
        LayoutSection.TYPE -> base.copy(fontScale = original.fontScale,
            radiusDp = original.radiusDp, borderWidthDp = original.borderWidthDp)
        else -> base
    }
}

internal typealias LayoutChange = (HomeLayoutSpec, String, Boolean) -> Unit

@Composable
private fun LayoutControls(group: LayoutSection, s: HomeLayoutSpec, title: String, change: LayoutChange) {
    fun edit(value: HomeLayoutSpec, done: Boolean = true) = change(value.copy(id = "custom"), group.anchor, done)
    when (group) {
        LayoutSection.PLAN -> {
            // 33 条：取消糊涂「默认首页」，统一方案列表；每方案带结构缩略图，
            // 点选上方实时预览立刻变，当前方案标「使用中」。
            Text("首页方案 · $title", style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            StudioNote("当前：${HomeThemeOptions.heroes.labelFor(s.heroStyle)} · " +
                "${HomeThemeOptions.cards.labelFor(s.cardStyle)} · ${s.columnsForViewport(390f)} 列" +
                if (s.id == "custom") " · 自定义" else "")
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeThemeOptions.presets.forEach { p ->
                    val glyph = when (p.id) { "cinema-banner", "immersive-home" -> "crop"; "clean-library", "carousel-trio" -> "grid"; else -> "layers" }
                    LayoutOption(p.title, appGlyph(glyph), s.id == p.id,
                        p.description + if (s.id == p.id) " · 使用中" else "",
                        thumb = { LayoutThumb(p.layout) }) { change(p.layout, "top", true) }
                }
            }
            StudioNote("点方案即预览，松手保存；撤销在预览下方。")
            // 首页形态（路C）：主题包 homeForm 同一字段，这里切换即
            // 改当前布局形态；沉浸形态可单独关历史/分类区。
            Text("首页形态", style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            LayoutSwitch(dev.yingzhou.app.ui.home.HomeThemeOptions.forms, s.homeForm) {
                edit(s.copy(homeForm = it))
            }
            if (s.isImmersiveHome) {
                LayoutSwitch(listOf(
                    dev.yingzhou.app.ui.home.HomeThemeOption("on", "历史观看开"),
                    dev.yingzhou.app.ui.home.HomeThemeOption("off", "历史观看关"),
                ), if (s.homeShowHistory) "on" else "off") {
                    edit(s.copy(homeShowHistory = it == "on"))
                }
                LayoutSwitch(listOf(
                    dev.yingzhou.app.ui.home.HomeThemeOption("on", "全部分类开"),
                    dev.yingzhou.app.ui.home.HomeThemeOption("off", "全部分类关"),
                ), if (s.homeShowCategories) "on" else "off") {
                    edit(s.copy(homeShowCategories = it == "on"))
                }
                StudioNote("沉浸大图下接历史、分类与三列卡片。")
            } else if (s.isCarouselHome) {
                StudioNote("轮播三列：两侧露边轮播显示前后片目，卡片恒三列（宽屏增列）。")
            }
        }
        LayoutSection.HERO -> {
            if (s.isImmersiveHome) {
                // 沉浸形态恒全屏大图（高度按屏高占比），轮播样式/高度
                // 在此形态不渲染，不摆选了不生效的假选择。
                StudioNote("沉浸大图形态固定全屏主视觉，高度随屏幕自适应；切回经典货架或轮播三列后可换轮播样式。")
            } else {
                // 轮播形态无轮播/影院通栏会被归一为沉浸通栏，不摆。
                val heroOptions = if (s.isCarouselHome)
                    HomeThemeOptions.heroes.filter { it.value !in setOf("none", "cinema") }
                else HomeThemeOptions.heroes
                LayoutSwitch(heroOptions, s.heroStyle) { edit(s.copy(heroStyle = it)) }
                if (s.heroStyle != "none") PreciseRange("轮播高度", s.heroHeightDp.toFloat(), 140.0, 460.0, 1.0,
                    "${s.heroHeightDp} dp", { edit(s.copy(heroHeightDp = HomeLayoutSpec().heroHeightDp)) }) { v, done ->
                    edit(s.copy(heroHeightDp = v.toInt()), done)
                } else StudioNote("轮播已关闭，切换样式后可继续调节。")
            }
        }
        LayoutSection.CARDS -> {
            LayoutSwitch(HomeThemeOptions.cards, s.cardStyle) { edit(s.copy(cardStyle = it)) }
            if (s.homeForm != dev.yingzhou.app.ui.home.HomeFormRules.CLASSIC) {
                // 沉浸/轮播形态定义含三列卡片，手机恒三列、宽屏增列；
                // 不摆 2/3/4 假选择（此前选 2/4 列首页纹丝不动）。
                StudioNote("沉浸/轮播形态卡片恒三列，宽屏自动增列；切回经典货架后可调 2/3/4 列。")
                if (s.cardStyle == "magazine") StudioNote("每组六张片目中，第一张占满整行。")
            } else if (s.cardStyle !in setOf("list", "landscape")) {
                StudioSwitch(listOf("2 列", "3 列", "4 列"), s.gridColumns - 2) { edit(s.copy(gridColumns = it + 2)) }
                if (s.cardStyle == "magazine") StudioNote("每组六张片目中，第一张占满整行。")
            } else StudioNote(if (s.cardStyle == "list") "信息列表固定一列" else "横向卡片固定两列")
        }
        LayoutSection.TYPE -> {
            PreciseRange("首页标题字号", s.fontScale, .9, 1.1, .01, "${(s.fontScale*100).roundToInt()}%",
                { edit(s.copy(fontScale = 1f)) }) { v, done -> edit(s.copy(fontScale = v.toFloat()), done) }
            PreciseRange("通用圆角", s.radiusDp.toFloat(), 8.0, 20.0, 1.0, "${s.radiusDp} dp",
                { edit(s.copy(radiusDp = 14)) }) { v, done -> edit(s.copy(radiusDp = v.toInt()), done) }
            PreciseRange("边框", s.borderWidthDp, 0.0, 1.0, .1, "%.1f dp".format(s.borderWidthDp),
                { edit(s.copy(borderWidthDp = .5f)) }) { v, done -> edit(s.copy(borderWidthDp = v.toFloat()), done) }
            StudioNote("这里只调首页标题大小；全 App 字号在外观页「字号 · 玻璃 · 防剧透」组。")
            if (s.detail.has("cardRadius") || s.detail.has("heroRadiusDp")) StudioNote("单独调整的卡片或轮播圆角优先，重置对应单项后会跟随通用圆角。")
        }
        else -> Unit
    }
}

@Composable
private fun LayoutOption(title: String, icon: ImageVector, chosen: Boolean, detail: String? = null,
    thumb: (@Composable () -> Unit)? = null, pick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)
    val ink = if (chosen) colors.onPrimaryContainer else colors.onSurface
    Row(Modifier.fillMaxWidth().clip(shape).background(if (chosen) colors.surfaceContainerHigh.copy(alpha = .55f) else Color.Transparent)
        .selectable(selected = chosen, role = Role.RadioButton, onClick = pick).heightIn(min = 48.dp)
        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (thumb != null) thumb() else Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (chosen) colors.primary else colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = ink,
                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = if (chosen) ink else colors.onSurfaceVariant,
                maxLines = SettingsVisualRules.DESCRIPTION_MAX_LINES,
                overflow = TextOverflow.Ellipsis)
        }
        if (chosen) Icon(dev.yingzhou.app.ui.appGlyph("check"), null, Modifier.size(20.dp), tint = colors.primary)
    }
}

private fun List<HomeThemeOption>.labelFor(id: String) = firstOrNull { it.value == id }?.label.orEmpty()

@Composable
private fun LayoutSwitch(options: List<HomeThemeOption>, selected: String, pick: (String) -> Unit) {
    options.chunked(3).forEach { row ->
        StudioSwitch(row.map { it.label }, row.indexOfFirst { it.value == selected }) { pick(row[it].value) }
    }
}


/** 方案结构缩略图：轮播形态 + 片目列数一眼看清，不靠文字猜。 */
@Composable
private fun LayoutThumb(spec: HomeLayoutSpec) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(56.dp).height(64.dp).clip(RoundedCornerShape(8.dp))
        .background(colors.surfaceContainerHigh.copy(alpha = .7f))
        .border(1.dp, colors.outlineVariant.copy(alpha = .6f), RoundedCornerShape(8.dp))
        .padding(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (spec.heroStyle != "none") {
            Box(Modifier.fillMaxWidth()
                .height(if (spec.heroStyle == "banner") 20.dp else 28.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.primary.copy(alpha = .55f)))
        }
        val cols = spec.effectiveColumns.coerceIn(1, 4)
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(cols) {
                    Box(Modifier.weight(1f).height(16.dp).clip(RoundedCornerShape(3.dp))
                        .background(colors.primary.copy(alpha = .28f)))
                }
            }
        }
    }
}
