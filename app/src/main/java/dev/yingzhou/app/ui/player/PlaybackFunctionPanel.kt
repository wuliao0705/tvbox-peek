package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSwitch
import dev.yingzhou.app.ui.YzWakeMark

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import dev.yingzhou.app.player.*
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressable
import dev.yingzhou.app.ui.yzLiquidGlass

// 作者：无聊
/**
 * 播放功能面板（2026-12-25 按哥哥反馈重做）：不再全部堆一个页面。
 *
 * 旧版病灶：四宫格 + 三快捷 + 五个分组长列表一页滚到底，找个
 * 弹幕/字幕要划半天，全部同权重堆在一起不好看。
 * 新版按之前好看版本的分组口径做页签：播放 / 弹幕 / 字幕音轨 /
 * 画面 / 更多，每组独立一页、紧凑、彩色图标块（YzGlassIconTile
 * 每功能固定配色），常用档位（倍速/定时/比例）在所属页签内
 * 一键分段、点按即生效。全部功能与回调与旧版一一对应，只挪位
 * 不删功能：重载/信息/画中画在「播放/画面」快捷行，屏显与
 * 插件动作在「更多」。
 *
 * 弹幕口径：切页签/调弹幕样式只改显示参数，不重拉、不清已加载
 * 弹幕；只有弹幕开关、链接保存、重新加载三个明确动作才动弹幕。
 * autoNext/onAutoNext 参数保留只为回调签名兼容，面板内不渲染
 * （与播放顺序同一状态的别名，旧版已删）。
 */

/** 功能面板页签（纯规则可单测：顺序与归属固定）。 */
internal object FunctionPanelTabs {
    enum class Tab(val label: String, val icon: String) {
        PLAY("播放", "play-circle"),
        DANMAKU("弹幕", "danmaku"),
        SUBTITLE_AUDIO("字幕音轨", "subtitle"),
        PICTURE("画面", "crop"),
        MORE("更多", "settings"),
    }
    val tabs: List<Tab> = Tab.entries.toList()
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun PlaybackFunctionPanel(options: PlaybackDisplayOptions, onOptions: (PlaybackDisplayOptions) -> Unit,
    speed: Float, holdSpeed: Float, autoNext: Boolean, onAutoNext: (Boolean) -> Unit,
    onSpeed: () -> Unit, onHoldSpeed: () -> Unit,
    onDecoder: () -> Unit, subtitlesAvailable: Boolean, onDismiss: () -> Unit,
    advanced: dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions = dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions(),
    onAdvanced: (dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions) -> Unit = {},
    orderLabel: String = "顺序下一集", timerLabel: String = "未设置", skipLabel: String = "未设置",
    onOrder: () -> Unit = {}, onTimer: () -> Unit = {}, onSkip: () -> Unit = {}, onReload: () -> Unit = {},
    onReloadDanmaku: () -> Unit = {}, danmakuStatus: String = "", onTrack: (Int) -> Unit = {}, onSubtitleStyle: () -> Unit = {}, onInformation: () -> Unit = {},
    pipSupported: Boolean = false, onPictureInPicture: () -> Unit = {},
    bookmarkLabel: String = "未添加", onBookmarks: () -> Unit = {},
    onSpeedValue: (Float) -> Unit = {}, onTimerMinutes: (Int) -> Unit = {},
    onTimerEndOfEpisode: () -> Unit = {},
    // 弹幕开关走播放页 toggleDanmaku 真路径（可见提示+无弹幕时
    // 当场重载），不只翻 options 开关；未传时回退翻开关。
    onToggleDanmaku: (() -> Unit)? = null,
    // 扩展点上下文：当前播放标题/集名，带给 player_action 插件。
    pluginTitle: String = "", pluginEpisode: String = "",
    // 定时所选分钟（服务保存）：快捷档选中靠它判定，不反推倒计时。
    timerMinutes: Int = 0,
    // 当前内核与轨道当前值（真实状态）：画面页切核入口、轨道行显当前值，
    // IJK/MPV 不提供轨道表/字幕样式时明说，不摆假状态。
    kernelId: String = "exo",
    // 内核小下拉同顶栏口径：行下锚定小筛选，不跳页不弹整页框。
    kernelSelection: String = kernelId,
    kernelCapabilities: List<dev.yingzhou.app.player.kernel.KernelCapability> = emptyList(),
    onSelectKernel: (String) -> Unit = {},
    subtitleTrackLabel: String = "", audioTrackLabel: String = "",
    videoTrackLabel: String = "") {
    val colors = MaterialTheme.colorScheme
    val ratio = options.resizeMode.coerceIn(0, 2)
    var tab by remember { mutableStateOf(FunctionPanelTabs.Tab.PLAY) }
    var panelShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { panelShown = true }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val landscape = maxWidth > maxHeight
            val pm = PlayerFunctionLayoutRules.panelMetrics(landscape)
            // 面板外点按关闭；面板自身吞掉点按不误关。
            Box(Modifier.fillMaxSize()
                .background(androidx.compose.ui.graphics.Color.Black.copy(
                    alpha = PlayerFunctionLayoutRules.SCRIM_ALPHA))
                .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onDismiss))
            AnimatedVisibility(panelShown,
                modifier = Modifier.align(
                    if (landscape) Alignment.CenterEnd else Alignment.BottomCenter),
                enter = fadeIn(tween(PlayerFunctionLayoutRules.PANEL_ENTER_MS)) +
                    if (PlayerFunctionLayoutRules.panelEnterFrom(landscape) ==
                        PlayerFunctionLayoutRules.PanelEnterFrom.RIGHT)
                        slideInHorizontally(spring(
                            dampingRatio = PlayerFunctionLayoutRules.PANEL_SPRING_DAMPING,
                            stiffness = PlayerFunctionLayoutRules.PANEL_SPRING_STIFFNESS)) { it }
                    else slideInVertically(spring(
                        dampingRatio = PlayerFunctionLayoutRules.PANEL_SPRING_DAMPING,
                        stiffness = PlayerFunctionLayoutRules.PANEL_SPRING_STIFFNESS)) { it },
                exit = fadeOut(tween(PlayerFunctionLayoutRules.EDITOR_EXIT_MS))) {
            Surface(
                Modifier
                    .then(if (landscape) Modifier.width(PlayerFunctionLayoutRules
                              .landscapePanelWidthDp(maxWidth.value).dp)
                              .fillMaxHeight(PlayerFunctionLayoutRules
                                  .FUNCTION_PANEL_LANDSCAPE_FRACTION)
                          else Modifier.fillMaxWidth().widthIn(max =
                              PlayerFunctionLayoutRules.PORTRAIT_PANEL_MAX_WIDTH_DP.dp)
                              .fillMaxHeight(PlayerFunctionLayoutRules
                                  .FUNCTION_PANEL_PORTRAIT_FRACTION))
                    .clickable(interactionSource = remember { MutableInteractionSource() },
                        indication = null, onClick = {})
                    .playerPanelSurface(colors,
                        if (landscape) RoundedCornerShape(18.dp)
                        else dev.yingzhou.app.ui.YzShape.prowSheet),
                shape = if (landscape) RoundedCornerShape(18.dp)
                        else dev.yingzhou.app.ui.YzShape.prowSheet,
                color = androidx.compose.ui.graphics.Color.Transparent,
                tonalElevation = 0.dp, shadowElevation = 12.dp) {
                Column(Modifier.safeDrawingPadding().imePadding()) {
                    if (!landscape) Box(Modifier.fillMaxWidth().padding(top = 10.dp),
                        contentAlignment = Alignment.Center) {
                        Spacer(Modifier.size(40.dp, 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colors.outlineVariant))
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        YzWakeMark(height = 18.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("播放功能", style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("倍速 ${PlaybackSpeedRules.label(speed)} · ${FunctionPanelRules.ratioLabel(ratio)}" +
                                " · 弹幕${if (options.showDanmaku) "开" else "关"}" +
                                " · 定时${FunctionPanelRules.timerValueLabel(timerLabel)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = onDismiss,
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("完成", style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                    // 页签行：彩色图标块 + 文字，选中玻璃金舱。
                    Row(Modifier.fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = pm.horizontalPadding.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FunctionPanelTabs.tabs.forEach { entry ->
                            val selected = tab == entry
                            Row(Modifier.yzLiquidGlass(colors,
                                    RoundedCornerShape(12.dp), selected = selected)
                                .yzPressable(onClick = { tab = entry },
                                    pressedScale = .96f)
                                .semantics {
                                    this.selected = selected
                                    contentDescription = entry.label +
                                        if (selected) "，当前页签" else ""
                                }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                dev.yingzhou.app.ui.YzGlassIconTile(
                                    glyph = entry.icon, seed = entry.label,
                                    size = 24.dp, active = selected)
                                Text(entry.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold
                                        else FontWeight.Medium,
                                    color = if (selected) colors.onPrimary
                                        else colors.onSurface,
                                    maxLines = 1)
                            }
                        }
                    }
                    Column(Modifier.fillMaxWidth().weight(1f)
                        .verticalScroll(rememberScrollState(tab))
                        .padding(horizontal = pm.horizontalPadding.dp, vertical = 4.dp)
                        .padding(bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(pm.sectionGap.dp)) {
                        when (tab) {
                        FunctionPanelTabs.Tab.PLAY -> {
                            // 倍速/定时状态舱 + 一键分段（唯一入口）。
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(pm.tileGap.dp)) {
                                // 状态舱点按进自定义对话框（真键，不摆假舱）。
                                StateTile(pm.tileMinHeight, "speed", "倍速",
                                    PlaybackSpeedRules.label(speed), speed != 1f,
                                    chevron = true) { onSpeed() }
                                StateTile(pm.tileMinHeight, "timer", "定时关闭",
                                    FunctionPanelRules.timerValueLabel(timerLabel),
                                    FunctionPanelRules.timerState(timerLabel) !=
                                        FunctionPanelRules.TimerState.OFF,
                                    chevron = true) { onTimer() }
                            }
                            Segmented(
                                labels = FunctionPanelRules.speedQuickChoices.map {
                                    PlaybackSpeedRules.label(it) } + "自定义",
                                selectedIndex = FunctionPanelRules.speedQuickChoices
                                    .indexOfFirst {
                                        FunctionPanelRules.isSpeedSelected(speed, it) }
                                    .takeIf { it >= 0 }
                                    ?: if (FunctionPanelRules.isCustomSpeed(speed))
                                        FunctionPanelRules.speedQuickChoices.size else -1,
                                semanticsPrefix = "倍速", minHeightDp = pm.segmentedMinHeight,
                            ) { index ->
                                if (index < FunctionPanelRules.speedQuickChoices.size)
                                    onSpeedValue(
                                        FunctionPanelRules.speedQuickChoices[index])
                                else onSpeed()
                            }
                            Segmented(
                                labels = FunctionPanelRules.timerQuickMinutes
                                    .map { "$it 分" } + "播完本集",
                                selectedIndex = FunctionPanelRules
                                    .timerQuickSelectedIndex(timerLabel, timerMinutes),
                                semanticsPrefix = "定时关闭", minHeightDp = pm.segmentedMinHeight,
                            ) { index ->
                                if (index < FunctionPanelRules.timerQuickMinutes.size)
                                    onTimerMinutes(
                                        FunctionPanelRules.timerQuickMinutes[index])
                                else onTimerEndOfEpisode()
                            }
                            TextButton(onClick = onTimer,
                                modifier = Modifier.align(Alignment.End)
                                    .heightIn(min = 48.dp)) {
                                Text(if (FunctionPanelRules.timerState(timerLabel) ==
                                        FunctionPanelRules.TimerState.OFF)
                                    "自定义分钟" else "自定义 / 关闭定时")
                            }
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(pm.tileGap.dp)) {
                                Shortcut(pm.shortcutMinHeight, "refresh", "重载视频", "重新取链", onReload)
                                Shortcut(pm.shortcutMinHeight, "info", "播放信息", "编码码率", onInformation)
                                if (pipSupported)
                                    Shortcut(pm.shortcutMinHeight, "corner", "画中画", "小窗续播",
                                        onPictureInPicture)
                                else Spacer(Modifier.weight(1f))
                            }
                            Text("倍速按剧记忆，下次打开本剧自动恢复；长按画面加速、松开恢复原速。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant)
                            if (!pipSupported) Text("画中画：当前设备或系统不支持，未提供入口。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant)
                            FunctionGroup("播放") {
                                FunctionAction("touch", "长按加速",
                                    PlaybackSpeedRules.label(holdSpeed), pm.rowMinHeight, onHoldSpeed)
                                Hairline(inset = true)
                                FunctionAction("fast", "跳过片头片尾", skipLabel, pm.rowMinHeight, onSkip)
                                Hairline(inset = true)
                                FunctionAction("repeat", "播放顺序", orderLabel, pm.rowMinHeight, onOrder)
                                Hairline(inset = true)
                                FunctionAction("bookmark", "视频书签", bookmarkLabel, pm.rowMinHeight, onBookmarks)
                                Hairline(inset = true)
                                FunctionToggle("后台播放", advanced.backgroundPlay,
                                    { onAdvanced(advanced.copy(backgroundPlay = it)) },
                                    icon = "headphones", rowMinHeightDp = pm.rowMinHeight)
                                Hairline(inset = true)
                                FunctionToggle("失败自动换线", advanced.autoSwitchSource,
                                    { onAdvanced(advanced.copy(autoSwitchSource = it)) },
                                    icon = "globe", rowMinHeightDp = pm.rowMinHeight)
                            }
                        }
                        FunctionPanelTabs.Tab.DANMAKU -> {
                            // 弹幕页独立：开关/链接/样式都在这里，
                            // 调样式不重拉弹幕（见文件头口径）。
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(pm.tileGap.dp)) {
                                StateTile(pm.tileMinHeight,
                                    if (options.showDanmaku) "danmaku" else "danmaku-off",
                                    "弹幕",
                                    if (options.showDanmaku) "已开启" else "已关闭",
                                    options.showDanmaku) {
                                    if (onToggleDanmaku != null) onToggleDanmaku()
                                    else onOptions(options.copy(
                                        showDanmaku = !options.showDanmaku)) }
                                Shortcut(pm.shortcutMinHeight, "refresh",
                                    "重新加载弹幕", "手动重拉", onReloadDanmaku)
                            }
                            FunctionGroup("弹幕源") {
                                Box(Modifier.padding(vertical = 7.dp)) {
                                    DanmakuSourcePanel(
                                        danmakuStatus = danmakuStatus,
                                        onApplied = {
                                            if (!options.showDanmaku)
                                                onOptions(options.copy(showDanmaku = true))
                                            onReloadDanmaku()
                                        },
                                        onReloadDanmaku = onReloadDanmaku,
                                    )
                                }
                            }
                            FunctionGroup("弹幕显示") {
                                Box(Modifier.padding(vertical = 4.dp)) {
                                    Column { DanmakuSettings(options, onOptions, onToggleDanmaku = onToggleDanmaku) }
                                }
                            }
                        }
                        FunctionPanelTabs.Tab.SUBTITLE_AUDIO -> {
                            FunctionGroup("字幕") {
                                // MPV 无轨道表但 sub-visibility 真生效，不误禁用；
                                // IJK 字幕开关无接线，下方明说只在 Media3 生效。
                                FunctionToggle(
                                    when {
                                        subtitlesAvailable -> "显示字幕"
                                        kernelId.lowercase() == "mpv" -> "显示字幕"
                                        kernelId.lowercase() == "ijk" -> "显示字幕（IJK 不支持）"
                                        else -> "无可用字幕轨道"
                                    },
                                    options.showSubtitles,
                                    { onOptions(options.copy(showSubtitles = it)) },
                                    subtitlesAvailable || kernelId.lowercase() == "mpv",
                                    "subtitle", rowMinHeightDp = pm.rowMinHeight)
                                Hairline(inset = true)
                                FunctionAction("list", "字幕选择", subtitleTrackLabel, pm.rowMinHeight) {
                                    onTrack(C.TRACK_TYPE_TEXT) }
                                Hairline(inset = true)
                                FunctionAction("font", "字幕样式",
                                    dev.yingzhou.app.player.advanced.SubtitleSizeTiers
                                        .label(advanced.subtitleSizeSp), pm.rowMinHeight, onSubtitleStyle)
                            }
                            if (kernelId.lowercase() !in setOf("exo", "exo-media3"))
                                Text("当前 ${FunctionPanelRules.kernelDisplayLabel(kernelId)} 内核不提供轨道列表，字幕样式与听视频只在 Media3 内核生效；切到 Media3 后可选轨。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant)
                            FunctionGroup("声音") {
                                FunctionAction("equalizer", "音轨选择", audioTrackLabel, pm.rowMinHeight) {
                                    onTrack(C.TRACK_TYPE_AUDIO) }
                                Hairline(inset = true)
                                FunctionToggle("听视频", advanced.audioMode,
                                    { onAdvanced(advanced.copy(audioMode = it)) },
                                    icon = "headphones", rowMinHeightDp = pm.rowMinHeight)
                            }
                        }
                        FunctionPanelTabs.Tab.PICTURE -> {
                            ControlHead("crop", "画面比例",
                                FunctionPanelRules.ratioLabel(ratio))
                            Segmented(FunctionPanelRules.ratioLabels, ratio,
                                "画面比例", pm.segmentedMinHeight) { index ->
                                onOptions(options.copy(resizeMode = index))
                            }
                            FunctionGroup("画面") {
                                FunctionToggle("左右翻转", advanced.mirrorX,
                                    { onAdvanced(advanced.copy(mirrorX = it)) },
                                    icon = "mirror", rowMinHeightDp = pm.rowMinHeight)
                                Hairline(inset = true)
                                FunctionToggle("上下翻转", advanced.mirrorY,
                                    { onAdvanced(advanced.copy(mirrorY = it)) },
                                    icon = "mirror", angle = 90f, rowMinHeightDp = pm.rowMinHeight)
                                Hairline(inset = true)
                                FunctionAction("hd", "清晰度 / 视频轨", videoTrackLabel, pm.rowMinHeight) {
                                    onTrack(C.TRACK_TYPE_VIDEO) }
                                Hairline(inset = true)
                                Box {
                                    var kernelMenu by remember { mutableStateOf(false) }
                                    FunctionAction("kernel", "播放内核",
                                        FunctionPanelRules.kernelDisplayLabel(kernelId),
                                        pm.rowMinHeight) { kernelMenu = true }
                                    KernelSmallDropdown(kernelMenu, kernelId,
                                        kernelCapabilities, kernelSelection,
                                        onSelect = onSelectKernel,
                                        onDismiss = { kernelMenu = false })
                                }
                                Hairline(inset = true)
                                FunctionAction("settings", "解码与缓冲", "", pm.rowMinHeight) { onDecoder() }
                            }
                        }
                        FunctionPanelTabs.Tab.MORE -> {
                            FunctionGroup("屏显", caption = "点亮即显示") {
                                val overlays = listOf(
                                    Triple("影片标题", options.showTitle,
                                        { v: Boolean -> onOptions(options.copy(showTitle = v)) }),
                                    Triple("进度时间", options.showTime,
                                        { v: Boolean -> onOptions(options.copy(showTime = v)) }),
                                    Triple("进度条", options.showProgress,
                                        { v: Boolean -> onOptions(options.copy(showProgress = v)) }),
                                    Triple("底部进度常显", advanced.progressAlwaysVisible,
                                        { v: Boolean -> onAdvanced(
                                            advanced.copy(progressAlwaysVisible = v)) }),
                                    Triple("分辨率", options.showResolution,
                                        { v: Boolean -> onOptions(options.copy(showResolution = v)) }),
                                    Triple("系统时间", options.showClock,
                                        { v: Boolean -> onOptions(options.copy(showClock = v)) }),
                                    Triple("电量", options.showBattery,
                                        { v: Boolean -> onOptions(options.copy(showBattery = v)) }),
                                )
                                Column(Modifier.padding(vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    overlays.chunked(2).forEach { rowItems ->
                                        Row(Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            rowItems.forEach { (label, on, apply) ->
                                                YzChip(label, selected = on,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = { apply(!on) })
                                            }
                                            if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            // 插件播放功能区宿主位：无启用插件声明
                            // player_action 时不渲染。
                            FunctionGroup("未接线", caption = "不摆假键") {
                                Column(Modifier.padding(vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("投屏：尚未接线，暂不支持。",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant)
                                    Text("离线缓存下载：尚未接线，暂不支持（边播边缓存的播放缓存照常工作）。",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant)
                                }
                            }
                            dev.yingzhou.app.ui.plugin.PluginPlayerActions(
                                org.json.JSONObject()
                                    .put("title", pluginTitle)
                                    .put("episode", pluginEpisode)
                                    .toString())
                        }
                        }
                    }
                }
            }
            }
        }
    }
}

/** 常用卡小节头：图标+名称左、当前值右大字，值先于档位被看见。 */
@Composable
private fun ControlHead(icon: String, label: String, value: String) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.yingzhou.app.ui.YzGlassIconTile(
            glyph = icon, seed = label, size = 30.dp, active = true)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(value, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = c.primary, maxLines = 1)
    }
}

/**
 * 等宽分段档：整行拇指热区（高走 52 规范令牌 ≥48dp），选中主色舱+船头形，
 * 未选中静默；selectedIndex=-1 表示无档可证实选中，不假亮。
 */
@Composable
private fun Segmented(labels: List<String>, selectedIndex: Int,
    semanticsPrefix: String, minHeightDp: Int = 48, onPick: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()
        .yzLiquidGlass(c, RoundedCornerShape(12.dp), elevation = 2.dp)
        .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(Modifier.weight(1f)
                .minimumInteractiveComponentSize()
                .then(if (selected) Modifier.yzLiquidGlass(c, YzShape.prowControl,
                    selected = true) else Modifier.clip(YzShape.prowControl))
                .yzPressable(onClick = { onPick(index) }, pressedScale = .95f)
                .semantics {
                    this.selected = selected
                    contentDescription = "$semanticsPrefix $label" +
                        if (selected) "，当前" else ""
                }
                .heightIn(min = minHeightDp.dp).padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center) {
                // 优化53：分段选中玻璃金+✓，与单选行同一语言。
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (selected) Icon(appGlyph("check"), null,
                        Modifier.size(14.dp), tint = c.onPrimary)
                    Text(label, style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) c.onPrimary else c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** 状态舱：弹幕/定时半宽舱，激活态主色描边+浅底，值大字。 */
@Composable
private fun RowScope.StateTile(minHeightDp: Int, icon: String, label: String, value: String,
    active: Boolean, chevron: Boolean = false, expanded: Boolean = false,
    onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.weight(1f).yzLiquidGlass(c, RoundedCornerShape(14.dp),
            selected = active || expanded)
        .yzPressable(onClick = onClick, pressedScale = .96f)
        .semantics { contentDescription = "$label，$value" +
            if (expanded) "，已展开" else "" }
        .heightIn(min = minHeightDp.dp).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // 状态舱图标块：每功能固定配色，激活/展开时光晕+满饱和。
        dev.yingzhou.app.ui.YzGlassIconTile(
            glyph = icon, seed = label, size = 32.dp,
            active = active || expanded)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium,
                color = if (active || expanded) c.onPrimary.copy(alpha = .75f)
                    else c.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (active || expanded) c.onPrimary else c.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (chevron) {
            val chevronAngle by animateFloatAsState(if (expanded) 90f else 0f,
                tween(PlayerFunctionLayoutRules.CHEVRON_ROTATE_MS),
                label = "tileChevron")
            Icon(appGlyph("chevron"), null,
                Modifier.size(18.dp).rotate(chevronAngle),
                tint = if (expanded) c.primary else c.outline)
        }
    }
}

@Composable
private fun RowScope.Shortcut(minHeightDp: Int, icon: String, label: String, caption: String,
    onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.weight(1f).yzLiquidGlass(c, RoundedCornerShape(14.dp))
        .yzPressable(onClick = onClick, pressedScale = .96f)
        .semantics { contentDescription = "$label，$caption" }
        .heightIn(min = minHeightDp.dp).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        dev.yingzhou.app.ui.YzGlassIconTile(
            glyph = icon, seed = label,
            size = dev.yingzhou.app.ui.YzIconTileSize.large)
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1)
        Text(caption, style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun Hairline(inset: Boolean = false) {
    HorizontalDivider(
        modifier = if (inset) Modifier.padding(start = 32.dp) else Modifier,
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
}

@Composable
private fun FunctionGroup(title: String, caption: String = "",
    content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 2.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            YzWakeMark(height = 14.dp)
            Text(title, Modifier.semantics { heading() }.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold, color = c.onSurface)
            if (caption.isNotEmpty()) Text(caption,
                style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            // 暖金发丝线：组头设计元素，与播放数据卡头同语言。
            Spacer(Modifier.weight(.35f).height(1.dp)
                .background(Brush.horizontalGradient(listOf(
                    c.primary.copy(alpha = .55f), c.primary.copy(alpha = 0f)))))
        }
        Column(Modifier.fillMaxWidth()
            .yzLiquidGlass(c, RoundedCornerShape(14.dp), elevation = 2.dp)
            .padding(horizontal = 10.dp, vertical = 2.dp), content = content)
    }
}

@Composable
internal fun FunctionToggle(label: String, value: Boolean, onChange: (Boolean) -> Unit,
    enabled: Boolean = true, icon: String? = null, angle: Float = 0f,
    rowMinHeightDp: Int = 56) {
    val c = MaterialTheme.colorScheme
    val tapHaptic = rememberYzTapHaptic()
    Row(Modifier.fillMaxWidth().toggleable(value, enabled, role = Role.Switch,
        onValueChange = { tapHaptic(); onChange(it) })
        .heightIn(min = rowMinHeightDp.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // 优化53：无图标开关行不再留 20dp 空缩进，与滑杆/分组头左对齐。
        if (icon != null) dev.yingzhou.app.ui.YzGlassIconTile(
            glyph = icon, seed = label,
            size = dev.yingzhou.app.ui.YzIconTileSize.standard,
            active = value && enabled, enabled = enabled,
            modifier = Modifier.rotate(angle))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (enabled) c.onSurface else c.onSurfaceVariant)
        YzSwitch(value, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun FunctionAction(icon: String, label: String, value: String,
    rowMinHeightDp: Int = 56, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().yzPressable(onClick = onClick, pressedScale = .99f)
        .semantics { contentDescription = if (value.isEmpty()) label else "$label，$value" }
        .heightIn(min = rowMinHeightDp.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        dev.yingzhou.app.ui.YzGlassIconTile(
            glyph = icon, seed = label,
            size = dev.yingzhou.app.ui.YzIconTileSize.standard)
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        Text(value, Modifier.weight(1f), textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelLarge, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = c.primary, fontWeight = FontWeight.SemiBold)
        Icon(appGlyph("chevron"), null, Modifier.size(18.dp), tint = c.outline)
    }
}
