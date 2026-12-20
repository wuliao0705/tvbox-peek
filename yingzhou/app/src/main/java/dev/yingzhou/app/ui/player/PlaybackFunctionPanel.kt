package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzSwitch

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import dev.yingzhou.app.player.*
import dev.yingzhou.app.player.advanced.PlaybackOrder
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.yzPressable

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
    bookmarkLabel: String = "未添加", onBookmarks: () -> Unit = {}) {
    var tab by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(8.dp), contentAlignment = Alignment.CenterEnd) {
            Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(max = 760.dp).fillMaxHeight(),
                shape = RoundedCornerShape(20.dp), color = colors.surface) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("播放功能", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = onDismiss) { Text("完成") }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                        listOf("播放", "画面", "声音字幕", "屏显", "弹幕").forEachIndexed { index, label ->
                            val selected = tab == index
                            val tabInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            Box(Modifier.widthIn(min = if (index == 2) 90.dp else 64.dp)
                                .yzPressScale(tabInteraction, .94f)
                                .selectable(selected, interactionSource = tabInteraction,
                                    indication = null, role = Role.Tab, onClick = { tab = index })
                                .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                                    color = if (selected) colors.primary else colors.onSurfaceVariant)
                                if (selected) Spacer(Modifier.align(Alignment.BottomCenter).size(24.dp, 3.dp)
                                    .background(colors.primary, RoundedCornerShape(2.dp)))
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    key(tab) {
                        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                            when (tab) {
                                0 -> {
                                    FunctionGroup("常用") {
                                    Row(Modifier.fillMaxWidth()) {
                                        Shortcut(dev.yingzhou.app.ui.appGlyph("refresh"), "重载视频", onReload)
                                        Shortcut(dev.yingzhou.app.ui.appGlyph("info"), "播放信息", onInformation)
                                        if (pipSupported) Shortcut(dev.yingzhou.app.ui.appGlyph("corner"), "画中画", onPictureInPicture)
                                    }
                                    }
                                    FunctionGroup("播放") {
                                    FunctionAction(dev.yingzhou.app.ui.appGlyph("speed"), "播放速度", PlaybackSpeedRules.label(speed), onSpeed)
                                    FunctionAction(dev.yingzhou.app.ui.appGlyph("touch"), "长按加速", PlaybackSpeedRules.label(holdSpeed), onHoldSpeed)
                                    FunctionAction(dev.yingzhou.app.ui.appGlyph("timer"), "定时关闭", timerLabel, onTimer)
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
                                        if (danmakuStatus.isNotBlank()) Text(danmakuStatus,
                                            Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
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

@Composable
private fun FunctionGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Text(title, Modifier.padding(start = 3.dp, bottom = 7.dp).semantics { heading() },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            color = c.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), content = content)
    }
}

@Composable
private fun RowScope.Shortcut(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(4.dp))
        .yzPressable(onClick = onClick, pressedScale = .94f)
        .heightIn(min = 48.dp).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun FunctionToggle(label: String, value: Boolean, onChange: (Boolean) -> Unit,
    enabled: Boolean = true, icon: ImageVector? = null, angle: Float = 0f) {
    val tapHaptic = rememberYzTapHaptic()
    Row(Modifier.fillMaxWidth().toggleable(value, enabled, role = Role.Switch,
        onValueChange = { tapHaptic(); onChange(it) })
        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp).rotate(angle), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        YzSwitch(value, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun FunctionAction(icon: ImageVector, label: String, value: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().yzPressable(onClick = onClick, pressedScale = .985f)
        .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f).padding(start = 8.dp, end = 4.dp), textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
    }
}
