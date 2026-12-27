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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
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
import dev.yingzhou.app.ui.yzLiquidGlass
import dev.yingzhou.app.ui.YzMarqueeText
import dev.yingzhou.app.ui.InlineEmptyState
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.yzPressable
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.cinemaHeaderMotion
import dev.yingzhou.app.ui.player.EpisodeLayoutRules
import dev.yingzhou.app.ui.player.InlinePlaybackStatus
import dev.yingzhou.app.ui.player.PlayerScreen
import dev.yingzhou.app.ui.player.PlayerSourceRow
import dev.yingzhou.app.ui.player.SourceSearchResult

/** 详情形状统一对称圆角令牌（2026-12-25：船头不对称形真机判怪，已全清）。 */
private val detailPlayBow = dev.yingzhou.app.ui.YzShape.prowButton
private val detailCellBow = dev.yingzhou.app.ui.YzShape.prowControl
private val detailSlimBow = dev.yingzhou.app.ui.YzShape.prowControl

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
    listing: Vod? = null,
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
    // 施工59：正文已按定版顺序铺六段；弹层只作「全部资料」
    // （评分明细/季集/主创/改匹配），标题区与 i 键同入口。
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
    // 详情骨架唯一化：沉浸骨架是唯一默认，不再分夜航/沉浸两套。
    // 存量夜航（含旧默认与曾手选）进详情时一次性迁移并写回同一
    // 偏好键（口径见 DetailStyleRules.resolveSkeleton）；详情页内
    // 的形式切换行已删，设置页选择器若再写夜航也会在此迁回。
    LaunchedEffect(discoverPrefs) {
        val resolution = DetailStyleRules.resolveSkeleton(
            discoverConfig.detailStyle.name)
        if (resolution.needsMigration) {
            discoverPrefs.write(discoverConfig.copy(
                detailStyle = dev.yingzhou.app.recommendation.DetailStyle.IMMERSIVE))
        }
    }

    // 这里只加载当前条目及已有的详情资料补齐。
    LaunchedEffect(vm, vodId, searchTarget?.key) {
        vm.load(vodId, searchTarget = searchTarget, listing = listing ?: searchTarget?.vod)
    }

    val reload: () -> Unit = {
        vm.load(vodId, true, searchTarget, listing ?: searchTarget?.vod)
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

    // py 小说/漫画不套影视详情（哥哥 2026-12-26 定）：书籍走目录阅读，
    // 无播放视频/封面视频/TMDB/选集；影视条目才走下方沉浸详情。
    val bookForm = (state as? LoadState.Success<Vod>)?.data?.let { loaded ->
        dev.yingzhou.app.reader.PyBookDetailRules.form(loaded, groups)
    }
    if (bookForm != null && dev.yingzhou.app.reader.PyBookDetailRules.isBook(bookForm)) {
        val loaded = (state as LoadState.Success<Vod>).data
        val bookEpisodes = groups.getOrNull(selected)?.episodes.orEmpty()
        val bookIndex = resume?.episodeIndex?.takeIf { it in bookEpisodes.indices }
            ?: selectedEpisode.takeIf { it in bookEpisodes.indices }
        dev.yingzhou.app.ui.reader.PyBookDetailPane(
            vod = loaded, form = bookForm, groups = groups,
            selectedGroup = selected, currentIndex = bookIndex,
            continuing = resume?.continuing == true,
            isFavorite = isFavorite, onBack = onBack,
            onRead = { group, index -> onPlay(vodId, group, index) },
            onToggleFavorite = { vm.toggleFavorite() },
            onSelectGroup = { vm.selectGroup(it) },
        )
        return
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
                // TMDB 单集资料在详情页层就开始拉并全页共用一份：
                // 选集卡与全部选集弹层同一份数据。旧版弹层打开才
                // 新建一份重新拉，打开瞬间全是 E01 占位无图无简介，
                // 与选集卡对不上（2026-12-26 真机）。
                val tmdbEpisodeInfos = rememberTmdbEpisodeInfos(detail, searchName)

                // 拍板口径（2026-12-26）：点视频先进入本选择界面，
                // 进页不自动起播，点继续播放/播放/选集才播；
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

                val detailOffline = dev.yingzhou.app.ui.rememberNetworkNotice() != null
                // 骨架恒为沉浸版；showExternalDetail 只管外部数据区
                // （评分/演职/TMDB 集卡）显隐，未匹配/短剧同骨架、
                // 数据缺位留空，不换版式、不硬凑评分。
                // 五形态骨架：短剧/直播/音乐不走外部增强，丰富版才露外部区。
                val detailForm = dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring.formFor(
                    vod.typeName, vod.vodClass, vod.contentType, vod.vodRemarks,
                    metadataTrusted = detail.tmdbId > 0 &&
                        !TitleDetailRules.shouldSkipTmdbMatch(
                            vod.typeName, vod.vodClass,
                            vod.contentType, vod.vodRemarks))
                val showExternalDetail =
                    dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring
                        .showsExternalMetadata(detailForm)
                // 施工59：外部四段（剧照/预告/推荐/评论）与评分徽章的
                // 类目门——短剧/直播/音乐等跳过类目整段不显；其余类目
                // 只认真实数据（豆瓣已匹配而 TMDB 未匹配时，豆瓣评论/
                // 豆瓣分照显，不再被 TMDB 未匹配连带隐藏）。
                val externalAllowed = !TitleDetailRules.shouldSkipTmdbMatch(
                    vod.typeName, vod.vodClass, vod.contentType, vod.vodRemarks)
                key(vodId, searchTarget?.key) {
                  Column(Modifier.fillMaxSize()) {
                    // 电影氛围上滑联动：列表状态喂背景层与头图渐隐，
                    // 偏移只在图层阶段读（CinemaFeelRules）。
                    val detailListState = rememberLazyListState()
                    val detailReducedMotion =
                        dev.yingzhou.app.ui.rememberYzReducedMotion()
                    val detailDensity = LocalDensity.current
                    val detailFadePx = with(detailDensity) {
                        dev.yingzhou.app.ui.CinemaFeelRules.DETAIL_FADE_DP.dp
                            .roundToPx() }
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
                    // 优化58 路2：信息区全屏背景海报+取色染底（只包
                    // LazyColumn，不包上方内联视频、不染画面）；暗场
                    // 主题由背景组件统一，浅色主题不闪白。
                    if (!inlineFullscreen) ImmersivePosterBackground(
                        candidates = TitleDetailRules.imageCandidates(
                            detail.backdrop, vod.vodBackdrop,
                            detail.poster, vod.vodPic),
                        title = vod.vodName.ifBlank { detail.tmdbTitle },
                        modifier = Modifier.weight(1f),
                        scrollState = detailListState,
                        headerItemIndex = if (detailOffline) 1 else 0,
                    ) {
                    LazyColumn(
                        state = detailListState,
                        modifier = Modifier.fillMaxSize()
                            .navigationBarsPadding(),
                        contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                    ) {
                        if (detailOffline) {
                            item(key = "detail-offline", contentType = "offline-banner") {
                                dev.yingzhou.app.ui.YzOfflineBanner(
                                    Modifier.padding(horizontal = detailSidePadding(),
                                        vertical = 8.dp))
                            }
                        }
                        // 首屏骨架（唯一）：全屏背景+标题/徽章/完整简介
                        // 简介（ImmersiveDetailHeader）→ 线路 chip+主播放键+
                        // 图标行（play item）→ 选集集卡 → 演职。未匹配/短剧
                        // 同骨架，外部数据缺位留空。
                        item(key = "header", contentType = "detail-header") {
                          Box(Modifier.cinemaHeaderMotion(
                              detailListState,
                              headerItemIndex = if (detailOffline) 1 else 0,
                              fadePx = { detailFadePx },
                              reducedMotion = detailReducedMotion)) {
                            ImmersiveDetailHeader(
                                vod, detail,
                                inlinePlaying = inlinePlay != null,
                                onOpenDetail = { showDetailInfo = true },
                                showExternal = externalAllowed,
                                episodeCount = episodes.size,
                            ) {
                                // 内联播放时返回在视频控件里，头图不叠悬浮键；
                                // 头图右上「搜同名」已删——与下方图标行「找片源」
                                // 同一动作，首屏只留一处。
                                if (inlinePlay == null) Row(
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

                        item(key = "play", contentType = "play-actions") {
                            // 行动区重排：线路 chip 压播放键上方一行（当前线路
                            // 一眼可见、点开选源面板），主播放键全宽独占一行
                            // （带续播集数/进度），收藏/找片源/全部资料（分享已删）
                            // 并成等宽图标行。旧「收藏+播放」同行与「找片源+
                            // 分享」第二行两段式已合并，不再两行按键墙。
                            Column(
                                Modifier.fillMaxWidth()
                                    .padding(
                                        // 优化55：行动区与选集/演职同收进阅读宽。
                                        horizontal = detailSidePadding(),
                                        vertical = 12.dp,
                                    ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                // 封面/视频两种形态可切换（哥哥定）：进页是
                                // 封面选择形态不自动播；切「视频」=明确播放
                                // （续播集起播），切回「封面」停内联回选择
                                // 界面，进度已保存、续播信息刷新。
                                // 线路 chip 与封面/视频切换同行：旧版各占
                                // 一行、左半全空，首屏白丢约 48dp。
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                if (groups.isNotEmpty()) {
                                    Box(Modifier.weight(1f)) {
                                        ImmersiveSourceChip(
                                            groupName = groups.getOrNull(selected)?.name.orEmpty(),
                                            episodeCount = episodes.size,
                                            onClick = { showSourceSheet = true },
                                        )
                                    }
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                                Row(
                                    Modifier.width(160.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme
                                            .surfaceContainerHigh.copy(alpha = .45f))
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    listOf(false to "封面", true to "视频")
                                        .forEach { (videoForm, label) ->
                                            val selectedForm =
                                                (inlinePlay != null) == videoForm
                                            Box(
                                                Modifier.weight(1f)
                                                    .heightIn(min = 40.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(if (selectedForm)
                                                        MaterialTheme.colorScheme
                                                            .inverseSurface
                                                        else Color.Transparent)
                                                    .clickable(
                                                        role = Role.Button,
                                                        onClickLabel =
                                                            "切换到${label}形态",
                                                    ) {
                                                        if (videoForm) {
                                                            if (inlinePlay == null)
                                                                playSelected()
                                                        } else if (inlinePlay != null) {
                                                            inlinePlay = null
                                                            inlineCurrent = null
                                                            inlineStatus =
                                                                InlinePlaybackStatus.LOADING
                                                            inlineDismissed = true
                                                            inlineFullscreen = false
                                                            vm.refreshResumeFromHistory()
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    label,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (selectedForm)
                                                        MaterialTheme.colorScheme
                                                            .inverseOnSurface
                                                        else MaterialTheme.colorScheme
                                                            .onSurfaceVariant,
                                                )
                                            }
                                        }
                                }
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val playInteraction = remember { MutableInteractionSource() }
                                    val playHaptic = rememberYzTapHaptic()
                                    // 优化10：主播放键去大面积平涂粉——反色
                                    // 玻璃舱（日间深舱/夜间亮舱）+ 主色播放
                                    // 圆钮，克制但一眼是主行动。
                                    val playEnabled = playEpisode != null || syncDisplay.statusHere != null
                                    val playingNow = syncDisplay.statusHere ==
                                        InlinePlaybackStatus.PLAYING ||
                                        syncDisplay.statusHere ==
                                        InlinePlaybackStatus.LOADING
                                    Row(
                                        Modifier.weight(1.15f)
                                            .heightIn(min = if (playingNow) 48.dp else 56.dp)
                                            .yzPressScale(playInteraction, .975f)
                                            .shadow(10.dp, detailPlayBow, clip = false)
                                            .clip(detailPlayBow)
                                            .background(Brush.linearGradient(
                                                // 播放中是状态不是主行动：深玻璃紧凑条，
                                                // 不再整条大白块压页面（真机判难看）。
                                                if (playingNow) listOf(
                                                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .82f),
                                                    MaterialTheme.colorScheme.primary.copy(alpha = .22f))
                                                else listOf(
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
                                            else -> "播放"
                                        }
                                        val includeName = playEpisode != null &&
                                            (episodes.size > 1 ||
                                                continuing || advancing)
                                        // 长集名在播放胶囊内单向跑马灯看完整，
                                            // 不省略号吃掉续播集名。
                                        YzMarqueeText(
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
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = if (playingNow) 15.sp else 16.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = when {
                                                playingNow -> MaterialTheme.colorScheme.onSurface
                                                playEnabled -> MaterialTheme.colorScheme.inverseOnSurface
                                                else -> MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = .55f)
                                            },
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
                                    // 九门式：白色播放胶囊+图标同行（找片源/收藏/全部资料）。

                                    DetailSecondaryAction(
                                        glyph = if (isFavorite) "heart-filled" else "heart",
                                        label = if (isFavorite) "已收藏" else "收藏",
                                        active = isFavorite,
                                        modifier = Modifier.width(50.dp),
                                        minHeight = 52.dp,
                                        iconOnly = true,
                                        onClick = vm::toggleFavorite,
                                    )
                                    DetailSecondaryAction(
                                        glyph = "search",
                                        label = "找片源",
                                        enabled = searchName.isNotBlank(),
                                        modifier = Modifier.width(50.dp),
                                        minHeight = 52.dp,
                                        iconOnly = true,
                                        onClick = { manualSearch(searchName) },
                                    )
                                    DetailSecondaryAction(
                                        glyph = "info",
                                        label = "全部资料",
                                        modifier = Modifier.width(50.dp),
                                        minHeight = 52.dp,
                                        iconOnly = true,
                                        onClick = { showDetailInfo = true },
                                    )
                                }
                                // 扩展点：插件详情动作（detail_action），
                                // 带当前条目上下文；无插件声明时零渲染。
                                dev.yingzhou.app.ui.plugin.PluginDetailActions(
                                    org.json.JSONObject()
                                        .put("vodId", vod.vodId)
                                        .put("title", searchName)
                                        .put("typeName", vod.typeName)
                                        .put("remarks", vod.vodRemarks)
                                        .put("year", vod.vodYear)
                                        .put("area", vod.vodArea)
                                        .put("sourceId", sourceId)
                                        .toString())
                            }
                        }

                        if (groups.isNotEmpty()) {
                            item(
                                key = "episodes",
                                contentType = "episode-selector",
                            ) {
                                Spacer(Modifier.height(2.dp))

                              if (showExternalDetail && detail.tmdbSeasons.isNotEmpty()) {
                                // 集卡横滑行上首屏替代数字选集一行；
                                // 高亮/标记复用同一判定（syncDisplay），
                                // 点卡可信映射才播、不可信只弹集详情。
                                // 优化58 路3：续播比例认真实 position/
                                // duration（决策已带总时长），播放中
                                // 不画历史条，无时长不画假条。
                                val repository = remember(context) {
                                    TitleDetailRepository(context.applicationContext)
                                }
                                val panel = rememberSeasonPanel(
                                    repository, detail, detail.tmdbSeasons, vod.vodName)
                                ImmersiveEpisodeSection(
                                    panel = panel,
                                    backdrop = detail.backdrop,
                                    title = searchName,
                                    siteEpisodeNames = episodes.map { it.name },
                                    sitePlayable = episodes.map { it.url.isNotBlank() },
                                    siteSeason = TitleDetailRules.seasonOf(vod.vodName),
                                    highlightEpisode = syncDisplay.highlightEpisode,
                                    highlightTag = syncDisplay.tag,
                                    resumeFraction = if (
                                        syncDisplay.showResumeProgress
                                    ) {
                                        DetailStyleRules.resumeFraction(
                                            decision?.positionMs ?: 0L,
                                            decision?.durationMs ?: 0L)
                                    } else {
                                        null
                                    },
                                    onPickSiteIndex = { index ->
                                        if (episodes.getOrNull(index)
                                                ?.url?.isNotBlank() == true
                                        ) {
                                            startPlay(selected, index)
                                        }
                                    },
                                    onOpenAllEpisodes = { showAllEpisodes = true },
                                )
                              } else {
                                // 未匹配/短剧/无季集：站源集卡横滑同骨架，
                                // 数字格只进全部选集面板。高亮同一判定。
                                SiteEpisodeCardSection(
                                    episodes = episodes,
                                    stillUrl = detail.backdrop.ifBlank {
                                        detail.poster.ifBlank { vod.vodPic } },
                                    highlightEpisode = syncDisplay.highlightEpisode,
                                    highlightTag = syncDisplay.tag,
                                    title = searchName,
                                    resumeFraction = if (
                                        syncDisplay.showResumeProgress
                                    ) {
                                        DetailStyleRules.resumeFraction(
                                            decision?.positionMs ?: 0L,
                                            decision?.durationMs ?: 0L)
                                    } else {
                                        null
                                    },
                                    onPick = { index ->
                                        if (episodes.getOrNull(index)
                                                ?.url?.isNotBlank() == true
                                        ) {
                                            startPlay(selected, index)
                                        }
                                    },
                                    onOpenAllEpisodes = { showAllEpisodes = true },
                                )
                              }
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

                        // 施工59 路A 定版顺序（预览已点头）：选集（上方）→
                        // 演职员 → TMDB 剧照 → 视频预告 → 猜你喜欢 →
                        // 豆瓣评论。可见段由 DetailSectionOrderRules 按
                        // 真实数据过滤（无数据整段隐藏、不编造），此处
                        // 只按规则序渲染；剧照点开大图、预告 App 内播、
                        // 推荐点开搜同名、评论含长评，均复用既有组件。
                        // 「全部资料」弹层保留评分明细/季集/主创/改匹配。
                        val visibleSections = DetailSectionOrderRules
                            .visibleSections(
                                hasCast = cleanDetailCast(
                                    castWithDirectors(
                                        detail.cast, detail.directors)
                                ).isNotEmpty(),
                                externalAllowed = externalAllowed,
                                stillCount = detail.stills.size,
                                trailerCount = detail.trailers.size,
                                relatedCount = detail.related.size,
                                commentCount = detail.comments.size +
                                    detail.reviews.size,
                                commentsResolved = !enriching && enriched != null,
                            )
                        visibleSections
                            .filter { it != DetailSection.EPISODES }
                            .forEach { section ->
                                item(
                                    key = "section-" + section.name,
                                    contentType = "detail-section",
                                ) {
                                    when (section) {
                                        DetailSection.EPISODES -> Unit
                                        DetailSection.CAST ->
                                            DetailCastSection(
                                                castWithDirectors(
                                                    detail.cast,
                                                    detail.directors),
                                                title = "演员阵容",
                                                onPerson = { member ->
                                                    person = member
                                                },
                                                sidePadding =
                                                    detailSidePadding(),
                                            )
                                        DetailSection.STILLS ->
                                            DetailStillsSection(
                                                detail.stills,
                                                title = "TMDB 剧照",
                                                sidePadding =
                                                    detailSidePadding(),
                                            )
                                        DetailSection.TRAILERS ->
                                            DetailTrailersSection(
                                                detail.trailers,
                                                title = "视频预告",
                                                sidePadding =
                                                    detailSidePadding(),
                                            )
                                        DetailSection.RELATED ->
                                            DetailRelatedSection(
                                                detail,
                                                onSearchTitle = manualSearch,
                                                title = "猜你喜欢",
                                                sidePadding =
                                                    detailSidePadding(),
                                            )
                                        DetailSection.COMMENTS ->
                                            DetailCommentsSection(
                                                detail,
                                                showEmpty = true,
                                                heading = "豆瓣评论",
                                                sidePadding = detailSidePadding(),
                                            )
                                    }
                                }
                            }
                    }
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
                        // 施工59：豆瓣已匹配/TMDB 未匹配时弹层外部段也照显。
                        showExternal = !skipCategory,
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
                        progressText = if (syncDisplay.showResumeProgress) {
                            progressText
                        } else {
                            ""
                        },
                        title = searchName,
                        detail = detail,
                        // 与选集卡同一份单集资料，不在弹层里重拉。
                        tmdbEpisodeInfos = tmdbEpisodeInfos,
                        posterUrl = detail.backdrop.ifBlank {
                            detail.poster.ifBlank { vod.vodPic } },
                        resumeEpisode = if (syncDisplay.showResumeProgress) {
                            syncDisplay.highlightEpisode
                        } else {
                            null
                        },
                        resumeFraction = if (syncDisplay.showResumeProgress) {
                            DetailStyleRules.resumeFraction(
                                decision?.positionMs ?: 0L,
                                decision?.durationMs ?: 0L)
                        } else {
                            null
                        },
                        onPick = { group, index ->
                            showAllEpisodes = false
                            if (group != selected) vm.selectGroup(group)
                            if (groups.getOrNull(group)?.episodes
                                    ?.getOrNull(index)?.url?.isNotBlank() == true
                            ) {
                                startPlay(group, index)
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
 * 手动匹配/解除匹配也在弹层顶部可达；正文六段顺序见施工59。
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
        targetValue = if (sheetExpanded)
            dev.yingzhou.app.ui.player.PlayerFunctionLayoutRules
                .PORTRAIT_DETAIL_SHEET_EXPANDED_FRACTION
        else dev.yingzhou.app.ui.player.PlayerFunctionLayoutRules
                .PORTRAIT_DETAIL_SHEET_FRACTION,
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
                    .heightIn(min = 48.dp)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(width = 40.dp, height = 4.dp)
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
                    YzMarqueeText(vod.vodName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth())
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
                        title = "演员阵容",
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
                    DetailStillsSection(detail.stills, title = "TMDB 剧照")
                }
                if (showExternal) item(key = "trailers", contentType = "trailers") {
                    DetailTrailersSection(detail.trailers, title = "视频预告")
                }
                // 施工59：弹层与正文同序，猜你喜欢在豆瓣评论之前。
                // TMDB 新真资料：分级/状态/下一集/观看渠道/关键词，
                // 有真数据才摆，整段无数据不出现。
                if (showExternal && (detail.certification.isNotBlank() ||
                        detail.statusText.isNotBlank() ||
                        detail.nextEpisodeAir.isNotBlank() ||
                        detail.watchProviders.isNotEmpty() ||
                        detail.keywords.isNotEmpty())) {
                    item(key = "tmdb-facts", contentType = "tmdb-facts") {
                        DetailTmdbFactsSection(detail)
                    }
                }
                if (showExternal) item(key = "related", contentType = "related") {
                    DetailRelatedSection(detail, onSearchTitle, title = "猜你喜欢")
                }
                if (showExternal) item(key = "comments", contentType = "comments") {
                    DetailCommentsSection(detail, showEmpty = true, heading = "豆瓣评论")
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
                        .height(52.dp)
                        .clip(dev.yingzhou.app.ui.YzShape.prowControl)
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
    iconOnly: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val tint = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = .45f)
        active -> colors.onPrimary
        else -> colors.onSurfaceVariant
    }
    // 九门式次级键：图标+小字标签同键（旧纯图标透明无底，
    // 收藏/找片源/全部资料靠猜）；液态玻璃底与播放胶囊同行
    // 层级分明，激活态玻璃金+✓。iconOnly 名保留兼容调用方，
    // 实际恒带标签。
    val base = modifier.heightIn(min = minHeight)
        .yzPressScale(interaction, .97f)
        .then(
            if (active) Modifier.yzLiquidGlass(
                colors, detailSlimBow, selected = true)
            else Modifier.yzLiquidGlass(colors, detailSlimBow))
        .semantics { this.selected = active }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClickLabel = label,
            onClick = onClick,
        )
    if (iconOnly) {
        Column(
            base.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    appGlyph(glyph), contentDescription = null,
                    modifier = Modifier.size(22.dp), tint = tint,
                )
                if (active) Icon(
                    appGlyph("check"), contentDescription = null,
                    modifier = Modifier.size(13.dp), tint = tint,
                )
            }
            Text(
                label, fontSize = 10.sp, lineHeight = 12.sp,
                fontWeight = if (active) FontWeight.Bold
                    else FontWeight.Medium,
                color = tint, maxLines = 1, softWrap = false,
            )
        }
    } else {
        Row(
            base.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                appGlyph(glyph), contentDescription = null,
                modifier = Modifier.size(18.dp), tint = tint,
            )
            if (active) {
                Spacer(Modifier.width(4.dp))
                Icon(appGlyph("check"), contentDescription = null,
                    modifier = Modifier.size(16.dp), tint = tint)
            }
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (active) FontWeight.SemiBold
                    else FontWeight.Medium,
                color = tint, maxLines = 1, softWrap = false,
            )
        }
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

/** 36：播放源面板——单纯显示全部播放源，不显示选集。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSourceSheet(
    groups: List<PlayGroup>, selected: Int,
    onSelect: (Int) -> Unit, onDismiss: () -> Unit,
) {
    // 优化47 重影修复：走共享 YzBottomSheet（不透明 surface+紧凑把手），
    // 裸 ModalBottomSheet 默认面在自定义主题下透底，滑动时下层文字叠影；
    // 固定高度避免 LazyColumn 测量期高度跳变行错位。
    // 优化53：行改统一单选行（当前源实心主色+✓徽标，旧 16% 浅底+
    // 小勾），页头带真实源数，空列表明说不编造。
    dev.yingzhou.app.ui.YzBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.78f)
            .navigationBarsPadding().padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(
                    horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("播放源", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (groups.isNotEmpty()) Text("共 ${groups.size} 条线路",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (groups.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center) {
                    Text("当前暂无可用播放源",
                        Modifier.padding(20.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else LazyColumn(Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(
                    start = dev.yingzhou.app.ui.YzSpace.page,
                    end = dev.yingzhou.app.ui.YzSpace.page, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(groups.size, key = { i -> i.toString() + "|" + groups[i].name }) { index ->
                    val group = groups[index]
                    dev.yingzhou.app.ui.player.PlayerSelectionRow(
                        title = group.name.ifBlank { "线路${index + 1}" },
                        selected = index == selected,
                        badgeLabel = if (index == selected) "当前" else null,
                        trailingText = if (group.episodes.isNotEmpty())
                            "${group.episodes.size}集" else "",
                    ) { onSelect(index) }
                }
            }
        }
    }
}

/**
 * 全部选集弹层（优化58 路3 统一）：与播放页选集弹层同一
 * PlayerEpisodePanel + 同一竖屏高占比（85%），不再自维护第二套
 * 分段/网格/行实现。详情语义经 statusLabel/resume* 传入：
 * 当前集标记认 syncDisplay（播放中/续播/下一集），不冒充正在播放；
 * 浏览其他线路点集直接播该线路该集并同步选中线路。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailAllEpisodesSheet(
    groups: List<PlayGroup>, selectedGroup: Int, selectedEpisode: Int?,
    selectedTag: String?, progressText: String,
    title: String, posterUrl: String,
    detail: dev.yingzhou.app.recommendation.EnrichedTitleDetail =
        dev.yingzhou.app.recommendation.EnrichedTitleDetail(),
    tmdbEpisodeInfos: TmdbEpisodeInfos = TmdbEpisodeInfos(),
    resumeEpisode: Int?, resumeFraction: Float?,
    onPick: (Int, Int) -> Unit,
    onReload: () -> Unit, canSearch: Boolean, onFindSource: () -> Unit,
    onDismiss: () -> Unit,
) {
    // 与播放选集同一宿主：竖屏底部弹层可拖拽、横屏右抽屉。
    // 单集资料由详情页层传入（与选集卡同一份），不在弹层里重拉。
    dev.yingzhou.app.ui.player.EpisodeSheetHost(onDismiss = onDismiss) {
            dev.yingzhou.app.ui.player.PlayerEpisodePanel(
                groups = groups,
                selectedGroup = selectedGroup,
                selectedEpisode = selectedEpisode ?: -1,
                onSelect = onPick,
                onClose = onDismiss,
                modifier = Modifier.fillMaxSize(),
                title = title,
                posterUrl = posterUrl,
                episodeInfos = tmdbEpisodeInfos.infos,
                episodeInfoNote = tmdbEpisodeInfos.note,
                statusLabel = selectedTag,
                resumeEpisode = resumeEpisode,
                resumeFraction = resumeFraction,
                statusDetail = progressText,
                onReload = onReload,
                onFindSource = if (canSearch) onFindSource else null,
            )
    }
}


/** TMDB 资料段：分级/状态/下一集/观看渠道（设置地区）/关键词，液态玻璃小卡。 */
@Composable
private fun DetailTmdbFactsSection(
    detail: dev.yingzhou.app.recommendation.EnrichedTitleDetail,
) {
    Column(
        Modifier.fillMaxWidth().padding(
            horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp)
            .yzLiquidGlass(
                MaterialTheme.colorScheme,
                androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("TMDB 资料", style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold)
        if (detail.certification.isNotBlank())
            Text("分级 · ${detail.certification}",
                style = MaterialTheme.typography.bodySmall)
        if (detail.statusText.isNotBlank())
            Text("状态 · ${detail.statusText}",
                style = MaterialTheme.typography.bodySmall)
        if (detail.nextEpisodeAir.isNotBlank())
            Text("下一集 · ${detail.nextEpisodeAir}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary)
        if (detail.watchProviders.isNotEmpty())
            Text("观看渠道（${detail.watchRegion.ifBlank { "地区" }}）· " +
                detail.watchProviders.joinToString(" / "),
                style = MaterialTheme.typography.bodySmall)
        if (detail.keywords.isNotEmpty())
            Text("关键词 · " + detail.keywords.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (detail.imdbId.isNotBlank())
            Text("IMDb · ${detail.imdbId}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
