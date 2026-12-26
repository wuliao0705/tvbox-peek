package dev.yingzhou.app.ui.appearance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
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
internal fun AppearanceWallpaperSection(snack: SnackbarHostState, onOpenOnline: () -> Unit = {}) {
    val context = LocalContext.current
    val store = remember(context) { AppearanceStore.get(context) }
    val saver = rememberAppearanceSaver(snack)
    val state = saver.state
    val save = saver.save
    val scope = rememberCoroutineScope()
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    var busy by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    // 阅读壁纸开关（ReaderUiPreferences.useAppWallpaper）：此前只有偏好定义、
    // 无界面无消费方是死开关；现接真线，进阅读时投影按此决定带不带图。
    var readingWallpaper by remember(context) {
        mutableStateOf(dev.yingzhou.app.reader.ReaderUiPreferences(context).useAppWallpaper) }
    val hasImage = state.wallpaperPath != null

    var opacityDraft by remember(state.wallpaperOpacity) {
        mutableFloatStateOf(state.wallpaperOpacity) }
    var blurDraft by remember(state.wallpaperBlur) {
        mutableFloatStateOf(state.wallpaperBlur) }
    var scrimDraft by remember(state.wallpaperScrim) {
        mutableFloatStateOf(state.wallpaperScrim) }
    var blockDraft by remember(state.blockOpacity) {
        mutableFloatStateOf(state.blockOpacity) }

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
                Box(Modifier.fillMaxWidth().height(124.dp)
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
                    // 区块样本：拖「区块清晰度」时这块跟着变透/变实，
                    // 直接看清壁纸透出多少，全 App 区块同此值。
                    Box(Modifier.align(Alignment.Center)
                        .fillMaxWidth(.72f).height(56.dp)
                        .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                        .background(colors.surfaceContainer.copy(alpha = blockDraft))
                        .border(1.dp, colors.outlineVariant.copy(alpha = .6f),
                            dev.yingzhou.app.ui.YzShape.prowControl),
                        contentAlignment = Alignment.Center) {
                        Text("区块清晰度 ${(blockDraft * 100).roundToInt()}%",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium, color = colors.onSurface)
                    }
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
                .heightIn(min = 56.dp)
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
            // 主界面背景二选一：跟随轮播图（默认）或用个人壁纸，点选即落盘真生效。
            Text("主界面背景", style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("carousel" to "跟随轮播图", "wallpaper" to "用我的壁纸")
                    .forEach { (mode, label) ->
                        val selected = state.homeBackgroundMode == mode
                        Box(Modifier.weight(1f).heightIn(min = 44.dp)
                            .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                            .background(if (selected)
                                dev.yingzhou.app.ui.yzSelectedBrush(colors.primary)
                                else dev.yingzhou.app.ui.yzQuietBrush(
                                    colors.surfaceContainerHigh, colors.surfaceContainer))
                            .border(1.dp, dev.yingzhou.app.ui.yzEdgeBrush(
                                dev.yingzhou.app.ui.LocalThemeDark.current,
                                colors.primary, colors.outlineVariant),
                                dev.yingzhou.app.ui.YzShape.prowControl)
                            .clickable(enabled = mode == "carousel" || hasImage) {
                                tapHaptic()
                                // 选「用我的壁纸」即表示要用：壁纸开关关着时一并打开，
                                // 不让用户选完回主界面发现没变、再回来找第二个开关。
                                save { it.copy(homeBackgroundMode = mode,
                                    wallpaperEnabled = it.wallpaperEnabled ||
                                        mode == "wallpaper") }
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center) {
                            Text((if (selected) "✓ " else "") + label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (selected) colors.onPrimary
                                    else colors.onSurface, maxLines = 1)
                        }
                    }
            }
            StudioNote(when {
                !hasImage -> "还没有壁纸时主界面跟随轮播图；选好壁纸后可在这里改成整页铺壁纸。"
                state.homeBackgroundMode == "wallpaper" ->
                    "主界面整页铺你的壁纸，轮播大图本身不变；播放界面与阅读正文仍不受壁纸影响。"
                else -> "主界面背景跟随轮播当前片切换；选「用我的壁纸」可改成整页铺壁纸。"
            })
            // 阅读页壁纸：书架/发现/书源等主页面跟随壁纸，正文恒纯色纸面。
            Row(Modifier.fillMaxWidth()
                .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                .background(dev.yingzhou.app.ui.yzQuietBrush(
                    colors.surfaceContainerHigh, colors.surfaceContainer))
                .border(1.dp, dev.yingzhou.app.ui.yzEdgeBrush(
                    dev.yingzhou.app.ui.LocalThemeDark.current,
                    colors.primary, colors.outlineVariant),
                    dev.yingzhou.app.ui.YzShape.prowControl)
                .toggleable(value = readingWallpaper, role = Role.Switch,
                    onValueChange = { enabled -> tapHaptic()
                        readingWallpaper = enabled
                        dev.yingzhou.app.reader.ReaderUiPreferences(context)
                            .useAppWallpaper = enabled
                        report(if (enabled) "阅读页将使用壁纸（正文仍纯色）"
                            else "阅读页不再使用壁纸") })
                .heightIn(min = 56.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("阅读页用壁纸", style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium, color = colors.onSurface)
                    Text("书架/发现/书源背景跟随壁纸与区块清晰度，正文恒纯色",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
                Spacer(Modifier.width(10.dp))
                YzSwitch(checked = readingWallpaper, onCheckedChange = null)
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
            if (state.wallpaperHistory.isNotEmpty()) {
                Text("用过的壁纸 · 点一张切换回",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium)
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // key 绑路径：删一条时其余缩略图不串位重载。
                    items(state.wallpaperHistory, key = { it }) { path ->
                        val isCurrent = path == state.wallpaperPath
                        Box(Modifier.width(72.dp).height(96.dp)
                            .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                            .border(if (isCurrent) 2.dp else 1.dp,
                                if (isCurrent) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                dev.yingzhou.app.ui.YzShape.prowControl)
                            .clickable(enabled = !busy && !isCurrent,
                                role = Role.Button, onClickLabel = "切换到这张壁纸") {
                                if (store.switchWallpaper(path))
                                    report("已切换回这张壁纸")
                                else report("这张壁纸文件已不在了")
                            }) {
                            AsyncImage(File(path), "用过的壁纸",
                                Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (isCurrent) Box(Modifier.align(Alignment.BottomStart)
                                .padding(4.dp)
                                .clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 6.dp, vertical = 2.dp)) {
                                Text(if (state.wallpaperEnabled) "使用中" else "当前·已关闭",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary)
                            }
                            Box(Modifier.align(Alignment.TopEnd).size(36.dp)
                                .clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                                .background(Color.Black.copy(alpha = .55f))
                                .clickable(enabled = !busy, role = Role.Button,
                                    onClickLabel = "删除这条壁纸记录") {
                                    if (store.deleteWallpaperHistory(path))
                                        report("已删除这条壁纸记录")
                                    else report("删除失败，请重试")
                                },
                                contentAlignment = Alignment.Center) {
                                Text("×", color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            StudioNote("相册选图或点下方网络壁纸库进新界面挑选；" +
                "选好的图会复制进 App，之后删掉相册原图不影响壁纸。" +
                "主界面背景可在上方选跟随轮播图或用壁纸；播放界面与阅读正文不受壁纸影响。")
        }
        DisplayRow(1, "壁纸效果",
            "不透明 ${(opacityDraft * 100).roundToInt()}% · " +
                "模糊 ${blurDraft.roundToInt()} · " +
                "遮罩 ${(scrimDraft * 100).roundToInt()}% · " +
                "区块 ${(blockDraft * 100).roundToInt()}%",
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
            StudioSlider("区块清晰度", blockDraft, MIN_BLOCK_OPACITY..1f,
                "${(blockDraft * 100).roundToInt()}%",
                { save { it.copy(blockOpacity = blockDraft) } }) {
                blockDraft = it
                store.preview { s -> s.copy(blockOpacity = it) }
            }
            StudioNote(if (hasImage)
                "拖动时实时预览，松手后保存。区块清晰度越低，各个界面的" +
                    "区块越透、壁纸看得越完整；拉满则区块完全实色。" +
                    "模糊越大背景越柔和，背景遮罩日间提亮、夜间压暗让文字更清楚。"
                else "先选图再调效果，参数会保留，选好图立即按这些效果显示。" +
                    "区块清晰度对各个界面的区块统一生效。")
        }
        // 哥哥 2026-12-26：网络壁纸库不在壁纸页平铺，点入口进独立挑选界面。
        DisplayRow(2, "网络壁纸库", "国内直连图源 · 点进去挑选下载",
            dev.yingzhou.app.ui.appGlyph("image")) {
            dev.yingzhou.app.ui.YzPrimaryButton("进入挑选 ›", onClick = onOpenOnline,
                modifier = Modifier.fillMaxWidth(), icon = "image")
            StudioNote("热门 / 最新 / 动漫 / 风景等分类与搜索都在新界面，下载进度可见。")
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("移除壁纸？") },
            text = { Text("背景恢复纯色，App 里保存的这张壁纸图会被删掉；" +
                "「用过的壁纸」里其它图保留，可点 × 逐张删。相册原图不受影响。") },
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
