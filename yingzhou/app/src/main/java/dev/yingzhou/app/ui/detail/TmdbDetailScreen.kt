package dev.yingzhou.app.ui.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.recommendation.CastMember
import dev.yingzhou.app.recommendation.DiscoverTitle
import dev.yingzhou.app.recommendation.EnrichedTitleDetail
import dev.yingzhou.app.recommendation.RatingInfo
import dev.yingzhou.app.recommendation.StillImage
import dev.yingzhou.app.recommendation.TitleDetailRepository
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.recommendation.TmdbEpisodeInfo
import dev.yingzhou.app.recommendation.TmdbSeasonInfo
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.player.PosterViewerDialog
import dev.yingzhou.app.ui.settings.TmdbSettingsSection
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive

/** 「映舟·夜航」TMDB 页私有船头形（与详情页同母题、本文件自备）。 */
private val tmdbBowPoster = RoundedCornerShape(
    topStart = 6.dp, topEnd = 30.dp, bottomEnd = 6.dp, bottomStart = 30.dp)
private val tmdbBowCard = RoundedCornerShape(
    topStart = 26.dp, topEnd = 8.dp, bottomEnd = 26.dp, bottomStart = 8.dp)
private val tmdbBowChip = RoundedCornerShape(
    topStart = 16.dp, topEnd = 5.dp, bottomEnd = 16.dp, bottomStart = 5.dp)

/**
 * TMDB 资料页。
 * 季集仅承载 TMDB 资料，播放和找片源通过既有回调交给站源详情页。
 * TMDB 集号与站源播放索引没有可靠映射，不推测每集观看历史。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TmdbDetailOverlay(
    vod: Vod,
    detail: EnrichedTitleDetail,
    tmdbConfigured: Boolean,
    enriching: Boolean = false,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onPlay: () -> Unit,
    onSearchTitle: (String) -> Unit,
    onBack: () -> Unit,
    onTmdbConfigSaved: () -> Unit = {},
    /** 未匹配态「重新匹配」：由详情页重新跑资料补齐，不在本页另起请求。 */
    onRetryMatch: () -> Unit = {},
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var configRevision by remember { mutableIntStateOf(0) }

    val repository = remember(context, configRevision) {
        TitleDetailRepository(context.applicationContext)
    }

    // 按条目+TMDB id 记人物层：换片（尤其同为未匹配 tmdbId=0）不串台。
    var person by remember(vod.vodId, detail.tmdbId) {
        mutableStateOf<CastMember?>(null)
    }
    var showTmdbSettings by rememberSaveable(vod.vodId) {
        mutableStateOf(false)
    }

    val entryState = TitleDetailRules.tmdbEntryState(
        detail,
        tmdbConfigured,
        enriching,
    )

    val title = remember(vod.vodName, detail.tmdbTitle, detail.tmdbOriginalTitle) {
        detail.tmdbTitle.trim()
            .ifBlank { vod.vodName.trim() }
            .ifBlank { detail.tmdbOriginalTitle.trim() }
    }
    val searchName = vod.vodName.trim().ifBlank { title }

    val overview = remember(detail.tmdbOverview, detail.overview) {
        plainOverview(detail.tmdbOverview)
            .ifBlank { plainOverview(detail.overview) }
    }

    val cast = remember(detail.tmdbCast, detail.cast) {
        cleanPeople(detail.tmdbCast).ifEmpty {
            cleanPeople(detail.cast)
        }
    }

    val crew = remember(detail.tmdbCrew, detail.directors) {
        cleanPeople(detail.tmdbCrew).ifEmpty {
            cleanPeople(
                detail.directors.map {
                    CastMember(it, role = "导演")
                },
            )
        }
    }

    val stills = remember(detail.stills) {
        cleanStills(detail.stills)
    }

    val relatedDetail = remember(detail) {
        detail.copy(related = cleanRelated(detail))
    }

    val seasons = remember(detail.tmdbSeasons) {
        cleanSeasons(detail.tmdbSeasons)
    }

    // 状态提升至页面层，季集分区滚离屏时仍保留请求和缓存。
    val seasonPanel = if (
        tmdbConfigured &&
        detail.tmdbId > 0 &&
        detail.tmdbMediaType.equals("tv", ignoreCase = true) &&
        seasons.isNotEmpty()
    ) {
        key(detail.tmdbId, detail.tmdbMediaType, configRevision) {
            rememberSeasonPanel(
                repository = repository,
                detail = detail,
                seasons = seasons,
                siteTitle = vod.vodName,
            )
        }
    } else {
        null
    }

    Surface(
        Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(bottom = 32.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            ) {
                item(key = "hero", contentType = "tmdb-hero") {
                    TmdbHero(vod, detail, onBack)
                }

                item(key = "actions", contentType = "tmdb-actions") {
                    // 按频率×拇指热区：播放右置放大、收藏贴邻同高；
                    // 搜同名/分享/返回详情低频降为第二行矮键，返回最靠外。
                    Column(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TmdbIconAction(
                                glyph = if (isFavorite) {
                                    "heart-filled"
                                } else {
                                    "heart"
                                },
                                label = if (isFavorite) "已收藏" else "收藏",
                                modifier = Modifier.width(82.dp),
                                active = isFavorite,
                                tall = true,
                                onClick = onToggleFavorite,
                            )
                            Button(
                                onClick = onPlay,
                                modifier = Modifier.weight(1f)
                                    .heightIn(min = 64.dp),
                                shape = tmdbBowCard,
                            ) {
                                Icon(
                                    appGlyph("play"),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "播放",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TmdbIconAction(
                                glyph = "search",
                                label = "搜同名",
                                modifier = Modifier.weight(1.2f),
                                enabled = searchName.isNotBlank(),
                                onClick = {
                                    if (searchName.isNotBlank()) {
                                        onSearchTitle(searchName)
                                    }
                                },
                            )
                            TmdbIconAction(
                                glyph = "share",
                                label = "分享",
                                modifier = Modifier.weight(1f),
                                enabled = title.isNotBlank(),
                                onClick = {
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
                                            title,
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
                                },
                            )

                            TmdbIconAction(
                                glyph = "arrow",
                                label = "返回详情",
                                modifier = Modifier.weight(1f),
                                onClick = onBack,
                            )
                        }
                    }
                }

                if (detail.tmdbId <= 0) {
                    item(
                        key = "unmatched",
                        contentType = "tmdb-match-state",
                    ) {
                        TmdbMatchState(
                            state = entryState,
                            onOpenSettings = {
                                showTmdbSettings = true
                            },
                            onRetryMatch = onRetryMatch,
                            onSearchSame = {
                                if (searchName.isNotBlank()) {
                                    onSearchTitle(searchName)
                                }
                            },
                        )
                    }
                }

                item(key = "overview", contentType = "tmdb-overview") {
                    if (overview.isBlank()) {
                        DetailEmptySection(
                            "简介",
                            TitleDetailRules.tmdbEmptyHint(
                                entryState,
                                "简介",
                            ),
                            "book",
                        )
                    } else {
                        DetailSectionTitle("简介", "book")
                        TmdbExpandableText(
                            text = overview,
                            collapsedLines = 4,
                        )
                    }
                }

                item(key = "seasons", contentType = "tmdb-seasons") {
                    if (seasonPanel != null) {
                        TmdbSeasonsSection(
                            panel = seasonPanel,
                            backdrop = detail.backdrop,
                            titleKey = "${vod.vodId}:${detail.tmdbId}",
                        )
                    } else {
                        val hint = when {
                            !tmdbConfigured -> {
                                TitleDetailRules.tmdbEmptyHint(
                                    TitleDetailRules.TmdbEntryState.NOT_CONFIGURED,
                                    "季集",
                                )
                            }
                            entryState ==
                                TitleDetailRules.TmdbEntryState.MATCHED &&
                                detail.tmdbMediaType.equals(
                                    "movie",
                                    ignoreCase = true,
                                ) -> {
                                "这是一部电影，播放线路请在详情页查看。"
                            }
                            entryState ==
                                TitleDetailRules.TmdbEntryState.MATCHED -> {
                                "TMDB 暂未提供季集信息，选集请回详情页使用站源线路。"
                            }
                            else -> {
                                TitleDetailRules.tmdbEmptyHint(
                                    entryState,
                                    "季集",
                                )
                            }
                        }

                        DetailEmptySection("季集", hint, "list")
                    }
                }

                item(key = "cast", contentType = "tmdb-people") {
                    TmdbPeopleSection(
                        people = cast,
                        title = "演职人员",
                        emptyHint = TitleDetailRules.tmdbEmptyHint(
                            entryState,
                            "演职人员",
                        ),
                        onPerson = { person = it },
                    )
                }

                item(key = "crew", contentType = "tmdb-people") {
                    TmdbPeopleSection(
                        people = crew,
                        title = "主创团队",
                        emptyHint = TitleDetailRules.tmdbEmptyHint(
                            entryState,
                            "主创团队",
                        ),
                        onPerson = { person = it },
                    )
                }

                item(key = "stills", contentType = "tmdb-stills") {
                    DetailStillsSection(
                        stills,
                        showEmpty = true,
                        emptyHint = TitleDetailRules.tmdbEmptyHint(
                            entryState,
                            "剧照",
                        ),
                    )
                }

                item(key = "trailers", contentType = "tmdb-trailers") {
                    DetailTrailersSection(
                        detail.trailers,
                        showEmpty = true,
                        emptyHint = TitleDetailRules.tmdbEmptyHint(
                            entryState,
                            "预告片",
                        ),
                    )
                }

                item(key = "comments", contentType = "tmdb-comments") {
                    // 评论区（豆瓣短评/长评）：TMDB 页此前整区缺失。
                    DetailCommentsSection(
                        detail,
                        showEmpty = true,
                        emptyHint = "暂无短评/长评。匹配到豆瓣条目后，这里会显示热门短评与长评。",
                    )
                }

                item(key = "related", contentType = "tmdb-related") {
                    DetailRelatedSection(
                        relatedDetail,
                        onSearchTitle = { raw ->
                            val query = raw.trim()
                            if (query.isNotEmpty()) {
                                onSearchTitle(query)
                            }
                        },
                        showEmpty = true,
                        emptyHint = TitleDetailRules.tmdbEmptyHint(
                            entryState,
                            "相关推荐",
                        ),
                    )
                }
            }

            if (showTmdbSettings) {
                ModalBottomSheet(
                    onDismissRequest = {
                        showTmdbSettings = false
                    },
                    sheetState = rememberModalBottomSheetState(
                        skipPartiallyExpanded = true,
                    ),
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 24.dp),
                    ) {
                        TmdbSettingsSection(
                            onSaved = {
                                showTmdbSettings = false
                                configRevision++
                                onTmdbConfigSaved()
                            },
                        )
                    }
                }
            }

            // 统一人物入口（与详情页/播放页同一 PersonDetailOverlay）：
            // 有 TMDB id 显示介绍+相关作品+相册；无 id（豆瓣/站点演员）
            // 也能进，诚实说明并给站源搜作品入口，不再点了没反应。
            // 旧版内嵌 TmdbPersonOverlay 与之重复且没有相关作品区，已删除。
            person?.let { member ->
                key(member.personId, member.name, member.role) {
                    PersonDetailOverlay(
                        member = member,
                        currentTitle = title,
                        onSearchTitle = onSearchTitle,
                        onBack = { person = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun TmdbMatchState(
    state: TitleDetailRules.TmdbEntryState,
    onOpenSettings: () -> Unit,
    onRetryMatch: () -> Unit = {},
    onSearchSame: () -> Unit = {},
) {
    val loading = state == TitleDetailRules.TmdbEntryState.LOADING

    Column(
        Modifier.fillMaxWidth()
            .padding(
                start = dev.yingzhou.app.ui.YzSpace.page,
                end = dev.yingzhou.app.ui.YzSpace.page, top = 16.dp)
            .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card))
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            }

            Text(
                when (state) {
                    TitleDetailRules.TmdbEntryState.NOT_CONFIGURED ->
                        "TMDB 尚未配置"
                    TitleDetailRules.TmdbEntryState.LOADING ->
                        "正在匹配 TMDB 资料…"
                    else -> "TMDB 未匹配到这部作品"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Text(
            when (state) {
                TitleDetailRules.TmdbEntryState.LOADING ->
                    "正在按片名与年份匹配，现有资料可先浏览。"

                TitleDetailRules.TmdbEntryState.NOT_CONFIGURED ->
                    "在「设置 · TMDB」填入 API Read Access Token 并打开集成后，可以补齐季集、剧照和人物详情。"

                else ->
                    "暂未找到可信的 TMDB 条目。下方保留已有资料，也可以点「搜同名」换一条站源条目。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state == TitleDetailRules.TmdbEntryState.NOT_CONFIGURED) {
            Button(
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    appGlyph("settings"),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("打开 TMDB 设置", fontWeight = FontWeight.SemiBold)
            }

            Text(
                "保存后会重新匹配本片资料，无需退出重进。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 未匹配（含补齐失败降级）给明确下一步，不只留一句说明：
        // 重新匹配走详情页既有补齐链路，搜同名换一条站源条目再试。
        if (state == TitleDetailRules.TmdbEntryState.NOT_MATCHED) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRetryMatch,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.control),
                ) {
                    Icon(
                        appGlyph("refresh"),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("重新匹配", fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    onClick = onSearchSame,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Icon(
                        appGlyph("search"),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("搜同名")
                }
            }
        }
    }
}

@Composable
private fun TmdbHero(
    vod: Vod,
    detail: EnrichedTitleDetail,
    onBack: () -> Unit,
) {
    val surface = MaterialTheme.colorScheme.surface

    val title = remember(
        detail.tmdbTitle,
        detail.tmdbOriginalTitle,
        vod.vodName,
    ) {
        detail.tmdbTitle.trim()
            .ifBlank { vod.vodName.trim() }
            .ifBlank { detail.tmdbOriginalTitle.trim() }
            .ifBlank { "影片详情" }
    }

    val original = detail.tmdbOriginalTitle.trim()
    val tagline = detail.tmdbTagline.trim()

    val backgrounds = remember(
        detail.backdrop,
        vod.vodBackdrop,
        detail.poster,
        vod.vodPic,
    ) {
        TitleDetailRules.imageCandidates(
            detail.backdrop,
            vod.vodBackdrop,
            detail.poster,
            vod.vodPic,
        )
    }

    val posters = remember(
        detail.poster,
        vod.vodPic,
        detail.backdrop,
        vod.vodBackdrop,
    ) {
        TitleDetailRules.imageCandidates(
            detail.poster,
            vod.vodPic,
            detail.backdrop,
            vod.vodBackdrop,
        )
    }

    val hasBackdrop = detail.backdrop.isNotBlank() ||
        vod.vodBackdrop.isNotBlank()

    // 双评分全展示：豆瓣与 TMDB 各自成徽章标注来源（旧版只取一个，
    // 豆瓣分在 TMDB 页被吞，用户无从对照两边口径）。
    val ratingBadges = remember(detail.ratings) {
        detailRatingBadges(detail.ratings)
    }

    val meta = remember(
        detail.year,
        detail.duration,
        detail.area,
        vod.vodLang,
    ) {
        listOf(
            detailYearLabel(detail.year),
            detailDurationLabel(detail.duration),
            cleanDetailMeta(detail.area),
            cleanDetailMeta(vod.vodLang),
        ).filter { it.isNotBlank() }
            .distinct()
            .joinToString(" · ")
    }

    val genres = remember(detail.genres) {
        detail.genres.map { cleanDetailMeta(it) }
            .filter { it.isNotBlank() }
            .distinct()
    }

    var showPoster by remember(vod.vodId, posters) {
        mutableStateOf(false)
    }

    if (showPoster && posters.isNotEmpty()) {
        PosterViewerDialog(
            vod.copy(vodPic = posters.first()),
        ) {
            showPoster = false
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier.fillMaxWidth()
                    .height(304.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.surfaceVariant,
                                surface,
                            ),
                        ),
                    ),
            ) {
                if (backgrounds.isNotEmpty()) {
                    DetailFallbackImage(
                        urls = backgrounds,
                        contentDescription = null,
                        modifier = if (hasBackdrop) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier.fillMaxSize().blur(24.dp)
                        },
                    )
                }

                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = .48f),
                            .25f to Color.Black.copy(alpha = .12f),
                            .50f to Color.Transparent,
                            .78f to surface.copy(alpha = .5f),
                            1f to surface,
                        ),
                    ),
                )

                Row(
                    Modifier.fillMaxWidth()
                        .statusBarsPadding()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp)
                            .clip(tmdbBowChip)
                            .background(Color.Black.copy(alpha = .45f)),
                    ) {
                        Icon(
                            appGlyph("arrow"),
                            contentDescription = "返回详情",
                            tint = Color.White,
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Text(
                        "TMDB · 资料舱",
                        Modifier.clip(tmdbBowChip)
                            .background(Color.Black.copy(alpha = .55f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        color = Color.White,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                        letterSpacing = 1.4.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 216.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val posterShape = tmdbBowPoster

                Box(
                    Modifier.width(124.dp)
                        .aspectRatio(2f / 3f).rotate(-1.6f)
                        .shadow(14.dp, posterShape)
                        .clip(posterShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .then(
                            if (posters.isNotEmpty()) {
                                Modifier.clickable(
                                    role = Role.Button,
                                    onClickLabel = "查看海报",
                                    onClick = { showPoster = true },
                                )
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        title.take(2),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (posters.isNotEmpty()) {
                        DetailFallbackImage(
                            posters,
                            "$title 海报",
                            Modifier.fillMaxSize(),
                        )
                    }
                }

                Column(
                    Modifier.weight(1f).padding(top = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "YZ · TMDB", fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp, letterSpacing = 2.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        title,
                        fontSize = 26.sp, lineHeight = 32.sp,
                        letterSpacing = (-.4).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (original.isNotBlank() &&
                        !original.equals(title, ignoreCase = true)
                    ) {
                        Text(
                            original,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (ratingBadges.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(
                        ratingBadges,
                        key = { it.source.lowercase(Locale.ROOT) },
                        contentType = { "rating-badge" },
                    ) { badge ->
                        TmdbRatingBadge(badge)
                    }
                }
            } else {
                Text(
                    "暂无评分",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (tagline.isNotBlank() &&
                !tagline.equals(title, ignoreCase = true) &&
                !tagline.equals(original, ignoreCase = true)
            ) {
                Text(
                    tagline,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (genres.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = 16.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    genres,
                    key = { it },
                    contentType = { "genre" },
                ) { genre ->
                    Text(
                        genre,
                        Modifier.widthIn(max = 180.dp)
                            .clip(tmdbBowChip)
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant
                                    .copy(alpha = .65f),
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TmdbRatingBadge(rating: RatingInfo) {
    val source = rating.source.trim().ifBlank { "评分" }

    val accent = ratingAccent(rating.source)
    Row(
        Modifier.clip(tmdbBowCard)
            .background(accent.copy(alpha = .14f))
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            detailRatingText(rating.score),
            fontFamily = FontFamily.Monospace, fontSize = 30.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StarRow(rating.score / 2.0)

            val count = detailRatingCountLabel(rating.count)

            Text(
                if (count.isNotBlank()) "$source · $count" else "${source}评分",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TmdbIconAction(
    glyph: String,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    tall: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier.heightIn(min = if (tall) 64.dp else 56.dp)
            .clip(tmdbBowChip)
            .background(
                if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f))
            .semantics(mergeDescendants = true) {
                this.selected = active
            }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.size(if (tall) 36.dp else 32.dp)
                .clip(tmdbBowChip)
                .background(
                    if (active) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                            .copy(alpha = .6f)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                appGlyph(glyph),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                        .copy(alpha = .45f)
                    active -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 以折叠状态的实际排版结果决定是否展示展开入口。
 * 展开后保持收起按钮，避免全文排版消除溢出标记。
 */
@Composable
private fun TmdbExpandableText(
    text: String,
    collapsedLines: Int,
) {
    if (text.isBlank()) return

    var expanded by rememberSaveable(text, collapsedLines) {
        mutableStateOf(false)
    }
    var overflowed by remember(text, collapsedLines) {
        mutableStateOf(false)
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium.copy(
                lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.2f,
            ),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .88f),
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded && overflowed != result.hasVisualOverflow) {
                    overflowed = result.hasVisualOverflow
                }
            },
        )

        if (expanded || overflowed) {
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) {
                Text(if (expanded) "收起" else "展开全部")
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

private fun cleanSeasons(
    raw: List<TmdbSeasonInfo>,
): List<TmdbSeasonInfo> {
    return raw.filter { it.seasonNumber >= 0 }
        .groupBy { it.seasonNumber }
        .map { (_, entries) ->
            val first = entries.first()

            first.copy(
                name = entries.firstOrNull {
                    it.name.isNotBlank() &&
                        !it.name.trim().startsWith(
                            "Season",
                            ignoreCase = true,
                        )
                }?.name?.trim()
                    ?: first.name.trim(),
                episodeCount = entries.maxOf {
                    it.episodeCount.coerceAtLeast(0)
                },
                poster = entries.firstOrNull {
                    it.poster.isNotBlank()
                }?.poster?.trim().orEmpty(),
                overview = entries.firstOrNull {
                    it.overview.isNotBlank()
                }?.overview?.trim().orEmpty(),
                airDate = entries.firstOrNull {
                    it.airDate.isNotBlank()
                }?.airDate?.trim().orEmpty(),
            )
        }
        .sortedWith(
            compareBy<TmdbSeasonInfo> {
                if (it.seasonNumber == 0) 1 else 0
            }.thenBy { it.seasonNumber },
        )
}

private fun seasonDisplayName(season: TmdbSeasonInfo): String {
    val name = season.name.trim()

    if (season.seasonNumber == 0 &&
        (name.isBlank() ||
            name.equals("Specials", ignoreCase = true) ||
            name.equals("Season 0", ignoreCase = true))
    ) {
        return "特别篇"
    }

    return TitleDetailRules.seasonLabel(season)
}

private fun cleanEpisodes(
    raw: List<TmdbEpisodeInfo>,
): List<TmdbEpisodeInfo> {
    return raw.filter { it.episodeNumber >= 0 }
        .groupBy { it.episodeNumber }
        .map { (_, entries) ->
            val first = entries.first()
            first.copy(
                name = entries.firstOrNull {
                    it.name.isNotBlank()
                }?.name?.trim().orEmpty(),
                still = entries.firstOrNull {
                    it.still.isNotBlank()
                }?.still?.trim().orEmpty(),
                overview = entries.firstOrNull {
                    it.overview.isNotBlank()
                }?.overview?.trim().orEmpty(),
                airDate = entries.firstOrNull {
                    it.airDate.isNotBlank()
                }?.airDate?.trim().orEmpty(),
                runtime = entries.firstOrNull {
                    it.runtime > 0
                }?.runtime ?: 0,
                voteAverage = entries.firstOrNull {
                    isValidDetailRating(it.voteAverage)
                }?.voteAverage ?: 0.0,
            )
        }
        .sortedBy { it.episodeNumber }
}

private data class SeasonPanel(
    val seasons: List<TmdbSeasonInfo>,
    val season: TmdbSeasonInfo,
    val episodes: List<TmdbEpisodeInfo>?,
    val failed: Boolean,
    val onVisible: () -> Unit,
    val onSelect: (Int) -> Unit,
    val onRetry: () -> Unit,
)

/**
 * 此状态由 TMDB 页面持有，首次显示季集分区后再拉取季集资料。
 * 缓存只在当前页面有效，最多保留三个成功且非空的季。
 */
@Composable
private fun rememberSeasonPanel(
    repository: TitleDetailRepository,
    detail: EnrichedTitleDetail,
    seasons: List<TmdbSeasonInfo>,
    siteTitle: String,
): SeasonPanel {
    val preferred = remember(seasons, siteTitle) {
        val requested = TitleDetailRules.seasonOf(siteTitle)
        seasons.firstOrNull { it.seasonNumber == requested }
            ?: seasons.firstOrNull { it.seasonNumber > 0 }
            ?: seasons.first()
    }

    var selected by rememberSaveable(
        detail.tmdbId,
        detail.tmdbMediaType,
    ) {
        mutableIntStateOf(preferred.seasonNumber)
    }

    val season = seasons.firstOrNull {
        it.seasonNumber == selected
    } ?: preferred

    val number = season.seasonNumber

    var activated by remember(repository, detail.tmdbId) {
        mutableStateOf(false)
    }

    val cache = remember(
        repository,
        detail.tmdbId,
        detail.tmdbMediaType,
    ) {
        linkedMapOf<Int, List<TmdbEpisodeInfo>>()
    }

    var retry by remember(repository, detail.tmdbId, number) {
        mutableIntStateOf(0)
    }

    var episodes by remember(
        repository,
        detail.tmdbId,
        number,
        retry,
    ) {
        mutableStateOf<List<TmdbEpisodeInfo>?>(cache[number])
    }

    var failed by remember(
        repository,
        detail.tmdbId,
        number,
        retry,
    ) {
        mutableStateOf(false)
    }

    LaunchedEffect(
        repository,
        detail.tmdbId,
        detail.tmdbMediaType,
        activated,
        number,
        retry,
    ) {
        if (!activated) return@LaunchedEffect

        val cached = cache[number]
        if (cached != null) {
            cache.remove(number)
            cache[number] = cached
            episodes = cached
            failed = false
            return@LaunchedEffect
        }

        episodes = null
        failed = false

        try {
            val loaded = repository.tmdbSeasonEpisodes(
                detail.tmdbMediaType,
                detail.tmdbId,
                number,
            )

            if (!isActive) return@LaunchedEffect

            if (loaded == null) {
                failed = true
            } else {
                val normalized = cleanEpisodes(loaded)

                if (!isActive) return@LaunchedEffect

                if (normalized.isNotEmpty()) {
                    cache[number] = normalized
                    while (cache.size > 3) {
                        val oldest = cache.keys.firstOrNull() ?: break
                        cache.remove(oldest)
                    }
                }

                episodes = normalized
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isActive) failed = true
        }
    }

    return SeasonPanel(
        seasons = seasons,
        season = season,
        episodes = episodes,
        failed = failed,
        onVisible = {
            activated = true
        },
        onSelect = { next ->
            if (next != number &&
                seasons.any { it.seasonNumber == next }
            ) {
                selected = next
            }
        },
        onRetry = {
            if (failed || episodes?.isEmpty() == true) {
                cache.remove(number)
                retry++
            }
        },
    )
}

@Composable
private fun TmdbSeasonsSection(
    panel: SeasonPanel,
    backdrop: String,
    titleKey: String,
) {
    val seasons = panel.seasons
    val season = panel.season
    val number = season.seasonNumber
    val episodes = panel.episodes

    // 按条目记状态：换片不继承上一部的正倒序/打开中的集详情弹窗（串台）。
    var descending by rememberSaveable(titleKey) {
        mutableStateOf(false)
    }

    var viewingEpisode by remember(titleKey, number) {
        mutableStateOf<TmdbEpisodeInfo?>(null)
    }

    // 这里只激活 TMDB 季集元数据请求。
    LaunchedEffect(Unit) {
        panel.onVisible()
    }

    val heading = seasonDisplayName(season)
    val year = detailYearLabel(season.airDate)
    val seasonHeading = if (year.isNotBlank()) {
        "$heading · $year"
    } else {
        heading
    }

    DetailSectionTitle(seasonHeading, "list")

    if (seasons.size > 1) {
        val target = seasons.indexOfFirst {
            it.seasonNumber == number
        }.coerceAtLeast(0)

        val rowState = rememberLazyListState(
            initialFirstVisibleItemIndex = target,
        )

        LaunchedEffect(number, seasons) {
            val layout = rowState.layoutInfo
            val item = layout.visibleItemsInfo.firstOrNull {
                it.index == target
            }
            if (item == null ||
                item.offset < layout.viewportStartOffset ||
                item.offset + item.size > layout.viewportEndOffset
            ) {
                rowState.scrollToItem(target)
            }
        }

        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = seasons,
                key = { it.seasonNumber },
                contentType = { "season-chip" },
            ) { item ->
                val active = item.seasonNumber == number
                val name = seasonDisplayName(item)
                val count = if (item.episodeCount > 0) {
                    " · ${item.episodeCount} 集"
                } else {
                    ""
                }

                Box(
                    Modifier.heightIn(min = 48.dp)
                        .widthIn(max = 240.dp)
                        .clip(tmdbBowPoster)
                        .background(
                            if (active) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                                    .copy(alpha = .6f)
                            },
                        )
                        .semantics { this.selected = active }
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "查看$name",
                            onClick = {
                                panel.onSelect(item.seasonNumber)
                            },
                        )
                        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "$name$count",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Medium
                        },
                        color = if (active) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    val overview = remember(season.overview) {
        plainOverview(season.overview)
    }

    if (overview.isNotBlank()) {
        Spacer(Modifier.height(12.dp))
        key(number) {
            TmdbExpandableText(
                text = overview,
                collapsedLines = 3,
            )
        }
    }

    when {
        panel.failed -> {
            TmdbSectionRetry(
                message = "本季剧集加载失败",
                action = "重试",
                onRetry = panel.onRetry,
            )
        }

        episodes == null -> {
            TmdbEpisodeSkeleton()
        }

        episodes.isEmpty() -> {
            TmdbSectionRetry(
                message = "本季暂无剧集信息",
                action = "重新加载",
                onRetry = panel.onRetry,
            )
        }

        else -> {
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val countText = if (
                    season.episodeCount > episodes.size
                ) {
                    "已收录 ${episodes.size} 集 · 共 ${season.episodeCount} 集"
                } else {
                    "共 ${episodes.size} 集"
                }

                Text(
                    countText,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (episodes.size > 1) {
                    TextButton(
                        onClick = { descending = !descending },
                        modifier = Modifier.heightIn(min = 48.dp),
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
                                .rotate(if (descending) 180f else 0f),
                        )
                    }
                }
            }

            val ordered = remember(episodes, descending) {
                if (descending) episodes.reversed() else episodes
            }

            key(number, descending) {
                LazyRow(
                    contentPadding = PaddingValues(
                        horizontal = dev.yingzhou.app.ui.YzSpace.page,
                        vertical = 4.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        items = ordered,
                        key = { it.episodeNumber },
                        contentType = { "episode-card" },
                    ) { episode ->
                        TmdbEpisodeCard(
                            episode = episode,
                            season = season,
                            backdrop = backdrop,
                            onClick = {
                                viewingEpisode = episode
                            },
                        )
                    }
                }
            }
        }
    }

    viewingEpisode?.let { episode ->
        TmdbEpisodeDialog(
            episode = episode,
            season = season,
            backdrop = backdrop,
            onDismiss = { viewingEpisode = null },
        )
    }
}

@Composable
private fun TmdbSectionRetry(
    message: String,
    action: String,
    onRetry: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp)
            .clip(tmdbBowPoster)
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .4f),
            )
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            message,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(action)
        }
    }
}

@Composable
private fun TmdbEpisodeSkeleton() {
    val placeholder = MaterialTheme.colorScheme.surfaceVariant

    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(
                Modifier.size(16.dp),
                strokeWidth = 2.dp,
            )
            Text(
                "正在加载本季剧集…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false,
        ) {
            items(
                count = 3,
                key = { "episode-skeleton-$it" },
                contentType = { "episode-skeleton" },
            ) {
                Column(
                    Modifier.width(176.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(tmdbBowPoster)
                            .background(placeholder),
                    )

                    Box(
                        Modifier.fillMaxWidth(.8f)
                            .height(16.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(placeholder),
                    )

                    Box(
                        Modifier.fillMaxWidth(.6f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(placeholder.copy(alpha = .7f)),
                    )
                }
            }
        }
    }
}

private fun episodeDisplayName(episode: TmdbEpisodeInfo): String {
    val raw = episode.name.trim()
    return if (
        raw.isBlank() ||
        raw.equals("Episode ${episode.episodeNumber}", ignoreCase = true)
    ) {
        "第 ${episode.episodeNumber} 集"
    } else {
        raw
    }
}

@Composable
private fun TmdbEpisodeCard(
    episode: TmdbEpisodeInfo,
    season: TmdbSeasonInfo,
    backdrop: String,
    onClick: () -> Unit,
) {
    val title = episodeDisplayName(episode)
    val overview = remember(episode.overview) {
        plainOverview(episode.overview)
    }
    val airDate = cleanDetailMeta(episode.airDate)
        .takeUnless { it == "0000-00-00" }
        .orEmpty()

    Column(
        Modifier.width(176.dp)
            .clip(tmdbBowPoster)
            .clickable(
                role = Role.Button,
                onClickLabel = "查看剧集详情",
                onClick = onClick,
            )
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TmdbEpisodeArtwork(
            episode = episode,
            season = season,
            backdrop = backdrop,
        )

        Text(
            title,
            modifier = Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (airDate.isNotBlank()) {
            Text(
                airDate,
                modifier = Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 紧凑选集卡：简介只露 2 行，全文点开集详情看，不占屏。
        Text(
            overview.ifBlank { "暂无本集简介" },
            modifier = Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TmdbEpisodeArtwork(
    episode: TmdbEpisodeInfo,
    season: TmdbSeasonInfo,
    backdrop: String,
) {
    val number = TitleDetailRules.episodeLabel(episode.episodeNumber)

    val candidates = remember(episode.still, season.poster, backdrop) {
        TitleDetailRules.imageCandidates(
            episode.still,
            backdrop,
            season.poster,
        )
    }

    Box(
        Modifier.fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(tmdbBowPoster)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            appGlyph("image"),
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = .45f),
        )

        if (candidates.isNotEmpty()) {
            DetailFallbackImage(
                candidates,
                null,
                Modifier.fillMaxSize(),
            )
        }

        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = .25f),
                    .4f to Color.Transparent,
                    1f to Color.Black.copy(alpha = .5f),
                ),
            ),
        )

        TmdbArtworkBadge(
            text = number,
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
        )

        if (episode.runtime > 0) {
            TmdbArtworkBadge(
                text = detailMinutesLabel(episode.runtime),
                modifier = Modifier.align(Alignment.BottomStart)
                    .padding(8.dp),
            )
        }

        if (isValidDetailRating(episode.voteAverage)) {
            TmdbArtworkBadge(
                text = "${detailRatingText(episode.voteAverage)} 分",
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(8.dp),
            )
        }
    }
}

@Composable
private fun TmdbArtworkBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier.clip(tmdbBowChip)
            .background(Color.Black.copy(alpha = .64f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun TmdbEpisodeDialog(
    episode: TmdbEpisodeInfo,
    season: TmdbSeasonInfo,
    backdrop: String,
    onDismiss: () -> Unit,
) {
    val overview = remember(episode.overview) {
        plainOverview(episode.overview)
    }
    val airDate = cleanDetailMeta(episode.airDate)
        .takeUnless { it == "0000-00-00" }
        .orEmpty()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${seasonDisplayName(season)} · " +
                            TitleDetailRules.episodeLabel(
                                episode.episodeNumber,
                            ),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            appGlyph("close"),
                            contentDescription = "关闭剧集详情",
                        )
                    }
                }

                TmdbEpisodeArtwork(episode, season, backdrop)

                Text(
                    episodeDisplayName(episode),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                if (airDate.isNotBlank()) {
                    Text(
                        "播出日期 · $airDate",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    overview.ifBlank { "暂无本集简介。" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(
                        alpha = .88f,
                    ),
                )

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("关闭")
                }
            }
        }
    }
}

/**
 * 相同 TMDB 人物 ID 合并角色。
 * 无 ID 的站点人物仅按姓名和角色去重，避免合并同名不同角色。
 */
private fun personIdentity(person: CastMember): String {
    return if (person.personId > 0) {
        "id:${person.personId}"
    } else {
        "name:${person.name.trim()}\u0000${person.role.trim()}"
    }
}

private fun cleanPeople(raw: List<CastMember>): List<CastMember> =
    cleanDetailCast(raw)

@Composable
private fun TmdbPeopleSection(
    people: List<CastMember>,
    title: String,
    emptyHint: String,
    onPerson: (CastMember) -> Unit,
) {
    if (people.isEmpty()) {
        DetailEmptySection(title, emptyHint, "user")
        return
    }

    DetailSectionTitle(title, "user")

    LazyRow(
        contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(
            items = people,
            key = { personIdentity(it) },
            contentType = { "tmdb-person" },
        ) { member ->
            Column(
                Modifier.width(88.dp)
                    .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.small))
                    .semantics(mergeDescendants = true) {}
                    // 全员可点：无 personId 也进人物页（诚实说明+搜作品），
                    // 旧版无 id 直接不可点，用户点了没反应。
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "查看${member.name}的介绍与作品",
                        onClick = { onPerson(member) },
                    )
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(72.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        member.name.take(1),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (member.photo.isNotBlank()) {
                        DetailFallbackImage(
                            listOf(member.photo),
                            null,
                            Modifier.fillMaxSize(),
                        )
                    }
                }

                Text(
                    member.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (member.role.isNotBlank()) {
                    Text(
                        member.role,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun cleanStills(raw: List<StillImage>): List<StillImage> {
    return raw.mapNotNull { still ->
        val thumb = still.thumb.trim()
        val full = still.full.trim()

        if (thumb.isBlank() && full.isBlank()) {
            null
        } else {
            still.copy(
                thumb = thumb.ifBlank { full },
                full = full.ifBlank { thumb },
                caption = still.caption.trim(),
            )
        }
    }.distinctBy { it.full }
}

private fun relatedIdentity(title: DiscoverTitle): String {
    val media = title.mediaType.trim().lowercase(Locale.ROOT)

    return when {
        title.tmdbId > 0 -> "tmdb:$media:${title.tmdbId}"
        title.key.isNotBlank() -> "key:${title.key.trim()}"
        title.providerId.isNotBlank() -> {
            "provider:${title.provider}:$media:${title.providerId}"
        }
        else -> {
            "title:$media:${title.title.trim()}:${title.year.trim()}"
        }
    }
}

private fun cleanRelated(detail: EnrichedTitleDetail): List<DiscoverTitle> {
    return detail.related.mapNotNull { item ->
        val title = item.title.trim().ifBlank {
            item.originalTitle.trim()
        }

        if (title.isBlank() || title.equals("null", ignoreCase = true)) {
            return@mapNotNull null
        }

        val currentTitle = detail.tmdbId > 0 &&
            item.tmdbId == detail.tmdbId &&
            item.mediaType.isNotBlank() &&
            item.mediaType.equals(
                detail.tmdbMediaType,
                ignoreCase = true,
            )

        if (currentTitle) return@mapNotNull null

        val score = TitleDetailRules.parseScore(item.rating)
        item.copy(
            title = title,
            year = detailYearLabel(item.year),
            poster = item.poster.trim().ifBlank {
                item.backdrop.trim()
            },
            rating = score?.let { detailRatingText(it) }.orEmpty(),
        )
    }.distinctBy { relatedIdentity(it) }
}
