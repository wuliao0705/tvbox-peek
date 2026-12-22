package dev.yingzhou.app.ui.detail
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.shadow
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
import dev.yingzhou.app.recommendation.TitleDetailRepository
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.recommendation.TmdbMatchOverride
import dev.yingzhou.app.recommendation.TmdbMatchStore
import dev.yingzhou.app.ui.ErrorBlock
import dev.yingzhou.app.ui.InlineEmptyState
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.yzPressable
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.player.EpisodeLayoutRules
import dev.yingzhou.app.ui.player.InlinePlaybackStatus
import dev.yingzhou.app.ui.player.PlayerScreen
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

    // 06：TMDB 重复页已删，单页沉浸详情；未匹配弹层每条目只弹一次。
    var matchPrompted by rememberSaveable(vodId, searchTarget?.key) {
        mutableStateOf(false)
    }
    var showManualMatch by remember(vodId, searchTarget?.key) {
        mutableStateOf(false)
    }
    // 35：详情收进弹层，标题/元信息整块点开；页面下方不再铺详情区块。
    var showDetailInfo by remember(vodId, searchTarget?.key) {
        mutableStateOf(false)
    }
    // 36：播放源面板（单纯选源）与全部选集页开关。
    var showSourceSheet by remember(vodId, searchTarget?.key) { mutableStateOf(false) }
    var showAllEpisodes by remember(vodId, searchTarget?.key) { mutableStateOf(false) }
    var inlinePlay by remember(vodId, searchTarget?.key) {
        mutableStateOf<Pair<Int, Int>?>(null)
    }
    // 优化04：内联正在播放的线路/集（PlayerScreen 回传 + 点选乐观更新）。
    // 与 inlinePlay 分开：inlinePlay 是起播入参，改它会重触发 open；
    // 本状态只驱动选集高亮/定位行/播放键文案。
    var inlineCurrent by remember(vodId, searchTarget?.key) {
        mutableStateOf<Pair<Int, Int>?>(null)
    }
    // 22轮1/3：内联真实状态（载入中/播放中/已暂停/失败），PlayerScreen
    // 回传；失败后点播放键重试同一坐标靠 nonce 重建 PlayerScreen 重取址。
    var inlineStatus by remember(vodId, searchTarget?.key) {
        mutableStateOf(InlinePlaybackStatus.LOADING)
    }
    var inlineRetryNonce by remember(vodId, searchTarget?.key) {
        mutableIntStateOf(0)
    }
    // 用户主动退出内联后不再自动起播（退出后刷新续播会改 playIndex，
    // 不守卫的话自动起播 effect 会把播放器立刻重开）。
    var inlineDismissed by remember(vodId, searchTarget?.key) {
        mutableStateOf(false)
    }
    var inlineFullscreen by remember(vodId, searchTarget?.key) {
        mutableStateOf(false)
    }
    val sourceId by vm.sourceId.collectAsState()
    val vmMessage by vm.message.collectAsState()
    LaunchedEffect(vmMessage) {
        if (vmMessage.isNotBlank()) {
            android.widget.Toast.makeText(
                context, vmMessage, android.widget.Toast.LENGTH_SHORT).show()
            vm.clearMessage()
        }
    }
    // 人物层状态按条目记：换片不串台。旧版详情页演员表根本没接点击，
    // 点演员毫无反应——现在全员可点进统一人物页（介绍/相关作品）。
    var person by remember(vodId, searchTarget?.key) {
        mutableStateOf<dev.yingzhou.app.recommendation.CastMember?>(null)
    }
    var lastSearchNanos by remember(vodId, searchTarget?.key) {
        mutableStateOf(0L)
    }
    val discoverPrefs = remember(context) {
        DiscoverPreferences(context.applicationContext)
    }
    val discoverConfig = remember(context) { discoverPrefs.read() }
    val tmdbConfigured = discoverConfig.tmdbActive
    // 优化03：TMDB 详情形式（夜航版默认现版 / 沉浸版），设置页与详情页
    // 快捷切换共用同一持久化；切换只换呈现，不动起播/选集状态。
    var detailStyle by remember {
        mutableStateOf(discoverConfig.detailStyle)
    }
    val cycleDetailStyle: () -> Unit = {
        val next = detailStyle.next()
        detailStyle = next
        discoverPrefs.writeDetailStyle(next)
        android.widget.Toast.makeText(
            context, "详情形式 · ${next.label}", android.widget.Toast.LENGTH_SHORT,
        ).show()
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

                // 36：点视频即进播放界面——站源直达进页自动在顶部播放区起播；
                // 优化09：找源结果先选线路/集，点播放同样内联展开，下方延续
                // 本页同一套详情（夜航/沉浸），不再跳独立播放页换一套呈现。
                LaunchedEffect(vodId, searchTarget?.key, playIndex, selected) {
                    if (inlinePlay == null && !inlineDismissed &&
                        DetailPlaybackRouteRules.autoInlineOnEnter(
                            discoverConfig.detailInlinePlay,
                            crossSource = searchTarget != null) &&
                        playIndex != null) {
                        inlinePlay = selected to playIndex
                        inlineCurrent = selected to playIndex
                        inlineStatus = InlinePlaybackStatus.LOADING
                    }
                }
                val startPlay: (Int, Int) -> Unit = { group, episode ->
                    if (DetailPlaybackRouteRules.route(
                            discoverConfig.detailInlinePlay,
                            crossSource = searchTarget != null,
                        ) == DetailPlaybackRouteRules.Route.INLINE) {
                        // 跨源快照起播前交接：vod 换成本页已取到的详情，
                        // 线路/集索引与本页选集严格一致，不重取详情防错位；
                        // origin 不变，播放器仍认原站源，不播错站。
                        searchTarget?.let {
                            dev.yingzhou.app.ui.player.SearchPlaybackTarget
                                .offer(it.copy(vod = vod))
                        }
                        inlineDismissed = false
                        // 失败后重试同一坐标：入参不变不会重触发 open，
                        // 靠 nonce 重建 PlayerScreen 真重取址，不做死键。
                        if (inlinePlay == group to episode &&
                            inlineStatus == InlinePlaybackStatus.FAILED) {
                            inlineRetryNonce++
                        }
                        inlinePlay = group to episode
                        // 优化04：点选集即乐观同步高亮，不等取链完成回传；
                        // 22轮：乐观只标载入中，accept 后回传才标播放中。
                        inlineCurrent = group to episode
                        inlineStatus = InlinePlaybackStatus.LOADING
                    }
                    else onPlay(vodId, group, episode)
                }
                // 优化04：高亮/标记/定位行统一判定——播放中认正在播放集，
                // 未播放认续播决策（见 DetailPlaybackSyncRules）。
                val syncDisplay = DetailPlaybackSyncRules.resolve(
                    playingGroup = inlineCurrent?.first,
                    playingEpisode = inlineCurrent?.second,
                    selectedGroup = selected,
                    fallbackEpisode = playIndex ?: selectedEpisode,
                    episodeCount = episodes.size,
                    continuing = continuing,
                    advancing = advancing,
                    status = inlineStatus,
                )
                val playingEpisodeName = inlineCurrent?.let { (group, episode) ->
                    groups.getOrNull(group)?.episodes?.getOrNull(episode)
                        ?.name?.trim()?.ifBlank { "第 ${episode + 1} 集" }
                        ?: "第 ${episode + 1} 集"
                }.orEmpty()
                val playSelected: () -> Unit = {
                    if (playIndex != null) startPlay(selected, playIndex)
                }

                val share: () -> Unit = {
                    // 分享带映舟口令（优化27-C）：对方复制整段到快捷导入
                    // 粘贴即可按片名找片；口令不含本机源路径等敏感信息。
                    val text = dev.yingzhou.app.convenience.YzShareCode
                        .titleShareText(searchName, vod.vodRemarks, vod.typeName)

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
                    }.onFailure {
                        android.widget.Toast.makeText(
                            context, "没找到能分享的应用", android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }

                val detailOffline = dev.yingzhou.app.ui.rememberNetworkNotice() != null
                // 优化03：沉浸版只在 TMDB 已匹配且非跳过类目时生效；
                // 未匹配/短剧维持原生界面（夜航版呈现），不硬凑集卡评分。
                val showExternalDetail = detail.tmdbId > 0 &&
                    !TitleDetailRules.shouldSkipTmdbMatch(
                        vod.typeName, vod.vodClass,
                        vod.contentType, vod.vodRemarks)
                val immersive = detailStyle ==
                    dev.yingzhou.app.recommendation.DetailStyle.IMMERSIVE &&
                    showExternalDetail
                // 沉浸版选了却没生效（TMDB 未匹配/跳过类目）时标签明说
                // 当前实际是原生呈现，不让用户以为沉浸版已生效。
                val detailStyleLabel = when {
                    immersive ||
                        detailStyle != dev.yingzhou.app.recommendation
                            .DetailStyle.IMMERSIVE -> detailStyle.label
                    enriching -> "沉浸版（匹配中·原生）"
                    detail.tmdbId <= 0 -> "沉浸版（未匹配·原生）"
                    else -> "沉浸版（原生）"
                }
                key(vodId, searchTarget?.key) {
                  Column(Modifier.fillMaxSize()) {
                    inlinePlay?.let { (group, episode) ->
                        // 不按集 key 重建：同一 PlayerViewModel 内切集，
                        // 避免旧组合 dispose 关掉共享播放服务。仅失败重试
                        // 同一坐标时 nonce 变化重建（真重取址）。
                        key(inlineRetryNonce) {
                        PlayerScreen(
                            vodId, group, episode,
                            sourceId = sourceId,
                            onBack = {
                                inlinePlay = null
                                inlineCurrent = null
                                inlineStatus = InlinePlaybackStatus.LOADING
                                inlineDismissed = true
                                inlineFullscreen = false
                                // 退出内联后续播信息以播放器刚保存的历史为准。
                                vm.refreshResumeFromHistory()
                            },
                            inline = true,
                            onFullscreenChange = { inlineFullscreen = it },
                            onPlayingEpisodeChange = { playingGroup, playingEpisode, status ->
                                if (inlinePlay != null) {
                                    inlineCurrent = playingGroup to playingEpisode
                                    inlineStatus = status
                                }
                            },
                        )
                        }
                    }
                    if (!inlineFullscreen) LazyColumn(
                        modifier = Modifier.weight(1f)
                            .navigationBarsPadding(),
                        contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                    ) {
                        if (detailOffline) {
                            item(key = "detail-offline", contentType = "offline-banner") {
                                dev.yingzhou.app.ui.YzOfflineBanner(
                                    Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page,
                                        vertical = 8.dp))
                            }
                        }
                        item(key = "header", contentType = "detail-header") {
                          if (immersive) {
                            ImmersiveDetailHeader(
                                vod, detail,
                                inlinePlaying = inlinePlay != null,
                                onOpenDetail = { showDetailInfo = true },
                            ) {
                                // 与夜航版同口径：内联播放时不叠悬浮键压画面。
                                if (inlinePlay == null) Row(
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
                          } else TitleDetailHeader(
                                vod, detail,
                                dev.yingzhou.app.AppGraph.content.describeActive(),
                                onOpenDetail = { showDetailInfo = true },
                                // 36 分型：短剧/未匹配不显示 TMDB/豆瓣评分导演，不硬凑。
                                showExternal = showExternalDetail,
                            ) {
                                // 优化05：内联播放时返回在视频控件里、找片源
                                // 在下方按键行，头图悬浮键只会压海报卡并与
                                // 信息卡右上「详情」重叠，内联时不显示；
                                // 非内联（头图贴屏顶）保留并吃状态栏留白。
                                if (inlinePlay == null) Row(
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

                        // 优化03：详情形式快捷切换（两种形式都在，方便对比；
                        // 内联播放时头图悬浮键不显示，靠这行切换）。
                        item(key = "detail-style", contentType = "detail-style") {
                            Row(
                                Modifier.fillMaxWidth().padding(
                                    horizontal = dev.yingzhou.app.ui.YzSpace.page,
                                    vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Spacer(Modifier.weight(1f))
                                Row(
                                    Modifier.clip(detailSlimBow)
                                        .background(MaterialTheme.colorScheme
                                            .surfaceContainerHigh.copy(alpha = .55f))
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant
                                                .copy(alpha = .6f),
                                            detailSlimBow)
                                        .clickable(
                                            role = androidx.compose.ui.semantics.Role.Button,
                                            onClickLabel = "切换详情形式，当前$detailStyleLabel",
                                        ) { cycleDetailStyle() }
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        appGlyph("layers"), contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        "详情形式 · $detailStyleLabel",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                    Icon(
                                        appGlyph("switch"), contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (immersive && groups.isNotEmpty()) {
                                ImmersiveSourceChip(
                                    groupName = groups.getOrNull(selected)?.name.orEmpty(),
                                    episodeCount = episodes.size,
                                    onClick = { showSourceSheet = true },
                                )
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
                                        vertical = 12.dp,
                                    ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                        modifier = Modifier.width(86.dp),
                                        minHeight = 56.dp,
                                        onClick = vm::toggleFavorite,
                                    )
                                    val playInteraction = remember { MutableInteractionSource() }
                                    val playHaptic = rememberYzTapHaptic()
                                    // 优化10：主播放键去大面积平涂粉——反色
                                    // 玻璃舱（日间深舱/夜间亮舱）+ 主色播放
                                    // 圆钮，克制但一眼是主行动。
                                    val playEnabled = playEpisode != null || syncDisplay.statusHere != null
                                    Row(
                                        Modifier.weight(1f)
                                            .heightIn(min = 56.dp)
                                            .yzPressScale(playInteraction, .975f)
                                            .shadow(10.dp, detailPlayBow, clip = false)
                                            .clip(detailPlayBow)
                                            .background(Brush.linearGradient(listOf(
                                                MaterialTheme.colorScheme.inverseSurface,
                                                MaterialTheme.colorScheme.inverseSurface.copy(alpha = .88f))))
                                            .border(1.dp, Brush.linearGradient(listOf(
                                                Color.White.copy(alpha = .28f),
                                                MaterialTheme.colorScheme.primary.copy(alpha = .45f))),
                                                detailPlayBow)
                                            .semantics { this.selected = syncDisplay.playingHere }
                                            .clickable(
                                                interactionSource = playInteraction,
                                                indication = null,
                                                enabled = playEnabled,
                                                role = Role.Button,
                                                onClickLabel = when (syncDisplay.statusHere) {
                                                    InlinePlaybackStatus.PAUSED -> "继续播放"
                                                    InlinePlaybackStatus.FAILED -> "重试播放"
                                                    else -> "播放"
                                                },
                                            ) {
                                                playHaptic()
                                                // 优化04：播放中/载入中按键是状态文案，
                                                // 点击不重开同一集；22轮：已暂停点击
                                                // 继续（toggle 只在已暂停时发，不误暂停）、
                                                // 失败点击重试失败集、其他照常起播。
                                                when (syncDisplay.statusHere) {
                                                    InlinePlaybackStatus.PAUSED ->
                                                        context.startService(
                                                            android.content.Intent(
                                                                context,
                                                                dev.yingzhou.app.player
                                                                    .PlaybackService::class.java,
                                                            ).setAction(
                                                                dev.yingzhou.app.player
                                                                    .PlaybackService.ACTION_TOGGLE))
                                                    InlinePlaybackStatus.FAILED ->
                                                        inlineCurrent?.let {
                                                            startPlay(it.first, it.second)
                                                        } ?: playSelected()
                                                    InlinePlaybackStatus.PLAYING,
                                                    InlinePlaybackStatus.LOADING -> Unit
                                                    null -> playSelected()
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            Modifier.size(34.dp).clip(CircleShape)
                                                .background(if (playEnabled)
                                                    MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                appGlyph("play"),
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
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
                                            DetailPlaybackSyncRules.buttonText(
                                                playingHere = syncDisplay.statusHere != null,
                                                playingEpisodeName = playingEpisodeName,
                                                action = action,
                                                playTitle = playTitle,
                                                includeName = includeName,
                                                status = syncDisplay.statusHere
                                                    ?: InlinePlaybackStatus.PLAYING,
                                            ),
                                            modifier = Modifier.weight(1f),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (playEnabled)
                                                MaterialTheme.colorScheme.inverseOnSurface
                                                else MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = .55f),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (syncDisplay.showResumeProgress &&
                                            progressText.isNotBlank()) {
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                progressText,
                                                fontFamily = FontFamily.Monospace,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = .75f),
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
                                        minHeight = 48.dp,
                                        onClick = { manualSearch(searchName) },
                                    )
                                    DetailSecondaryAction(
                                        glyph = "share",
                                        label = "分享",
                                        enabled = searchName.isNotBlank(),
                                        modifier = Modifier.weight(1f),
                                        minHeight = 48.dp,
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
                                Spacer(Modifier.height(2.dp))

                              if (immersive && detail.tmdbSeasons.isNotEmpty()) {
                                // 优化03：集卡横滑行上首屏替代数字选集一行；
                                // 高亮/标记复用优化04 同一判定（syncDisplay），
                                // 点卡可信映射才播、不可信只弹集详情。
                                // 续播决策无总时长，进度条不画假条（传 null）。
                                val repository = remember(context) {
                                    TitleDetailRepository(context.applicationContext)
                                }
                                val panel = rememberSeasonPanel(
                                    repository, detail, detail.tmdbSeasons, vod.vodName)
                                ImmersiveEpisodeSection(
                                    panel = panel,
                                    backdrop = detail.backdrop,
                                    siteEpisodeNames = episodes.map { it.name },
                                    siteSeason = TitleDetailRules.seasonOf(vod.vodName),
                                    highlightEpisode = syncDisplay.highlightEpisode,
                                    highlightTag = syncDisplay.tag,
                                    resumeFraction = null,
                                    onPickSiteIndex = { index ->
                                        if (episodes.getOrNull(index)
                                                ?.url?.isNotBlank() == true
                                        ) {
                                            startPlay(selected, index)
                                        }
                                    },
                                    onOpenAllEpisodes = { showAllEpisodes = true },
                                )
                              } else DetailEpisodeSection(
                                    oneRow = true,
                                    onOpenSources = { showSourceSheet = true },
                                    onOpenAllEpisodes = { showAllEpisodes = true },
                                    groups = groups,
                                    selectedGroup = selected,
                                    selectedEpisode = syncDisplay.highlightEpisode,
                                    selectedTag = syncDisplay.tag,
                                    locatorPrefix = syncDisplay.locatorPrefix,
                                    progressText = if (syncDisplay.showResumeProgress) {
                                        progressText
                                    } else {
                                        ""
                                    },
                                    onSelectGroup = vm::selectGroup,
                                    onPick = { index ->
                                        if (episodes.getOrNull(index)
                                                ?.url?.isNotBlank() == true
                                        ) {
                                            startPlay(selected, index)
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

                        if (immersive) {
                            item(key = "cast", contentType = "cast") {
                                DetailCastSection(
                                    castWithDirectors(detail.cast, detail.directors),
                                    title = "演职人员",
                                    onPerson = { member -> person = member },
                                )
                            }
                        }

                        // 35：影视信息/简介/演职/剧照/预告/短评/相关推荐全部收进
                        // 标题区点开的详情弹层（见下方 DetailInfoSheet），
                        // 页面下方不再铺详情区块，选集后即页尾。
                    }
                  }
                }

                // 06 智能分流：匹配完成仍未匹配且非跳过类目时弹一次；
                // 跳过走原生，手动搜索选片，此源不再提示记记忆。
                val matchStore = remember(context) {
                    TmdbMatchStore(context.applicationContext)
                }
                val skipCategory = TitleDetailRules.shouldSkipTmdbMatch(
                    vod.typeName, vod.vodClass, vod.contentType, vod.vodRemarks)
                if (!matchPrompted && !enriching && enriched != null &&
                    detail.tmdbId <= 0 && tmdbConfigured && !skipCategory &&
                    sourceId.isNotBlank() && !matchStore.noPrompt(sourceId) &&
                    matchStore.override(sourceId, vodId) == null
                ) {
                    TmdbUnmatchedSheet(
                        title = searchName.ifBlank { vod.vodName },
                        onSkip = { matchPrompted = true },
                        onManualSearch = {
                            matchPrompted = true
                            showManualMatch = true
                        },
                        onNoPromptSource = {
                            matchStore.setNoPrompt(sourceId)
                            matchPrompted = true
                        },
                    )
                }
                if (showDetailInfo) {
                    DetailInfoSheet(
                        vod = vod,
                        detail = detail,
                        tmdbConfigured = tmdbConfigured,
                        showExternal = detail.tmdbId > 0 && !skipCategory,
                        onDismiss = { showDetailInfo = false },
                        onManualMatch = {
                            showDetailInfo = false
                            showManualMatch = true
                        },
                        onUnmatch = {
                            matchStore.setOverride(
                                sourceId, vodId, TmdbMatchOverride(-1))
                            vm.refreshEnriched()
                        },
                        onPerson = { member ->
                            showDetailInfo = false
                            person = member
                        },
                        onSearchTitle = { query ->
                            showDetailInfo = false
                            manualSearch(query)
                        },
                    )
                }
                if (showSourceSheet && groups.isNotEmpty()) {
                    DetailSourceSheet(
                        groups = groups, selected = selected,
                        onSelect = { vm.selectGroup(it); showSourceSheet = false },
                        onDismiss = { showSourceSheet = false },
                    )
                }
                if (showAllEpisodes && groups.isNotEmpty()) {
                    DetailAllEpisodesSheet(
                        groups = groups, selectedGroup = selected,
                        selectedEpisode = syncDisplay.highlightEpisode,
                        selectedTag = syncDisplay.tag,
                        locatorPrefix = syncDisplay.locatorPrefix,
                        progressText = if (syncDisplay.showResumeProgress) {
                            progressText
                        } else {
                            ""
                        },
                        onSelectGroup = vm::selectGroup,
                        onPick = { index ->
                            showAllEpisodes = false
                            if (episodes.getOrNull(index)?.url?.isNotBlank() == true) {
                                startPlay(selected, index)
                            }
                        },
                        onReload = reload,
                        canSearch = searchName.isNotBlank(),
                        onFindSource = { manualSearch(searchName) },
                        onDismiss = { showAllEpisodes = false },
                    )
                }
                if (showManualMatch) {
                    TmdbManualMatchDialog(
                        initialQuery = searchName.ifBlank { vod.vodName },
                        onPick = { candidate ->
                            matchStore.setOverride(
                                sourceId, vodId,
                                TmdbMatchOverride(candidate.tmdbId, candidate.mediaType))
                            showManualMatch = false
                            vm.refreshEnriched()
                        },
                        onDismiss = { showManualMatch = false },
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

/**
 * 35：详情弹层。标题/元信息整块点开（i 键同入口语义），
 * 评分/季集/简介/演职/剧照/预告/短评/相关推荐全收在这里，
 * 手动匹配/解除匹配也在弹层顶部可达，页面下方不再铺详情。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailInfoSheet(
    vod: Vod,
    detail: dev.yingzhou.app.recommendation.EnrichedTitleDetail,
    tmdbConfigured: Boolean,
    // 36 分型：false=短剧/未匹配，弹层只留简介与手动匹配，不硬凑评分演职短评。
    showExternal: Boolean = true,
    onDismiss: () -> Unit,
    onManualMatch: () -> Unit,
    onUnmatch: () -> Unit,
    onPerson: (dev.yingzhou.app.recommendation.CastMember) -> Unit,
    onSearchTitle: (String) -> Unit,
) {
    val context = LocalContext.current
    // 优化05：弹层默认约 66% 屏高（旧版固定 80%，顶部只剩一小条
    // 视频，用户反馈「还是过高」）；点拖拽手柄展开到 92% 看全，
    // 再点收回。下滑关闭/关闭键/改匹配入口不变。
    var sheetExpanded by rememberSaveable(vod.vodId) { mutableStateOf(false) }
    val sheetFraction by animateFloatAsState(
        targetValue = if (sheetExpanded) .92f else .66f,
        animationSpec = tween(280), label = "detailSheetHeight")
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = dev.yingzhou.app.ui.YzShape.prowSheet,
        // 优化09：弹层底色显式不透明，自定义主题下不透出底层详情叠字。
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = {
            Box(
                Modifier.fillMaxWidth()
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (sheetExpanded) "收起详情弹层" else "展开详情弹层",
                    ) { sheetExpanded = !sheetExpanded }
                    .semantics {
                        contentDescription =
                            if (sheetExpanded) "收起详情弹层" else "展开详情弹层"
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant
                            .copy(alpha = .4f)))
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(sheetFraction)) {
            Row(
                Modifier.fillMaxWidth().padding(
                    start = dev.yingzhou.app.ui.YzSpace.page, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("详情", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(vod.vodName, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val closeInteraction = remember { MutableInteractionSource() }
                IconButton(onClick = onDismiss, interactionSource = closeInteraction,
                    modifier = Modifier.size(48.dp).yzPressScale(closeInteraction, .9f)) {
                    Icon(appGlyph("close"), contentDescription = "关闭详情")
                }
            }
            if (tmdbConfigured) {
                Row(
                    Modifier.fillMaxWidth().padding(
                        horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (detail.tmdbId > 0) "影视信息 · TMDB 已匹配"
                        else "影视信息 · 原生详情",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onManualMatch) {
                        Text(if (detail.tmdbId > 0) "改匹配" else "手动匹配")
                    }
                    if (detail.tmdbId > 0) {
                        TextButton(onClick = onUnmatch) { Text("解除匹配") }
                    }
                }
            }
            LazyColumn(
                Modifier.weight(1f).navigationBarsPadding(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                if (showExternal) item(key = "ratings", contentType = "ratings") {
                    DetailRatingBadgesRow(detail)
                }
                if (showExternal && detail.tmdbSeasons.isNotEmpty()) {
                    item(key = "seasons", contentType = "tmdb-seasons") {
                        val repository = remember(context) {
                            TitleDetailRepository(context.applicationContext)
                        }
                        val panel = rememberSeasonPanel(
                            repository, detail, detail.tmdbSeasons, vod.vodName)
                        TmdbSeasonsSection(panel, detail.backdrop,
                            vod.vodId + ":" + detail.tmdbId)
                    }
                }
                // 与旧页面下方区块一一对应：简介/演职/主创/剧照/预告/短评/相关。
                item(key = "overview", contentType = "overview") {
                    DetailOverviewSection(detail.overview)
                }
                if (showExternal) item(key = "cast", contentType = "cast") {
                    DetailCastSection(
                        castWithDirectors(detail.cast, detail.directors),
                        title = "演职人员",
                        onPerson = onPerson,
                    )
                }
                if (showExternal && detail.tmdbCrew.isNotEmpty()) {
                    item(key = "crew", contentType = "crew") {
                        DetailCastSection(
                            detail.tmdbCrew,
                            title = "主创团队",
                            onPerson = onPerson,
                        )
                    }
                }
                if (showExternal) item(key = "stills", contentType = "stills") {
                    DetailStillsSection(detail.stills)
                }
                if (showExternal) item(key = "trailers", contentType = "trailers") {
                    DetailTrailersSection(detail.trailers)
                }
                if (showExternal) item(key = "comments", contentType = "comments") {
                    DetailCommentsSection(detail)
                }
                if (showExternal) item(key = "related", contentType = "related") {
                    DetailRelatedSection(detail, onSearchTitle)
                }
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
    val interaction = remember { MutableInteractionSource() }
    // 头图亮度自适应：亮海报上浅色玻璃钮 + 深图标，暗图保持原样。
    val onLight = LocalDetailHeaderOnLight.current
    IconButton(
        onClick = onClick,
        interactionSource = interaction,
        modifier = Modifier.size(48.dp).yzPressScale(interaction, .9f)
            .clip(detailCellBow)
            .background(
                if (onLight) Color.White.copy(alpha = .58f)
                else Color.Black.copy(alpha = .42f))
            .border(
                1.dp,
                if (onLight) Color.Black.copy(alpha = .16f)
                else Color.White.copy(alpha = .28f),
                detailCellBow),
    ) {
        Icon(
            appGlyph(glyph),
            contentDescription = description,
            tint = if (onLight) Color(0xFF14181F) else Color.White,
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
                        .height(176.dp)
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
                            top = 64.dp,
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
    val interaction = remember { MutableInteractionSource() }
    // 优化10：次级键玻璃描边（收藏/找片源/分享），不再大面积平涂色块；
    // 激活态只染描边与图标，主次靠材质分不靠色块面积。
    Row(
        modifier.heightIn(min = minHeight)
            .yzPressScale(interaction, .97f)
            .clip(detailSlimBow)
            .background(if (active)
                MaterialTheme.colorScheme.primary.copy(alpha = .14f)
                else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .38f))
            .border(1.dp, if (active) MaterialTheme.colorScheme.primary.copy(alpha = .65f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .42f), detailSlimBow)
            .semantics { this.selected = active }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            appGlyph(glyph),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f)
                active -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f)
                active -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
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
    // 36：oneRow=页内只露一行选集+全部选集按键；false=选集页全量。
    oneRow: Boolean = false,
    onOpenSources: (() -> Unit)? = null,
    onOpenAllEpisodes: (() -> Unit)? = null,
    groups: List<PlayGroup>,
    selectedGroup: Int,
    // 优化04：null=本线路不亮任何一集（正在播放集在其他线路）。
    selectedEpisode: Int?,
    selectedTag: String?,
    locatorPrefix: String? = null,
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

    val selectedIndex = selectedEpisode?.takeIf {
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

    // 22轮2：分段默认跟随播放集，但用户手动翻段后不再被自动下一集
    // 拽回（旧版 segment 以 selectedEpisode 为 key，换集即重置手动位置）；
    // 点定位行恢复跟随。展开态同理不以 selectedEpisode 为 key。
    var segmentManual by rememberSaveable(selectedGroup, total) {
        mutableStateOf(false)
    }
    var segment by rememberSaveable(selectedGroup, total) {
        mutableIntStateOf(initialSegment)
    }
    LaunchedEffect(selectedIndex, segmentManual) {
        if (!segmentManual && selectedIndex != null) {
            segment = EpisodeLayoutRules.segmentOf(selectedIndex)
        }
    }

    val effectiveSegment = segment.coerceIn(firstSegment, lastSegment)

    // 34：选集行右侧列表图标原为纯装饰、点击无反应。现接真实动作：
    // 在网格/列表两种选集排版间切换（默认仍按集名形态自动判定）。
    val autoRows = remember(episodes, total) {
        val names = episodes.map { it.name.trim() }
        total > 1 && (
            EpisodeLayoutRules.useRows(names) ||
                names.any { name ->
                    name.isNotBlank() &&
                        compactEpisodeName.matchEntire(name) == null
                }
            )
    }
    var rowOverride by rememberSaveable(selectedGroup, total) {
        mutableStateOf<Boolean?>(null)
    }
    val effectiveRows = rowOverride ?: autoRows

    Column(Modifier.fillMaxWidth()) {
        if (oneRow) {
            // 36：播放源区——横滑快速选 + 列表图标开面板（面板单纯选源）。
            DetailSectionTitle(
                "播放源", "list", compact = true,
                actionLabel = "打开播放源面板",
                onAction = onOpenSources,
            )
            if (groups.isNotEmpty()) {
                PlayerSourceRow(groups, selectedGroup, onSelectGroup)
            }
        }
        DetailSectionTitle(
            "选集 · 共 $total 集",
            if (oneRow) null else if (effectiveRows) "grid" else "list",
            compact = true,
            actionLabel = if (effectiveRows) "切换为网格选集" else "切换为列表选集",
            onAction = if (oneRow) null else ({ rowOverride = !effectiveRows }),
        )

        if (!oneRow && groups.size > 1) {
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

            val useRows = effectiveRows

            BoxWithConstraints(
                Modifier.fillMaxWidth()
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
            ) {
                val fontScale = LocalDensity.current.fontScale
                    .coerceIn(1f, 2f)
                // 35：选集格子紧凑小巧多列（旧 48dp/6 列占大半屏），
                // 38dp 基宽 + 6dp 间距，常规屏 8 列；字号放大时自动减列。
                val cellWidth = 38f * fontScale
                val columns = (
                    (maxWidth.value + 8f) / (cellWidth + 8f)
                    ).toInt().coerceIn(1, 8)

                // 紧凑选集：行式先露 5 行、网格先露 2 行，展开看全段。
                // 36：页内选集只展示一行（行式露 1 条），全量进选集页。
                val previewLimit = if (oneRow) {
                    if (useRows) 1 else columns
                } else if (useRows) 5 else columns * 2
                val selectedOffset = selectedIndex?.let {
                    orderedIndices.indexOf(it)
                } ?: -1

                var expanded by rememberSaveable(
                    selectedGroup,
                    effectiveSegment,
                    descending,
                    previewLimit,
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
                                    add(locatorPrefix ?: selectedTag ?: "定位")
                                    add(selectedName)
                                    if (progressText.isNotBlank()) {
                                        add(progressText)
                                    }
                                }.joinToString(" · ")

                                TextButton(
                                    onClick = {
                                        segmentManual = false
                                        segment = EpisodeLayoutRules
                                            .segmentOf(selectedIndex)
                                        expanded = true
                                    },
                                    modifier = Modifier.weight(1f)
                                        .heightIn(min = 40.dp),
                                    contentPadding = PaddingValues(
                                        horizontal = 4.dp,
                                        vertical = 4.dp,
                                    ),
                                ) {
                                    Text(
                                        locator,
                                        modifier = Modifier.fillMaxWidth(),
                                        maxLines = 1,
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
                                        segmentManual = true
                                        descending = !descending
                                        segment = if (descending) {
                                            lastSegment
                                        } else {
                                            firstSegment
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 40.dp),
                                    contentPadding = PaddingValues(
                                        horizontal = 10.dp,
                                        vertical = 4.dp,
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

                    if (!oneRow && lastSegment > firstSegment) {
                        DetailSegmentSelector(
                            total = total,
                            firstSegment = firstSegment,
                            lastSegment = lastSegment,
                            selectedSegment = effectiveSegment,
                            descending = descending,
                            onSelect = { segmentManual = true; segment = it },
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

                    if (oneRow && total > 1) {
                        val allInteraction = remember { MutableInteractionSource() }
                        TextButton(
                            onClick = { onOpenAllEpisodes?.invoke() },
                            interactionSource = allInteraction,
                            modifier = Modifier.fillMaxWidth()
                                .yzPressScale(allInteraction, .985f)
                                .heightIn(min = 42.dp),
                            shape = detailSlimBow,
                        ) {
                            Text("全部选集 · 共 $total 集")
                            Spacer(Modifier.width(4.dp))
                            Icon(appGlyph("expand"), contentDescription = null,
                                modifier = Modifier.size(16.dp).rotate(-90f))
                        }
                    } else if (orderedIndices.size > previewLimit) {
                        val expandInteraction = remember { MutableInteractionSource() }
                        TextButton(
                            onClick = { expanded = !expanded },
                            interactionSource = expandInteraction,
                            modifier = Modifier.fillMaxWidth()
                                .yzPressScale(expandInteraction, .985f)
                                .heightIn(min = 42.dp),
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
        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    Modifier.minimumInteractiveComponentSize().heightIn(min = 38.dp)
                        .clip(detailCellBow)
                        .background(
                            if (active) {
                                MaterialTheme.colorScheme.primary.copy(alpha = .18f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                                    .copy(alpha = .40f)
                            },
                        )
                        .border(1.dp, if (active)
                            MaterialTheme.colorScheme.primary.copy(alpha = .80f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .34f),
                            detailCellBow)
                        .semantics { this.selected = active }
                        .yzPressable(
                            onClick = { onSelect(value) },
                            onClickLabel = "查看第 $label 集",
                            pressedScale = .94f,
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) {
                            FontWeight.Bold
                        } else {
                            FontWeight.Medium
                        },
                        color = if (active) {
                            MaterialTheme.colorScheme.onSurface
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
    // 优化10：选集格选中态玻璃+主色描边，不再整格平涂粉；
    // 未选更透，层级靠描边/字重/圆点。
    val foreground = when {
        selected -> MaterialTheme.colorScheme.onSurface
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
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
        modifier.heightIn(min = if (compact) 44.dp else 48.dp)
            .clip(detailCellBow)
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .18f)
                else if (!enabled) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .22f)
                else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .40f))
            .border(if (selected) 1.5.dp else 1.dp, if (selected)
                MaterialTheme.colorScheme.primary.copy(alpha = .80f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .34f),
                detailCellBow)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = listOf(spokenName, stateLabel)
                    .filter { it.isNotBlank() }
                    .joinToString("，")
            }
            .yzPressable(
                onClick = onClick,
                enabled = enabled,
                onClickLabel = "播放 $spokenName",
                pressedScale = if (compact) .92f else .985f,
                haptic = true,
            )
            .padding(
                horizontal = if (compact) 3.dp else 10.dp,
                vertical = if (compact) 4.dp else 6.dp,
            ),
        contentAlignment = if (compact) {
            Alignment.Center
        } else {
            Alignment.CenterStart
        },
    ) {
        if (compact) {
            // 窄格集号永不省略：210 集+ 时「210 播放中」同行必截断，
            // 状态标记改小圆点（无障碍文案仍带 stateLabel），
            // 集号按位数微缩字号且不走省略号。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    label,
                    fontFamily = FontFamily.Monospace,
                    fontSize = when {
                        label.length <= 3 -> 15.sp
                        label.length == 4 -> 13.sp
                        else -> 11.sp
                    },
                    fontWeight = if (selected) {
                        FontWeight.Bold
                    } else {
                        FontWeight.SemiBold
                    },
                    color = foreground,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
                if (stateLabel.isNotBlank()) {
                    Box(
                        Modifier.size(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.primary),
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
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .22f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                                .copy(alpha = .55f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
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
                    maxLines = 1,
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

/** 36：播放源面板——单纯显示全部播放源，不显示选集。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSourceSheet(
    groups: List<PlayGroup>, selected: Int,
    onSelect: (Int) -> Unit, onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = dev.yingzhou.app.ui.YzShape.prowSheet,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()
            .padding(bottom = 20.dp)) {
            Text("播放源 · SOURCES", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(
                    horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp))
            LazyColumn(Modifier.fillMaxWidth()) {
                items(groups.size, key = { it }) { index ->
                    val group = groups[index]
                    val active = index == selected
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page,
                                vertical = 4.dp)
                            .clip(detailSlimBow)
                            .background(if (active)
                                    MaterialTheme.colorScheme.primary.copy(alpha = .16f)
                                else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .38f))
                            .border(1.dp, if (active)
                                    MaterialTheme.colorScheme.primary.copy(alpha = .70f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .36f),
                                detailSlimBow)
                            .semantics { this.selected = active }
                            .yzPressable(onClick = { onSelect(index) },
                                onClickLabel = "切换到${group.name}",
                                pressedScale = .985f, haptic = true)
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(group.name.ifBlank { "线路${index + 1}" },
                            Modifier.weight(1f), maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                        Text("${group.episodes.size}集",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (active) {
                            Spacer(Modifier.width(8.dp))
                            Icon(appGlyph("check"), contentDescription = "当前播放源",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

/** 36：全部选集页（底部大面板）——分组段+全部网格，复用选集全量模式。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailAllEpisodesSheet(
    groups: List<PlayGroup>, selectedGroup: Int, selectedEpisode: Int?,
    selectedTag: String?, locatorPrefix: String? = null, progressText: String,
    onSelectGroup: (Int) -> Unit, onPick: (Int) -> Unit,
    onReload: () -> Unit, canSearch: Boolean, onFindSource: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = dev.yingzhou.app.ui.YzShape.prowSheet,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.92f)) {
            Row(Modifier.fillMaxWidth().padding(
                start = dev.yingzhou.app.ui.YzSpace.page, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("全部选集 · EPISODES", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                val closeInteraction = remember { MutableInteractionSource() }
                IconButton(onClick = onDismiss, interactionSource = closeInteraction,
                    modifier = Modifier.size(48.dp).yzPressScale(closeInteraction, .9f)) {
                    Icon(appGlyph("close"), contentDescription = "关闭选集")
                }
            }
            LazyColumn(Modifier.weight(1f).navigationBarsPadding(),
                contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "all-episodes", contentType = "all-episodes") {
                    DetailEpisodeSection(
                        groups = groups, selectedGroup = selectedGroup,
                        selectedEpisode = selectedEpisode,
                        selectedTag = selectedTag, locatorPrefix = locatorPrefix,
                        progressText = progressText,
                        onSelectGroup = onSelectGroup, onPick = onPick,
                        onReload = onReload, canSearch = canSearch,
                        onFindSource = onFindSource,
                    )
                }
            }
        }
    }
}
