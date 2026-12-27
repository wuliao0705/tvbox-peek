package dev.yingzhou.app.ui.folder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.ui.EmptyBlock
import dev.yingzhou.app.ui.ErrorBlock
import dev.yingzhou.app.ui.LoadingBlock
import dev.yingzhou.app.ui.YzGhostButton
import dev.yingzhou.app.ui.YzHairline
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzSubPageHeader
import dev.yingzhou.app.ui.yzLiquidGlassBackdrop
import dev.yingzhou.app.ui.home.VodCard
import dev.yingzhou.app.ui.player.RecommendationResolver
import dev.yingzhou.app.ui.player.SourceSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 文件夹列表页（vod_tag=folder）：主播/播单/合集点开后的一页新列表。
 *
 * 数据口径与 PeekPro/TVBox 一致：拿文件夹条目的 vod_id 当 tid 调
 * categoryContent 分页拉子条目；子条目是普通片进详情、又是文件夹则递归
 * 再开一层（分发在导航层统一判断，本页只回调 onOpen）。
 * 跨源条目（搜索/推荐）带 origin 快照走 RecommendationResolver，
 * 不动当前首页站源；当前源条目走 ContentRepository.category。
 */
@Composable
fun FolderScreen(
    folder: Vod,
    target: SourceSearchResult?,
    onBack: () -> Unit,
    onOpen: (Vod) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val cacheKey = (target?.origin?.sourceId ?: AppGraph.library.currentSourceId()) +
        "\u0000" + folder.vodId
    val cached = remember(cacheKey) { FolderPageCache.get(cacheKey) }
    var items by remember(cacheKey) { mutableStateOf(cached?.items.orEmpty()) }
    var page by remember(cacheKey) { mutableIntStateOf(cached?.page ?: 0) }
    var hasMore by remember(cacheKey) { mutableStateOf(cached?.hasMore ?: false) }
    var total by remember(cacheKey) { mutableIntStateOf(cached?.total ?: 0) }
    var loading by remember(cacheKey) { mutableStateOf(cached == null) }
    var loadingMore by remember(cacheKey) { mutableStateOf(false) }
    var error by remember(cacheKey) { mutableStateOf("") }
    var pagingError by remember(cacheKey) { mutableStateOf("") }
    var loadJob by remember(cacheKey) { mutableStateOf<Job?>(null) }

    val resolver = remember(target?.key) {
        target?.let { RecommendationResolver(it.origin) }
    }
    DisposableEffect(resolver) {
        onDispose {
            resolver?.let { r ->
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    runCatching { r.close() }
                }
            }
        }
    }

    fun persist(scrollIndex: Int = -1, scrollOffset: Int = 0) {
        val old = FolderPageCache.get(cacheKey)
        FolderPageCache.put(
            cacheKey,
            FolderPageCache.Cached(
                items = items, page = page, hasMore = hasMore, total = total,
                scrollIndex = if (scrollIndex >= 0) scrollIndex else old?.scrollIndex ?: 0,
                scrollOffset = if (scrollIndex >= 0) scrollOffset else old?.scrollOffset ?: 0,
            ),
        )
    }

    fun load(requestedPage: Int, append: Boolean) {
        if (append && (loadingMore || !hasMore)) return
        loadJob?.cancel()
        if (append) loadingMore = true else loading = true
        pagingError = ""
        loadJob = scope.launch {
            try {
                val result = if (resolver != null) {
                    resolver.catalogCategory(folder.vodId, requestedPage)
                } else {
                    AppGraph.content.category(folder.vodId, requestedPage)
                }
                val incoming = result.list.filter {
                    it.vodId.isNotBlank() && it.vodName.isNotBlank()
                }
                val sizeBefore = items.size
                items = if (append) {
                    val known = items.mapTo(hashSetOf()) { it.vodId }
                    items + incoming.filter { known.add(it.vodId) }
                } else {
                    incoming.distinctBy { it.vodId }
                }
                page = requestedPage
                total = result.total
                // 源忽略 pg 回同一页时没有新增，hasNext 仍真也不能死循环翻页。
                hasMore = result.hasNext(requestedPage) && incoming.isNotEmpty() &&
                    (!append || items.size > sizeBefore)
                error = ""
                persist()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = (e as? YingzhouException)?.message
                    ?: "文件夹列表加载失败，请重试"
                if (append) {
                    pagingError = message
                    hasMore = false
                } else {
                    error = message
                }
            } finally {
                loading = false
                loadingMore = false
            }
        }
    }

    LaunchedEffect(cacheKey) {
        if (cached == null) load(1, append = false)
    }

    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = cached?.scrollIndex ?: 0,
        initialFirstVisibleItemScrollOffset = cached?.scrollOffset ?: 0,
    )
    DisposableEffect(cacheKey) {
        onDispose {
            if (items.isNotEmpty()) {
                persist(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
            }
        }
    }
    val nearingEnd by remember {
        derivedStateOf {
            val count = gridState.layoutInfo.totalItemsCount
            count > 0 &&
                (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= count - 5
        }
    }
    LaunchedEffect(nearingEnd, hasMore, loadingMore, loading) {
        if (nearingEnd && hasMore && !loadingMore && !loading && items.isNotEmpty()) {
            load(page + 1, append = true)
        }
    }

    // 文件夹本身可收藏（收藏主播/播单），记录带 vodTag，点开仍回本页。
    val sourceId = target?.origin?.sourceId ?: AppGraph.library.currentSourceId()
    var favorite by remember(cacheKey) {
        mutableStateOf(AppGraph.library.isFavorite(sourceId, folder.vodId))
    }
    var favoriteBusy by remember(cacheKey) { mutableStateOf(false) }
    fun toggleFavorite() {
        if (favoriteBusy) return
        favoriteBusy = true
        scope.launch {
            try {
                favorite = withContext(Dispatchers.IO) {
                    val library = AppGraph.library
                    if (library.isFavorite(sourceId, folder.vodId)) {
                        library.removeFavorite(sourceId, folder.vodId)
                    } else {
                        library.addFavorite(
                            LibraryStore.FavoriteEntry(
                                sourceId = sourceId,
                                vodId = folder.vodId,
                                vodName = folder.vodName,
                                vodPic = folder.vodPic,
                                vodRemarks = folder.vodRemarks,
                                typeName = folder.typeName,
                                vodTag = folder.vodTag.ifBlank { "folder" },
                            ),
                        )
                    }
                    library.isFavorite(sourceId, folder.vodId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 写入失败不提前反转收藏状态。
            } finally {
                favoriteBusy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()
        .yzLiquidGlassBackdrop(MaterialTheme.colorScheme)) {
        // 页头与全 App 子页同一件：船头玻璃返回座 + 眉题 + 大标题 + 水痕线，
        // 收藏键入座贴右缘（拇指热区），选中态座面转主色容器。
        val meta = listOf(
            folder.vodRemarks.trim(),
            if (total > 0) "共 $total 项" else if (items.isNotEmpty()) "已加载 ${items.size} 项" else "",
        ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        YzSubPageHeader(
            title = folder.vodName.ifBlank { "文件夹" },
            subtitle = meta,
            eyebrow = "文件夹",
            onBack = onBack,
        ) {
            YzIconButton(
                if (favorite) "star-filled" else "star",
                if (favorite) "取消收藏这个文件夹" else "收藏这个文件夹",
                ::toggleFavorite,
                enabled = !favoriteBusy,
                selected = favorite,
            )
        }
        when {
            loading && items.isEmpty() -> LoadingBlock("正在打开文件夹…")
            error.isNotBlank() && items.isEmpty() -> ErrorBlock(
                error, onRetry = { load(1, append = false) },
            )
            items.isEmpty() -> EmptyBlock(
                "这个文件夹暂时没有内容",
                "源没有返回子条目，稍后重试或换一个文件夹。",
                icon = dev.yingzhou.app.ui.appGlyph("folder"),
                actionLabel = "重新加载",
                onAction = { load(1, append = false) },
            )
            // 内页重设53：列数按可用宽算（横屏加列），与旧 Adaptive(104) 同口径。
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(
                    folderColumns(maxWidth.value.toInt())),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page,
                    top = YzSpace.rowGap, bottom = YzSpace.sectionGap),
                horizontalArrangement = Arrangement.spacedBy(YzSpace.cardGap),
                verticalArrangement = Arrangement.spacedBy(YzSpace.cardGap),
            ) {
                itemsIndexed(
                    items,
                    key = { index, vod -> "folder:$index:${vod.vodId}" },
                    contentType = { _, _ -> "poster" },
                ) { _, vod ->
                    VodCard(vod, onClick = { onOpen(vod) })
                }
                if (loadingMore) item(span = { GridItemSpan(maxLineSpan) }) {
                    LoadingBlock("正在加载下一页…", Modifier.height(dev.yingzhou.app.ui.medialist.PageDesignRules.LOADING_BLOCK_DP.dp))
                } else if (pagingError.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) {
                    val colors = MaterialTheme.colorScheme
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clip(YzShape.prowCard)
                            .background(Brush.linearGradient(listOf(
                                colors.errorContainer.copy(alpha = .85f),
                                colors.errorContainer.copy(alpha = .55f))))
                            .border(1.dp, colors.error.copy(alpha = .35f), YzShape.prowCard)
                            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            pagingError,
                            color = colors.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        YzGhostButton("重试", onClick = {
                            hasMore = true
                            load(page + 1, append = true)
                        })
                    }
                } else if (!hasMore) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(YzSpace.rowGap)) {
                        YzHairline(Modifier.fillMaxWidth(.55f))
                        Text(
                            if (total > items.size) "已显示 ${items.size} / $total 项" else "已显示全部 ${items.size} 项",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
            }
        }
    }
}

/**
 * 文件夹页内存缓存：导航栈只渲染当前页，进详情再返回时本页会重组，
 * 靠它恢复已加载页与滚动位置，不重新请求第一页。进程级、限量淘汰。
 */
internal object FolderPageCache {
    data class Cached(
        val items: List<Vod>,
        val page: Int,
        val hasMore: Boolean,
        val total: Int,
        val scrollIndex: Int = 0,
        val scrollOffset: Int = 0,
    )

    private const val CAP = 12
    private val entries = object : LinkedHashMap<String, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) =
            size > CAP
    }

    @Synchronized fun get(key: String): Cached? = entries[key]

    @Synchronized fun put(key: String, value: Cached) {
        entries[key] = value
    }

    /** 优化56-路D：内存紧张时清文件夹页缓存，返回时重拉第一页。 */
    @Synchronized fun clear() {
        entries.clear()
    }
}
