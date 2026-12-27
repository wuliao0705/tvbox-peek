package dev.yingzhou.app.ui.appearance

import dev.yingzhou.app.ui.YzSwitch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.settings.StudioNote
import dev.yingzhou.app.ui.settings.StudioSlider
import dev.yingzhou.app.ui.settings.StudioSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val modes = listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色", "schedule" to "定时")
private fun percent(value: Float) = "${(value * 100).roundToInt()}%"

/**
 * 外观设置分组（优化14）：「显示与阅读」子页已拆掉，日夜/强调色/玻璃/
 * 字号/盲开全部上顶层外观页按心智分组一拨即变，不再钻子页猜位置。
 * 壁纸在独立页 WallpaperSection 真接线（选图/开关/效果滑杆）。
 */
internal class AppearanceSaver(
    val state: AppearanceState,
    val save: ((AppearanceState) -> AppearanceState) -> Unit,
)

@Composable
internal fun rememberAppearanceSaver(snack: SnackbarHostState): AppearanceSaver {
    val context = LocalContext.current
    val store = remember(context) { AppearanceStore.get(context) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    DisposableEffect(store) { onDispose { store.persistPreviewAsync() } }
    return AppearanceSaver(state) { transform ->
        store.preview(transform)
        scope.launch {
            if (!withContext(Dispatchers.IO) { store.persistPreview() })
                snack.showSnackbar("外观保存失败，已恢复上次设置")
        }
    }
}

/** 主题与日夜组：日夜模式 + 强调色（顶层直达，切日夜不用钻子页）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceThemeSection(snack: SnackbarHostState) {
    val saver = rememberAppearanceSaver(snack)
    val state = saver.state
    val save = saver.save
    val mode = modes.indexOfFirst { it.first == state.themeMode }.coerceAtLeast(0)
    Column(verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap)) {
            DisplayRow(0, "日夜模式", "${modes[mode].second} · 主题/阅读/底栏一起适配",
                dev.yingzhou.app.ui.appGlyph("contrast")) {
                StudioSwitch(modes.map { it.second }, mode) { index ->
                    save { it.copy(themeMode = modes[index].first) }
                }
StudioNote("定时为 19:00–07:00 自动深色，阅读与底栏同步适配。")
            }
            DisplayRow(1, "强调色", AppearanceState.ACCENT_OPTIONS
                .firstOrNull { it.first == state.accent }?.second ?: "跟随主题",
                dev.yingzhou.app.ui.appGlyph("palette")) {
                // 强调色带真实色点预览：点哪色先看见哪色，不靠名字猜。
                FlowRow(horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.chipGap),
                    verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.chipGap)) {
                    AppearanceState.ACCENT_OPTIONS.forEach { (key, label) ->
                        AccentSwatch(key, label, selected = state.accent == key) {
                            save { it.copy(accent = key) }
                        }
                    }
                }
                StudioNote("覆盖按钮、选中态与底栏高亮。")
            }
    }
}

/** 字号 · 玻璃 · 防剧透组：液态玻璃 + 字体大小 + 评分盲开。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceDisplaySection(snack: SnackbarHostState) {
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    val saver = rememberAppearanceSaver(snack)
    val state = saver.state
    val save = saver.save
    var fontDraft by remember(state.fontScale) { mutableFloatStateOf(state.fontScale) }
    Column(verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap)) {
            DisplayRow(2, "液态玻璃", if (state.glassEnabled) "已开启 · 底栏液态玻璃" else "已关闭 · 实色极简底栏",
                dev.yingzhou.app.ui.appGlyph("layers")) {
                val colors = MaterialTheme.colorScheme
                Row(Modifier.fillMaxWidth()
                    .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                    .background(dev.yingzhou.app.ui.yzQuietBrush(
                        colors.surfaceContainerHigh, colors.surfaceContainer))
                    .border(1.dp, dev.yingzhou.app.ui.yzEdgeBrush(
                        dev.yingzhou.app.ui.LocalThemeDark.current,
                        colors.primary, colors.outlineVariant),
                        dev.yingzhou.app.ui.YzShape.prowControl)
                    .toggleable(value = state.glassEnabled, role = Role.Switch,
                        onValueChange = { enabled -> tapHaptic(); save { it.copy(glassEnabled = enabled) } })
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("液态玻璃效果", style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                        Text("关闭后底栏退回实色，低端机更流畅",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // 状态先读 pill、再落开关：开/关不靠开关位置猜。
                    Box(Modifier.clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                        .background(if (state.glassEnabled)
                            dev.yingzhou.app.ui.yzSelectedBrush(colors.primary)
                            else Brush.linearGradient(listOf(
                                colors.surfaceVariant.copy(alpha = .7f),
                                colors.surfaceVariant.copy(alpha = .45f))))
                        .padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text(if (state.glassEnabled) "开启" else "关闭",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (state.glassEnabled) colors.onPrimary
                                else colors.onSurfaceVariant, maxLines = 1)
                    }
                    Spacer(Modifier.width(10.dp))
                    YzSwitch(checked = state.glassEnabled, onCheckedChange = null)
                }
            }
            DisplayRow(3, "字体大小", "${percent(state.fontScale)} · 保留系统字号缩放",
                dev.yingzhou.app.ui.appGlyph("font-size")) {
                // 字号预览收进船头玻璃小窗：拖动时只看这一窗的真实字号变化。
                val colors = MaterialTheme.colorScheme
                Row(Modifier.fillMaxWidth()
                    .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                    .background(dev.yingzhou.app.ui.yzQuietBrush(
                        colors.surfaceContainerHigh, colors.surfaceContainer))
                    .border(1.dp, dev.yingzhou.app.ui.yzEdgeBrush(
                        dev.yingzhou.app.ui.LocalThemeDark.current,
                        colors.primary, colors.outlineVariant),
                        dev.yingzhou.app.ui.YzShape.prowControl)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    dev.yingzhou.app.ui.YzWakeMark(height = 22.dp)
                    Text("阅读与观影，保持清晰舒适", fontSize = (14f * fontDraft / state.fontScale).sp,
                        lineHeight = (21f * fontDraft / state.fontScale).sp,
                        color = colors.onSurface, modifier = Modifier.weight(1f))
                }
                StudioSlider("应用字号", fontDraft, .85f..1.30f, percent(fontDraft),
                    { save { it.copy(fontScale = fontDraft) } }) { fontDraft = it }
                StudioNote("拖动预览，松手后保存。系统无障碍字号仍然生效。")
            }
            DisplayRow(4, "评分盲开", if (state.blindRatingEnabled)
                    "已开启 · 详情评分与简介先蒙住，点按揭示"
                    else "已关闭 · 详情评分与简介直接显示",
                dev.yingzhou.app.ui.appGlyph("eye-off")) {
                val colors = MaterialTheme.colorScheme
                Row(Modifier.fillMaxWidth()
                    .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                    .background(dev.yingzhou.app.ui.yzQuietBrush(
                        colors.surfaceContainerHigh, colors.surfaceContainer))
                    .border(1.dp, dev.yingzhou.app.ui.yzEdgeBrush(
                        dev.yingzhou.app.ui.LocalThemeDark.current,
                        colors.primary, colors.outlineVariant),
                        dev.yingzhou.app.ui.YzShape.prowControl)
                    .toggleable(value = state.blindRatingEnabled, role = Role.Switch,
                        onValueChange = { enabled -> tapHaptic()
                            save { it.copy(blindRatingEnabled = enabled) } })
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("评分盲开 / 防剧透", style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium, color = colors.onSurface)
                        Text("不被分数带偏、不被简介剧透，想看再点开",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                    Box(Modifier.clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                        .background(if (state.blindRatingEnabled)
                            dev.yingzhou.app.ui.yzSelectedBrush(colors.primary)
                            else Brush.linearGradient(listOf(
                                colors.surfaceVariant.copy(alpha = .7f),
                                colors.surfaceVariant.copy(alpha = .45f))))
                        .padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text(if (state.blindRatingEnabled) "开启" else "关闭",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (state.blindRatingEnabled) colors.onPrimary
                                else colors.onSurfaceVariant, maxLines = 1)
                    }
                    Spacer(Modifier.width(10.dp))
                    YzSwitch(checked = state.blindRatingEnabled, onCheckedChange = null)
                }
StudioNote("评分与简介先蒙住，点按揭示，可重新遮住。")
            }
    }
}

/**
 * 外观分组卡（夜航）：编号徽标 + 船头渐变图标座 + 大标题/当前值摘要 +
 * 水痕引线，控件整宽下沉（旧版左缩 52dp 在手机上白白吃掉控件宽度，
 * 分段/滑杆被挤窄）。四组同形，滚动中靠编号知道自己在哪一组。
 */
@Composable
internal fun DisplayRow(index: Int, title: String, summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = dev.yingzhou.app.ui.LocalThemeDark.current
    Column(Modifier.fillMaxWidth().yzGlassCard()
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.cardPadding, vertical = 9.dp)) {
        Row(Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // 图标座：船头形 + 主色渐变面 + 玻璃光泽 + 渐变描边，与全 App 座同源。
            Box(Modifier.size(34.dp)
                .shadow(dev.yingzhou.app.ui.YzElevation.selected,
                    dev.yingzhou.app.ui.YzShape.prowControl, clip = false,
                    ambientColor = colors.primary.copy(alpha = dev.yingzhou.app.ui.YzAlpha.glow),
                    spotColor = colors.primary.copy(alpha = dev.yingzhou.app.ui.YzAlpha.glow))
                .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                .background(dev.yingzhou.app.ui.yzSelectedBrush(colors.primary))
                .border(1.dp, dev.yingzhou.app.ui.yzSelectedEdgeBrush(colors.primary),
                    dev.yingzhou.app.ui.YzShape.prowControl),
                contentAlignment = Alignment.Center) {
                Box(Modifier.matchParentSize()
                    .background(dev.yingzhou.app.ui.yzSheenBrush(dark)))
                Icon(icon, null, Modifier.size(dev.yingzhou.app.ui.YzIcon.standard),
                    tint = colors.onPrimary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    dev.yingzhou.app.ui.YzIndexBadge(index + 1)
                    Text(title, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold, color = colors.onSurface,
                        maxLines = 1, modifier = Modifier.semantics { heading() })
                }
                Text(summary, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(6.dp))
        dev.yingzhou.app.ui.YzHairline()
        Spacer(Modifier.height(7.dp))
        Column(Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/**
 * 强调色色点键：真实色点（取该色板 primary）+ 名字，选中切船头形 +
 * 主色渐变面 + 色影，未选中静默玻璃胶囊——形状即选中信号，与 YzChip 同语言，
 * 只是多了色点预览。空 key（跟随主题）色点走当前主题主色。
 */
@Composable
private fun AccentSwatch(key: String, label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = dev.yingzhou.app.ui.LocalThemeDark.current
    val dot = if (key.isBlank()) colors.primary
        else Color(appearancePalette(key, dark).primary)
    val shape = if (selected) dev.yingzhou.app.ui.YzShape.prowControl
        else androidx.compose.foundation.shape.RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip)
    val source = remember { MutableInteractionSource() }
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    Row(Modifier.heightIn(min = 48.dp)
        .yzPressScale(source, .94f)
        .then(if (selected) Modifier.shadow(dev.yingzhou.app.ui.YzElevation.selected,
            shape, clip = false,
            ambientColor = colors.primary.copy(alpha = dev.yingzhou.app.ui.YzAlpha.glow),
            spotColor = colors.primary.copy(alpha = dev.yingzhou.app.ui.YzAlpha.glow)) else Modifier)
        .clip(shape)
        .background(if (selected) dev.yingzhou.app.ui.yzSelectedBrush(colors.primary)
            else dev.yingzhou.app.ui.yzQuietBrush(
                colors.surfaceContainerHigh, colors.surfaceContainer))
        .border(1.dp, if (selected) dev.yingzhou.app.ui.yzSelectedEdgeBrush(colors.primary)
            else dev.yingzhou.app.ui.yzEdgeBrush(dark, colors.primary, colors.outlineVariant), shape)
        .clickable(interactionSource = source,
            indication = androidx.compose.material3.ripple(), role = Role.Button,
            onClick = { tapHaptic(); onClick() })
        .semantics { this.selected = selected }
        .padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // 色点带白描边环：浅色点在浅玻璃面上也立得住。
        Box(Modifier.size(18.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(dot)
            .border(1.5.dp, Color.White.copy(alpha = .75f),
                androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center) {
            if (selected) Icon(dev.yingzhou.app.ui.appGlyph("check"), null,
                Modifier.size(11.dp), tint = Color.White)
        }
        Text(label, style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            maxLines = 1)
    }
}

/** 底部导航栏设计（哥哥 2026-12-26）：样式/显示/图标/选中效果全真生效。 */
@Composable
internal fun AppearanceBottomBarSection(snack: SnackbarHostState) {
    val saver = rememberAppearanceSaver(snack)
    val state = saver.state
    val save = saver.save
    val styles = listOf("liquid" to "液态玻璃", "frosted" to "磨砂玻璃", "minimal" to "实色极简")
    val labels = listOf("icon-text" to "图标+文字", "icon" to "仅图标", "text" to "仅文字")
    val sizes = listOf("small" to "小", "normal" to "中", "large" to "大")
    Column(verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap)) {
        DisplayRow(0, "底栏样式", styles.firstOrNull { it.first == state.bottomBarStyle }?.second ?: "液态玻璃",
            dev.yingzhou.app.ui.appGlyph("layers")) {
            StudioSwitch(styles.map { it.second },
                styles.indexOfFirst { it.first == state.bottomBarStyle }.coerceAtLeast(0)) { i ->
                save { it.copy(bottomBarStyle = styles[i].first, glassEnabled = styles[i].first != "minimal") }
            }
            StudioNote("液态/磨砂为玻璃底栏，实色极简更流畅；选完下方底栏当场变。")
        }
        DisplayRow(1, "显示方式", labels.firstOrNull { it.first == state.bottomBarLabelMode }?.second ?: "图标+文字",
            dev.yingzhou.app.ui.appGlyph("grid")) {
            StudioSwitch(labels.map { it.second },
                labels.indexOfFirst { it.first == state.bottomBarLabelMode }.coerceAtLeast(0)) { i ->
                save { it.copy(bottomBarLabelMode = labels[i].first) }
            }
        }
        DisplayRow(2, "图标大小", sizes.firstOrNull { it.first == state.bottomBarIconSize }?.second ?: "中",
            dev.yingzhou.app.ui.appGlyph("font-size")) {
            StudioSwitch(sizes.map { it.second },
                sizes.indexOfFirst { it.first == state.bottomBarIconSize }.coerceAtLeast(0)) { i ->
                save { it.copy(bottomBarIconSize = sizes[i].first) }
            }
        }
        DisplayRow(3, "选中效果", if (state.bottomBarSelectedTile) "彩色图标块" else "主色图标",
            dev.yingzhou.app.ui.appGlyph("palette")) {
            StudioSwitch(listOf("彩色图标块", "主色图标"),
                if (state.bottomBarSelectedTile) 0 else 1) { i ->
                save { it.copy(bottomBarSelectedTile = i == 0) }
            }
            StudioNote("主页与设置加中间五键同口径，专区底栏一起生效。")
        }
        // 底栏功能启用开关（哥哥 2026-12-26）：中间五键
        // 逐个启用/停用，停用即摘底栏键（下方底栏当场变），功能与
        // 数据保留、重新启用即恢复；主页与设置恒在不可停用。
        val navTabs = dev.yingzhou.app.ui.NavTabs
        val enabledCount = navTabs.HIDEABLE.count { it !in state.hiddenNav }
        DisplayRow(4, "底栏功能启用与排序",
            if (enabledCount == navTabs.HIDEABLE.size) "全部启用 · 七键都在"
            else "已启用 $enabledCount/${navTabs.HIDEABLE.size} · 停用的不在底栏",
            dev.yingzhou.app.ui.appGlyph("grid")) {
            val colors = MaterialTheme.colorScheme
            val orderedKeys = navTabs.normalizeOrder(state.navOrder)
            orderedKeys.forEachIndexed { index, key ->
                val enabled = key !in state.hiddenNav
                Row(Modifier.fillMaxWidth()
                    .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                    .background(dev.yingzhou.app.ui.yzQuietBrush(
                        colors.surfaceContainerHigh, colors.surfaceContainer))
                    .border(1.dp, dev.yingzhou.app.ui.yzEdgeBrush(
                        dev.yingzhou.app.ui.LocalThemeDark.current,
                        colors.primary, colors.outlineVariant),
                        dev.yingzhou.app.ui.YzShape.prowControl)
                    .toggleable(value = enabled, role = Role.Switch,
                        onValueChange = { on ->
                            save { it.copy(hiddenNav =
                                if (on) it.hiddenNav - key else it.hiddenNav + key) }
                        })
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    dev.yingzhou.app.ui.YzGlassIconTile(
                        glyph = navTabs.ICONS[key], seed = key, active = enabled)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(navTabs.LABELS[key].orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (enabled) colors.onSurface
                                else colors.onSurfaceVariant, maxLines = 1)
                        Text("中间第 ${index + 1} 位 · " + navTabs.DESCRIPTIONS[key].orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant.copy(
                                alpha = if (enabled) 1f else .65f),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    // 中间键自由排序：40x28 触控座（两座叠满行高），
                    // 首/末位对应方向禁用置灰，不摆点了没反应的箭头；
                    // 主页恒首、设置恒尾不在此列。状态只靠开关表达，
                    // 不再叠启用/停用 pill 与开关重复。
                    Column {
                        listOf(-1 to "▲", 1 to "▼").forEach { (delta, glyph) ->
                            val canMove = index + delta in orderedKeys.indices
                            Box(Modifier.size(width = 40.dp, height = 28.dp)
                                .clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                                .clickable(enabled = canMove, role = Role.Button,
                                    onClickLabel = navTabs.LABELS[key].orEmpty() +
                                        if (delta < 0) "上移" else "下移") {
                                    save { it.copy(navOrder =
                                        navTabs.move(it.navOrder, key, delta)) }
                                },
                                contentAlignment = Alignment.Center) {
                                Text(glyph, style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurfaceVariant.copy(
                                        alpha = if (canMove) 1f else .3f))
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    YzSwitch(checked = enabled, onCheckedChange = null)
                }
            }
            StudioNote("停用只摘底栏键，功能和数据都保留；主页恒在最左、设置恒在最右，中间键点 ▲▼ 自由排序，下方底栏当场变。")
        }
    }
}
