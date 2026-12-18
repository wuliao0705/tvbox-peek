package dev.yingzhou.app.ui.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.settings.StudioFrame
import dev.yingzhou.app.ui.settings.StudioNav
import dev.yingzhou.app.ui.settings.StudioNote
import dev.yingzhou.app.ui.settings.StudioSlider
import dev.yingzhou.app.ui.settings.StudioSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val modes = listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色", "schedule" to "定时")
private fun percent(value: Float) = "${(value * 100).roundToInt()}%"

/** Typography and color-mode controls. Wallpaper display is disabled
 * app-wide; its stored configuration is retained but has no UI here. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceScreen(nav: StudioNav) {
    val context = LocalContext.current
    val store = remember(context) { AppearanceStore.get(context) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var fontDraft by remember(state.fontScale) { mutableFloatStateOf(state.fontScale) }
    val mode = modes.indexOfFirst { it.first == state.themeMode }.coerceAtLeast(0)
    val finishPreview: () -> Unit = {
        scope.launch {
            if (!withContext(Dispatchers.IO) { store.persistPreview() })
                snack.showSnackbar("外观保存失败，已恢复上次设置")
        }
    }
    fun save(transform: (AppearanceState) -> AppearanceState) {
        store.preview(transform)
        finishPreview()
    }
    DisposableEffect(store) { onDispose { store.persistPreviewAsync() } }
    StudioFrame(nav, snack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)
            .padding(top = 12.dp,
                bottom = 32.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            DisplayRow("日夜模式", "${modes[mode].second} · 主题/壁纸/阅读/底栏一起适配",
                dev.yingzhou.app.ui.appGlyph("contrast")) {
                StudioSwitch(modes.map { it.second }, mode) { index ->
                    save { it.copy(themeMode = modes[index].first) }
                }
                StudioNote("跟随系统自动切换，也可以固定浅色/深色，或选「定时」在 19:00–07:00 自动深色。" +
                    "切换时主题浅/深配色、强调色、液态玻璃底栏、状态栏与导航栏、阅读日夜预设同步适配。")
            }
            DisplayRow("强调色", AppearanceState.ACCENT_OPTIONS
                .firstOrNull { it.first == state.accent }?.second ?: "跟随主题",
                dev.yingzhou.app.ui.appGlyph("palette")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppearanceState.ACCENT_OPTIONS.forEach { (key, label) ->
                        dev.yingzhou.app.ui.YzChip(label, selected = state.accent == key,
                            onClick = { save { it.copy(accent = key) } })
                    }
                }
                StudioNote("强调色覆盖按钮、选中态与底栏高亮，主题其余配色保留。")
            }
            DisplayRow("液态玻璃", if (state.glassEnabled) "已开启 · 底栏玻璃质感" else "已关闭 · 实色极简底栏",
                dev.yingzhou.app.ui.appGlyph("layers")) {
                Row(Modifier.fillMaxWidth()
                    .toggleable(value = state.glassEnabled, role = Role.Switch,
                        onValueChange = { enabled -> save { it.copy(glassEnabled = enabled) } })
                    .heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("液态玻璃效果", style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                        Text("关闭后底栏退回实色，低端机更流畅",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = state.glassEnabled, onCheckedChange = null)
                }
            }
            DisplayRow("底部导航", "首页与设置常驻，发现/导入源/直播/阅读/音乐/HTML 可隐藏或启用",
                dev.yingzhou.app.ui.appGlyph("grid")) {
                dev.yingzhou.app.ui.NavTabs.HIDEABLE.forEach { key ->
                    Row(Modifier.fillMaxWidth()
                        .toggleable(value = key !in state.hiddenNav, role = Role.Switch,
                            onValueChange = { shown ->
                                save {
                                    it.copy(hiddenNav = if (shown) it.hiddenNav - key else it.hiddenNav + key)
                                }
                                // 与设置「区块显示与启用」同一开关：双写旧存储，
                                // 首页直播入口等旧读取点同步显隐。
                                dev.yingzhou.app.convenience.ZoneVisibilityStore(context)
                                    .setVisible(key, shown)
                            })
                        .heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("显示「${dev.yingzhou.app.ui.NavTabs.LABELS[key]}」",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                            Text(if (key in state.hiddenNav) "已隐藏，底栏不显示" else "底栏显示中",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = key !in state.hiddenNav, onCheckedChange = null)
                    }
                }
                StudioNote("隐藏后底栏自动收窄；正在看的页面被隐藏时会回到首页。")
            }
            DisplayRow("字体大小", "${percent(state.fontScale)} · 保留系统字号缩放",
                dev.yingzhou.app.ui.appGlyph("font-size")) {
                Text("阅读与观影，保持清晰舒适", fontSize = (14f * fontDraft / state.fontScale).sp,
                    lineHeight = (21f * fontDraft / state.fontScale).sp,
                    color = MaterialTheme.colorScheme.onSurface)
                StudioSlider("应用字号", fontDraft, .85f..1.30f, percent(fontDraft),
                    { save { it.copy(fontScale = fontDraft) } }) { fontDraft = it }
                StudioNote("拖动预览，松手后保存。系统无障碍字号仍然生效。")
            }
        }
    }
}

@Composable
private fun DisplayRow(title: String, summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    // 每组一面玻璃卡（与设置分组卡同形），不再是裸行+分隔线摊在背景上。
    Column(Modifier.fillMaxWidth().yzGlassCard()
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(
                    dev.yingzhou.app.ui.YzRadius.control))
                .background(colors.primary.copy(alpha = .14f)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(22.dp), tint = colors.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold, color = colors.onSurface,
                    modifier = Modifier.semantics { heading() })
                Text(summary, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
        // Controls align under the title column, not the icon seat.
        Column(Modifier.padding(start = 52.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
