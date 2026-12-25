package dev.yingzhou.app.ui.appearance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.diagnostics.HumanError
import dev.yingzhou.app.ui.YzSwitch
import dev.yingzhou.app.ui.settings.StudioNote
import dev.yingzhou.app.ui.settings.StudioSlider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** 入口行当前值（纯逻辑，可单测）：无图未设置，有图看开关。 */
internal fun wallpaperStatusLabel(state: AppearanceState): String = when {
    state.wallpaperPath == null -> "未设置"
    state.wallpaperEnabled -> "已启用"
    else -> "已关闭"
}

/**
 * 壁纸页（2026-12-25 接真线）：本地选图导入 AppearanceStore（导入即启用）、
 * 启用开关、移除、不透明/模糊/背景遮罩三滑杆（拖动 preview 实时看、
 * 松手经 AppearanceSaver 落盘）+ 网络壁纸库（OnlineWallpaperSection）。
 * 渲染由根层按 activeWallpaperPath 决定。
 */
@Composable
internal fun AppearanceWallpaperSection(snack: SnackbarHostState) {
    val context = LocalContext.current
    val store = remember(context) { AppearanceStore.get(context) }
    val saver = rememberAppearanceSaver(snack)
    val state = saver.state
    val save = saver.save
    val scope = rememberCoroutineScope()
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    var busy by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val hasImage = state.wallpaperPath != null

    var opacityDraft by remember(state.wallpaperOpacity) {
        mutableFloatStateOf(state.wallpaperOpacity) }
    var blurDraft by remember(state.wallpaperBlur) {
        mutableFloatStateOf(state.wallpaperBlur) }
    var scrimDraft by remember(state.wallpaperScrim) {
        mutableFloatStateOf(state.wallpaperScrim) }

    fun report(message: String) {
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(message)
        }
    }

    // 与主题库同一 picker 写法（OpenDocument），只收图片类型。
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            busy = true
            scope.launch {
                val result = store.importWallpaper(uri)
                busy = false
                report(result.fold(
                    onSuccess = { "壁纸已设置并启用" },
                    onFailure = { HumanError.describe(it, "壁纸设置失败") }))
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap)) {
        DisplayRow(0, "壁纸", when {
                !hasImage -> "还没有壁纸 · 从相册选一张"
                state.wallpaperEnabled -> "已启用 · 显示在全 App 背景上"
                else -> "已关闭 · 图片还在，随时可再开"
            }, dev.yingzhou.app.ui.appGlyph("image")) {
            if (state.wallpaperPath != null) {
                // 预览小窗按当前效果参数实时呈现：不透明/模糊/背景遮罩都套上，
                // 拖滑杆先在这里看清，再决定松手保存。
                val colors = MaterialTheme.colorScheme
                val dark = dev.yingzhou.app.ui.LocalThemeDark.current
                val treatment = wallpaperTreatment(dark, opacityDraft, scrimDraft, blurDraft)
                Box(Modifier.fillMaxWidth().height(148.dp)
                    .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                    .background(colors.surfaceContainerHigh)
                    .border(1.dp, dev.yingzhou.app.ui.yzEdgeBrush(
                        dev.yingzhou.app.ui.LocalThemeDark.current,
                        colors.primary, colors.outlineVariant),
                        dev.yingzhou.app.ui.YzShape.prowControl)) {
                    AsyncImage(
                        model = File(state.wallpaperPath),
                        contentDescription = "当前壁纸预览",
                        modifier = Modifier.fillMaxSize()
                            .alpha(treatment.opacity)
                            .then(if (treatment.blur > 0f) Modifier.blur(treatment.blur.dp)
                                else Modifier),
                        contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize()
                        .background((if (dark) Color.Black else Color.White).copy(alpha = treatment.scrim)))
                    if (!state.wallpaperEnabled) {
                        Box(Modifier.align(Alignment.BottomStart)
                            .padding(10.dp)
                            .clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                            .background(Color.Black.copy(alpha = .55f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)) {
                            Text("已关闭，不显示在背景上",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold, color = Color.White,
                                maxLines = 1)
                        }
                    }
                }
            }
            // 启用开关：无图时禁用并说明先选图，不摆点了没反应的假开关。
            val colors = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth()
                .alpha(if (hasImage) 1f else .55f)
                .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                .background(dev.yingzhou.app.ui.yzQuietBrush(
                    colors.surfaceContainerHigh, colors.surfaceContainer))
                .border(1.dp, dev.yingzhou.app.ui.yzEdgeBrush(
                    dev.yingzhou.app.ui.LocalThemeDark.current,
                    colors.primary, colors.outlineVariant),
                    dev.yingzhou.app.ui.YzShape.prowControl)
                .toggleable(value = state.wallpaperEnabled, enabled = hasImage,
                    role = Role.Switch,
                    onValueChange = { enabled -> tapHaptic()
                        save { it.copy(wallpaperEnabled = enabled) } })
                .heightIn(min = 62.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("启用壁纸", style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium, color = colors.onSurface)
                    Text(if (hasImage) "关掉只藏起背景，图片和效果设置都保留"
                        else "先从相册选一张图，才能启用壁纸",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
                Box(Modifier.clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                    .background(if (state.wallpaperEnabled)
                        dev.yingzhou.app.ui.yzSelectedBrush(colors.primary)
                        else Brush.linearGradient(listOf(
                            colors.surfaceVariant.copy(alpha = .7f),
                            colors.surfaceVariant.copy(alpha = .45f))))
                    .padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(when {
                            !hasImage -> "未设置"
                            state.wallpaperEnabled -> "开启"
                            else -> "关闭"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (state.wallpaperEnabled) colors.onPrimary
                            else colors.onSurfaceVariant, maxLines = 1)
                }
                Spacer(Modifier.width(10.dp))
                YzSwitch(checked = state.wallpaperEnabled,
                    onCheckedChange = null, enabled = hasImage)
            }
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.yingzhou.app.ui.YzPrimaryButton(
                    if (hasImage) "换一张" else "从相册选图",
                    onClick = { picker.launch(arrayOf("image/*")) },
                    modifier = Modifier.weight(1f), enabled = !busy, icon = "image")
                if (hasImage) dev.yingzhou.app.ui.YzTonalButton("移除壁纸",
                    onClick = { confirmRemove = true },
                    modifier = Modifier.weight(1f), enabled = !busy)
            }
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                StudioNote("正在导入图片…")
            }
            StudioNote("相册选图或下方网络壁纸库点选；" +
                "选好的图会复制进 App，之后删掉相册原图不影响壁纸。" +
                "主界面背景跟随轮播图、播放界面与阅读正文不受壁纸影响。")
        }
        DisplayRow(1, "壁纸效果",
            "不透明 ${(opacityDraft * 100).roundToInt()}% · " +
                "模糊 ${blurDraft.roundToInt()} · " +
                "背景遮罩 ${(scrimDraft * 100).roundToInt()}%",
            dev.yingzhou.app.ui.appGlyph("layers")) {
            StudioSlider("不透明度", opacityDraft, 0f..1f,
                "${(opacityDraft * 100).roundToInt()}%",
                { save { it.copy(wallpaperOpacity = opacityDraft) } }) {
                opacityDraft = it
                store.preview { s -> s.copy(wallpaperOpacity = it) }
            }
            StudioSlider("模糊", blurDraft, 0f..32f,
                "${blurDraft.roundToInt()}",
                { save { it.copy(wallpaperBlur = blurDraft) } }) {
                blurDraft = it
                store.preview { s -> s.copy(wallpaperBlur = it) }
            }
            StudioSlider("背景遮罩", scrimDraft, 0f..0.85f,
                "${(scrimDraft * 100).roundToInt()}%",
                { save { it.copy(wallpaperScrim = scrimDraft) } }) {
                scrimDraft = it
                store.preview { s -> s.copy(wallpaperScrim = it) }
            }
            StudioNote(if (hasImage)
                "拖动时实时预览，松手后保存。模糊越大背景越柔和，" +
                    "背景遮罩日间提亮、夜间压暗让文字更清楚，夜间亮图还会自动压暗。"
                else "先选图再调效果，参数会保留，选好图立即按这些效果显示。")
        }
        OnlineWallpaperSection(snack)
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("移除壁纸？") },
            text = { Text("背景恢复纯色，App 里保存的这张壁纸图会被删掉；" +
                "相册里的原图不受影响。") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirmRemove = false
                    busy = true
                    scope.launch {
                        val removed = withContext(Dispatchers.IO) {
                            store.removeWallpaper() }
                        busy = false
                        report(if (removed) "壁纸已移除"
                            else "壁纸移除失败，已恢复上次设置")
                    }
                }) { Text("移除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("取消") }
            })
    }
}
