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
import androidx.compose.ui.unit.sp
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
    val personalTone = rememberWallpaperTone(appearance.activeWallpaperPath)
    val baseDark = appearanceIsDark(appearance.themeMode, isSystemInDarkTheme())
    val actualDark = personalTone?.let { !wallpaperInkIsDark(it, appearance.wallpaperOpacity, appearance.wallpaperScrim, baseDark) } ?: baseDark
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
            HorizontalDivider(color = c.outlineVariant.copy(.6f))
            ScrollableTabRow(selectedTabIndex = section.ordinal, edgePadding = 0.dp,
                containerColor = Color.Transparent, contentColor = c.primary) {
                LayoutSection.entries.forEach { group ->
                    Tab(selected = section == group, onClick = {
                        section = group
                        editor = editor.copy(target = group.anchor, comparing = false, draft = null)
                    }, text = { Text(group.label, maxLines = 1) }, unselectedContentColor = c.onSurfaceVariant)
                }
            }
            key(section) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (section == LayoutSection.HERO && banners.isEmpty()) StudioNote("当前首页暂无轮播内容，设置会保留。")
                    if (section == LayoutSection.FILTERS && (mode != HomeViewModel.Mode.CATEGORY || filters.isEmpty()))
                        StudioNote("当前首页未展示二级筛选，可在首页进入带筛选的分类后预览。")
                    LayoutControls(section, edit, current?.manifest?.name ?: "默认首页", ::update)
                    HomeFineTune(section, edit, ::update)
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
                    VerticalDivider(color = c.outlineVariant)
                    controls(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                val height = (maxHeight * (if (zoom) .54f else .36f)).coerceAtMost(
                    (maxHeight - 216.dp).coerceAtLeast(maxHeight * .23f))
                Column(Modifier.fillMaxSize()) {
                    previewPane(Modifier.fillMaxWidth().height(height))
                    HorizontalDivider(color = c.outlineVariant)
                    controls(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
    if (full) ThemePreviewDialog(current, homeVm, onDismiss = { full = false }, layout = editor.shown,
        focus = editor.target, initialDark = actualDark)
    if (resetting) AlertDialog(onDismissRequest = { resetting = false }, title = { Text("恢复默认布局？") },
        text = { Text("将恢复默认叠层布局，保留主题和壁纸。可撤销这次调整。") },
        confirmButton = { Button({ resetting = false; update(HomeLayoutSpec(), "top", true) }) { Text("恢复默认") } },
        dismissButton = { TextButton({ resetting = false }) { Text("取消") } })
}

internal typealias LayoutChange = (HomeLayoutSpec, String, Boolean) -> Unit

@Composable
private fun LayoutControls(group: LayoutSection, s: HomeLayoutSpec, title: String, change: LayoutChange) {
    fun edit(value: HomeLayoutSpec, done: Boolean = true) = change(value.copy(id = "custom"), group.anchor, done)
    when (group) {
        LayoutSection.PLAN -> {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            StudioNote("${HomeThemeOptions.heroes.labelFor(s.heroStyle)} · ${HomeThemeOptions.cards.labelFor(s.cardStyle)} · ${s.effectiveColumns} 列")
            Column(Modifier.selectableGroup()) {
                HomeThemeOptions.presets.forEach { p ->
                    val glyph = when (p.id) { "cinema-banner" -> "crop"; "clean-library" -> "grid"; else -> "layers" }
                    LayoutOption(p.title, appGlyph(glyph), s.id == p.id, p.description) { change(p.layout, "top", true) }
                }
            }
            StudioNote("滑动预览可查看首页其他位置。松手即保存，选择“看原样”可对照进入时的布局。")
        }
        LayoutSection.HERO -> {
            LayoutSwitch(HomeThemeOptions.heroes, s.heroStyle) { edit(s.copy(heroStyle = it)) }
            if (s.heroStyle != "none") PreciseRange("轮播高度", s.heroHeightDp.toFloat(), 140.0, 460.0, 1.0,
                "${s.heroHeightDp} dp", { edit(s.copy(heroHeightDp = HomeLayoutSpec().heroHeightDp)) }) { v, done ->
                edit(s.copy(heroHeightDp = v.toInt()), done)
            } else StudioNote("轮播已关闭，切换样式后可继续调节。")
        }
        LayoutSection.CARDS -> {
            LayoutSwitch(HomeThemeOptions.cards, s.cardStyle) { edit(s.copy(cardStyle = it)) }
            if (s.cardStyle !in setOf("list", "landscape")) {
                StudioSwitch(listOf("2 列", "3 列", "4 列"), s.gridColumns - 2) { edit(s.copy(gridColumns = it + 2)) }
                if (s.cardStyle == "magazine") StudioNote("每组六张片目中，第一张占满整行。")
            } else StudioNote(if (s.cardStyle == "list") "信息列表固定一列" else "横向卡片固定两列")
        }
        LayoutSection.TYPE -> {
            PreciseRange("标题字号", s.fontScale, .9, 1.1, .01, "${(s.fontScale*100).roundToInt()}%",
                { edit(s.copy(fontScale = 1f)) }) { v, done -> edit(s.copy(fontScale = v.toFloat()), done) }
            PreciseRange("通用圆角", s.radiusDp.toFloat(), 8.0, 20.0, 1.0, "${s.radiusDp} dp",
                { edit(s.copy(radiusDp = 14)) }) { v, done -> edit(s.copy(radiusDp = v.toInt()), done) }
            PreciseRange("边框", s.borderWidthDp, 0.0, 1.0, .1, "%.1f dp".format(s.borderWidthDp),
                { edit(s.copy(borderWidthDp = .5f)) }) { v, done -> edit(s.copy(borderWidthDp = v.toFloat()), done) }
            if (s.detail.has("cardRadius") || s.detail.has("heroRadiusDp")) StudioNote("单独调整的卡片或轮播圆角优先，重置对应单项后会跟随通用圆角。")
        }
        else -> Unit
    }
}

@Composable
private fun LayoutOption(title: String, icon: ImageVector, chosen: Boolean, detail: String? = null,
    pick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)
    val ink = if (chosen) colors.onPrimaryContainer else colors.onSurface
    Row(Modifier.fillMaxWidth().clip(shape).background(if (chosen) colors.surfaceVariant.copy(alpha = .55f) else Color.Transparent)
        .selectable(selected = chosen, role = Role.RadioButton, onClick = pick).heightIn(min = 48.dp)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (chosen) colors.primary else colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = ink,
                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = if (chosen) ink else colors.onSurfaceVariant)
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

