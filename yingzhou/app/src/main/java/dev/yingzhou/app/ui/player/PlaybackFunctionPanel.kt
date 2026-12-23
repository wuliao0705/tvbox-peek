package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSwitch
import dev.yingzhou.app.ui.YzWakeMark

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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

// 作者：无聊
// 优化41 播放页重做·功能区：结构级重排，删三重重复入口。
// 旧版病灶：倍速/比例/定时/弹幕在宫格、分组行、chips 三处重复出现，
// 定时 chips 选中态恒假、chips 高 34dp 不够拇指、每行同款图标座同
// 权重无层级、面板四周悬空不对齐屏幕边缘。
// 新结构（学知名播放器「常用一屏+分组长尾」的长处，不照抄样式）：
//  1) 面板头状态摘要：倍速·比例·弹幕·定时真实当前值一眼可见；
//  2) 常用卡：倍速/比例分段一键档（唯一入口，自定义走对话框）、
//     弹幕/定时双状态舱、定时快捷档（选中态只亮可证实的播完本集）；
//  3) 快捷行：重载视频/播放信息/画中画；
//  4) 长尾分组：播放/画面/声音字幕/屏显/弹幕，行=图标+名+当前值，
//     屏显七开关收成点亮式双列 chips，不再占七行。
// 已删冗余（逐项）：播放组倍速行+chips、画面组比例行+chips、
// 播放组定时行+chips、自动下一集开关（与播放顺序同一状态的别名，
// 且会把单集循环误改成播完暂停）、快捷行重载弹幕（弹幕组保留唯一
// 入口）、快捷格副文案、完成文字钮（改 48dp 关闭键）。
// autoNext/onAutoNext 参数保留只为回调签名兼容，面板内不再渲染。
// 优化49 按真机截图形态定稿：四宫格状态舱+三快捷+分组列表单列滚动，
// 删五页签与页签卡（倍速/比例/弹幕/定时曾在宫格与页签卡各出现一遍，
// 分组里再现倍速/定时行+chips）。倍速/比例/定时点宫格就地展开唯一
// 编辑区（同时只开一个），弹幕宫格直接开关；分组只留长尾功能。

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
    // 弹幕舱走播放页 toggleDanmaku 真路径（可见提示+无弹幕时
    // 当场重载），不只翻 options 开关；未传时回退翻开关。
    onToggleDanmaku: (() -> Unit)? = null,
    // 扩展点上下文：当前播放标题/集名，带给 player_action 插件。
    pluginTitle: String = "", pluginEpisode: String = "") {
    val colors = MaterialTheme.colorScheme
    val ratio = options.resizeMode.coerceIn(0, 2)
    var expanded by remember { mutableStateOf<FunctionPanelRules.QuickPanel?>(null) }
    // 优化55：编辑区退场时保留最后一项渲染，收起动画不闪空。
    var lastExpanded by remember { mutableStateOf<FunctionPanelRules.QuickPanel?>(null) }
    LaunchedEffect(expanded) { if (expanded != null) lastExpanded = expanded }
    var panelShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { panelShown = true }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val landscape = maxWidth > maxHeight
            val pm = PlayerFunctionLayoutRules.panelMetrics(landscape)
            // 面板外点按关闭；面板自身吞掉点按不误关。
            // 优化53：遮罩压暗 + 面板不透明，展开/滚动不透底重影。
            Box(Modifier.fillMaxSize()
                .background(androidx.compose.ui.graphics.Color.Black.copy(
                    alpha = PlayerFunctionLayoutRules.SCRIM_ALPHA))
                .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onDismiss))
            AnimatedVisibility(panelShown,
                modifier = Modifier.align(
                    if (landscape) Alignment.CenterEnd else Alignment.BottomCenter),
                // 竖屏自下、横屏自右滑入（与贴边一致）：空间 spring
                // 轻微过冲 + 淡入不过冲（M3 Expressive 动效令牌）。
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
                              .landscapePanelWidthDp(maxWidth.value).dp).fillMaxHeight()
                          else Modifier.fillMaxWidth().widthIn(max =
                              PlayerFunctionLayoutRules.PORTRAIT_PANEL_MAX_WIDTH_DP.dp)
                              .fillMaxHeight(PlayerFunctionLayoutRules
                                  .PORTRAIT_PANEL_HEIGHT_FRACTION))
                    .clickable(interactionSource = remember { MutableInteractionSource() },
                        indication = null, onClick = {}),
                shape = if (landscape) RoundedCornerShape(topStart = 28.dp, bottomStart = 18.dp)
                        else RoundedCornerShape(topStart = 28.dp, topEnd = 14.dp),
                color = colors.surface, tonalElevation = 2.dp, shadowElevation = 12.dp) {
                Column(Modifier.safeDrawingPadding().imePadding()) {
                    if (!landscape) Box(Modifier.fillMaxWidth().padding(top = 10.dp),
                        contentAlignment = Alignment.Center) {
                        Spacer(Modifier.size(40.dp, 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colors.outlineVariant))
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("播放功能", style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("常用一屏 · 点按即生效",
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
                    Column(Modifier.fillMaxWidth().weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = pm.horizontalPadding.dp, vertical = 14.dp)
                        .padding(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(pm.sectionGap.dp)) {

                        // 优化49 四宫格状态舱：值即状态，点按就地展开唯一编辑区。
                        Column(verticalArrangement = Arrangement.spacedBy(pm.tileGap.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(pm.tileGap.dp)) {
                            StateTile(pm.tileMinHeight, appGlyph("speed"), "倍速", PlaybackSpeedRules.label(speed),
                                speed != 1f, chevron = true,
                                expanded = expanded == FunctionPanelRules.QuickPanel.SPEED) {
                                expanded = FunctionPanelRules.toggleQuickPanel(
                                    expanded, FunctionPanelRules.QuickPanel.SPEED) }
                            StateTile(pm.tileMinHeight, appGlyph("crop"), "画面比例",
                                FunctionPanelRules.ratioLabel(ratio), ratio != 0,
                                chevron = true,
                                expanded = expanded == FunctionPanelRules.QuickPanel.RATIO) {
                                expanded = FunctionPanelRules.toggleQuickPanel(
                                    expanded, FunctionPanelRules.QuickPanel.RATIO) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(pm.tileGap.dp)) {
                            StateTile(pm.tileMinHeight, appGlyph(if (options.showDanmaku) "danmaku" else "danmaku-off"), "弹幕",
                                if (options.showDanmaku) "已开启" else "已关闭", options.showDanmaku) {
                                if (onToggleDanmaku != null) onToggleDanmaku()
                                else onOptions(options.copy(showDanmaku = !options.showDanmaku)) }
                            StateTile(pm.tileMinHeight, appGlyph("timer"), "定时关闭",
                                FunctionPanelRules.timerValueLabel(timerLabel),
                                FunctionPanelRules.timerState(timerLabel) != FunctionPanelRules.TimerState.OFF,
                                chevron = true,
                                expanded = expanded == FunctionPanelRules.QuickPanel.TIMER) {
                                expanded = FunctionPanelRules.toggleQuickPanel(
                                    expanded, FunctionPanelRules.QuickPanel.TIMER) }
                        }
                        // 唯一编辑区：倍速/比例/定时三选一展开，不再在分组里重复出现。
                        AnimatedVisibility(expanded != null,
                            enter = fadeIn(tween(
                                PlayerFunctionLayoutRules.EDITOR_ENTER_MS)) +
                                expandVertically(spring(
                                    dampingRatio = PlayerFunctionLayoutRules.PANEL_SPRING_DAMPING,
                                    stiffness = PlayerFunctionLayoutRules.PANEL_SPRING_STIFFNESS)),
                            exit = fadeOut(tween(
                                PlayerFunctionLayoutRules.EDITOR_EXIT_MS)) +
                                shrinkVertically(tween(
                                    PlayerFunctionLayoutRules.EDITOR_EXIT_MS))) {
                        Column(Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.surfaceContainerLow)
                            .border(1.dp, colors.primary.copy(alpha = .35f),
                                RoundedCornerShape(18.dp))
                            .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            when (lastExpanded) {
                                FunctionPanelRules.QuickPanel.SPEED -> {
                                    ControlHead(appGlyph("speed"), "播放速度",
                                        PlaybackSpeedRules.label(speed))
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
                                }
                                FunctionPanelRules.QuickPanel.RATIO -> {
                                    ControlHead(appGlyph("crop"), "画面比例",
                                        FunctionPanelRules.ratioLabel(ratio))
                                    Segmented(FunctionPanelRules.ratioLabels, ratio,
                                        "画面比例", pm.segmentedMinHeight) { index ->
                                        onOptions(options.copy(resizeMode = index))
                                    }
                                }
                                FunctionPanelRules.QuickPanel.TIMER -> {
                                    ControlHead(appGlyph("timer"), "定时关闭",
                                        FunctionPanelRules.timerValueLabel(timerLabel))
                                    Segmented(
                                        labels = FunctionPanelRules.timerQuickMinutes
                                            .map { "$it 分" } + "播完本集",
                                        // 分钟档无法从倒计时反推，不假亮；
                                        // 只有播完本集可证实。
                                        selectedIndex = if (FunctionPanelRules
                                                .timerState(timerLabel) ==
                                            FunctionPanelRules.TimerState.END_OF_EPISODE)
                                            FunctionPanelRules.timerQuickMinutes.size else -1,
                                        semanticsPrefix = "定时关闭", minHeightDp = pm.segmentedMinHeight,
                                    ) { index ->
                                        if (index < FunctionPanelRules.timerQuickMinutes.size)
                                            onTimerMinutes(
                                                FunctionPanelRules.timerQuickMinutes[index])
                                        else onTimerEndOfEpisode()
                                    }
                                    // 自定义分钟/关闭定时走原对话框，功能不丢。
                                    TextButton(onClick = onTimer,
                                        modifier = Modifier.align(Alignment.End)
                                            .heightIn(min = 48.dp)) {
                                        Text(if (FunctionPanelRules.timerState(timerLabel) ==
                                                FunctionPanelRules.TimerState.OFF)
                                            "自定义分钟" else "自定义 / 关闭定时")
                                    }
                                }
                                null -> Unit
                            }
                        }
                        }
                        }

                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(pm.tileGap.dp)) {
                            Shortcut(pm.shortcutMinHeight, appGlyph("refresh"), "重载视频", "重新取链", onReload)
                            Shortcut(pm.shortcutMinHeight, appGlyph("info"), "播放信息", "编码码率", onInformation)
                            if (pipSupported)
                                Shortcut(pm.shortcutMinHeight, appGlyph("corner"), "画中画", "小窗续播",
                                    onPictureInPicture)
                            else Spacer(Modifier.weight(1f)) // 三槽恒定，卡宽不漂移
                        }

                        FunctionGroup("播放") {
                            FunctionAction(appGlyph("touch"), "长按加速",
                                PlaybackSpeedRules.label(holdSpeed), pm.rowMinHeight, onHoldSpeed)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("fast"), "跳过片头片尾", skipLabel, pm.rowMinHeight, onSkip)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("repeat"), "播放顺序", orderLabel, pm.rowMinHeight, onOrder)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("bookmark"), "视频书签", bookmarkLabel, pm.rowMinHeight, onBookmarks)
                            Hairline(inset = true)
                            FunctionToggle("后台播放", advanced.backgroundPlay,
                                { onAdvanced(advanced.copy(backgroundPlay = it)) },
                                icon = appGlyph("headphones"), rowMinHeightDp = pm.rowMinHeight)
                            Hairline(inset = true)
                            FunctionToggle("失败自动换线", advanced.autoSwitchSource,
                                { onAdvanced(advanced.copy(autoSwitchSource = it)) },
                                icon = appGlyph("globe"), rowMinHeightDp = pm.rowMinHeight)
                        }
                        FunctionGroup("画面") {
                            FunctionToggle("左右翻转", advanced.mirrorX,
                                { onAdvanced(advanced.copy(mirrorX = it)) },
                                icon = appGlyph("mirror"), rowMinHeightDp = pm.rowMinHeight)
                            Hairline(inset = true)
                            FunctionToggle("上下翻转", advanced.mirrorY,
                                { onAdvanced(advanced.copy(mirrorY = it)) },
                                icon = appGlyph("mirror"), angle = 90f, rowMinHeightDp = pm.rowMinHeight)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("hd"), "视频轨选择", "", pm.rowMinHeight) {
                                onTrack(C.TRACK_TYPE_VIDEO) }
                            Hairline(inset = true)
                            FunctionAction(appGlyph("kernel"), "解码与缓冲", "", pm.rowMinHeight) { onDecoder() }
                        }
                        FunctionGroup("声音字幕") {
                            FunctionToggle("听视频", advanced.audioMode,
                                { onAdvanced(advanced.copy(audioMode = it)) },
                                icon = appGlyph("headphones"), rowMinHeightDp = pm.rowMinHeight)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("equalizer"), "音轨选择", "", pm.rowMinHeight) {
                                onTrack(C.TRACK_TYPE_AUDIO) }
                            Hairline(inset = true)
                            FunctionToggle(
                                if (subtitlesAvailable) "显示字幕" else "无可用字幕轨道",
                                options.showSubtitles,
                                { onOptions(options.copy(showSubtitles = it)) },
                                subtitlesAvailable, appGlyph("subtitle"), rowMinHeightDp = pm.rowMinHeight)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("list"), "字幕选择", "", pm.rowMinHeight) {
                                onTrack(C.TRACK_TYPE_TEXT) }
                            Hairline(inset = true)
                            FunctionAction(appGlyph("font"), "字幕样式",
                                dev.yingzhou.app.player.advanced.SubtitleSizeTiers
                                    .label(advanced.subtitleSizeSp), pm.rowMinHeight, onSubtitleStyle)
                        }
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
                            Column(Modifier.padding(vertical = 10.dp),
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
                        FunctionGroup("弹幕") {
                            // 弹幕链接输入保留在弹幕组首行。
                            Box(Modifier.padding(vertical = 10.dp)) {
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
                            Hairline()
                            FunctionAction(appGlyph("refresh"), "重新加载弹幕", "", pm.rowMinHeight) {
                                onReloadDanmaku() }
                            Hairline()
                            Box(Modifier.padding(vertical = 6.dp)) {
                                Column { DanmakuSettings(options, onOptions) }
                            }
                        }
                        // 路5 插件播放功能区宿主位：无启用插件声明
                        // player_action 时不渲染，功能区零变化。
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

/** 常用卡小节头：图标+名称左、当前值右大字，值先于档位被看见。 */
@Composable
private fun ControlHead(icon: ImageVector, label: String, value: String) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = c.onSurfaceVariant)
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
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(c.surfaceContainerHigh).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(Modifier.weight(1f)
                .clip(if (selected) YzShape.prowControl else RoundedCornerShape(10.dp))
                .background(if (selected) c.primary else c.surface.copy(alpha = 0f))
                .yzPressable(onClick = { onPick(index) }, pressedScale = .95f)
                .semantics {
                    this.selected = selected
                    contentDescription = "$semanticsPrefix $label" +
                        if (selected) "，当前" else ""
                }
                .heightIn(min = minHeightDp.dp).padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center) {
                // 优化53：分段选中实心主色+✓，与单选行同一语言。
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
private fun RowScope.StateTile(minHeightDp: Int, icon: ImageVector, label: String, value: String,
    active: Boolean, chevron: Boolean = false, expanded: Boolean = false,
    onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
        .background(if (active || expanded) c.primaryContainer
                    else c.surfaceContainerHigh)
        .border(1.dp, if (expanded) c.primary
                      else if (active) c.primary.copy(alpha = .5f)
                      else c.outlineVariant.copy(alpha = .4f), RoundedCornerShape(18.dp))
        .yzPressable(onClick = onClick, pressedScale = .96f)
        .semantics { contentDescription = "$label，$value" +
            if (expanded) "，已展开" else "" }
        .heightIn(min = minHeightDp.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.size(24.dp),
            tint = if (active) c.primary else c.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium,
                color = c.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (active) c.onSurface else c.onSurfaceVariant,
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
private fun RowScope.Shortcut(minHeightDp: Int, icon: ImageVector, label: String, caption: String,
    onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
        .background(c.surfaceContainerLow)
        .border(1.dp, c.outlineVariant.copy(alpha = .4f), RoundedCornerShape(18.dp))
        .yzPressable(onClick = onClick, pressedScale = .96f)
        .semantics { contentDescription = "$label，$caption" }
        .heightIn(min = minHeightDp.dp).padding(vertical = 12.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(24.dp), tint = c.primary)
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
        Row(Modifier.padding(start = 2.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            YzWakeMark(height = 14.dp)
            Text(title, Modifier.semantics { heading() }.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold, color = c.onSurface)
            if (caption.isNotEmpty()) Text(caption,
                style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(c.surfaceContainerLow)
            .border(1.dp, c.outlineVariant.copy(alpha = .4f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 4.dp), content = content)
    }
}

@Composable
internal fun FunctionToggle(label: String, value: Boolean, onChange: (Boolean) -> Unit,
    enabled: Boolean = true, icon: ImageVector? = null, angle: Float = 0f,
    rowMinHeightDp: Int = 56) {
    val c = MaterialTheme.colorScheme
    val tapHaptic = rememberYzTapHaptic()
    Row(Modifier.fillMaxWidth().toggleable(value, enabled, role = Role.Switch,
        onValueChange = { tapHaptic(); onChange(it) })
        .heightIn(min = rowMinHeightDp.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // 优化53：无图标开关行不再留 20dp 空缩进，与滑杆/分组头左对齐。
        if (icon != null) Icon(icon, null, Modifier.size(20.dp).rotate(angle),
            tint = if (enabled) c.onSurfaceVariant else c.outline)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (enabled) c.onSurface else c.onSurfaceVariant)
        YzSwitch(value, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun FunctionAction(icon: ImageVector, label: String, value: String,
    rowMinHeightDp: Int = 56, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().yzPressable(onClick = onClick, pressedScale = .99f)
        .semantics { contentDescription = if (value.isEmpty()) label else "$label，$value" }
        .heightIn(min = rowMinHeightDp.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = c.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        Text(value, Modifier.weight(1f), textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelLarge, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = c.primary, fontWeight = FontWeight.SemiBold)
        Icon(appGlyph("chevron"), null, Modifier.size(18.dp), tint = c.outline)
    }
}
