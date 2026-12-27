package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.yzPressable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.Vod

/**
 * 推荐货架（播放下半区尾部，优化41 重做）：横滑海报卡。
 * 旧版把分页状态全摊在界面上（「第 x 页 / y」+ 头部加载更多钮 +
 * 底部「已加载全部」+ 进度条），用户只关心下一张卡。新版：
 * 头部只留标题与分类，加载更多是货架尾部一张同尺寸卡，
 * 加载中在尾卡内转圈；空/错只占一行并给重试，不画假数据。
 */
@Composable
internal fun PlayerRecommendationShelf(
    state: PlayerRecommendations, opening: Boolean,
    onRetry: () -> Unit, onOpen: (Vod) -> Unit, modifier: Modifier = Modifier,
    onLoadMore: () -> Unit = {},
) {
    val page = dev.yingzhou.app.ui.YzSpace.page
    // 分页可能回重复 vodId，LazyRow key 重复会崩，先去重保序。
    val items = remember(state.items) {
        PlayerLowerPaneRules.dedupeIndices(state.items.map { it.vodId })
            .map { state.items[it] }
    }
    Column(modifier.fillMaxWidth().padding(top = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = page),
            verticalAlignment = Alignment.CenterVertically) {
            Text("为你推荐", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, maxLines = 1)
            if (state.categoryName.isNotBlank()) Text(
                " · ${state.categoryName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (opening) {
            LinearProgressIndicator(Modifier.fillMaxWidth()
                .padding(horizontal = page).padding(top = 10.dp))
            Text("正在打开推荐…",
                Modifier.padding(horizontal = page, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            state.loading && items.isEmpty() -> Row(
                Modifier.fillMaxWidth().padding(horizontal = page, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("加载当前播放源的推荐…", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items.isEmpty() -> Row(
                Modifier.fillMaxWidth().padding(start = page, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(state.error ?: "当前播放源暂无推荐",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = if (state.hasMore) onLoadMore else onRetry,
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (state.hasMore) "继续加载" else "重新加载")
                }
            }
            else -> {
                if (state.error != null) Row(
                    Modifier.fillMaxWidth().padding(start = page, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(state.error, Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = if (state.hasMore) onLoadMore else onRetry,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("重试")
                    }
                }
                val shelfState = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyRow(
                    state = shelfState,
                    flingBehavior = dev.yingzhou.app.ui.rememberYzSnapFling(shelfState),
                    contentPadding = PaddingValues(
                        horizontal = page, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(items, key = { index, vod -> "$index|${vod.vodId}" }) { _, vod ->
                        Column(Modifier.width(104.dp)
                            .yzPressable(onClick = { onOpen(vod) },
                                enabled = !opening, pressedScale = .97f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PlayerPoster(vod, Modifier.fillMaxWidth().aspectRatio(.70f))
                            Text(vod.vodName, style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.heightIn(min = 40.dp))
                            val meta = PlayerLowerPaneRules.recommendationMeta(
                                vod.vodRemarks, vod.typeName)
                            if (meta.isNotBlank()) Text(meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    // 尾卡即加载更多：与海报卡同宽同高，滑到尾自然看见，
                    // 不再头部按钮 + 底部状态文案两处重复交代分页。
                    if (state.hasMore || state.loadingMore || state.loading) item(key = "load-more") {
                        Column(Modifier.width(104.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(.70f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh
                                    .copy(alpha = .55f))
                                .border(1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f),
                                    RoundedCornerShape(12.dp))
                                .yzPressable(onClick = onLoadMore,
                                    enabled = !opening && !state.loadingMore && !state.loading,
                                    pressedScale = .97f),
                                contentAlignment = Alignment.Center) {
                                if (state.loadingMore || state.loading)
                                    CircularProgressIndicator(
                                        Modifier.size(24.dp), strokeWidth = 2.dp)
                                else Text("加载更多",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                            Text(if (state.loadingMore || state.loading) "加载中…" else "更多推荐",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
