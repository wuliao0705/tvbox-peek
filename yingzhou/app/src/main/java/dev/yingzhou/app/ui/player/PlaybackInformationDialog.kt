package dev.yingzhou.app.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.player.advanced.PlaybackInformation
import kotlinx.coroutines.delay

/** 优化50 播放数据：地址/编码/码率等真实值，地址可复制。 */
@Composable
fun PlaybackInformationDialog(item: PlaybackItem, player: Player, onDismiss: () -> Unit,
    kernelId: String = "exo") {
    var snapshot by remember(item, player, kernelId) {
        mutableStateOf(PlaybackInformation.read(item, player, kernelId)) }
    LaunchedEffect(item, player, kernelId) {
        while (true) { snapshot = PlaybackInformation.read(item, player, kernelId); delay(1000L) }
    }
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("播放数据") }, text = {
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
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("播放地址", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(snapshot.url.ifBlank { "尚未取到播放地址" },
                    style = MaterialTheme.typography.bodySmall)
                if (snapshot.url.isNotBlank()) TextButton(onClick = {
                    clipboard.setText(AnnotatedString(snapshot.url)); copied = true
                }) { Text(if (copied) "已复制" else "复制地址") }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}
