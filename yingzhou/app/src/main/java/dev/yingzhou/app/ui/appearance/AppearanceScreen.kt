package dev.yingzhou.app.ui.appearance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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

private val modes = listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色")
private fun percent(value: Float) = "${(value * 100).roundToInt()}%"

/** Wallpaper, typography and color-mode controls belong to this feature only. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceScreen(nav: StudioNav) {
    val context = LocalContext.current
    val store = remember(context) { AppearanceStore.get(context) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var importing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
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
    DisposableEffect(store) { onDispose { store.persistPreview() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                val result = try { store.importWallpaper(uri) } finally { importing = false }
                snack.showSnackbar(result.fold(onSuccess = { "已导入并启用壁纸" },
                    onFailure = { it.message ?: "未能导入图片，已保留原壁纸" }))
            }
        }
    }
    StudioFrame(nav, snack, busy = importing) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("显示与阅读", Modifier.padding(top = 16.dp, bottom = 2.dp),
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            DisplayRow("日夜模式", "${modes[mode].second} · 全局同步页面配色",
                dev.yingzhou.app.ui.appGlyph("contrast")) {
                StudioSwitch(modes.map { it.second }, mode) { index ->
                    save { it.copy(themeMode = modes[index].first) }
                }
                StudioNote("跟随系统自动切换，也可以固定为浅色或深色。")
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
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("液态玻璃效果", style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                        Text("关闭后底栏退回实色，低端机更流畅",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = state.glassEnabled,
                        onCheckedChange = { enabled -> save { it.copy(glassEnabled = enabled) } })
                }
            }
            DisplayRow("底部导航", "首页与设置常驻，推荐/短剧/阅读/音乐可隐藏",
                dev.yingzhou.app.ui.appGlyph("grid")) {
                dev.yingzhou.app.ui.NavTabs.HIDEABLE.forEach { key ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("显示「${dev.yingzhou.app.ui.NavTabs.LABELS[key]}」",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                            Text(if (key in state.hiddenNav) "已隐藏，底栏不显示" else "底栏显示中",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = key !in state.hiddenNav,
                            onCheckedChange = { shown -> save {
                                it.copy(hiddenNav = if (shown) it.hiddenNav - key else it.hiddenNav + key)
                            } })
                    }
                }
                StudioNote("隐藏后底栏自动收窄；正在看的页面被隐藏时会回到首页。")
            }
            DisplayRow("字体大小", "${percent(state.fontScale)} · 保留系统字号缩放",
                dev.yingzhou.app.ui.appGlyph("font-size")) {
                Text("阅读与观影，保持清晰舒适", fontSize = (14f * fontDraft / state.fontScale).sp,
                    lineHeight = (21f * fontDraft / state.fontScale).sp,
                    color = MaterialTheme.colorScheme.onSurface)
                StudioSlider("应用字号", fontDraft, .85f..1.15f, percent(fontDraft),
                    { save { it.copy(fontScale = fontDraft) } }) { fontDraft = it }
                StudioNote("拖动预览，松手后保存。系统无障碍字号仍然生效。")
            }
            DisplayRow("个人壁纸", when {
                state.wallpaperPath == null -> "未导入图片"
                state.wallpaperEnabled -> "已开启 · 本地图片"
                else -> "已保存 · 当前关闭"
            }, dev.yingzhou.app.ui.appGlyph("image")) {
                val photoState = state
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("显示个人壁纸", style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                        Text(if (photoState.wallpaperPath == null) "导入图片后可开启或关闭" else
                            if (photoState.wallpaperEnabled) "关闭后图片仍保留，可随时重开" else "图片已保留，重新开启即可恢复",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = photoState.wallpaperEnabled && photoState.wallpaperPath != null,
                        onCheckedChange = { enabled -> save { it.copy(wallpaperEnabled = enabled) } },
                        enabled = photoState.wallpaperPath != null && !importing)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { picker.launch(arrayOf("image/*")) }, enabled = !importing,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("image"), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (importing) "正在处理…" else if (photoState.wallpaperPath == null) "从相册选择" else "更换图片")
                    }
                    if (photoState.wallpaperPath != null) TextButton(enabled = !importing,
                        onClick = { removing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("delete"), null, Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text("移除图片", color = MaterialTheme.colorScheme.error)
                    }
                }
                val activeWallpaperPath = photoState.activeWallpaperPath
                if (activeWallpaperPath != null) {
                    WallpaperConfigurationPreview(
                        path = activeWallpaperPath,
                        opacity = photoState.wallpaperOpacity,
                        blur = photoState.wallpaperBlur,
                        scrim = photoState.wallpaperScrim,
                    )
                }
                StudioNote("支持 20 MiB 以内的图片。导入后保存在本机；关闭只停用显示，不删除图片或调节值。")
                StudioSlider("不透明度", state.wallpaperOpacity, 0f..1f,
                    percent(state.wallpaperOpacity), finishPreview) { v ->
                    store.preview { it.copy(wallpaperOpacity = v) }
                }
                StudioSlider("模糊程度", state.wallpaperBlur, 0f..32f,
                    "${state.wallpaperBlur.roundToInt()} dp", finishPreview) { v ->
                    store.preview { it.copy(wallpaperBlur = v) }
                }
                StudioSlider("深色遮罩", state.wallpaperScrim, 0f..0.85f,
                    percent(state.wallpaperScrim), finishPreview) { v ->
                    store.preview { it.copy(wallpaperScrim = v) }
                }
            }
        }
    }
    if (removing) AlertDialog(onDismissRequest = { removing = false }, title = { Text("移除个人壁纸？") },
        text = { Text("将删除应用保存的图片并关闭壁纸。相册原图不受影响，透明度、模糊和遮罩设置保留。") },
        confirmButton = { TextButton(onClick = {
            removing = false
            scope.launch {
                if (!withContext(Dispatchers.IO) { store.removeWallpaper() })
                    snack.showSnackbar("壁纸移除失败，请重试")
            }
        }) { Text("移除图片", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("取消") } })
}

@Composable
private fun DisplayRow(title: String, summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium, color = colors.onSurface)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        // Controls align under the title column, not the icon.
        Column(Modifier.padding(start = 36.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        HorizontalDivider(Modifier.padding(start = 36.dp, top = 16.dp), color = colors.outlineVariant.copy(alpha = .35f))
    }
}
