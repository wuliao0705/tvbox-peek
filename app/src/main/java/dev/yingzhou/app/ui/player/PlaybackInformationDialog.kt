package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.player.advanced.PlaybackInformation
import kotlinx.coroutines.delay

/** 优化50 播放数据：地址/编码/码率等真实值，地址可复制。
 *  优化53 路A 内页重设：旧版十项标签/值上下堆叠一长串、无分组、
 *  值左对齐难扫读；新版 来源/媒体/进度 三组卡，行内标签左、值右
 *  等宽对齐，空值明说「暂无数据」不编造，地址独立一组可复制。 */
@Composable
fun PlaybackInformationDialog(item: PlaybackItem, player: Player, onDismiss: () -> Unit,
    kernelId: String = "exo",
    // 内核真实带宽估计（Media3 有、IJK/MPV 无），每秒刷新同读。
    bandwidthBps: () -> Long? = { null }) {
    var snapshot by remember(item, player, kernelId) {
        mutableStateOf(PlaybackInformation.read(item, player, kernelId, bandwidthBps())) }
    LaunchedEffect(item, player, kernelId) {
        while (true) { snapshot = PlaybackInformation.read(item, player, kernelId, bandwidthBps()); delay(1000L) }
    }
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("播放数据") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            InfoGroup("来源", listOf(
                "当前来源" to snapshot.source, "线路" to snapshot.line,
                "选集" to snapshot.episode, "播放内核" to snapshot.kernel))
            InfoGroup("媒体", listOf(
                "容器" to snapshot.container, "视频格式" to snapshot.video,
                "音频格式" to snapshot.audio))
            InfoGroup("进度", listOf(
                "当前位置" to snapshot.position, "总时长" to snapshot.duration,
                "已缓冲时长" to snapshot.buffered))
            InfoGroup("网络与缓冲", listOf(
                "网速估计" to snapshot.bandwidth,
                "前方已缓冲" to snapshot.bufferedAhead,
                "缓冲健康" to snapshot.bufferHealth))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("播放地址", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(snapshot.url.ifBlank { "尚未取到播放地址" },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace)
                    if (snapshot.url.isNotBlank()) TextButton(onClick = {
                        clipboard.setText(AnnotatedString(snapshot.url)); copied = true
                    }, modifier = Modifier.align(Alignment.End)
                        .heightIn(min = 48.dp)) {
                        Text(if (copied) "✓ 已复制" else "复制地址")
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
private fun InfoGroup(title: String, rows: List<Pair<String, String>>) {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(c.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 4.dp)) {
            rows.forEachIndexed { index, (label, value) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium,
                        color = c.onSurfaceVariant, maxLines = 1)
                    Text(value.ifBlank { "暂无数据" },
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.End)
                }
                if (index < rows.lastIndex) HorizontalDivider(thickness = 1.dp,
                    color = c.outlineVariant)
            }
        }
    }
}
