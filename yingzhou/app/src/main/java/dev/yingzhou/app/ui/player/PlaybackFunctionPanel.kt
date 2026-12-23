package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSwitch
import dev.yingzhou.app.ui.YzWakeMark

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
    var tab by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val landscape = maxWidth > maxHeight
            // 面板外点按关闭；面板自身吞掉点按不误关。
            Box(Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onDismiss))
            Surface(
                Modifier
                    .align(if (landscape) Alignment.CenterEnd else Alignment.BottomCenter)
                    .then(if (landscape) Modifier.width(400.dp).fillMaxHeight()
                          else Modifier.fillMaxWidth().widthIn(max = 560.dp).fillMaxHeight(.92f))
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
                            Text(FunctionPanelRules.summaryLine(
                                    PlaybackSpeedRules.label(speed), ratio,
                                    options.showDanmaku, timerLabel),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primary, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(appGlyph("close"), "关闭播放功能", Modifier.size(22.dp),
                                tint = colors.onSurfaceVariant)
                        }
                    }
                    Column(Modifier.fillMaxWidth().weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .padding(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp)) {

                        // 优化47 在之前五页签/四宫格骨架上升级：四宫格显真实值一键达，页签分工去重复。
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StateTile(appGlyph("speed"), "倍速", PlaybackSpeedRules.label(speed), speed != 1f) { onSpeed() }
                            StateTile(appGlyph("crop"), "画面比例", FunctionPanelRules.ratioLabel(ratio), ratio != 0) {
                                onOptions(options.copy(resizeMode = (ratio + 1) % 3)) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StateTile(appGlyph(if (options.showDanmaku) "danmaku" else "danmaku-off"), "弹幕",
                                if (options.showDanmaku) "已开启" else "已关闭", options.showDanmaku) {
                                if (onToggleDanmaku != null) onToggleDanmaku()
                                else onOptions(options.copy(showDanmaku = !options.showDanmaku)) }
                            StateTile(appGlyph("timer"), "定时关闭",
                                FunctionPanelRules.timerValueLabel(timerLabel),
                                FunctionPanelRules.timerState(timerLabel) != FunctionPanelRules.TimerState.OFF,
                                chevron = true, onClick = onTimer)
                        }
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceContainerHigh.copy(alpha = .6f)).padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FunctionPanelRules.tabLabels.forEachIndexed { i, label ->
                                Box(Modifier.weight(1f)
                                    .clip(if (tab == i) YzShape.prowControl else RoundedCornerShape(10.dp))
                                    .background(if (tab == i) colors.primary else colors.surface.copy(alpha = 0f))
                                    .yzPressable(onClick = { tab = i }, pressedScale = .95f)
                                    .semantics { selected = tab == i }
                                    .heightIn(min = 46.dp),
                                    contentAlignment = Alignment.Center) {
                                    Text(label, style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal,
                                        color = if (tab == i) colors.onPrimary else colors.onSurfaceVariant,
                                        maxLines = 1)
                                }
                            }
                        }
                        if (tab == 0 || tab == 1) Column(Modifier.fillMaxWidth().clip(YzShape.prowCard)
                            .background(colors.surfaceContainerLow)
                            .border(1.dp, colors.outlineVariant.copy(alpha = .4f), YzShape.prowCard)
                            .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (tab == 0) {
                            ControlHead(appGlyph("speed"), "倍速", PlaybackSpeedRules.label(speed))
                            Segmented(
                                labels = FunctionPanelRules.speedQuickChoices.map {
                                    PlaybackSpeedRules.label(it) } + "自定义",
                                selectedIndex = FunctionPanelRules.speedQuickChoices
                                    .indexOfFirst { FunctionPanelRules.isSpeedSelected(speed, it) }
                                    .takeIf { it >= 0 }
                                    ?: if (FunctionPanelRules.isCustomSpeed(speed))
                                        FunctionPanelRules.speedQuickChoices.size else -1,
                                semanticsPrefix = "倍速",
                            ) { index ->
                                if (index < FunctionPanelRules.speedQuickChoices.size)
                                    onSpeedValue(FunctionPanelRules.speedQuickChoices[index])
                                else onSpeed()
                            }
                            }
                            if (tab == 1) {
                            ControlHead(appGlyph("crop"), "画面比例",
                                FunctionPanelRules.ratioLabel(ratio))
                            Segmented(FunctionPanelRules.ratioLabels, ratio, "画面比例") { index ->
                                onOptions(options.copy(resizeMode = index))
                            }
                            }
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                StateTile(
                                    icon = appGlyph(if (options.showDanmaku) "danmaku" else "danmaku-off"),
                                    label = "弹幕",
                                    value = if (options.showDanmaku) "已开启" else "已关闭",
                                    active = options.showDanmaku,
                                ) {
                                    if (onToggleDanmaku != null) onToggleDanmaku()
                                    else onOptions(options.copy(
                                        showDanmaku = !options.showDanmaku))
                                }
                                StateTile(
                                    icon = appGlyph("timer"), label = "定时关闭",
                                    value = FunctionPanelRules.timerValueLabel(timerLabel),
                                    active = FunctionPanelRules.timerState(timerLabel) !=
                                        FunctionPanelRules.TimerState.OFF,
                                    chevron = true, onClick = onTimer)
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("定时快捷", style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
                                if (FunctionPanelRules.timerState(timerLabel) ==
                                    FunctionPanelRules.TimerState.COUNTDOWN)
                                    Text("剩余 ${timerLabel.trim()}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.primary, fontWeight = FontWeight.SemiBold)
                            }
                            Segmented(
                                labels = FunctionPanelRules.timerQuickMinutes.map { "$it 分" } +
                                    "播完本集",
                                // 分钟档无法从倒计时反推，不假亮；只有播完本集可证实。
                                selectedIndex = if (FunctionPanelRules.timerState(timerLabel) ==
                                    FunctionPanelRules.TimerState.END_OF_EPISODE)
                                    FunctionPanelRules.timerQuickMinutes.size else -1,
                                semanticsPrefix = "定时关闭",
                            ) { index ->
                                if (index < FunctionPanelRules.timerQuickMinutes.size)
                                    onTimerMinutes(FunctionPanelRules.timerQuickMinutes[index])
                                else onTimerEndOfEpisode()
                            }
                        }

                        if (tab == 0) Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Shortcut(appGlyph("refresh"), "重载视频", onReload)
                            Shortcut(appGlyph("info"), "播放信息", onInformation)
                            if (pipSupported)
                                Shortcut(appGlyph("corner"), "画中画", onPictureInPicture)
                        }

                        if (tab == 0) FunctionGroup("播放") {
                            FunctionAction(appGlyph("touch"), "长按加速",
                                PlaybackSpeedRules.label(holdSpeed), onHoldSpeed)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("fast"), "跳过片头片尾", skipLabel, onSkip)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("repeat"), "播放顺序", orderLabel, onOrder)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("bookmark"), "视频书签", bookmarkLabel, onBookmarks)
                            Hairline(inset = true)
                            FunctionToggle("后台播放", advanced.backgroundPlay,
                                { onAdvanced(advanced.copy(backgroundPlay = it)) },
                                icon = appGlyph("headphones"))
                            Hairline(inset = true)
                            FunctionToggle("失败自动换线", advanced.autoSwitchSource,
                                { onAdvanced(advanced.copy(autoSwitchSource = it)) },
                                icon = appGlyph("globe"))
                        }
                        if (tab == 1) FunctionGroup("画面") {
                            FunctionToggle("左右翻转", advanced.mirrorX,
                                { onAdvanced(advanced.copy(mirrorX = it)) },
                                icon = appGlyph("mirror"))
                            Hairline(inset = true)
                            FunctionToggle("上下翻转", advanced.mirrorY,
                                { onAdvanced(advanced.copy(mirrorY = it)) },
                                icon = appGlyph("mirror"), angle = 90f)
                            Hairline(inset = true)
                            FunctionAction(appGlyph("hd"), "视频轨选择", "") {
                                onTrack(C.TRACK_TYPE_VIDEO) }
                            Hairline(inset = true)
                            FunctionAction(appGlyph("kernel"), "解码与缓冲", "") { onDecoder() }
                        }
                        if (tab == 2) FunctionGroup("声音字幕") {
                            FunctionToggle("听视频", advanced.audioMode,
                                { onAdvanced(advanced.copy(audioMode = it)) },
                                icon = appGlyph("headphones"))
                            Hairline(inset = true)
                            FunctionAction(appGlyph("equalizer"), "音轨选择", "") {
                                onTrack(C.TRACK_TYPE_AUDIO) }
                            Hairline(inset = true)
                            FunctionToggle(
                                if (subtitlesAvailable) "显示字幕" else "无可用字幕轨道",
                                options.showSubtitles,
                                { onOptions(options.copy(showSubtitles = it)) },
                                subtitlesAvailable, appGlyph("subtitle"))
                            Hairline(inset = true)
                            FunctionAction(appGlyph("list"), "字幕选择", "") {
                                onTrack(C.TRACK_TYPE_TEXT) }
                            Hairline(inset = true)
                            FunctionAction(appGlyph("font"), "字幕样式",
                                dev.yingzhou.app.player.advanced.SubtitleSizeTiers
                                    .label(advanced.subtitleSizeSp), onSubtitleStyle)
                        }
                        if (tab == 3) FunctionGroup("屏显", caption = "点亮即显示") {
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
                        if (tab == 4) FunctionGroup("弹幕") {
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
                            FunctionAction(appGlyph("refresh"), "重新加载弹幕", "") {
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
 * 等宽分段档：整行拇指热区（高 46dp），选中主色舱+船头形，
 * 未选中静默；selectedIndex=-1 表示无档可证实选中，不假亮。
 */
@Composable
private fun Segmented(labels: List<String>, selectedIndex: Int,
    semanticsPrefix: String, onPick: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(c.surfaceContainerHigh.copy(alpha = .6f)).padding(4.dp),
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
                .heightIn(min = 46.dp).padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) c.onPrimary else c.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center)
            }
        }
    }
}

/** 状态舱：弹幕/定时半宽舱，激活态主色描边+浅底，值大字。 */
@Composable
private fun RowScope.StateTile(icon: ImageVector, label: String, value: String,
    active: Boolean, chevron: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.weight(1f).clip(YzShape.prowControl)
        .background(if (active) c.primaryContainer.copy(alpha = .55f)
                    else c.surfaceContainerHigh.copy(alpha = .5f))
        .border(1.dp, if (active) c.primary.copy(alpha = .5f)
                      else c.outlineVariant.copy(alpha = .4f), YzShape.prowControl)
        .yzPressable(onClick = onClick, pressedScale = .96f)
        .semantics { contentDescription = "$label，$value" }
        .heightIn(min = 68.dp).padding(horizontal = 12.dp, vertical = 10.dp),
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
        if (chevron) Icon(appGlyph("chevron"), null, Modifier.size(18.dp), tint = c.outline)
    }
}

@Composable
private fun RowScope.Shortcut(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.weight(1f).clip(YzShape.prowCard)
        .background(c.surfaceContainerLow)
        .border(1.dp, c.outlineVariant.copy(alpha = .4f), YzShape.prowCard)
        .yzPressable(onClick = onClick, pressedScale = .96f)
        .heightIn(min = 68.dp).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(22.dp), tint = c.primary)
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1)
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
        Column(Modifier.fillMaxWidth().clip(YzShape.prowCard)
            .background(c.surfaceContainerLow)
            .border(1.dp, c.outlineVariant.copy(alpha = .4f), YzShape.prowCard)
            .padding(horizontal = 14.dp, vertical = 4.dp), content = content)
    }
}

@Composable
internal fun FunctionToggle(label: String, value: Boolean, onChange: (Boolean) -> Unit,
    enabled: Boolean = true, icon: ImageVector? = null, angle: Float = 0f) {
    val c = MaterialTheme.colorScheme
    val tapHaptic = rememberYzTapHaptic()
    Row(Modifier.fillMaxWidth().toggleable(value, enabled, role = Role.Switch,
        onValueChange = { tapHaptic(); onChange(it) })
        .heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp).rotate(angle),
            tint = if (enabled) c.onSurfaceVariant else c.outline)
        else Spacer(Modifier.width(20.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (enabled) c.onSurface else c.onSurfaceVariant)
        YzSwitch(value, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun FunctionAction(icon: ImageVector, label: String, value: String,
    onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().yzPressable(onClick = onClick, pressedScale = .99f)
        .semantics { contentDescription = if (value.isEmpty()) label else "$label，$value" }
        .heightIn(min = 56.dp),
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
