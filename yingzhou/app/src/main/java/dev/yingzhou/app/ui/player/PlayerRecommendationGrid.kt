package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.yzPressable

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.Vod

@Composable
internal fun PlayerRecommendationGrid(
    state: PlayerRecommendations, opening: Boolean,
    onRetry: () -> Unit, onOpen: (Vod) -> Unit, modifier: Modifier = Modifier,
    onLoadMore: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
        if (opening) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("正在打开推荐…", Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall)
        }
        if (state.loading && state.items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                    Text("加载当前播放源的推荐…", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else if (state.items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.error ?: "当前播放源暂无推荐", style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = if (state.hasMore) onLoadMore else onRetry) {
                        Text(if (state.hasMore) "继续加载分类" else "重新加载")
                    }
                }
            }
        } else {
            if (state.error != null) Row(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page), verticalAlignment = Alignment.CenterVertically) {
                Text(state.error, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = if (state.hasMore) onLoadMore else onRetry) { Text("重试") }
            }
            LazyVerticalGrid(columns = GridCells.Adaptive(104.dp), modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 12.dp, bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (state.categoryName.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("${state.categoryName} · 第 ${state.page.coerceAtLeast(1)} 页" +
                        if (state.pageCount > 0) " / ${state.pageCount}" else "", style = MaterialTheme.typography.bodySmall)
                }
                items(state.items, key = { it.vodId }) { vod ->
                    Column(Modifier.fillMaxWidth().animateItem().yzPressable(onClick = { onOpen(vod) }, enabled = !opening, pressedScale = .97f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PlayerPoster(vod, Modifier.fillMaxWidth().aspectRatio(.70f))
                        Text(vod.vodName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val meta = listOf(vod.vodRemarks, vod.typeName).filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (state.loadingMore || state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (state.hasMore) TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) { Text("加载更多推荐") }
                    else Text("已加载全部可用推荐", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
