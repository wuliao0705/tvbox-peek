package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.player.advanced.PlaybackInformation
import dev.yingzhou.app.ui.YzGlassIconTile
import dev.yingzhou.app.ui.YzIconKind
import dev.yingzhou.app.ui.YzIconTileSize
import kotlinx.coroutines.delay

/**
 * 播放数据面板（哥哥 2026-12-26 重设计）：旧版无边框无设计元素、
 * 一大块深蓝平铺。现每组一张描边分组卡：彩色渐变图标块+组名
 * +暖金发丝线，卡面主题渐变+主色描边，行高收紧 40dp 紧凑，
 * 来源/媒体/进度/网络/地址层次清晰，真实值、空值明说不编造。
 */
@Composable
fun PlaybackInformationDialog(item: PlaybackItem, player: Player, onDismiss: () -> Unit,
    kernelId: String = "exo",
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
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoGroup(YzIconKind.INTERFACE, "来源", listOf(
                "当前来源" to snapshot.source, "线路" to snapshot.line,
                "选集" to snapshot.episode, "播放内核" to snapshot.kernel))
            InfoGroup(YzIconKind.DRAMA, "媒体", listOf(
                "容器" to snapshot.container, "视频格式" to snapshot.video,
                "音频格式" to snapshot.audio))
            InfoGroup(YzIconKind.HISTORY, "进度", listOf(
                "当前位置" to snapshot.position, "总时长" to snapshot.duration,
                "已缓冲时长" to snapshot.buffered))
            InfoGroup(YzIconKind.GLOBE, "网络与缓冲", listOf(
                "网速估计" to snapshot.bandwidth,
                "前方已缓冲" to snapshot.bufferedAhead,
                "缓冲健康" to snapshot.bufferHealth), healthRow = "缓冲健康")
            AddressGroup(snapshot.url, copied) {
                clipboard.setText(AnnotatedString(snapshot.url)); copied = true
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
private fun GroupCard(kind: YzIconKind, title: String, content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape)
        .background(Brush.verticalGradient(listOf(
            c.surfaceContainerLow, c.surfaceContainerLow.copy(alpha = .72f))))
        .border(1.dp, c.primary.copy(alpha = .30f), shape)
        .padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            YzGlassIconTile(kind = kind, size = YzIconTileSize.compact)
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
            Box(Modifier.weight(1f).height(1.dp)
                .background(Brush.horizontalGradient(listOf(
                    c.primary.copy(alpha = .55f), c.primary.copy(alpha = 0f)))))
        }
        content()
    }
}

@Composable
private fun InfoGroup(kind: YzIconKind, title: String,
    rows: List<Pair<String, String>>, healthRow: String? = null) {
    val c = MaterialTheme.colorScheme
    GroupCard(kind, title) {
        rows.forEachIndexed { index, (label, value) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp)
                .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(label, fontSize = 12.5.sp, color = c.onSurfaceVariant, maxLines = 1)
                if (label == healthRow && value.isNotBlank()) {
                    val healthy = "健康" in value
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape)
                            .background(if (healthy) c.primary else c.error))
                        Text("  $value", fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace, textAlign = TextAlign.End,
                            color = if (healthy) c.primary else c.error,
                            fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Text(value.ifBlank { "暂无数据" }, Modifier.weight(1f),
                        fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.End,
                        color = if (value.isBlank()) c.onSurfaceVariant else c.onSurface)
                }
            }
            if (index < rows.lastIndex) HorizontalDivider(thickness = 1.dp,
                color = c.outlineVariant.copy(alpha = .45f),
                modifier = Modifier.padding(start = 2.dp))
        }
    }
}

@Composable
private fun AddressGroup(url: String, copied: Boolean, onCopy: () -> Unit) {
    val c = MaterialTheme.colorScheme
    GroupCard(YzIconKind.SHARE, "播放地址") {
        val inner = RoundedCornerShape(10.dp)
        Column(Modifier.fillMaxWidth().clip(inner)
            .background(c.background.copy(alpha = .55f))
            .border(1.dp, c.outlineVariant.copy(alpha = .6f), inner)
            .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(url.ifBlank { "尚未取到播放地址" }, fontSize = 12.sp,
                fontFamily = FontFamily.Monospace, color = c.onSurfaceVariant)
            if (url.isNotBlank()) TextButton(onClick = onCopy,
                modifier = Modifier.align(Alignment.End).heightIn(min = 40.dp)) {
                Text(if (copied) "✓ 已复制" else "复制地址",
                    color = c.primary, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
