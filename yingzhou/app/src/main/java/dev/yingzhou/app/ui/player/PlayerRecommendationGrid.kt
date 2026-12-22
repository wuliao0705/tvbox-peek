package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.yzPressable

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.Vod

/**
 * 推荐货架（播放下半区尾部）：横滑海报卡并入单流滚动，
 * 不再是独立页签的整页网格。加载/失败/更多都在货架内闭环。
 */
@Composable
internal fun PlayerRecommendationShelf(
    state: PlayerRecommendations, opening: Boolean,
    onRetry: () -> Unit, onOpen: (Vod) -> Unit, modifier: Modifier = Modifier,
    onLoadMore: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()
            .padding(start = dev.yingzhou.app.ui.YzSpace.page, end = 4.dp, top = 18.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("为你推荐", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1)
                if (state.categoryName.isNotBlank()) Text(
                    "${state.categoryName} · 第 ${state.page.coerceAtLeast(1)} 页" +
                        if (state.pageCount > 0) " / ${state.pageCount}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (state.hasMore && !state.loadingMore && !state.loading)
                TextButton(onClick = onLoadMore, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("加载更多")
                }
        }
        if (opening) {
            LinearProgressIndicator(Modifier.fillMaxWidth()
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page))
            Text("正在打开推荐…",
                Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall)
        }
        when {
            state.loading && state.items.isEmpty() -> Row(
                Modifier.fillMaxWidth().padding(
                    horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("加载当前播放源的推荐…", style = MaterialTheme.typography.bodyMedium)
            }
            state.items.isEmpty() -> Row(
                Modifier.fillMaxWidth().padding(
                    horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(state.error ?: "当前播放源暂无推荐",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = if (state.hasMore) onLoadMore else onRetry,
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (state.hasMore) "继续加载分类" else "重新加载")
                }
            }
            else -> {
                if (state.error != null) Row(
                    Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(state.error, Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = if (state.hasMore) onLoadMore else onRetry) {
                        Text("重试")
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(
                        horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.items, key = { it.vodId }) { vod ->
                        Column(Modifier.width(112.dp)
                            .yzPressable(onClick = { onOpen(vod) },
                                enabled = !opening, pressedScale = .97f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PlayerPoster(vod, Modifier.fillMaxWidth().aspectRatio(.70f))
                            Text(vod.vodName, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val meta = listOf(vod.vodRemarks, vod.typeName)
                                .filter { it.isNotBlank() }.joinToString(" · ")
                            if (meta.isNotBlank()) Text(meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (state.loadingMore || state.loading)
                    LinearProgressIndicator(Modifier.fillMaxWidth()
                        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page))
                else if (!state.hasMore) Text("已加载全部可用推荐",
                    Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
