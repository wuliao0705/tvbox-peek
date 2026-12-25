package dev.yingzhou.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.follow.FollowCenterRules
import dev.yingzhou.app.follow.FollowItem
import dev.yingzhou.app.follow.FollowRules
import dev.yingzhou.app.follow.FollowStore
import dev.yingzhou.app.follow.FollowSync
import dev.yingzhou.app.ui.LocalBottomBarClearance
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.appearance.ZoneEmptyState
import dev.yingzhou.app.ui.medialist.MediaCaption
import dev.yingzhou.app.ui.medialist.MediaPoster
import dev.yingzhou.app.ui.medialist.MediaTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 追剧更新中心（自主想法 28）：有新集置顶、周历分组、一键找源续播；
 * 从历史/收藏一键加入追剧。集数来自本机历史快照同步（进页触发
 * FollowSync），不回源探活，文案明示不冒充实时。
 */
@Composable
internal fun FollowCenterBody(
    layout: dev.yingzhou.app.ui.medialist.MediaListLayout =
        dev.yingzhou.app.ui.medialist.MediaListLayout.THREE,
    history: List<dev.yingzhou.app.data.LibraryStore.HistoryEntry>,
    favorites: List<dev.yingzhou.app.data.LibraryStore.FavoriteEntry>,
    onSearchTitle: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<FollowItem>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    fun reload() {
        scope.launch {
            items = withContext(Dispatchers.IO) {
                FollowSync.run(context, force = true)
                FollowStore(context).list()
            }
            loaded = true
        }
    }
    LaunchedEffect(Unit) { reload() }

    val summary = remember(items) { FollowCenterRules.summary(items) }
    val candidates = remember(history, favorites, items) {
        FollowCenterRules.candidates(
            history, favorites, items.map { it.key }.toSet(),
            System.currentTimeMillis(),
        ).take(20)
    }
    val sorted = remember(items) { FollowRules.sorted(items) }
    val newItems = sorted.filter { it.hasNew }
    val restByWeekday = remember(sorted) {
        FollowRules.byWeekday(sorted.filter { !it.hasNew })
    }

    // 横屏单列内容收进最大宽居中，不整宽拉伸（内页统一规则）。
    val sidePadding = dev.yingzhou.app.ui.medialist.InnerPageRules.sidePaddingDp(
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
        YzSpace.page.value.toInt()).dp
    if (layout.columns > 1) {
        // 默认三卡一行（可切双列）：分组头通栏，卡片与历史/收藏同款等高。
        val columns = dev.yingzhou.app.ui.medialist.InnerPageRules.gridColumns(
            androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
            layout.columns)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = sidePadding, end = sidePadding, top = 8.dp,
                bottom = 22.dp + LocalBottomBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            item(key = "follow-summary", span = { GridItemSpan(maxLineSpan) }) {
                FollowSummary(loaded, summary, message)
            }
            if (loaded && items.isEmpty() && candidates.isEmpty()) {
                item(key = "follow-empty", span = { GridItemSpan(maxLineSpan) }) {
                    ZoneEmptyState(
                        title = "还没有可追的剧",
                        hint = "先看一部剧或收藏一部，之后就能在这里加入追剧、有新集置顶提醒。",
                        icon = dev.yingzhou.app.ui.appGlyph("calendar"),
                        actionLabel = "去搜索找剧",
                        onAction = { onSearchTitle("") },
                    )
                }
            }
            if (newItems.isNotEmpty()) {
                item(key = "follow-new-head", span = { GridItemSpan(maxLineSpan) }) {
                    FollowGroupHead("有新集", newItems.size)
                }
                gridItems(newItems, key = { "follow:" + it.key }) { item ->
                    Box(Modifier.fillMaxHeight()) {
                        FollowGridCard(item, onSearchTitle,
                            onMarkWatched = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        FollowStore(context).upsert(item.copy(
                                            watchedEpisode = item.latestEpisode,
                                            lastNotifiedEpisode = item.latestEpisode))
                                    }
                                    message = "《${item.title}》已标记看到最新集"; reload()
                                }
                            },
                            onRemove = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { FollowStore(context).remove(item.key) }
                                    message = "已取消追剧《${item.title}》"; reload()
                                }
                            })
                    }
                }
            }
            restByWeekday.forEach { (weekday, group) ->
                item(key = "follow-week:$weekday", span = { GridItemSpan(maxLineSpan) }) {
                    FollowGroupHead(FollowCenterRules.weekdayLabel(weekday), group.size)
                }
                gridItems(group, key = { "follow:" + it.key }) { item ->
                    Box(Modifier.fillMaxHeight()) {
                        FollowGridCard(item, onSearchTitle,
                            onMarkWatched = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        FollowStore(context).upsert(item.copy(
                                            watchedEpisode = item.latestEpisode,
                                            lastNotifiedEpisode = item.latestEpisode))
                                    }
                                    message = "《${item.title}》已标记看到最新集"; reload()
                                }
                            },
                            onRemove = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { FollowStore(context).remove(item.key) }
                                    message = "已取消追剧《${item.title}》"; reload()
                                }
                            })
                    }
                }
            }
            if (candidates.isNotEmpty()) {
                item(key = "follow-candidates-head", span = { GridItemSpan(maxLineSpan) }) {
                    FollowGroupHead("从历史/收藏加入追剧", candidates.size)
                }
                gridItems(candidates, key = { "candidate:" + it.key }) { candidate ->
                    Box(Modifier.fillMaxHeight()) {
                        FollowCandidateGridCard(candidate, onAdd = {
                            scope.launch {
                                withContext(Dispatchers.IO) { FollowStore(context).upsert(candidate) }
                                message = "已加入追剧《${candidate.title}》"; reload()
                            }
                        })
                    }
                }
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.rowGap),
        contentPadding = PaddingValues(
            start = sidePadding, end = sidePadding, top = 8.dp,
            bottom = 22.dp + LocalBottomBarClearance.current,
        ),
    ) {
        item(key = "follow-summary") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    when {
                        !loaded -> "正在读取追剧…"
                        summary.total == 0 -> "还没有追剧"
                        summary.withNew > 0 ->
                            "${summary.withNew} 部有新集 · 共 ${summary.newEpisodes} 集没看"
                        else -> "共追 ${summary.total} 部 · 都追平了"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    "集数按本机观看历史同步（打开应用与进本页时检查），" +
                        "源站刚更新、你还没打开过该源时这里可能还没感知到。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (message.isNotBlank()) Text(
                    message, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (loaded && items.isEmpty() && candidates.isEmpty()) {
            item(key = "follow-empty") {
                ZoneEmptyState(
                    title = "还没有可追的剧",
                    hint = "先看一部剧或收藏一部，之后就能在这里加入追剧、有新集置顶提醒。",
                    icon = dev.yingzhou.app.ui.appGlyph("calendar"),
                    actionLabel = "去搜索找剧",
                    onAction = { onSearchTitle("") },
                )
            }
        }
        if (newItems.isNotEmpty()) {
            item(key = "follow-new-head") { FollowGroupHead("有新集", newItems.size) }
            items(newItems, key = { "follow:" + it.key }) { item ->
                FollowRow(item, onSearchTitle,
                    onMarkWatched = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                FollowStore(context).upsert(
                                    item.copy(
                                        watchedEpisode = item.latestEpisode,
                                        lastNotifiedEpisode = item.latestEpisode,
                                    ),
                                )
                            }
                            message = "《${item.title}》已标记看到最新集"
                            reload()
                        }
                    },
                    onRemove = {
                        scope.launch {
                            withContext(Dispatchers.IO) { FollowStore(context).remove(item.key) }
                            message = "已取消追剧《${item.title}》"
                            reload()
                        }
                    })
            }
        }
        restByWeekday.forEach { (weekday, group) ->
            item(key = "follow-week:$weekday") {
                FollowGroupHead(FollowCenterRules.weekdayLabel(weekday), group.size)
            }
            items(group, key = { "follow:" + it.key }) { item ->
                FollowRow(item, onSearchTitle,
                    onMarkWatched = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                FollowStore(context).upsert(
                                    item.copy(
                                        watchedEpisode = item.latestEpisode,
                                        lastNotifiedEpisode = item.latestEpisode,
                                    ),
                                )
                            }
                            message = "《${item.title}》已标记看到最新集"
                            reload()
                        }
                    },
                    onRemove = {
                        scope.launch {
                            withContext(Dispatchers.IO) { FollowStore(context).remove(item.key) }
                            message = "已取消追剧《${item.title}》"
                            reload()
                        }
                    })
            }
        }
        if (candidates.isNotEmpty()) {
            item(key = "follow-candidates-head") {
                FollowGroupHead("从历史/收藏加入追剧", candidates.size)
            }
            items(candidates, key = { "candidate:" + it.key }) { candidate ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(dev.yingzhou.app.ui.YzShape.prowCard)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f),
                            dev.yingzhou.app.ui.YzShape.prowCard)
                        .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MediaPoster(candidate.cover, candidate.title, Modifier.width(52.dp))
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        MediaTitle(candidate.title)
                        MediaCaption(FollowCenterRules.statusLabel(candidate))
                    }
                    dev.yingzhou.app.ui.YzTonalButton("加入追剧", onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { FollowStore(context).upsert(candidate) }
                            message = "已加入追剧《${candidate.title}》"
                            reload()
                        }
                    })
                }
            }
        }
    }
}

@Composable
private fun FollowGroupHead(title: String, count: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    ) {
        YzWakeMark(height = 14.dp)
        Text(title, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("$count 部", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .75f))
    }
}

@Composable
private fun FollowRow(
    item: FollowItem,
    onSearchTitle: (String) -> Unit,
    onMarkWatched: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember(item.key) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .clip(dev.yingzhou.app.ui.YzShape.prowCard)
            .background(
                if (item.hasNew) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f)
                else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f),
            )
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f),
                dev.yingzhou.app.ui.YzShape.prowCard)
            .clickable { onSearchTitle(item.title) }
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaPoster(item.cover, item.title, Modifier.width(56.dp))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f, fill = false)) { MediaTitle(item.title) }
                if (item.hasNew) Text(
                    "+${item.newCount} 集",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    maxLines = 1,
                )
            }
            MediaCaption(
                listOf(FollowCenterRules.statusLabel(item),
                    FollowCenterRules.weekdayLabel(item.updateWeekday)
                        .takeIf { item.updateWeekday in 1..7 }.orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" · "),
            )
            Text(
                "点卡按片名找源 · 下一集第 ${FollowRules.resumeEpisode(item)} 集",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            Box(
                Modifier.size(48.dp)
                    .semantics { contentDescription = "更多操作：${item.title}" }
                    .clickable(role = Role.Button) { menu = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(dev.yingzhou.app.ui.appGlyph("more"), null, Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (item.hasNew) DropdownMenuItem(
                    text = { Text("标记已看最新集") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("check"), null, Modifier.size(18.dp)) },
                    onClick = { menu = false; onMarkWatched() },
                )
                DropdownMenuItem(
                    text = { Text("取消追剧") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("delete"), null, Modifier.size(18.dp)) },
                    onClick = { menu = false; onRemove() },
                )
            }
        }
    }
}

@Composable
private fun FollowSummary(
    loaded: Boolean,
    summary: dev.yingzhou.app.follow.FollowCenterRules.Summary,
    message: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            when {
                !loaded -> "正在读取追剧…"
                summary.total == 0 -> "还没有追剧"
                summary.withNew > 0 ->
                    "${summary.withNew} 部有新集 · 共 ${summary.newEpisodes} 集没看"
                else -> "共追 ${summary.total} 部 · 都追平了"
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            "集数按本机观看历史同步（打开应用与进本页时检查），" +
                "源站刚更新、你还没打开过该源时这里可能还没感知到。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (message.isNotBlank()) Text(
            message, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary)
    }
}

/** 追剧网格卡：封面全图 + 标题两行 + 状态两行 + 下一集固定区，等高同式。 */
@Composable
private fun FollowGridCard(
    item: FollowItem,
    onSearchTitle: (String) -> Unit,
    onMarkWatched: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember(item.key) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().fillMaxHeight().clip(shape)
            .background(
                if (item.hasNew) c.primaryContainer.copy(alpha = .45f)
                else c.surfaceContainerHigh.copy(alpha = .55f))
            .border(1.dp, c.outlineVariant.copy(alpha = .35f), shape)
            .clickable { onSearchTitle(item.title) }.padding(8.dp),
    ) {
        Box {
            MediaPoster(item.cover, item.title, Modifier.fillMaxWidth(), badgeMinRows = 1)
            if (item.hasNew) Text(
                "+${item.newCount} 集",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Black, color = c.onPrimary,
                modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                    .clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                    .background(c.primary).padding(horizontal = 6.dp, vertical = 2.dp),
                maxLines = 1)
            Box(Modifier.align(Alignment.TopEnd)) {
                Box(
                    Modifier.size(48.dp)
                        .semantics { contentDescription = "更多操作：${item.title}" }
                        .clickable(role = Role.Button) { menu = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(dev.yingzhou.app.ui.appGlyph("more"), null, Modifier.size(18.dp),
                        tint = c.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (item.hasNew) DropdownMenuItem(
                        text = { Text("标记已看最新集") },
                        leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("check"), null, Modifier.size(18.dp)) },
                        onClick = { menu = false; onMarkWatched() })
                    DropdownMenuItem(
                        text = { Text("取消追剧") },
                        leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("delete"), null, Modifier.size(18.dp)) },
                        onClick = { menu = false; onRemove() })
                }
            }
        }
        Text(item.title,
            Modifier.fillMaxWidth().padding(top = 6.dp)
                .height(LibraryShelfRules.CARD_TITLE_HEIGHT_DP.dp),
            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 20.sp),
            fontWeight = FontWeight.Bold, color = c.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOf(FollowCenterRules.statusLabel(item),
                FollowCenterRules.weekdayLabel(item.updateWeekday)
                    .takeIf { item.updateWeekday in 1..7 }.orEmpty())
                .filter { it.isNotBlank() }.joinToString(" · "),
            Modifier.fillMaxWidth().height(LibraryShelfRules.CARD_CAPTION_HEIGHT_DP.dp),
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
            color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            "下一集第 ${FollowRules.resumeEpisode(item)} 集",
            Modifier.fillMaxWidth().height(LibraryShelfRules.CARD_PROGRESS_ZONE_DP.dp),
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp),
            color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FollowCandidateGridCard(item: FollowItem, onAdd: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().fillMaxHeight().clip(shape)
            .background(c.surfaceContainerHigh.copy(alpha = .55f))
            .border(1.dp, c.outlineVariant.copy(alpha = .35f), shape)
            .padding(8.dp),
    ) {
        MediaPoster(item.cover, item.title, Modifier.fillMaxWidth(), badgeMinRows = 1)
        Text(item.title,
            Modifier.fillMaxWidth().padding(top = 6.dp)
                .height(LibraryShelfRules.CARD_TITLE_HEIGHT_DP.dp),
            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 20.sp),
            fontWeight = FontWeight.Bold, color = c.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(FollowCenterRules.statusLabel(item),
            Modifier.fillMaxWidth().height(LibraryShelfRules.CARD_CAPTION_HEIGHT_DP.dp),
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
            color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(LibraryShelfRules.CARD_PROGRESS_ZONE_DP.dp))
        dev.yingzhou.app.ui.YzTonalButton("加入追剧", onClick = onAdd, modifier = Modifier.fillMaxWidth())
    }
}
