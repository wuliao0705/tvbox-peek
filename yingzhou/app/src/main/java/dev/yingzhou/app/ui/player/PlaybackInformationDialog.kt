package dev.yingzhou.app.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.player.advanced.PlaybackInformation
import kotlinx.coroutines.delay

@Composable
fun PlaybackInformationDialog(item: PlaybackItem, player: Player, onDismiss: () -> Unit) {
    var snapshot by remember(item, player) { mutableStateOf(PlaybackInformation.read(item, player)) }
    LaunchedEffect(item, player) {
        while (true) { snapshot = PlaybackInformation.read(item, player); delay(1000L) }
    }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("播放信息") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("当前来源" to snapshot.source, "线路" to snapshot.line, "选集" to snapshot.episode,
                "播放内核" to snapshot.kernel, "容器" to snapshot.container, "视频格式" to snapshot.video,
                "音频格式" to snapshot.audio, "当前位置" to snapshot.position, "总时长" to snapshot.duration,
                "已缓冲时长" to snapshot.buffered).forEach { (label, value) ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}
