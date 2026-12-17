package dev.yingzhou.app.ui.detail
import androidx.compose.foundation.border

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.LoadState
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackChainRules
import dev.yingzhou.app.recommendation.DiscoverPreferences
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.ui.ErrorBlock
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.player.EpisodeLayoutRules
import dev.yingzhou.app.ui.player.PlayerSourceRow
import dev.yingzhou.app.ui.player.SourceSearchResult

/** 「映舟·夜航」详情页私有船头形：播放键/选集格/次行动同母题，不进共享设计。 */
private val detailPlayBow = RoundedCornerShape(
    topStart = 30.dp, topEnd = 10.dp, bottomEnd = 30.dp, bottomStart = 10.dp)
private val detailCellBow = RoundedCornerShape(
    topStart = 16.dp, topEnd = 6.dp, bottomEnd = 16.dp, bottomStart = 6.dp)
private val detailSlimBow = RoundedCornerShape(
    topStart = 18.dp, topEnd = 7.dp, bottomEnd = 18.dp, bottomStart = 7.dp)

/**
 * 站源详情页。
 * 播放等操作始终使用站源原始线路索引和集索引。
 * 外部资料补齐不会主动触发站源搜索。
 */
@Composable
fun DetailScreen(
    vodId: String,
    onBack: () -> Unit,
    onPlay: (vodId: String, groupIndex: Int, episodeIndex: Int) -> Unit,
    onSearchTitle: (String) -> Unit = {},
    vm: DetailViewModel = viewModel(),
    searchTarget: SourceSearchResult? = null,
) {
    val state by vm.state.collectAsState()
    val groups by vm.groups.collectAsState()
    val selected by vm.selectedGroup.collectAsState()
    val selectedEpisode by vm.selectedEpisode.collectAsState()
    val isFavorite by vm.isFavorite.collectAsState()
    val enriched by vm.detail.collectAsState()
    val enriching by vm.enriching.collectAsState()
    val resume by vm.resume.collectAsState()
    val context = LocalContext.current

    var showTmdb by rememberSaveable(vodId, searchTarget?.key) {
        mutableStateOf(false)
    }
    // 人物层状态按条目记：换片不串台。旧版详情页演员表根本没接点击，
    // 点演员毫无反应——现在全员可点进统一人物页（介绍/相关作品）。
    var person by remember(vodId, searchTarget?.key) {
        mutableStateOf<dev.yingzhou.app.recommendation.CastMember?>(null)
    }
    var showSourceChoice by remember(vodId, searchTarget?.key) {
        mutableStateOf(false)
    }
    var lastSearchNanos by remember(vodId, searchTarget?.key) {
        mutableStateOf(0L)
    }
    var tmdbConfigured by remember(context) {
        mutableStateOf(
            DiscoverPreferences(context.applicationContext)
                .read().tmdbActive,
        )
    }

    // 这里只加载当前条目及已有的详情资料补齐。
    LaunchedEffect(vm, vodId, searchTarget?.key) {
        vm.load(vodId, searchTarget = searchTarget)
    }

    val reload: () -> Unit = {
        vm.load(vodId, true, searchTarget)
    }

    // 所有调用点均来自显式点击，包括相关推荐和无可播集确认框。
    val manualSearch: (String) -> Unit = { raw ->
        val query = raw.trim()
        val now = System.nanoTime()
        if (query.isNotEmpty() &&
            (lastSearchNanos == 0L || now - lastSearchNanos >= 700_000_000L)
        ) {
            lastSearchNanos = now
            showTmdb = false
            showSourceChoice = false
            person = null
            onSearchTitle(query)
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (val result = state) {
            is LoadState.Idle, is LoadState.Loading -> {
                DetailLoadingSkeleton()
            }

            is LoadState.Failure -> {
                Box(
                    Modifier.fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(top = 64.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ErrorBlock(
                        result.message,
                        result.detail,
                        onRetry = reload,
                    )
                }
            }

            is LoadState.Success<Vod> -> {
                val vod = result.data
                val detail = remember(vod, enriched) {
                    enriched ?: TitleDetailRules.merge(vod, null, null)
                }

                val episodes = groups.getOrNull(selected)?.episodes.orEmpty()
                val decision = resume

                val playIndex = remember(
                    episodes,
                    selectedEpisode,
                    decision?.episodeIndex,
                ) {
                    val preferred = decision?.episodeIndex ?: selectedEpisode
                    if (preferred in episodes.indices &&
                        episodes[preferred].url.isNotBlank()
                    ) {
                        preferred
                    } else {
                        PlaybackChainRules.nearestPlayable(
                            episodes.map { it.url },
                            preferred,
                        )?.takeIf { index ->
                            index in episodes.indices &&
                                episodes[index].url.isNotBlank()
                        }
                    }
                }

                val playEpisode = playIndex?.let { episodes.getOrNull(it) }
                val playTitle = playEpisode?.name?.trim().orEmpty().ifBlank {
                    if (playIndex != null) "第 ${playIndex + 1} 集" else ""
                }

                val continuing = decision?.continuing == true &&
                    playIndex == decision.episodeIndex
                val advancing = decision?.finishedAdvance == true &&
                    playIndex == decision.episodeIndex

                val progressText = if (
                    continuing && (decision?.positionMs ?: 0L) > 0L
                ) {
                    PlaybackChainRules.clock(decision?.positionMs ?: 0L)
                } else {
                    ""
                }

                val searchName = vod.vodName.trim().ifBlank {
                    detail.tmdbTitle.trim().ifBlank {
                        detail.tmdbOriginalTitle.trim()
                    }
                }

                val playSelected: () -> Unit = {
                    if (playIndex != null) {
                        onPlay(vodId, selected, playIndex)
                    }
                }

                val share: () -> Unit = {
                    val text = listOf(
                        searchName,
                        vod.vodRemarks,
                        vod.typeName,
                    ).map { it.trim() }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" · ")

                    val send = android.content.Intent(
                        android.content.Intent.ACTION_SEND,
                    ).setType("text/plain")
                        .putExtra(
                            android.content.Intent.EXTRA_SUBJECT,
                            searchName,
                        )
                        .putExtra(
                            android.content.Intent.EXTRA_TEXT,
                            text,
                        )

                    runCatching {
                        context.startActivity(
                            android.content.Intent.createChooser(
                                send,
                                "分享影片",
                            ),
                        )
                    }
                }

                val entryState = TitleDetailRules.tmdbEntryState(
                    detail,
                    tmdbConfigured,
                    enriching,
                )

                key(vodId, searchTarget?.key) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize()
                            .navigationBarsPadding(),
                        contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                    ) {
                        item(key = "header", contentType = "detail-header") {
                            TitleDetailHeader(vod, detail) {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .statusBarsPadding()
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    HeaderButton("arrow", "返回", onBack)
                                    Spacer(Modifier.weight(1f))
                                    if (searchName.isNotBlank()) {
                                        HeaderButton(
                                            "search",
                                            "搜同名影片",
                                        ) {
                                            manualSearch(searchName)
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "play", contentType = "play-actions") {
                            // 按键按频率×拇指热区重排：播放最高频——右置、最高、最宽，
                            // 落在右拇指自然弧内；收藏次频贴邻其左同高；
                            // 找片源/分享低频降为第二行矮键（找片源宽于分享）。
                            // 选集紧随其后（见下方 episodes），TMDB 入口再往后。
                            Column(
                                Modifier.fillMaxWidth()
                                    .padding(
                                        horizontal = dev.yingzhou.app.ui.YzSpace.page,
                                        vertical = 10.dp,
                                    ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    DetailSecondaryAction(
                                        glyph = if (isFavorite) {
                                            "heart-filled"
                                        } else {
                                            "heart"
                                        },
                                        label = if (isFavorite) "已收藏" else "收藏",
                                        active = isFavorite,
                                        modifier = Modifier.width(82.dp),
                                        minHeight = 64.dp,
                                        onClick = vm::toggleFavorite,
                                    )
                                    Button(
                                        onClick = playSelected,
                                        enabled = playEpisode != null,
                                        modifier = Modifier.weight(1f)
                                            .heightIn(min = 64.dp),
                                        shape = detailPlayBow,
                                        elevation = ButtonDefaults.buttonElevation(
                                            defaultElevation = 8.dp,
                                            pressedElevation = 2.dp,
                                        ),
                                        contentPadding = PaddingValues(
                                            horizontal = dev.yingzhou.app.ui.YzSpace.page,
                                            vertical = 12.dp,
                                        ),
                                    ) {
                                        Icon(
                                            appGlyph("play"),
                                            contentDescription = null,
                                            modifier = Modifier.size(24.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        val action = when {
                                            playEpisode == null -> "暂无可播集"
                                            continuing -> "继续播放"
                                            advancing -> "播放下一集"
                                            else -> "立即播放"
                                        }
                                        val includeName = playEpisode != null &&
                                            (episodes.size > 1 ||
                                                continuing || advancing)
                                        Text(
                                            if (includeName) {
                                                "$action · $playTitle"
                                            } else {
                                                action
                                            },
                                            modifier = Modifier.weight(
                                                1f,
                                                fill = false,
                                            ),
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (progressText.isNotBlank()) {
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                progressText,
                                                fontFamily = FontFamily.Monospace,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    DetailSecondaryAction(
                                        glyph = "search",
                                        label = "找片源",
                                        enabled = searchName.isNotBlank(),
                                        modifier = Modifier.weight(1.35f),
                                        minHeight = 44.dp,
                                        onClick = { manualSearch(searchName) },
                                    )
                                    DetailSecondaryAction(
                                        glyph = "share",
                                        label = "分享",
                                        enabled = searchName.isNotBlank(),
                                        modifier = Modifier.weight(1f),
                                        minHeight = 44.dp,
                                        onClick = share,
                                    )
                                }
                            }
                        }

                        if (groups.isNotEmpty()) {
                            item(
                                key = "episodes",
                                contentType = "episode-selector",
                            ) {
                                HorizontalDivider(
                                    Modifier.padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 6.dp,
                                    ),
                                    color = MaterialTheme.colorScheme
                                        .outlineVariant.copy(alpha = .35f),
                                )

                                DetailEpisodeSection(
                                    groups = groups,
                                    selectedGroup = selected,
                                    selectedEpisode = playIndex
                                        ?: selectedEpisode,
                                    selectedTag = when {
                                        continuing -> "续播"
                                        advancing -> "下一集"
                                        else -> null
                                    },
                                    progressText = progressText,
                                    onSelectGroup = vm::selectGroup,
                                    onPick = { index ->
                                        if (episodes.getOrNull(index)
                                                ?.url?.isNotBlank() == true
                                        ) {
                                            onPlay(vodId, selected, index)
                                        }
                                    },
                                    onReload = reload,
                                    canSearch = searchName.isNotBlank(),
                                    onFindSource = {
                                        manualSearch(searchName)
                                    },
                                )
                            }
                        } else {
                            item(
                                key = "no-play",
                                contentType = "empty-episodes",
                            ) {
                                DetailNoPlayState(
                                    title = "该条目暂无可播集",
                                    message = "数据源未返回播放线路，可重新加载或找其他片源。",
                                    onReload = reload,
                                    canSearch = searchName.isNotBlank(),
                                    onFindSource = {
                                        manualSearch(searchName)
                                    },
                                )
                            }
                        }

                        item(
                            key = "tmdb-entry",
                            contentType = "tmdb-entry",
                        ) {
                            val score = detail.ratings.firstOrNull {
                                it.source.equals("TMDB", ignoreCase = true) &&
                                    it.score > 0.0 && it.score <= 10.0
                            }?.score

                            Column(
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
                            ) {
                                // TMDB/豆瓣资料是低频入口：选集之后才出现，矮行船头形，
                                // 不再与播放键同宽同高抢拇指热区。
                                OutlinedButton(
                                    onClick = { showTmdb = true },
                                    modifier = Modifier.fillMaxWidth()
                                        .padding(top = 14.dp)
                                        .heightIn(min = 48.dp),
                                    shape = detailSlimBow,
                                    contentPadding = PaddingValues(
                                        horizontal = dev.yingzhou.app.ui.YzSpace.page,
                                        vertical = 12.dp,
                                    ),
                                ) {
                                    Icon(
                                        appGlyph("film"),
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        TitleDetailRules.tmdbEntryLabel(
                                            entryState,
                                            score,
                                        ),
                                        modifier = Modifier.weight(1f),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        appGlyph("next"),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }

                                // 补齐中诚实占位：资料区稍后原地补齐，不误报未匹配。
                                if (enriching) {
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .padding(top = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        androidx.compose.material3.CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Text(
                                            "正在补齐豆瓣 / TMDB 资料…",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                        )
                                    }
                                }

                                if (entryState ==
                                    TitleDetailRules.TmdbEntryState.NOT_MATCHED &&
                                    !enriching
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "暂未匹配到 TMDB 资料",
                                            Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                        )
                                        TextButton(
                                            onClick = vm::refreshEnriched,
                                            modifier = Modifier.heightIn(
                                                min = 48.dp,
                                            ),
                                        ) {
                                            Text("重新匹配")
                                        }
                                    }
                                }
                            }
                        }

                        item(
                            key = "overview",
                            contentType = "overview",
                        ) {
                            DetailOverviewSection(detail.overview)
                        }

                        item(key = "cast", contentType = "cast") {
                            DetailCastSection(
                                castWithDirectors(detail.cast, detail.directors),
                                title = "演职人员",
                                onPerson = { person = it },
                            )
                        }

                        item(key = "stills", contentType = "stills") {
                            DetailStillsSection(detail.stills)
                        }

                        item(key = "trailers", contentType = "trailers") {
                            DetailTrailersSection(detail.trailers)
                        }

                        item(key = "comments", contentType = "comments") {
                            DetailCommentsSection(detail)
                        }

                        item(key = "related", contentType = "related") {
                            DetailRelatedSection(detail, manualSearch)
                        }
                    }
                }

                if (showTmdb) {
                    TmdbDetailOverlay(
                        vod = vod,
                        detail = detail,
                        tmdbConfigured = tmdbConfigured,
                        enriching = enriching,
                        isFavorite = isFavorite,
                        onToggleFavorite = vm::toggleFavorite,
                        onPlay = {
                            if (playIndex != null) {
                                showTmdb = false
                                playSelected()
                            } else {
                                showSourceChoice = true
                            }
                        },
                        onSearchTitle = manualSearch,
                        onBack = {
                            showSourceChoice = false
                            showTmdb = false
                        },
                        onTmdbConfigSaved = {
                            tmdbConfigured = DiscoverPreferences(
                                context.applicationContext,
                            ).read().tmdbActive
                            vm.refreshEnriched()
                        },
                        onRetryMatch = vm::refreshEnriched,
                    )
                }

                person?.let { member ->
                    key(member.personId, member.name, member.role) {
                        PersonDetailOverlay(
                            member = member,
                            currentTitle = searchName,
                            onSearchTitle = manualSearch,
                            onBack = { person = null },
                        )
                    }
                }

                if (showSourceChoice && showTmdb) {
                    AlertDialog(
                        onDismissRequest = {
                            showSourceChoice = false
                        },
                        title = { Text("当前线路暂无可播集") },
                        text = {
                            Text("可以返回详情切换线路，或手动查找其他片源。")
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    manualSearch(searchName)
                                },
                                enabled = searchName.isNotBlank(),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("找片源")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    showSourceChoice = false
                                    showTmdb = false
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("返回选集")
                            }
                        },
                    )
                }
            }
        }

        if (state !is LoadState.Success<*>) {
            Row(
                Modifier.fillMaxWidth()
                    .statusBarsPadding()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderButton("arrow", "返回", onBack)
            }
        }
    }
}

@Composable
private fun HeaderButton(
    glyph: String,
    description: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp)
            .clip(detailCellBow)
            .background(Color.Black.copy(alpha = .42f))
            .border(1.dp, Color.White.copy(alpha = .28f), detailCellBow),
    ) {
        Icon(
            appGlyph(glyph),
            contentDescription = description,
            tint = Color.White,
        )
    }
}

@Composable
private fun DetailLoadingSkeleton() {
    val surface = MaterialTheme.colorScheme.surface
    val placeholder = MaterialTheme.colorScheme.surfaceVariant

    LazyColumn(
        modifier = Modifier.fillMaxSize()
            .navigationBarsPadding(),
        userScrollEnabled = false,
    ) {
        item(key = "loading-art") {
            Box(Modifier.fillMaxWidth()) {
                Box(
                    Modifier.fillMaxWidth()
                        .height(248.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    placeholder,
                                    placeholder.copy(alpha = .55f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )

                Row(
                    Modifier.fillMaxWidth()
                        .statusBarsPadding()
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = 120.dp,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(
                        Modifier.width(104.dp)
                            .aspectRatio(2f / 3f)
                            .clip(detailPlayBow)
                            .background(placeholder),
                    )

                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.fillMaxWidth(.85f)
                                .height(24.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(placeholder),
                        )
                        Box(
                            Modifier.fillMaxWidth(.65f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(placeholder),
                        )
                        Box(
                            Modifier.fillMaxWidth(.45f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(placeholder),
                        )
                    }
                }
            }
        }

        item(key = "loading-actions") {
            Column(
                Modifier.fillMaxWidth().padding(dev.yingzhou.app.ui.YzSpace.page),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth()
                        .height(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(placeholder),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(3) {
                        Box(
                            Modifier.weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.control))
                                .background(placeholder.copy(alpha = .7f)),
                        )
                    }
                }

                Text(
                    "正在加载详情…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                repeat(3) { index ->
                    Box(
                        Modifier.fillMaxWidth(if (index == 2) .72f else 1f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(placeholder.copy(alpha = .65f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailSecondaryAction(
    glyph: String,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    minHeight: androidx.compose.ui.unit.Dp = 48.dp,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = minHeight)
            .semantics { this.selected = active },
        shape = detailSlimBow,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Icon(
            appGlyph(glyph),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
        )
        Spacer(Modifier.width(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailNoPlayState(
    title: String,
    message: String,
    onReload: () -> Unit,
    canSearch: Boolean,
    onFindSource: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        InlineEmptyState(
            title,
            message,
            icon = appGlyph("cloud-off"),
            actionLabel = "重新加载",
            onAction = onReload,
        )

        if (canSearch) {
            TextButton(
                onClick = onFindSource,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(
                    appGlyph("search"),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("找其他片源")
            }
        }
    }
}

private val compactEpisodeName =
    Regex("""^(?:第\s*)?([0-9]{1,4})(?:\s*[集期话])?$""")

/**
 * 原始索引是唯一播放依据。
 * 倒序只改变分段和段内索引的展示顺序。
 */
@Composable
private fun DetailEpisodeSection(
    groups: List<PlayGroup>,
    selectedGroup: Int,
    selectedEpisode: Int,
    selectedTag: String?,
    progressText: String,
    onSelectGroup: (Int) -> Unit,
    onPick: (Int) -> Unit,
    onReload: () -> Unit,
    canSearch: Boolean,
    onFindSource: () -> Unit,
) {
    val episodes = groups.getOrNull(selectedGroup)?.episodes.orEmpty()
    val total = episodes.size

    val hasPlayable = remember(episodes) {
        episodes.any { it.url.isNotBlank() }
    }

    val selectedIndex = selectedEpisode.takeIf {
        it in episodes.indices && episodes[it].url.isNotBlank()
    }

    val initialSegment = EpisodeLayoutRules.segmentOf(selectedIndex ?: 0)
    val firstSegment = EpisodeLayoutRules.segmentOf(0)
    val lastSegment = EpisodeLayoutRules.segmentOf(
        (total - 1).coerceAtLeast(0),
    )

    var descending by rememberSaveable {
        mutableStateOf(false)
    }

    var segment by rememberSaveable(
        selectedGroup,
        total,
        selectedEpisode,
    ) {
        mutableIntStateOf(initialSegment)
    }

    val effectiveSegment = segment.coerceIn(firstSegment, lastSegment)

    Column(Modifier.fillMaxWidth()) {
        DetailSectionTitle(
            "选集 · 共 $total 集",
            "list",
            compact = true,
        )

        if (groups.size > 1) {
            PlayerSourceRow(groups, selectedGroup, onSelectGroup)
        }

        if (episodes.isEmpty()) {
            DetailNoPlayState(
                title = "这条线路没有剧集",
                message = if (groups.size > 1) {
                    "换一条播放线路，或重新加载详情。"
                } else {
                    "当前线路没有返回剧集信息。"
                },
                onReload = onReload,
                canSearch = canSearch,
                onFindSource = onFindSource,
            )
        } else {
            val range = remember(total, effectiveSegment) {
                EpisodeLayoutRules.segmentRange(total, effectiveSegment)
            }

            val orderedIndices = remember(range, descending, total) {
                val indices = range.filter { it in 0 until total }
                if (descending) indices.reversed() else indices
            }

            val useRows = remember(episodes, orderedIndices) {
                val names = orderedIndices.map { episodes[it].name.trim() }
                total > 1 && (
                    EpisodeLayoutRules.useRows(names) ||
                        names.any { name ->
                            name.isNotBlank() &&
                                compactEpisodeName.matchEntire(name) == null
                        }
                    )
            }

            BoxWithConstraints(
                Modifier.fillMaxWidth()
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
            ) {
                val fontScale = LocalDensity.current.fontScale
                    .coerceIn(1f, 2f)
                val cellWidth = 48f * fontScale
                val columns = (
                    (maxWidth.value + 8f) / (cellWidth + 8f)
                    ).toInt().coerceIn(1, 6)

                // 紧凑选集：行式先露 5 行、网格先露 2 行，展开看全段。
                val previewLimit = if (useRows) 5 else columns * 2
                val selectedOffset = selectedIndex?.let {
                    orderedIndices.indexOf(it)
                } ?: -1

                var expanded by rememberSaveable(
                    selectedGroup,
                    effectiveSegment,
                    descending,
                    previewLimit,
                    selectedEpisode,
                    total,
                ) {
                    mutableStateOf(selectedOffset >= previewLimit)
                }

                val visible = remember(
                    orderedIndices,
                    expanded,
                    previewLimit,
                ) {
                    if (expanded) orderedIndices
                    else orderedIndices.take(previewLimit)
                }

                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (total > 1 || selectedTag != null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (selectedIndex != null) {
                                val selectedName = episodes[selectedIndex]
                                    .name.trim().ifBlank {
                                        "第 ${selectedIndex + 1} 集"
                                    }

                                val locator = buildList {
                                    add(selectedTag ?: "定位")
                                    add(selectedName)
                                    if (progressText.isNotBlank()) {
                                        add(progressText)
                                    }
                                }.joinToString(" · ")

                                TextButton(
                                    onClick = {
                                        segment = EpisodeLayoutRules
                                            .segmentOf(selectedIndex)
                                        expanded = true
                                    },
                                    modifier = Modifier.weight(1f)
                                        .heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(
                                        horizontal = 4.dp,
                                        vertical = 8.dp,
                                    ),
                                ) {
                                    Text(
                                        locator,
                                        modifier = Modifier.fillMaxWidth(),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography
                                            .labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            } else {
                                Spacer(Modifier.weight(1f))
                            }

                            if (total > 1) {
                                TextButton(
                                    onClick = {
                                        descending = !descending
                                        segment = if (descending) {
                                            lastSegment
                                        } else {
                                            firstSegment
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(
                                        horizontal = 12.dp,
                                        vertical = 8.dp,
                                    ),
                                ) {
                                    Text(if (descending) "倒序" else "正序")
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        appGlyph("expand"),
                                        contentDescription = if (descending) {
                                            "切换为正序"
                                        } else {
                                            "切换为倒序"
                                        },
                                        modifier = Modifier.size(16.dp)
                                            .rotate(
                                                if (descending) 180f else 0f,
                                            ),
                                    )
                                }
                            }
                        }
                    }

                    if (lastSegment > firstSegment) {
                        DetailSegmentSelector(
                            total = total,
                            firstSegment = firstSegment,
                            lastSegment = lastSegment,
                            selectedSegment = effectiveSegment,
                            descending = descending,
                            onSelect = { segment = it },
                        )
                    }

                    when {
                        total == 1 -> {
                            val episode = episodes.first()
                            DetailEpisodeChoice(
                                name = episode.name.trim().ifBlank {
                                    "正片"
                                },
                                originalIndex = 0,
                                active = selectedIndex == 0,
                                enabled = episode.url.isNotBlank(),
                                tag = selectedTag,
                                compact = false,
                                modifier = Modifier.widthIn(
                                    min = 120.dp,
                                    max = 280.dp,
                                ),
                                onClick = { onPick(0) },
                            )
                        }

                        useRows -> {
                            visible.forEach { index ->
                                key(index) {
                                    val episode = episodes[index]
                                    DetailEpisodeChoice(
                                        name = episode.name.trim().ifBlank {
                                            "第 ${index + 1} 集"
                                        },
                                        originalIndex = index,
                                        active = index == selectedIndex,
                                        enabled = episode.url.isNotBlank(),
                                        tag = selectedTag,
                                        compact = false,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = { onPick(index) },
                                    )
                                }
                            }
                        }

                        else -> {
                            visible.chunked(columns).forEach { rowEpisodes ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement =
                                        Arrangement.spacedBy(8.dp),
                                ) {
                                    rowEpisodes.forEach { index ->
                                        key(index) {
                                            val episode = episodes[index]
                                            val name = episode.name
                                                .trim()
                                                .ifBlank {
                                                    (index + 1).toString()
                                                }

                                            DetailEpisodeChoice(
                                                name = name,
                                                originalIndex = index,
                                                active = index == selectedIndex,
                                                enabled = episode.url.isNotBlank(),
                                                tag = selectedTag,
                                                compact = true,
                                                modifier = Modifier.weight(1f),
                                                onClick = { onPick(index) },
                                            )
                                        }
                                    }

                                    repeat(columns - rowEpisodes.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    if (orderedIndices.size > previewLimit) {
                        TextButton(
                            onClick = { expanded = !expanded },
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp),
                            shape = detailSlimBow,
                        ) {
                            Text(
                                if (expanded) {
                                    "收起选集"
                                } else {
                                    "展开本段全部 ${orderedIndices.size} 集"
                                },
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                appGlyph("expand"),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                                    .rotate(if (expanded) 180f else 0f),
                            )
                        }
                    }
                }
            }

            if (!hasPlayable) {
                DetailNoPlayState(
                    title = "当前线路暂无可播地址",
                    message = if (groups.size > 1) {
                        "可以切换其他线路，或重新加载详情。"
                    } else {
                        "可以重新加载详情，或查找其他片源。"
                    },
                    onReload = onReload,
                    canSearch = canSearch,
                    onFindSource = onFindSource,
                )
            }
        }
    }
}

@Composable
private fun DetailSegmentSelector(
    total: Int,
    firstSegment: Int,
    lastSegment: Int,
    selectedSegment: Int,
    descending: Boolean,
    onSelect: (Int) -> Unit,
) {
    val segments = remember(firstSegment, lastSegment, descending) {
        val values = (firstSegment..lastSegment).toList()
        if (descending) values.reversed() else values
    }

    val target = segments.indexOf(selectedSegment).coerceAtLeast(0)
    val rowState = rememberLazyListState(
        initialFirstVisibleItemIndex = target,
    )

    LaunchedEffect(selectedSegment, descending, total) {
        if (target in segments.indices) {
            val info = rowState.layoutInfo
            val visible = info.visibleItemsInfo.firstOrNull {
                it.index == target
            }
            if (visible == null ||
                visible.offset < info.viewportStartOffset ||
                visible.offset + visible.size > info.viewportEndOffset
            ) {
                rowState.scrollToItem(target)
            }
        }
    }

    LazyRow(
        state = rowState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(
            items = segments,
            key = { it },
            contentType = { "episode-segment" },
        ) { value ->
            val range = EpisodeLayoutRules.segmentRange(total, value)
            if (!range.isEmpty()) {
                val active = value == selectedSegment

                val label = if (descending) {
                    "${range.last + 1}–${range.first + 1}"
                } else {
                    "${range.first + 1}–${range.last + 1}"
                }

                Box(
                    Modifier.heightIn(min = 48.dp)
                        .clip(detailCellBow)
                        .background(
                            if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                                    .copy(alpha = .55f)
                            },
                        )
                        .semantics { this.selected = active }
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "查看第 $label 集",
                            onClick = { onSelect(value) },
                        )
                        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) {
                            FontWeight.Bold
                        } else {
                            FontWeight.Medium
                        },
                        color = if (active) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailEpisodeChoice(
    name: String,
    originalIndex: Int,
    active: Boolean,
    enabled: Boolean,
    tag: String?,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val selected = active && enabled
    val background = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .32f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .62f)
    }
    val foreground = when {
        selected -> MaterialTheme.colorScheme.onPrimary
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .58f)
        else -> MaterialTheme.colorScheme.onSurface
    }

    val label = if (compact) {
        compactEpisodeName.matchEntire(name)
            ?.groupValues?.getOrNull(1)
            ?: name
    } else {
        name
    }

    val stateLabel = when {
        !enabled -> "不可播"
        selected && !tag.isNullOrBlank() -> tag
        else -> ""
    }

    val spokenName = name.ifBlank { "第 ${originalIndex + 1} 集" }

    Box(
        modifier.heightIn(min = 48.dp)
            .clip(detailCellBow)
            .background(
                if (selected) Brush.horizontalGradient(listOf(
                    MaterialTheme.colorScheme.primary,
                    androidx.compose.ui.graphics.lerp(
                        MaterialTheme.colorScheme.primary,
                        MaterialTheme.colorScheme.tertiary, .55f)))
                else Brush.verticalGradient(listOf(background, background)))
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = listOf(spokenName, stateLabel)
                    .filter { it.isNotBlank() }
                    .joinToString("，")
            }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = "播放 $spokenName",
                onClick = onClick,
            )
            .padding(
                horizontal = if (compact) 4.dp else 12.dp,
                vertical = 8.dp,
            ),
        contentAlignment = if (compact) {
            Alignment.Center
        } else {
            Alignment.CenterStart
        },
    ) {
        if (compact) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    label,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 16.sp,
                    fontWeight = if (selected) {
                        FontWeight.Bold
                    } else {
                        FontWeight.SemiBold
                    },
                    color = foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (stateLabel.isNotBlank()) {
                    Text(
                        stateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 编号索引徽标：行式选集靠等宽序号扫读，不靠标题猜集数。
                Text(
                    String.format(java.util.Locale.ROOT, "%02d", originalIndex + 1),
                    fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold, color = foreground,
                    modifier = Modifier.clip(detailCellBow)
                        .background(
                            if (selected) Color.White.copy(alpha = .22f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                                .copy(alpha = .8f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    maxLines = 1,
                )
                Text(
                    label,
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) {
                        FontWeight.SemiBold
                    } else {
                        FontWeight.Medium
                    },
                    color = foreground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (stateLabel.isNotBlank()) {
                    Text(
                        stateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = foreground,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
