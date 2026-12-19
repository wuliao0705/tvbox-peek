package dev.yingzhou.app.ui.search

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.rememberYzReducedMotion
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.home.NightSailCardShape
import dev.yingzhou.app.ui.home.NightSailPanelShape
import dev.yingzhou.app.ui.medialist.*
import dev.yingzhou.app.ui.player.*

/**
 * 搜索结果：顶部可编辑搜索框（点框改词、提交按原范围重搜，不再有「改词」键），
 * 下方左右分栏——左站源栏、右选中源结果。单源时左栏收起不占宽。
 * 全局搜索与播放器下方搜索共用；onResubmit 为空时（播放器内）保留 onEdit 回表单。
 */
@Composable
internal fun SearchResultsBody(
    state: PlayerSearchState,
    onMore: () -> Unit,
    onSourceMore: (String) -> Unit,
    onCancel: () -> Unit,
    onOpen: (SourceSearchResult) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    wallpaperThrough: Boolean = false,
    onResubmit: ((String) -> Unit)? = null,
) {
    val (layout, setLayout) = rememberSearchResultLayout()
    var filter by rememberSaveable(state.keyword) { mutableStateOf("") }
    var showFilter by rememberSaveable(state.keyword) { mutableStateOf(false) }
    var draft by rememberSaveable(state.keyword) { mutableStateOf(state.keyword) }
    var manualSourceId by rememberSaveable(state.keyword) { mutableStateOf<String?>(null) }
    // 自动选中锁定首次有结果的源，后续早序源返回不抢右侧（防跳版）；手动选择优先。
    var autoSourceId by rememberSaveable(state.keyword) { mutableStateOf<String?>(null) }
    LaunchedEffect(state.groups) {
        if (autoSourceId == null) {
            autoSourceId = state.groups.firstOrNull { it.items.isNotEmpty() }?.source?.id
        }
    }
    val gridState = remember(state.keyword) { LazyGridState() }
    val idle = !state.loading && !state.opening
    val page = searchPageColor(wallpaperThrough)
    val panel = searchPanelColor(wallpaperThrough)
    val visibleGroups = remember(state.groups, filter) {
        visibleSearchGroups(state.groups, filter)
    }
    val totalItems = remember(state.groups) { state.groups.sumOf { it.items.size } }
    val visibleItems = remember(visibleGroups) { visibleGroups.sumOf { it.second.size } }
    val filtering = filter.isNotBlank()
    // 左栏：搜索中保持原序计数原地更新，搜完无结果沉底；右侧默认第一个有结果的源。
    val railGroups = remember(state.groups, state.loading) {
        searchRailGroups(state.groups, state.loading)
    }
    val selectedId = remember(state.groups, manualSourceId, autoSourceId) {
        defaultSearchSourceId(state.groups, manualSourceId ?: autoSourceId)
    }
    // 切源回顶部；同源增量追加不重置。
    var lastSelectedId by remember(state.keyword) { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedId) {
        if (lastSelectedId != null && lastSelectedId != selectedId) gridState.scrollToItem(0)
        lastSelectedId = selectedId
    }
    val selectedGroup = state.groups.firstOrNull { it.source.id == selectedId }
    val selectedVisible = visibleGroups.firstOrNull { it.first.source.id == selectedId }?.second
        ?: emptyList()
    val showRail = state.groups.size > 1
    val reducedMotion = rememberYzReducedMotion()

    Column(modifier.fillMaxWidth().background(page)) {
        Column(Modifier.fillMaxWidth().background(panel)
            .padding(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 10.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (onResubmit != null) {
                // 点框直接改词：预填当前词、清除键与 IME 搜索键在 SearchQuery 内。
                SearchQuery(draft, { draft = it.take(200) }, "输入片名、演员或导演",
                    Modifier.fillMaxWidth(),
                    onSubmit = { if (draft.isNotBlank()) onResubmit(draft.trim()) },
                    submitEnabled = draft.isNotBlank() && !state.opening,
                    wallpaperThrough = wallpaperThrough, onPanel = true)
            } else {
                Text(state.keyword.ifBlank { "搜索结果" },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    state.opening -> "正在打开所选来源…"
                    state.loading -> "正在搜索 ${state.searched}/${state.total} 个来源 · 已找到 $totalItems 条"
                    state.cancelled -> "已取消，已有 $totalItems 条结果仍可点播"
                    filtering -> "筛选后 $visibleItems 条 · 共 $totalItems 条（已搜 ${state.searched}/${state.total} 个来源）"
                    else -> "已搜索 ${state.searched}/${state.total} 个来源 · 共 $totalItems 条"
                }, Modifier.weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.loading) TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
                else TextButton(onClick = onRetry, enabled = idle && state.keyword.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (state.cancelled) "重新搜索" else "重试")
                }
            }
            if (!idle) LinearProgressIndicator(
                progress = {
                    if (state.total > 0) (state.searched.toFloat() / state.total).coerceIn(0f, 1f)
                    else 0f
                },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MediaLayoutPicker(
                    layout = when (layout) {
                        SearchResultLayout.LIST -> MediaListLayout.ONE
                        SearchResultLayout.CARDS -> MediaListLayout.TWO
                        SearchResultLayout.THREE -> MediaListLayout.THREE
                    },
                    onLayoutChange = { value -> setLayout(when (value) {
                        MediaListLayout.ONE -> SearchResultLayout.LIST
                        MediaListLayout.TWO -> SearchResultLayout.CARDS
                        MediaListLayout.THREE -> SearchResultLayout.THREE
                    }) },
                )
                Spacer(Modifier.weight(1f))
                FilterChip(selected = showFilter || filtering,
                    onClick = { showFilter = !showFilter },
                    label = { Text(if (filtering) "筛选中" else "筛选") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("filter"), null,
                        Modifier.size(16.dp)) },
                    modifier = Modifier.heightIn(min = 48.dp))
            }
            if (showFilter || filtering) SearchQuery(filter, { filter = it.take(200) }, "本地筛选片名或来源",
                Modifier.fillMaxWidth(),
                wallpaperThrough = wallpaperThrough, onPanel = true)
        }

        state.error?.let { error ->
            Box(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp)) {
                SearchStateCard(
                    title = "搜索没跑完", hint = error, panelColor = panel, error = true,
                    primaryLabel = "重新搜索",
                    onPrimary = if (idle && state.keyword.isNotBlank()) onRetry else null,
                    secondaryLabel = if (onEdit != null) "换个关键词或来源" else null,
                    onSecondary = onEdit,
                )
            }
        }

        Row(Modifier.fillMaxWidth().weight(1f)) {
            if (showRail) {
                // 左栏站源：源名 + 条数/状态，选中高亮；无结果变灰（搜完沉底）。
                LazyColumn(
                    Modifier.width(108.dp).fillMaxHeight()
                        .background(panel.copy(alpha = .55f)),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(railGroups, key = { "rail:${it.source.id}" },
                        contentType = { "search-rail" }) { group ->
                        val chosen = group.source.id == selectedId
                        val has = group.items.isNotEmpty()
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .clip(NightSailCardShape)
                                .background(
                                    if (chosen) MaterialTheme.colorScheme.primaryContainer
                                    else Color.Transparent)
                                .then(if (chosen) Modifier.border(1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = .55f),
                                    NightSailCardShape) else Modifier)
                                .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                                    manualSourceId = group.source.id
                                }
                                .semantics {
                                    selected = chosen
                                    contentDescription = searchSourceLabel(group.source)
                                }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                dev.yingzhou.app.data.FriendlySourceName.of(group.source.name)
                                    .ifBlank { "未命名源" },
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (chosen)
                                    androidx.compose.ui.text.font.FontWeight.Bold
                                else androidx.compose.ui.text.font.FontWeight.Medium,
                                color = when {
                                    chosen -> MaterialTheme.colorScheme.onPrimaryContainer
                                    has || group.loading -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        .copy(alpha = .55f)
                                })
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (group.loading) CircularProgressIndicator(
                                    Modifier.size(11.dp), strokeWidth = 1.5.dp)
                                Text(when {
                                    group.loading && !has -> "搜索中"
                                    group.error != null && !has -> "失败"
                                    else -> "${group.items.size} 条"
                                }, style = MaterialTheme.typography.labelSmall,
                                    color = if (chosen)
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (state.hasMoreSources && !state.loading) item(key = "rail-more") {
                        TextButton(onClick = onMore, enabled = idle,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("下一批来源", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // 右侧：选中源结果。切源只换内容，网格滚动位按源保留在 gridState 外层不重置整页。
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            // 窄屏分栏后三列卡太窄：右栏不足 300dp 时三列降两列（不改用户布局偏好本身）。
            val effectiveColumns = when (layout) {
                SearchResultLayout.LIST -> 1
                SearchResultLayout.CARDS -> 2
                SearchResultLayout.THREE -> if (maxWidth >= 300.dp) 3 else 2
            }
            LazyVerticalGrid(columns = GridCells.Fixed(effectiveColumns), state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = dev.yingzhou.app.ui.YzSpace.page, top = 10.dp, bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (state.loading && state.groups.isEmpty() && state.error == null) {
                    val skeletonCount = layout.columns * 2
                    items(count = skeletonCount, key = { "search-skeleton:$it" },
                        contentType = { "search-skeleton:${layout.preference}" }) {
                        SearchSkeletonCard(layout)
                    }
                }
                selectedGroup?.let { group ->
                    item(key = "selected-head:${group.source.id}",
                        span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(searchSourceLabel(group.source).ifBlank { group.source.name },
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            Text(buildString {
                                append("${selectedVisible.size} 个结果")
                                if (filtering && selectedVisible.size != group.items.size) {
                                    append("（本来源共 ${group.items.size} 个）")
                                }
                                if (group.page > 0) {
                                    append(" · 第 ${group.page} 页")
                                    if (group.pageCount > group.page) append(" / 共 ${group.pageCount} 页")
                                }
                                if (group.loading) append(" · 加载中…")
                            }, Modifier.padding(top = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            group.error?.let { groupError ->
                                Row(Modifier.fillMaxWidth().padding(top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(groupError, Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    TextButton(onClick = { onSourceMore(group.source.id) },
                                        enabled = idle,
                                        modifier = Modifier.heightIn(min = 48.dp)) {
                                        Text("重试此来源")
                                    }
                                }
                            }
                        }
                    }
                    items(selectedVisible, key = { "${group.source.id}:${it.key}" },
                        contentType = { "search-result:${layout.preference}" }) { result ->
                        // 入场只淡入、不做位移排版动画：结果流式到达时
                        // 整表位移动画互相打架会抖；减少动效直接出现。
                        Box(Modifier.animateItem(
                            fadeInSpec = if (reducedMotion) null
                                else YzMotion.enter(YzMotion.medium1),
                            placementSpec = null, fadeOutSpec = null)) {
                            SearchResultCard(result, group.source, layout,
                                enabled = !state.opening,
                                panelColor = panel, onClick = { onOpen(result) })
                        }
                    }
                    if (!group.loading && group.error == null && selectedVisible.isEmpty() &&
                        state.error == null) item(key = "selected-empty:${group.source.id}",
                        span = { GridItemSpan(maxLineSpan) }) {
                        InlineEmptyState(
                            if (filtering) "此来源没有符合筛选的结果" else "此来源没有匹配结果",
                            if (showRail) "点左侧其他站源看看，或改个关键词再搜。"
                            else "换个关键词，或扩大来源范围再试。",
                            icon = dev.yingzhou.app.ui.appGlyph("search"))
                    }
                    if (group.hasMore) item(key = "more:${group.source.id}",
                        span = { GridItemSpan(maxLineSpan) }) {
                        dev.yingzhou.app.ui.YzTonalButton(
                            label = if (group.loading) "正在加载更多…" else "加载此来源的更多结果",
                            onClick = { onSourceMore(group.source.id) },
                            enabled = idle,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item(key = "next-batch", span = { GridItemSpan(maxLineSpan) }) {
                    when {
                        !showRail && state.hasMoreSources && !state.loading ->
                            dev.yingzhou.app.ui.YzTonalButton(
                                label = "搜索下一批来源", onClick = onMore, enabled = idle,
                                modifier = Modifier.fillMaxWidth())
                        state.groups.isEmpty() && !state.loading && state.error == null &&
                            state.keyword.isNotBlank() -> SearchStateCard(
                            title = if (state.cancelled) "搜索已取消" else "没有匹配结果",
                            hint = if (state.cancelled) {
                                "可以重新搜索，或在上方改个关键词再试。"
                            } else {
                                "试试缩短关键词、只搜片名的一部分，或扩大来源范围再搜。"
                            },
                            panelColor = panel,
                            primaryLabel = if (onEdit != null) "换个关键词或来源" else "重新搜索",
                            onPrimary = onEdit ?: if (idle) onRetry else null,
                            secondaryLabel = if (onEdit != null) "原样重新搜索" else null,
                            onSecondary = if (idle) onRetry else null,
                        )
                        state.groups.isNotEmpty() && !state.loading && !state.hasMoreSources &&
                            !filtering -> Text(
                            "已搜完 ${state.searched}/${state.total} 个来源 · 共 $totalItems 条",
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            }
        }
    }
}

/** 空/错状态卡：标题+说明+下一步按钮，玻璃面板与结果卡同面。 */
@Composable
private fun SearchStateCard(
    title: String,
    hint: String,
    panelColor: Color,
    error: Boolean = false,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()
        .clip(NightSailPanelShape)
        .background(panelColor)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant
            .copy(alpha = dev.yingzhou.app.ui.YzAlpha.border),
            NightSailPanelShape)
        .padding(dev.yingzhou.app.ui.YzSpace.cardPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            color = if (error) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface)
        Text(hint, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (primaryLabel != null && onPrimary != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                dev.yingzhou.app.ui.YzPrimaryButton(primaryLabel, onPrimary)
                if (secondaryLabel != null && onSecondary != null) {
                    dev.yingzhou.app.ui.YzGhostButton(secondaryLabel, onSecondary)
                }
            }
        }
    }
}

/** 加载骨架：呼吸透明度，海报位与文字行与真卡同构。 */
@Composable
private fun SearchSkeletonCard(layout: SearchResultLayout) {
    val transition = rememberInfiniteTransition(label = "search-skeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.45f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "search-skeleton-alpha",
    )
    val block = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = pulse)
    if (layout == SearchResultLayout.LIST) {
        Row(Modifier.fillMaxWidth().alpha(0.9f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(64.dp).aspectRatio(2f / 3f)
                .clip(NightSailCardShape)
                .background(block))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth(.8f).height(14.dp)
                    .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
                Box(Modifier.fillMaxWidth(.5f).height(11.dp)
                    .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
                Box(Modifier.fillMaxWidth(.35f).height(11.dp)
                    .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
            }
        }
    } else {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(NightSailCardShape)
                .background(block))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(.82f).height(12.dp)
                .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth(.55f).height(10.dp)
                .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
        }
    }
}

/** 评分小牌：豆瓣分优先，无真实评分不显示（不编造）。 */
@Composable
private fun SearchScoreChip(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.badge))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun SearchResultCard(
    result: SourceSearchResult,
    source: SearchSource,
    layout: SearchResultLayout,
    enabled: Boolean,
    panelColor: Color,
    onClick: () -> Unit,
) {
    val vod = result.vod
    val score = remember(vod.vodDoubanScore, vod.vodScore) { searchScoreLabel(vod) }
    val meta = remember(vod.vodYear, vod.vodArea, vod.typeName, vod.vodRemarks) {
        searchMetaLine(vod)
    }
    val sourceLabel = remember(source.groupName, source.name) { searchSourceLabel(source) }
    // 沉浸式卡面：大圆角 + 轻阴影，海报与文字收进同一张卡。
    // 按压形变与涟漪同源驱动（YzPress 口径），落点被手指挡住也有反馈。
    val pressSource = remember { MutableInteractionSource() }
    Surface(onClick = onClick, enabled = enabled, interactionSource = pressSource,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .yzPressScale(pressSource, .97f)
            .alpha(if (enabled) 1f else 0.55f)
            .semantics {
                contentDescription = listOf(vod.vodName, score ?: "", meta, sourceLabel)
                    .filter { it.isNotBlank() }.joinToString("，")
            },
        shape = NightSailPanelShape,
        color = panelColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 1.dp, shadowElevation = 3.dp) {
        if (layout == SearchResultLayout.CARDS || layout == SearchResultLayout.THREE) Column {
            MediaPoster(vod.vodPic, vod.vodName, Modifier.fillMaxWidth(),
                dev.yingzhou.app.data.MediaBadges.of(vod.vodName, vod.vodRemarks))
            Text(vod.vodName, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp),
                style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (score != null) SearchScoreChip(score)
                if (meta.isNotBlank()) Text(meta, Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // 来源标注落到每张卡：滚离组头、筛选后仍知道是哪家源。
            if (sourceLabel.isNotBlank()) Text(sourceLabel,
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 8.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Spacer(Modifier.height(8.dp))
        } else Row(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MediaPoster(vod.vodPic, vod.vodName, Modifier.width(64.dp),
                dev.yingzhou.app.data.MediaBadges.of(vod.vodName, vod.vodRemarks))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                MediaTitle(vod.vodName)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (score != null) SearchScoreChip(score)
                    if (meta.isNotBlank()) Text(meta, Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (vod.vodActor.isNotBlank()) Text(vod.vodActor,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sourceLabel.isNotBlank()) Text(sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
