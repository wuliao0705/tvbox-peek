package dev.yingzhou.app.ui.player

import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
    onChoiceSaved: (SavedTrackChoice) -> Unit = {}) {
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
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!PlaybackTrackSelection.validType(type)) Text("不支持此轨道类型")
            if (!canSet) Text("播放器当前不允许切换轨道", style = MaterialTheme.typography.bodySmall)
            TrackSelectionRow("自动（保留其他类型的轨道设置）",
                parameters?.let { PlaybackTrackSelection.isAutomatic(it, type) } == true, canSet) {
                apply(SavedTrackChoice(TrackMemoryMode.AUTO)) { PlaybackTrackSelection.automatic(player.trackSelectionParameters, type) }
            }
            if (type == C.TRACK_TYPE_TEXT) TrackSelectionRow("关闭字幕",
                parameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true, canSet) {
                apply(SavedTrackChoice(TrackMemoryMode.OFF)) { PlaybackTrackSelection.subtitlesOff(player.trackSelectionParameters) }
            }
            if (choices.isEmpty()) Text("当前媒体尚无可用${PlaybackTrackSelection.title(type)}；准备完成或切换媒体后会自动刷新。",
                style = MaterialTheme.typography.bodySmall)
            choices.forEachIndexed { ordinal, choice ->
                val pinned = parameters?.overrides?.get(choice.group)?.trackIndices?.contains(choice.index) == true
                val disabled = parameters?.disabledTrackTypes?.contains(type) == true
                val label = buildString {
                    append("${ordinal + 1}. ${choice.label}")
                    if (!choice.supported) append("\n当前设备不支持")
                    else if (!disabled && choice.selected) append("\n正在使用")
                    if (pinned && !disabled) append(" · 已固定")
                }
                TrackSelectionRow(label, pinned && !disabled, canSet && choice.supported) {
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

@Composable
private fun TrackSelectionRow(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
