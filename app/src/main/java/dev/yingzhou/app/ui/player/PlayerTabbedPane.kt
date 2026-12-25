package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.recommendation.EnrichedTitleDetail
import dev.yingzhou.app.ui.detail.BlindSection
import dev.yingzhou.app.ui.detail.BlindVeil
import dev.yingzhou.app.ui.detail.DetailCastSection
import dev.yingzhou.app.ui.detail.DetailCommentsSection
import dev.yingzhou.app.ui.detail.DetailFallbackImage
import dev.yingzhou.app.ui.detail.DetailRelatedSection
import dev.yingzhou.app.ui.detail.DetailStillsSection
import dev.yingzhou.app.ui.detail.DetailTrailersSection
import dev.yingzhou.app.ui.detail.castWithDirectors
import dev.yingzhou.app.ui.detail.cleanDetailMeta
import dev.yingzhou.app.ui.detail.detailDurationLabel
import dev.yingzhou.app.ui.detail.detailRatingBadges
import dev.yingzhou.app.ui.detail.detailRatingCountLabel
import dev.yingzhou.app.ui.detail.detailRatingText
import dev.yingzhou.app.ui.detail.plainOverview
import dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring

/**
 * 播放界面二式（页签式）：紧凑标题头 → 简介/推荐/搜索/资料四页签 →
 * 页签下方播放源 + 选集（与一式同一 [PlayerSourceEpisodeSection]
 * 现样式）→ 当前页签内容。
 *
 * - 简介：简介卡点按弹出不高的详情小界面（高度封顶见
 *   [PlayerInterfaceStyleRules.synopsisSheetMaxHeightDp]），图片
 *   （海报/背景/剧照）点按全屏放大（捏合/双击/翻页），演职可点。
 * - 推荐：当前播放源推荐货架 + 外部相关推荐。
 * - 搜索：找片源整页嵌入页签（与一式覆盖层同一 [PlayerSearchPane]，
 *   状态由宿主 SaveableStateHolder 保活，切页签/切样式不丢表单）。
 * - 资料：TMDB 资料 + 豆瓣评论 + 预览视频合一页，外部资料门与
 *   一式同口径（短剧等跳过类目不露外部数据，页内诚实说明）。
 *
 * 本区只读播放选择（group/episode）并经 onSelect 切集；样式切换
 * 只换本区呈现，播放器与进度不在本区，不受影响。
 */
@OptIn(ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun PlayerTabbedPane(
    item: PlaybackItem,
    detail: EnrichedTitleDetail,
    group: Int,
    episode: Int,
    onSelect: (Int, Int) -> Unit,
    onAllEpisodes: () -> Unit,
    tab: PlayerStyleTwoTab,
    onTabChange: (PlayerStyleTwoTab) -> Unit,
    onSearchTitle: (String) -> Unit = {},
    onPerson: ((dev.yingzhou.app.recommendation.CastMember) -> Unit)? = null,
    recommendations: PlayerRecommendations = PlayerRecommendations(),
    recommendationOpening: Boolean = false,
    onRetryRecommendations: () -> Unit = {},
    onLoadMoreRecommendations: () -> Unit = {},
    onOpenRecommendation: (Vod) -> Unit = {},
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onOpenDetail: (() -> Unit)? = null,
    search: PlayerSearchState = PlayerSearchState(),
    onSearch: (String, PlayerSearchScope, Set<String>, Boolean) -> Unit = { _, _, _, _ -> },
    onSearchMore: () -> Unit = {},
    onSearchSourceMore: (List<String>) -> Unit = {},
    onCancelSearch: () -> Unit = {},
    onOpenSearchResult: (SourceSearchResult) -> Unit = {},
    onRefreshSearchSources: () -> Unit = {},
    searchStateHolder: SaveableStateHolder,
    modifier: Modifier = Modifier,
) {
    val episodes = item.groups.getOrNull(group)?.episodes.orEmpty()
    val rawSource = item.subscriptionSite?.name?.takeIf { it.isNotBlank() }
        ?: item.pythonPath
    val sourceName = dev.yingzhou.app.data.FriendlySourceName.of(
        rawSource, item.sourceKind.ifBlank { "自定义源" })
        .takeIf { rawSource.isNotBlank() && it != "自定义源" }.orEmpty()
    // 外部资料门与一式 PlayerOverview 同口径：形态可信才露外部数据。
    val form = SkeletonWiring.formFor(
        item.vod.typeName, item.vod.vodClass, item.vod.contentType,
        item.vod.vodRemarks, item.sourceKind,
        metadataTrusted = detail.tmdbId > 0 &&
            !dev.yingzhou.app.recommendation.TitleDetailRules.shouldSkipTmdbMatch(
                item.vod.typeName, item.vod.vodClass,
                item.vod.contentType, item.vod.vodRemarks))
    val showExternal = SkeletonWiring.showsExternalMetadata(form)
    val badges = detailRatingBadges(detail.ratings)
        .filter { PlayerLowerPaneRules.ratingVisible(it.source, showExternal) }
    val page = dev.yingzhou.app.ui.YzSpace.page
    val overview = remember(detail.overview, item.vod.vodContent) {
        plainOverview(detail.overview.ifBlank { item.vod.vodContent })
    }
    // 图片画廊：外部门关时只用站点自带图，门开才并入 TMDB/豆瓣图。
    val gallery = remember(detail, item.vod, showExternal) {
        PlayerInterfaceStyleRules.galleryImages(
            if (showExternal) listOf(
                detail.backdrop, item.vod.vodBackdrop,
                detail.poster, item.vod.vodPic,
            ) else listOf(item.vod.vodBackdrop, item.vod.vodPic),
        )
    }
    var zoomIndex by remember(item.sourceId, item.vodId) { mutableIntStateOf(-1) }
    var showSynopsisSheet by remember(item.sourceId, item.vodId) {
        mutableStateOf(false)
    }
    val openZoom: (String) -> Unit = { url ->
        val index = gallery.indexOf(url)
        if (index >= 0) zoomIndex = index
    }

    Column(modifier.fillMaxSize()) {
        // ── 紧凑标题头：海报（点按放大）+ 标题/元信息/评分/正在播放 ──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = page)
                .padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardPadding),
        ) {
            val posterUrl = gallery.firstOrNull {
                it == detail.poster || it == item.vod.vodPic
            } ?: gallery.firstOrNull().orEmpty()
            Box(
                Modifier.width(64.dp).aspectRatio(2f / 3f)
                    .clip(dev.yingzhou.app.ui.YzShape.prowPoster)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .then(if (posterUrl.isNotBlank()) Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = "放大查看海报",
                    ) { openZoom(posterUrl) } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                if (posterUrl.isBlank()) Text(
                    item.vod.vodName.take(4),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp),
                ) else AsyncImage(
                    posterUrl, contentDescription = "${item.vod.vodName}海报，点按放大",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    item.vod.vodName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val meta = PlayerLowerPaneRules.metaLine(listOf(
                    cleanDetailMeta(detail.year.ifBlank { item.vod.vodYear }),
                    cleanDetailMeta(detail.area.ifBlank { item.vod.vodArea }),
                    detail.genres.map { cleanDetailMeta(it) }
                        .filter { it.isNotBlank() }.distinct().take(2)
                        .joinToString(" / ")
                        .ifBlank { cleanDetailMeta(item.vod.typeName) },
                    detailDurationLabel(
                        detail.duration.ifBlank { item.vod.vodDuration }),
                    cleanDetailMeta(item.vod.vodLang),
                    cleanDetailMeta(item.vod.vodRemarks),
                ))
                if (meta.isNotBlank()) Text(
                    meta, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                // 徽章都显示：全部评分 + 产地 + 规格逐枚（分辨率/HDR/
                // 编码/音频/字幕/评级），无数据不编，换行容纳不折叠。
                val specBadges = listOfNotNull(
                    dev.yingzhou.app.ui.detail.BadgeTokenRules.areaLabel(
                        detail.area.ifBlank { item.vod.vodArea })) +
                    dev.yingzhou.app.ui.detail.BadgeTokenRules.specLabels(
                        listOf(item.vod.vodRemarks, item.vod.typeName,
                            item.vod.vodName, item.vod.vodLang, item.vod.vodClass,
                            item.groups.getOrNull(group)?.name.orEmpty(),
                            episodes.getOrNull(episode)?.name.orEmpty()))
                if (badges.isNotEmpty() || specBadges.isNotEmpty()) {
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (badges.isNotEmpty()) BlindVeil(
                            BlindSection.RATING,
                            identity = item.sourceId + "|" + item.vodId + "|" +
                                badges.joinToString(",") { it.source },
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                badges.forEach { badge ->
                                    val count = detailRatingCountLabel(badge.count)
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme
                                            .surfaceContainerHigh.copy(alpha = .65f),
                                    ) {
                                        Text(
                                            "${badge.source} ${detailRatingText(badge.score)}" +
                                                if (count.isNotBlank()) " · $count" else "",
                                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                        specBadges.forEach { label ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme
                                    .surfaceContainerHigh.copy(alpha = .65f),
                            ) {
                                Text(label,
                                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1)
                            }
                        }
                    }
                }
                Text(
                    PlayerLowerPaneRules.nowPlayingLabel(
                        episodeName = episodes.getOrNull(episode)?.name.orEmpty(),
                        groupName = if (item.groups.size > 1)
                            item.groups.getOrNull(group)?.name.orEmpty() else "",
                        sourceName = sourceName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = page)
                .padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PlayerActionPill(
                label = if (isFavorite) "已收藏" else "收藏",
                glyph = if (isFavorite) "favorite-filled" else "favorite",
                filled = isFavorite, onClick = onToggleFavorite,
                modifier = Modifier.weight(1f))
            val shareContext = LocalContext.current
            PlayerActionPill(
                label = "分享", glyph = "share", filled = false,
                onClick = { shareTitle(shareContext, item.vod.vodName,
                    item.vod.vodRemarks, item.vod.typeName) },
                modifier = Modifier.weight(1f))
            if (onOpenDetail != null) PlayerActionPill(
                label = "详情预览", glyph = "info", filled = false,
                onClick = onOpenDetail, modifier = Modifier.weight(1f))
        }

        // ── 四页签 ──
        ScrollableTabRow(
            selectedTabIndex = tab.ordinal,
            containerColor = Color.Transparent,
            edgePadding = page,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            PlayerInterfaceStyleRules.tabs.forEach { entry ->
                Tab(
                    selected = tab == entry,
                    onClick = { onTabChange(entry) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    text = {
                        Text(
                            entry.label,
                            fontWeight = if (tab == entry) FontWeight.Bold
                                else FontWeight.Medium,
                            maxLines = 1,
                        )
                    },
                )
            }
        }

        // ── 页签内容；搜索页签整页嵌入，其余单流滚动 ──
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab == PlayerStyleTwoTab.SEARCH) {
                searchStateHolder.SaveableStateProvider("player-search") {
                    PlayerSearchPane(
                        search, onSearch, onSearchMore, onSearchSourceMore,
                        onCancelSearch, onOpenSearchResult,
                        onRefreshSearchSources, Modifier.fillMaxSize())
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        bottom = 24.dp +
                            dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                ) {
                    // 页签下方：播放源 + 选集现样式（与一式同一组件）。
                    item(key = "episodes") {
                        PlayerSourceEpisodeSection(
                            item, detail, group, episode, onSelect, onAllEpisodes)
                    }
                    when (tab) {
                        PlayerStyleTwoTab.OVERVIEW -> item(key = "tab-overview") {
                            Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                                SynopsisCard(
                                    overview = overview,
                                    onClick = { showSynopsisSheet = true },
                                )
                                if (gallery.isNotEmpty()) {
                                    Text(
                                        "图片",
                                        Modifier.padding(horizontal = page)
                                            .padding(top = 14.dp, bottom = 8.dp),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold, maxLines = 1,
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = page),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        itemsIndexed(
                                            gallery,
                                            key = { index, url -> "$index|$url" },
                                        ) { _, url ->
                                            Box(
                                                Modifier.width(148.dp)
                                                    .aspectRatio(16f / 9f)
                                                    .clip(dev.yingzhou.app.ui.YzShape.prowPoster)
                                                    .background(MaterialTheme.colorScheme
                                                        .surfaceVariant)
                                                    .clickable(
                                                        role = Role.Button,
                                                        onClickLabel = "放大查看图片",
                                                    ) { openZoom(url) },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                DetailFallbackImage(
                                                    listOf(url), "图片，点按放大",
                                                    Modifier.fillMaxSize())
                                            }
                                        }
                                    }
                                }
                                Column(Modifier.padding(top = 10.dp)) {
                                    DetailCastSection(
                                        castWithDirectors(detail.cast, detail.directors),
                                        title = "演职人员", onPerson = onPerson)
                                    if (showExternal) {
                                        DetailStillsSection(detail.stills)
                                    }
                                }
                            }
                        }
                        PlayerStyleTwoTab.RECOMMEND -> item(key = "tab-recommend") {
                            Column(Modifier.fillMaxWidth()) {
                                PlayerRecommendationShelf(
                                    state = recommendations,
                                    opening = recommendationOpening,
                                    onRetry = onRetryRecommendations,
                                    onOpen = onOpenRecommendation,
                                    onLoadMore = onLoadMoreRecommendations)
                                if (showExternal) Column(
                                    Modifier.padding(top = 10.dp)) {
                                    DetailRelatedSection(
                                        detail, onSearchTitle = onSearchTitle)
                                }
                            }
                        }
                        PlayerStyleTwoTab.MATERIAL -> item(key = "tab-material") {
                            MaterialTabContent(
                                detail = detail,
                                showExternal = showExternal,
                                onPerson = onPerson,
                            )
                        }
                        // 搜索页签在上方整页分支，不进滚动流。
                        PlayerStyleTwoTab.SEARCH -> Unit
                    }
                }
            }
        }
    }

    if (showSynopsisSheet) SynopsisSheet(
        item = item, detail = detail, overview = overview,
        ratingLine = badges.joinToString(" · ") { badge ->
            "${badge.source} ${detailRatingText(badge.score)}"
        },
        onDismiss = { showSynopsisSheet = false },
    )
    val safeZoom = PlayerInterfaceStyleRules.clampZoomIndex(zoomIndex, gallery.size)
    if (safeZoom >= 0) ImageZoomDialog(
        images = gallery, index = safeZoom,
        title = item.vod.vodName,
        onIndex = { zoomIndex = it },
        onDismiss = { zoomIndex = -1 },
    )
}

/** 简介卡：三行预览，点按弹出详情小界面看全文；无简介诚实占位。 */
@Composable
private fun SynopsisCard(overview: String, onClick: () -> Unit) {
    val page = dev.yingzhou.app.ui.YzSpace.page
    Column(Modifier.fillMaxWidth().padding(horizontal = page)) {
        Text(
            "简介", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, maxLines = 1,
        )
        Spacer(Modifier.height(10.dp))
        if (overview.isBlank()) {
            Text(
                "暂无简介。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else BlindVeil(BlindSection.OVERVIEW, identity = overview) {
            Surface(
                onClick = onClick,
                shape = dev.yingzhou.app.ui.YzShape.prowCard,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
                    .copy(alpha = .55f),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.padding(dev.yingzhou.app.ui.YzSpace.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        overview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f),
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "点按查看详情",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/**
 * 简介点出的详情小界面：底部弹层，高度封顶（不高，内容内滚），
 * 一处看全简介/评分/导演演员/原名标语，不跳详情页、不打断播放。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SynopsisSheet(
    item: PlaybackItem,
    detail: EnrichedTitleDetail,
    overview: String,
    ratingLine: String,
    onDismiss: () -> Unit,
) {
    val page = dev.yingzhou.app.ui.YzSpace.page
    val maxHeight = PlayerInterfaceStyleRules.synopsisSheetMaxHeightDp(
        LocalConfiguration.current.screenHeightDp).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = dev.yingzhou.app.ui.YzShape.prowSheet,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = page)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                item.vod.vodName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            val rows = listOf(
                "原名" to cleanDetailMeta(detail.tmdbOriginalTitle),
                "标语" to cleanDetailMeta(detail.tmdbTagline),
                "评分" to ratingLine,
                "年份" to cleanDetailMeta(detail.year.ifBlank { item.vod.vodYear }),
                "地区" to cleanDetailMeta(detail.area.ifBlank { item.vod.vodArea }),
                "类型" to detail.genres.map { cleanDetailMeta(it) }
                    .filter { it.isNotBlank() }.distinct()
                    .joinToString(" / ")
                    .ifBlank { cleanDetailMeta(item.vod.typeName) },
                "导演" to detail.directors.map { cleanDetailMeta(it) }
                    .filter { it.isNotBlank() }.distinct().joinToString(" / "),
                "演员" to detail.cast.map { cleanDetailMeta(it.name) }
                    .filter { it.isNotBlank() }.distinct().take(8)
                    .joinToString(" / "),
            ).filter { it.second.isNotBlank() }
            rows.forEach { (label, value) ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        label,
                        Modifier.width(44.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        value, Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (overview.isNotBlank()) BlindVeil(
                BlindSection.OVERVIEW, identity = overview,
            ) {
                Text(
                    overview,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        lineHeight = MaterialTheme.typography.bodyMedium
                            .lineHeight * 1.25f),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .88f),
                )
            }
        }
    }
}

/** 资料页签：TMDB 资料 + 豆瓣评论 + 预览视频合一，只摆真有数据的块。 */
@Composable
private fun MaterialTabContent(
    detail: EnrichedTitleDetail,
    showExternal: Boolean,
    onPerson: ((dev.yingzhou.app.recommendation.CastMember) -> Unit)?,
) {
    val page = dev.yingzhou.app.ui.YzSpace.page
    val tmdbOverview = remember(detail.tmdbOverview) {
        plainOverview(detail.tmdbOverview)
    }
    val sections = PlayerInterfaceStyleRules.materialSections(
        showExternal = showExternal,
        hasTmdb = detail.tmdbId > 0,
        commentCount = detail.comments.size,
        reviewCount = detail.reviews.size,
        trailerCount = detail.trailers.size,
    )
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        if (sections.isEmpty()) {
            Text(
                if (showExternal) {
                    "暂无 TMDB 资料、豆瓣评论与预览视频。匹配到外部条目后会显示在这里。"
                } else {
                    "这类内容不走 TMDB/豆瓣外部补齐，资料页暂无外部数据；简介与演职在「简介」页签。"
                },
                Modifier.padding(horizontal = page),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        sections.forEach { section ->
            when (section) {
                PlayerMaterialSection.TMDB -> Column(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text(
                        section.label,
                        Modifier.padding(horizontal = page)
                            .padding(bottom = 10.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1,
                    )
                    val rows = listOf(
                        "原名" to cleanDetailMeta(detail.tmdbOriginalTitle),
                        "标语" to cleanDetailMeta(detail.tmdbTagline),
                        "类型" to detail.genres.map { cleanDetailMeta(it) }
                            .filter { it.isNotBlank() }.distinct()
                            .joinToString(" / "),
                        "季数" to detail.tmdbSeasons
                            .filter { it.seasonNumber > 0 }
                            .joinToString(" · ") { season ->
                                "第 ${season.seasonNumber} 季" +
                                    if (season.episodeCount > 0) {
                                        " ${season.episodeCount} 集"
                                    } else ""
                            },
                    ).filter { it.second.isNotBlank() }
                    if (rows.isNotEmpty()) Column(
                        Modifier.padding(horizontal = page),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rows.forEach { (label, value) ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    label, Modifier.width(44.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    value, Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    if (tmdbOverview.isNotBlank()) BlindVeil(
                        BlindSection.OVERVIEW, identity = tmdbOverview,
                    ) {
                        Text(
                            tmdbOverview,
                            Modifier.padding(horizontal = page)
                                .padding(top = 10.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = .85f),
                        )
                    }
                    if (detail.tmdbCast.isNotEmpty()) Column(
                        Modifier.padding(top = 6.dp)) {
                        DetailCastSection(
                            detail.tmdbCast, title = "TMDB 演职",
                            onPerson = onPerson)
                    }
                }
                PlayerMaterialSection.DOUBAN_COMMENTS -> Column(
                    Modifier.padding(bottom = 8.dp)) {
                    DetailCommentsSection(detail, heading = "豆瓣评论")
                }
                PlayerMaterialSection.TRAILERS -> Column(
                    Modifier.padding(bottom = 8.dp)) {
                    DetailTrailersSection(detail.trailers, title = "预览视频")
                }
            }
        }
    }
}

/**
 * 图片点按放大：全屏查看，捏合缩放（1–4 倍）、双击放大/还原、
 * 左右翻页（到头停住不绕回）、计数与关闭。播放不中断。
 */
@Composable
private fun ImageZoomDialog(
    images: List<String>,
    index: Int,
    title: String,
    onIndex: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        var scale by remember(index) { mutableFloatStateOf(1f) }
        var offset by remember(index) { mutableStateOf(Offset.Zero) }
        val transformState = rememberTransformableState { zoom, pan, _ ->
            scale = PlayerInterfaceStyleRules.clampZoomScale(scale * zoom)
            offset = if (scale <= 1f) Offset.Zero else offset + pan
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            DetailFallbackImage(
                listOf(images[index]),
                "$title 图片 ${index + 1}/${images.size}",
                Modifier.fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale, scaleY = scale,
                        translationX = offset.x, translationY = offset.y)
                    .pointerInput(index) {
                        detectTapGestures(onDoubleTap = {
                            scale = PlayerInterfaceStyleRules
                                .doubleTapZoomScale(scale)
                            if (scale <= 1f) offset = Offset.Zero
                        })
                    }
                    .transformable(transformState),
                contentScale = ContentScale.Fit,
            )
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = .45f)).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        dev.yingzhou.app.ui.appGlyph("close"), "关闭大图",
                        tint = Color.White)
                }
                Text(
                    title, Modifier.weight(1f), color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    "${index + 1} / ${images.size}",
                    color = Color.White.copy(alpha = .8f),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (index > 0) IconButton(
                onClick = {
                    onIndex(PlayerInterfaceStyleRules
                        .zoomIndexStep(index, images.size, -1))
                },
                modifier = Modifier.align(Alignment.CenterStart).padding(8.dp),
            ) {
                Icon(
                    dev.yingzhou.app.ui.appGlyph("left"), "上一张",
                    tint = Color.White)
            }
            if (index < images.lastIndex) IconButton(
                onClick = {
                    onIndex(PlayerInterfaceStyleRules
                        .zoomIndexStep(index, images.size, 1))
                },
                modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp),
            ) {
                Icon(
                    dev.yingzhou.app.ui.appGlyph("next"), "下一张",
                    tint = Color.White)
            }
        }
    }
}
