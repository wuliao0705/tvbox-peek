package dev.yingzhou.app.player

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Put above the root tab bar. Clicking title returns to the exact active source/episode. */
@Composable
fun PlaybackMiniPlayer(onOpen: (PlaybackItem) -> Unit, modifier: Modifier = Modifier) {
    // 优化23：迷你条不读进度，订抹进度去重流（初值同口径抹过）。
    val state by PlaybackService.uiState.collectAsStateWithLifecycle(
        initialValue = PlaybackStateRules.withoutProgress(PlaybackService.state.value))
    val item = state.item ?: return
    val context = LocalContext.current
    Surface(modifier.fillMaxWidth(), tonalElevation = 4.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f).clickable { PlaybackNavigation.target(item); onOpen(item) }.padding(vertical = 10.dp)) {
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(state.error ?: "${item.episodeName} · ${if (state.playing) "后台播放中" else "已暂停"}",
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { context.startService(Intent(context, PlaybackService::class.java).setAction(PlaybackService.ACTION_TOGGLE)) }) {
                Text(if (state.playing) "暂停" else "播放")
            }
            TextButton(onClick = { context.startService(Intent(context, PlaybackService::class.java).setAction(PlaybackService.ACTION_STOP)) }) { Text("停止") }
        }
    }
}
