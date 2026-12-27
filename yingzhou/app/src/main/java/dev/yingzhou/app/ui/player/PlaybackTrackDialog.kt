package dev.yingzhou.app.ui.player

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import dev.yingzhou.app.player.advanced.PlaybackTrackSelection
import dev.yingzhou.app.player.advanced.SavedTrackChoice
import dev.yingzhou.app.player.advanced.TrackMemoryMode

@OptIn(UnstableApi::class)
@Composable
fun PlaybackTrackDialog(player: Player, type: Int, onDismiss: () -> Unit,
    onChoiceSaved: (SavedTrackChoice) -> Unit = {},
    kernelId: String = "exo") {
    // IJK/MPV 适配层不暴露轨道表：明说不支持选轨，不冒充「无轨道」。
    val kernelHasTracks = kernelId.lowercase() in setOf("exo", "exo-media3")
    var revision by remember(player) { mutableIntStateOf(0) }
    var message by remember(player, type) { mutableStateOf<String?>(null) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) { revision++ }
            override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) { revision++ }
            override fun onAvailableCommandsChanged(commands: Player.Commands) { revision++ }
        }
        player.addListener(listener)
        revision++
        onDispose { player.removeListener(listener) }
    }
    val tracks = remember(player, revision) {
        runCatching { if (player.isCommandAvailable(Player.COMMAND_GET_TRACKS)) player.currentTracks else Tracks.EMPTY }
            .getOrDefault(Tracks.EMPTY)
    }
    val parameters = remember(player, revision) { runCatching { player.trackSelectionParameters }.getOrNull() }
    val choices = remember(tracks, type) { PlaybackTrackSelection.choices(tracks, type) }
    val canSet = remember(player, revision, type) {
        PlaybackTrackSelection.validType(type) && runCatching {
            player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)
        }.getOrDefault(false)
    }
    fun apply(saved: SavedTrackChoice? = null, change: () -> TrackSelectionParameters?) {
        if (!canSet) { message = "播放器当前不允许切换轨道"; return }
        val changed = runCatching {
            if (!player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return@runCatching false
            val next = change() ?: return@runCatching false
            player.trackSelectionParameters = next
            true
        }.getOrDefault(false)
        // per-show 记忆只在真应用成功后落盘，失效轨点选不覆盖旧记忆。
        if (changed && saved != null) runCatching { onChoiceSaved(saved) }
        message = if (changed) "已应用，实际选中轨道由播放器状态更新" else "轨道已变化或暂不可用，请从刷新后的列表重新选择"
        revision++
    }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text(PlaybackTrackSelection.title(type)) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!PlaybackTrackSelection.validType(type)) Text("不支持此轨道类型")
            if (!kernelHasTracks) Text(
                "当前 ${FunctionPanelRules.kernelDisplayLabel(kernelId)} 内核不提供轨道列表，无法在此选轨；切到 Media3 内核后可选" +
                    if (type == C.TRACK_TYPE_VIDEO) "清晰度。" else "音轨/字幕。",
                style = MaterialTheme.typography.bodySmall)
            else if (!canSet) Text("播放器当前不允许切换轨道", style = MaterialTheme.typography.bodySmall)
            PlayerSelectionRow(
                if (type == C.TRACK_TYPE_VIDEO) "自适应" else "自动",
                subtitle = when (type) {
                    C.TRACK_TYPE_VIDEO -> "按网速自动升降清晰度，固定某档后不再自适应"
                    C.TRACK_TYPE_TEXT -> "按语言偏好自动选字幕，并按剧记忆"
                    else -> "自动选音轨，并按剧记忆"
                },
                selected = parameters?.let { PlaybackTrackSelection.isAutomatic(it, type) } == true,
                enabled = canSet) {
                apply(SavedTrackChoice(TrackMemoryMode.AUTO)) { PlaybackTrackSelection.automatic(player.trackSelectionParameters, type) }
            }
            if (type == C.TRACK_TYPE_TEXT) PlayerSelectionRow("关闭字幕",
                selected = parameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true,
                enabled = canSet) {
                apply(SavedTrackChoice(TrackMemoryMode.OFF)) { PlaybackTrackSelection.subtitlesOff(player.trackSelectionParameters) }
            }
            if (kernelHasTracks && choices.isEmpty()) Text(
                "当前媒体没有可用${PlaybackTrackSelection.title(type)}轨道" +
                    if (type == C.TRACK_TYPE_TEXT) "（无内嵌/外挂字幕），准备完成或换集后会自动刷新。"
                    else "，准备完成或切换媒体后会自动刷新。",
                style = MaterialTheme.typography.bodySmall)
            choices.forEachIndexed { ordinal, choice ->
                val pinned = parameters?.overrides?.get(choice.group)?.trackIndices?.contains(choice.index) == true
                val disabled = parameters?.disabledTrackTypes?.contains(type) == true
                // 优化53：标题/状态分行，选中实心+✓；「正在使用」是
                // 播放器真实选中态，与用户固定选择分开标注不混淆。
                val subtitle = buildString {
                    if (!choice.supported) append("当前设备不支持")
                    else if (!disabled && choice.selected) append("正在使用")
                    if (pinned && !disabled) {
                        if (isNotEmpty()) append(" · ")
                        append("已固定")
                    }
                }
                PlayerSelectionRow("${ordinal + 1}. ${choice.label}",
                    subtitle = subtitle,
                    selected = pinned && !disabled,
                    enabled = canSet && choice.supported) {
                    apply(SavedTrackChoice(TrackMemoryMode.PINNED, choice.descriptor)) {
                        PlaybackTrackSelection.select(player.trackSelectionParameters, player.currentTracks,
                            type, choice.group, choice.index)
                    }
                }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

