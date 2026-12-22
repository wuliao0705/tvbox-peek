package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzSwitch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import dev.yingzhou.app.player.*
import dev.yingzhou.app.player.advanced.PlaybackOrder
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.yzPressable

// 作者：无聊
// 优化07 播放功能区大升级：分段页签+分组船头卡+紧凑行（52dp）+
// 小开关，弹幕页内嵌链接管理（DanmakuSourcePanel），倍速/定时快捷档
// 一点即生效。原有功能逐项保留：常用三键、播放/画面/声音字幕/屏显
// 全部行与开关、弹幕显示设置。竖屏底部弹层（86% 高上限），横屏右侧
// 面板（420dp 宽），内容滚动不顶满屏。

/** 船头形：左上/右下大圆角、右上/左下收尖，与全 App 夜航同母题。 */
private fun prowShape(big: Int, small: Int) =
    RoundedCornerShape(big.dp, small.dp, big.dp, small.dp)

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
    onTimerEndOfEpisode: () -> Unit = {}) {
    var tab by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    val tabs = listOf("播放", "画面", "声音字幕", "屏显", "弹幕")
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(8.dp)) {
            val landscape = maxWidth > maxHeight
            Box(Modifier.fillMaxSize(),
                contentAlignment = if (landscape) Alignment.CenterEnd else Alignment.BottomCenter) {
                Surface(
                    Modifier
                        .then(if (landscape) Modifier.width(420.dp).fillMaxHeight()
                              else Modifier.fillMaxWidth().widthIn(max = 560.dp)
                                  .heightIn(max = 720.dp).fillMaxHeight(.88f)),
                    shape = prowShape(26, 12), color = colors.surface,
                    tonalElevation = 3.dp, shadowElevation = 10.dp) {
                    Column {
                        // 头部：图标座+标题/当前页签+完成键。
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(38.dp).clip(prowShape(14, 6))
                                .background(colors.primaryContainer),
                                contentAlignment = Alignment.Center) {
                                Icon(dev.yingzhou.app.ui.appGlyph("equalizer"), null,
                                    Modifier.size(20.dp), tint = colors.onPrimaryContainer)
                            }
                            Column(Modifier.weight(1f)) {
                                Text("播放功能", style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(tabs[tab] + " · 点按即生效",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant, maxLines = 1)
                            }
                            TextButton(onClick = onDismiss) { Text("完成") }
                        }
                        // 分段页签：等宽胶囊槽，选中主色舱+圆点指示。
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
                            .clip(prowShape(16, 8))
                            .background(colors.surfaceContainerHigh.copy(alpha = .6f))
                            .padding(4.dp).selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            tabs.forEachIndexed { index, label ->
                                val selected = tab == index
                                val tabInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                Box(Modifier.weight(1f).clip(prowShape(12, 6))
                                    .background(if (selected) colors.primary else colors.surface.copy(alpha = 0f))
                                    .yzPressScale(tabInteraction, .95f)
                                    .selectable(selected, interactionSource = tabInteraction,
                                        indication = null, role = Role.Tab, onClick = { tab = index })
                                    .heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
                                    Text(label, style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        textAlign = TextAlign.Center, maxLines = 1,
                                        color = if (selected) colors.onPrimary else colors.onSurfaceVariant)
                                }
                            }
                        }
                        key(tab) {
                            Column(Modifier.fillMaxWidth().weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp).padding(bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                when (tab) {
                                    0 -> {
                                        FunctionGroup("常用") {
                                            Row(Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Shortcut(dev.yingzhou.app.ui.appGlyph("refresh"), "重载视频", "重新取链", onReload)
                                                Shortcut(dev.yingzhou.app.ui.appGlyph("info"), "播放信息", "编码码率", onInformation)
                                                if (pipSupported) Shortcut(dev.yingzhou.app.ui.appGlyph("corner"), "画中画", "小窗续播", onPictureInPicture)
                                                else Shortcut(dev.yingzhou.app.ui.appGlyph("danmaku"), "弹幕链接", "换源匹配") { tab = 4 }
                                            }
                                        }
                                        FunctionGroup("播放") {
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("speed"), "播放速度", PlaybackSpeedRules.label(speed), onSpeed)
                                            QuickChips(listOf(.75f, 1f, 1.25f, 1.5f, 2f).map {
                                                PlaybackSpeedRules.label(it) to (speed == it)
                                            }) { index -> onSpeedValue(listOf(.75f, 1f, 1.25f, 1.5f, 2f)[index]) }
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("touch"), "长按加速", PlaybackSpeedRules.label(holdSpeed), onHoldSpeed)
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("timer"), "定时关闭", timerLabel, onTimer)
                                            QuickChips(listOf("15 分" to false, "30 分" to false, "60 分" to false, "播完本集" to false)) { index ->
                                                if (index < 3) onTimerMinutes(listOf(15, 30, 60)[index])
                                                else onTimerEndOfEpisode()
                                            }
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("fast"), "跳过片头片尾", skipLabel, onSkip)
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("repeat"), "播放顺序", orderLabel, onOrder)
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("bookmark"), "视频书签", bookmarkLabel, onBookmarks)
                                            // The order dialog can change the service mode independently of the legacy switch.
                                            val order = PlaybackOrder.entries.firstOrNull { it.label == orderLabel }
                                            val sequential = if (order == null) autoNext else order == PlaybackOrder.SEQUENTIAL
                                            FunctionToggle("自动下一集", sequential, onAutoNext, icon = dev.yingzhou.app.ui.appGlyph("next"))
                                            FunctionToggle("后台播放", advanced.backgroundPlay,
                                                { onAdvanced(advanced.copy(backgroundPlay = it)) },
                                                icon = dev.yingzhou.app.ui.appGlyph("headphones"))
                                            FunctionToggle("失败自动换线", advanced.autoSwitchSource,
                                                { onAdvanced(advanced.copy(autoSwitchSource = it)) },
                                                icon = dev.yingzhou.app.ui.appGlyph("globe"))
                                        }
                                    }
                                    1 -> {
                                        FunctionGroup("画面") {
                                            val ratio = options.resizeMode.coerceIn(0, 2)
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("crop"), "画面比例", listOf("适应", "裁切填满", "拉伸")[ratio]) {
                                                onOptions(options.copy(resizeMode = (ratio + 1) % 3))
                                            }
                                            QuickChips(listOf("适应", "裁切填满", "拉伸").mapIndexed { i, label -> label to (ratio == i) }) { index ->
                                                onOptions(options.copy(resizeMode = index))
                                            }
                                            FunctionToggle("左右翻转", advanced.mirrorX, { onAdvanced(advanced.copy(mirrorX = it)) }, icon = dev.yingzhou.app.ui.appGlyph("mirror"))
                                            FunctionToggle("上下翻转", advanced.mirrorY, { onAdvanced(advanced.copy(mirrorY = it)) }, icon = dev.yingzhou.app.ui.appGlyph("mirror"), angle = 90f)
                                        }
                                        FunctionGroup("视频") {
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("hd"), "视频轨选择") { onTrack(C.TRACK_TYPE_VIDEO) }
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("kernel"), "解码与缓冲", onClick = onDecoder)
                                        }
                                    }
                                    2 -> {
                                        FunctionGroup("声音") {
                                            FunctionToggle("听视频", advanced.audioMode, { onAdvanced(advanced.copy(audioMode = it)) }, icon = dev.yingzhou.app.ui.appGlyph("headphones"))
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("equalizer"), "音轨选择") { onTrack(C.TRACK_TYPE_AUDIO) }
                                        }
                                        FunctionGroup("字幕") {
                                            FunctionToggle(if (subtitlesAvailable) "显示字幕" else "无可用字幕轨道", options.showSubtitles,
                                                { onOptions(options.copy(showSubtitles = it)) }, subtitlesAvailable, dev.yingzhou.app.ui.appGlyph("subtitle"))
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("list"), "字幕选择") { onTrack(C.TRACK_TYPE_TEXT) }
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("font"), "字幕样式", dev.yingzhou.app.player.advanced.SubtitleSizeTiers.label(advanced.subtitleSizeSp), onSubtitleStyle)
                                        }
                                    }
                                    3 -> {
                                        FunctionGroup("控制栏") {
                                            FunctionToggle("影片标题", options.showTitle, { onOptions(options.copy(showTitle = it)) }, icon = dev.yingzhou.app.ui.appGlyph("font"))
                                            FunctionToggle("进度时间", options.showTime, { onOptions(options.copy(showTime = it)) }, icon = dev.yingzhou.app.ui.appGlyph("timer"))
                                            FunctionToggle("进度条", options.showProgress, { onOptions(options.copy(showProgress = it)) }, icon = dev.yingzhou.app.ui.appGlyph("range"))
                                            FunctionToggle("底部进度条常显", advanced.progressAlwaysVisible,
                                                { onAdvanced(advanced.copy(progressAlwaysVisible = it)) }, icon = dev.yingzhou.app.ui.appGlyph("line"))
                                        }
                                        FunctionGroup("状态信息") {
                                            FunctionToggle("分辨率", options.showResolution, { onOptions(options.copy(showResolution = it)) }, icon = dev.yingzhou.app.ui.appGlyph("hd"))
                                            FunctionToggle("系统时间", options.showClock, { onOptions(options.copy(showClock = it)) }, icon = dev.yingzhou.app.ui.appGlyph("timer"))
                                            FunctionToggle("电量", options.showBattery, { onOptions(options.copy(showBattery = it)) }, icon = dev.yingzhou.app.ui.appGlyph("battery"))
                                        }
                                    }
                                    else -> {
                                        FunctionGroup("弹幕来源") {
                                            DanmakuSourcePanel(
                                                danmakuStatus = danmakuStatus,
                                                onApplied = {
                                                    if (!options.showDanmaku) onOptions(options.copy(showDanmaku = true))
                                                    onReloadDanmaku()
                                                },
                                                onReloadDanmaku = onReloadDanmaku,
                                            )
                                            FunctionAction(dev.yingzhou.app.ui.appGlyph("refresh"), "重新加载弹幕", onClick = onReloadDanmaku)
                                        }
                                        FunctionGroup("显示与配色") { DanmakuSettings(options, onOptions) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FunctionGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 4.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Spacer(Modifier.size(4.dp, 14.dp).clip(RoundedCornerShape(2.dp)).background(c.primary))
            Text(title, Modifier.semantics { heading() },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, color = c.onSurfaceVariant)
        }
        Column(Modifier.fillMaxWidth().clip(prowShape(18, 8))
            .background(c.surfaceContainerLow.copy(alpha = .72f))
            .border(1.dp, c.outlineVariant.copy(alpha = .35f), prowShape(18, 8))
            .padding(horizontal = 12.dp, vertical = 6.dp), content = content)
    }
}

@Composable
private fun RowScope.Shortcut(icon: ImageVector, label: String, sub: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.weight(1f).clip(prowShape(16, 7))
        .background(c.surfaceContainerHigh.copy(alpha = .55f))
        .yzPressable(onClick = onClick, pressedScale = .95f)
        .heightIn(min = 72.dp).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(34.dp).clip(prowShape(12, 5)).background(c.primaryContainer),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(19.dp), tint = c.onPrimaryContainer)
        }
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
            textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** 快捷档 chips：一点即生效，选中态主色舱；不替代原行打开的完整对话框。 */
@Composable
private fun QuickChips(items: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 46.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEachIndexed { index, (label, selected) ->
            Box(Modifier.clip(prowShape(11, 5))
                .background(if (selected) c.primary else c.surfaceContainerHigh.copy(alpha = .7f))
                .yzPressable(onClick = { onPick(index) }, pressedScale = .94f)
                .heightIn(min = 34.dp).padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) c.onPrimary else c.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
private fun IconSeat(icon: ImageVector, angle: Float = 0f, enabled: Boolean = true) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(34.dp).clip(prowShape(12, 5))
        .background(c.surfaceContainerHigh.copy(alpha = if (enabled) .65f else .35f)),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(19.dp).rotate(angle),
            tint = if (enabled) c.onSurfaceVariant else c.outline)
    }
}

@Composable
internal fun FunctionToggle(label: String, value: Boolean, onChange: (Boolean) -> Unit,
    enabled: Boolean = true, icon: ImageVector? = null, angle: Float = 0f) {
    val tapHaptic = rememberYzTapHaptic()
    Row(Modifier.fillMaxWidth().toggleable(value, enabled, role = Role.Switch,
        onValueChange = { tapHaptic(); onChange(it) })
        .heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null) IconSeat(icon, angle, enabled)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        // 开关视觉收紧到行高协调比例（M3 默认 52×32 偏大），触控仍整行。
        Box(Modifier.width(46.dp), contentAlignment = Alignment.CenterEnd) {
            YzSwitch(value, onCheckedChange = null, enabled = enabled,
                modifier = Modifier.graphicsLayer { scaleX = .85f; scaleY = .85f })
        }
    }
}

@Composable
private fun FunctionAction(icon: ImageVector, label: String, value: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().yzPressable(onClick = onClick, pressedScale = .99f)
        .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconSeat(icon)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        Text(value, Modifier.weight(1f).padding(start = 8.dp, end = 4.dp), textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelMedium, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.primary)
        Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
    }
}
