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
 * Wallpaper display is disabled app-wide; stored config retained, no UI.
 */
private class AppearanceSaver(
    val state: AppearanceState,
    val save: ((AppearanceState) -> AppearanceState) -> Unit,
)

@Composable
private fun rememberAppearanceSaver(snack: SnackbarHostState): AppearanceSaver {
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
                StudioNote("跟随系统自动切换，也可以固定浅色/深色，或选「定时」在 19:00–07:00 自动深色。" +
                    "切换时主题浅/深配色、强调色、液态玻璃底栏、状态栏与导航栏、阅读日夜预设同步适配。")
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
                StudioNote("强调色覆盖按钮、选中态与底栏高亮，主题其余配色保留。")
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
                    .heightIn(min = 70.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("液态玻璃效果", style = MaterialTheme.typography.bodyLarge,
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
                    .padding(horizontal = 14.dp, vertical = 12.dp),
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
                    .heightIn(min = 70.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("评分盲开 / 防剧透", style = MaterialTheme.typography.bodyLarge,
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
                StudioNote("开启后详情页评分舱与简介各蒙一层雾面遮罩，分别点按揭示，" +
                    "揭示后可重新遮住；标题区紧凑分与相关推荐分同样不露。默认关闭。")
            }
    }
}

/**
 * 外观分组卡（夜航）：编号徽标 + 船头渐变图标座 + 大标题/当前值摘要 +
 * 水痕引线，控件整宽下沉（旧版左缩 52dp 在手机上白白吃掉控件宽度，
 * 分段/滑杆被挤窄）。四组同形，滚动中靠编号知道自己在哪一组。
 */
@Composable
private fun DisplayRow(index: Int, title: String, summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = dev.yingzhou.app.ui.LocalThemeDark.current
    Column(Modifier.fillMaxWidth().yzGlassCard()
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.cardPadding, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 图标座：船头形 + 主色渐变面 + 玻璃光泽 + 渐变描边，与全 App 座同源。
            Box(Modifier.size(46.dp)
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
                    Text(title, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = colors.onSurface,
                        maxLines = 1, modifier = Modifier.semantics { heading() })
                }
                Text(summary, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 2)
            }
        }
        Spacer(Modifier.height(12.dp))
        dev.yingzhou.app.ui.YzHairline()
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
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
        .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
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
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            maxLines = 1)
    }
}
