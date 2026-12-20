package dev.yingzhou.app.ui.music

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.music.MusicPlayer
import dev.yingzhou.app.music.MusicPlaylist
import dev.yingzhou.app.music.MusicRecommend
import dev.yingzhou.app.music.MusicRepository
import dev.yingzhou.app.music.MusicSong
import dev.yingzhou.app.music.MusicBackAction
import dev.yingzhou.app.music.MusicCover
import dev.yingzhou.app.music.MusicDailyRecommend
import dev.yingzhou.app.music.NasServer
import dev.yingzhou.app.music.MusicNavRules
import dev.yingzhou.app.music.MusicTopGroup
import dev.yingzhou.app.music.MusicZoneTab
import dev.yingzhou.app.music.UserPlaylist
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.launch
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.YzPageHeader
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.appearance.ZoneHeaderPill
import dev.yingzhou.app.ui.appearance.ZoneLoadingRow
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 映舟·夜航船头形：直接取共享 YzShape 令牌（方向恒向右，不镜像、
 * 不自绘对角圆角）；音乐个性留在水痕、编号排版与封面光影。
 */
internal val MusicBow = YzShape.prow
internal val MusicBowSmall = YzShape.prowPoster
internal val MusicBowCard = YzShape.prowCard
internal val MusicBowControl = YzShape.prowControl

/** 渐变描边（专区/详情共用）：左上受光、右下回落的玻璃光影边。 */
@Composable
internal fun Modifier.musicGradientBorder(
    shape: androidx.compose.ui.graphics.Shape,
): Modifier {
    val c = MaterialTheme.colorScheme
    return border(1.dp, Brush.linearGradient(listOf(
        Color.White.copy(alpha = .32f), c.primary.copy(alpha = .28f),
        c.outlineVariant.copy(alpha = YzAlpha.hairline),
        c.tertiary.copy(alpha = .20f))), shape)
}

/**
 * 船头玻璃卡面（替代对称圆角 yzGlassCard）：深影 + yzCardBrush +
 * 渐变描边 + 顶缘水痕光由调用方内容决定，这里只给面。
 */
@Composable
internal fun Modifier.musicGlassCard(
    shape: androidx.compose.ui.graphics.Shape = MusicBowCard,
): Modifier {
    val c = MaterialTheme.colorScheme
    return shadow(YzElevation.raised, shape, clip = false,
            ambientColor = c.primary.copy(alpha = .24f),
            spotColor = c.primary.copy(alpha = .16f))
        .clip(shape)
        .background(dev.yingzhou.app.ui.yzCardBrush(
            c.surfaceContainerHigh, c.surfaceContainer))
        .musicGradientBorder(shape)
}

/** 封面渐入：换封面 300ms 淡入，只动 alpha 不改布局（列表滚动不跳）。 */
@Composable
internal fun Modifier.musicCoverFade(key: String): Modifier {
    val alpha = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { alpha.animateTo(1f, tween(300)) }
    return graphicsLayer { this.alpha = alpha.value }
}

/** 水痕斜线：三道渐隐斜线沉在卡面右下。 */
@Composable
internal fun MusicWaterLines(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier) {
        for (i in 0..2) {
            val y = size.height * (0.35f + i * 0.28f)
            drawLine(color.copy(alpha = 0.20f - i * 0.05f),
                Offset(size.width * (0.18f + i * 0.16f), y),
                Offset(size.width, y - size.height * 0.30f), strokeWidth = 2.5f)
        }
    }
}

private val QUALITIES = listOf("128k", "192k", "320k", "flac", "flac24bit", "hires")

// 作者：无聊
// 音乐专区：独立新界面，有自己的顶栏（返回主界面/搜索/音源快捷）与
// 底栏四页（发现/榜单/歌单/我的，MusicZoneNav.kt）+ 返回主页，
// 与主页面共用 GlassBottomBar 同一 dock（样式/高度/悬浮间距全匹配），
// 进入后不叠主底栏。结构借鉴 LX Music（榜单/歌单一级页）与 InnerTune
// （底栏常驻），独立重写。发现页按酷我/酷狗式结构：搜索胶囊 /
// 快捷入口 / 推荐歌单网格 / 排行榜（带名次歌曲行+榜单卡行）/
// 为你推荐横滑 / 最近播放。搜索为发现页下级页，推荐歌单另有全部子页，
// 音源管理与优先音质收进「我的」。
// 2026-12-17 密度层级重做：今日主打横幅置顶、快捷入口压成单行图标行、
// 推荐歌单提到榜单前、榜单歌曲收进整卡、分组榜单横滑、歌单详情封面头、
// 歌单库双列网格、迷你条胶囊化+圆形暂停钮（布局结构改，非换皮）。
// 点歌曲进歌曲详情全屏页（MusicSongDetail.kt：封面大图/歌词页/控制）。
// 只有洛雪取链源时榜单走内置酷我兜底，不再只报错。

@Composable
fun MusicZoneScreen(
    repository: MusicRepository,
    player: MusicPlayer,
    onExit: () -> Unit = {},
) {
    var tab by remember { mutableStateOf(MusicZoneTab.DISCOVER) }
    var message by remember { mutableStateOf("") }
    var openSheet by remember { mutableStateOf<MusicPlaylist?>(null) }
    var openUserPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var showFavorites by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showDaily by remember { mutableStateOf(false) }
    var openNas by remember { mutableStateOf<NasServer?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var showSheets by remember { mutableStateOf(false) }
    var showSongDetail by remember { mutableStateOf(false) }
    var searchSeed by remember { mutableStateOf("") }
    val playerState by player.state.collectAsStateWithLifecycle()
    val inSubPage = openSheet != null || showFavorites || showHistory ||
        showSearch || showSheets || openUserPlaylist != null ||
        showDaily || openNas != null
    fun clearSubPages() {
        openSheet = null; showFavorites = false; showHistory = false
        showSearch = false; showSheets = false; openUserPlaylist = null
        showDaily = false; openNas = null
    }
    fun goTab(next: MusicZoneTab) { clearSubPages(); tab = next }
    fun goSources() = goTab(MusicZoneTab.MINE)
    // 发现页数据上提：首页与排行榜/推荐歌单全部子页共用同一份真数据，不重复请求。
    var groups by remember { mutableStateOf<List<MusicTopGroup>>(emptyList()) }
    var sheets by remember { mutableStateOf<List<MusicPlaylist>>(emptyList()) }
    var chartSheet by remember { mutableStateOf<MusicPlaylist?>(null) }
    var chartSongs by remember { mutableStateOf<List<MusicSong>>(emptyList()) }
    var discoverLoading by remember { mutableStateOf(true) }
    var discoverNote by remember { mutableStateOf("") }
    var discoverReload by remember { mutableIntStateOf(0) }
    val libraryChanges by repository.library.changes.collectAsStateWithLifecycle()
    val favorites = remember(libraryChanges) { repository.library.favorites() }
    val history = remember(libraryChanges) { repository.library.history() }
    val userPlaylists = remember(libraryChanges) { repository.library.playlists() }
    val localRecommend = remember(favorites, history, userPlaylists) {
        MusicRecommend.merge(favorites, history, userPlaylists.flatMap { it.songs })
    }
    LaunchedEffect(discoverReload) {
        discoverLoading = true; discoverNote = ""
        // 异常不能让 loading 永转：try/finally 收尾，取消照常重抛。
        try {
        val (topGroups, topNote) = repository.topLists()
        groups = topGroups
        discoverNote = topNote
        val (recommend, _) = repository.recommendSheets()
        sheets = recommend
        // 排行榜区要带名次的真歌曲行：取第一张榜的歌（内置酷我榜同样适用）；
        // 本地推荐不足时也用它补足为你推荐，发现页永远有歌可点。
        val firstSheet = topGroups.firstNotNullOfOrNull { it.items.firstOrNull() }
        chartSheet = firstSheet
        chartSongs = if (firstSheet != null) {
            try { repository.sheetSongs(firstSheet) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
                // 榜单池留全量（酷我一页 100 首）：排行速览取前 5、
                // 为你推荐取前 18，每日推荐从整池按当日种子抽 30。
                .take(100)
        } else emptyList()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { discoverNote = "发现页加载失败：" + dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "网络异常") + "，下拉或重进可重试" }
        finally { discoverLoading = false }
    }
    val recommendSongs = (localRecommend + chartSongs)
        .distinctBy { it.key }.take(18)
    // 每日推荐：无 daily 能力的音源时按当日种子从榜单池稳定抽 30 首
    // （MusicDailyRecommend），本地收藏/历史只在榜单池不足时补位。
    val dailySongs = remember(chartSongs, localRecommend) {
        MusicDailyRecommend.pick(
            (chartSongs + localRecommend).distinctBy { it.key },
            java.time.LocalDate.now())
    }
    // 专区内返回：子页 -> 专区首页签 -> 返回主界面（与阅读/短剧同口径）。
    // 从排行榜/歌单子页打开的榜单详情先退回子页，再退回发现页。
    BackHandler(enabled = !showSongDetail) {
        when (MusicNavRules.backAction(tab, inSubPage)) {
            MusicBackAction.CLOSE_SUBPAGE -> when {
                openSheet != null -> openSheet = null
                showDaily -> showDaily = false
                openNas != null -> openNas = null
                showFavorites -> showFavorites = false
                openUserPlaylist != null -> openUserPlaylist = null
                showHistory -> showHistory = false
                showSheets -> showSheets = false
                else -> showSearch = false
            }
            MusicBackAction.GO_DISCOVER -> tab = MusicZoneTab.DISCOVER
            MusicBackAction.EXIT_ZONE -> onExit()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            MusicZoneTopBar(
                onExit = onExit,
                onSearch = { clearSubPages(); searchSeed = ""; showSearch = true },
                onSources = { goSources() },
            )
            if (dev.yingzhou.app.ui.rememberIsOffline()) {
                dev.yingzhou.app.ui.YzOfflineBanner(
                    Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp))
            }
            if (message.isNotBlank()) {
                Text(message, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 6.dp)
                        .minimumInteractiveComponentSize()
                        .clickable(role = Role.Button, onClickLabel = "关闭提示") { message = "" })
            }
            Box(Modifier.weight(1f)) {
                when {
                    openSheet != null -> SheetDetail(
                        repository, player, openSheet!!,
                        onBack = { openSheet = null },
                        onMessage = { message = it },
                        onOpenSong = { showSongDetail = true })
                    showFavorites -> SongListPage(
                        title = "我的收藏",
                        songs = favorites,
                        removeOnUnfavorite = true,
                        repository = repository, player = player,
                        onBack = { showFavorites = false },
                        onMessage = { message = it },
                        onOpenSong = { showSongDetail = true })
                    showHistory -> {
                        // 快照进页时的历史：在本页点播会把该歌顶到队首，
                        // 若直绑 history 列表会在手指下重排跳动。
                        val historySnapshot = remember { history }
                        val historyTimes = remember { repository.library.historyTimes() }
                        SongListPage(
                        title = "历史收听",
                        songs = historySnapshot,
                        repository = repository, player = player,
                        onBack = { showHistory = false },
                        onMessage = { message = it },
                        onOpenSong = { showSongDetail = true },
                        onRemove = { song ->
                            repository.library.removeHistory(song.key)
                            message = "已删除这条收听记录"
                        },
                        onRemoveLabel = "删除记录",
                        onClearAll = {
                            repository.library.clearHistory()
                            message = "历史收听已清空"
                        },
                        songMeta = { song ->
                            val at = historyTimes[song.key] ?: 0L
                            listOf(song.source,
                                if (at > 0) java.text.SimpleDateFormat(
                                    "MM-dd HH:mm", java.util.Locale.CHINA)
                                    .format(java.util.Date(at)) else "")
                                .filter { it.isNotBlank() }.joinToString(" · ")
                        })
                    }
                    showDaily -> SongListPage(
                        title = "每日推荐",
                        songs = dailySongs,
                        repository = repository, player = player,
                        onBack = { showDaily = false },
                        onMessage = { message = it },
                        onOpenSong = { showSongDetail = true })
                    openNas != null -> NasBrowsePage(
                        repository, player, openNas!!,
                        onBack = { openNas = null },
                        onMessage = { message = it },
                        onOpenSong = { showSongDetail = true })
                    showSearch -> SearchTab(
                        repository, player, onMessage = { message = it },
                        onGoSources = { goSources() },
                        onOpenSong = { showSongDetail = true },
                        onBack = { showSearch = false },
                        initialQuery = searchSeed)
                    showSheets -> SheetsPage(
                        sheets = sheets, loading = discoverLoading,
                        onOpenSheet = { openSheet = it },
                        onBack = { showSheets = false },
                        onGoSources = { goSources() })
                    openUserPlaylist != null -> {
                        val current = repository.library.playlists()
                            .firstOrNull { it.id == openUserPlaylist!!.id }
                        if (current == null) {
                            LaunchedEffect(Unit) { openUserPlaylist = null }
                        } else SongListPage(
                            title = current.title, songs = current.songs,
                            repository = repository, player = player,
                            onBack = { openUserPlaylist = null },
                            onMessage = { message = it },
                            onOpenSong = { showSongDetail = true },
                            onRemove = { song ->
                                repository.library.removeFromPlaylist(current.id, song.key)
                                openUserPlaylist = repository.library.playlists()
                                    .firstOrNull { it.id == current.id }
                                message = "已移出歌单"
                            })
                    }
                    tab == MusicZoneTab.DISCOVER -> DiscoverTab(
                        repository, player,
                        groups = groups, sheets = sheets,
                        chartSheet = chartSheet, chartSongs = chartSongs,
                        recommendSongs = recommendSongs,
                        dailySongs = dailySongs,
                        hasLocalRecommend = localRecommend.isNotEmpty(),
                        favorites = favorites, history = history,
                        loading = discoverLoading, note = discoverNote,
                        onReload = { discoverReload++ },
                        onOpenSheet = { openSheet = it },
                        onMessage = { message = it },
                        onGoSources = { goSources() },
                        onGoSearch = { word ->
                            searchSeed = word; showSearch = true
                        },
                        onOpenSong = { showSongDetail = true },
                        onOpenFavorites = { showFavorites = true },
                        onOpenHistory = { showHistory = true },
                        onOpenDaily = { showDaily = true },
                        onOpenCharts = { goTab(MusicZoneTab.CHARTS) },
                        onOpenSheets = { showSheets = true })
                    tab == MusicZoneTab.CHARTS -> ChartsPage(
                        groups = groups, loading = discoverLoading,
                        onOpenSheet = { openSheet = it },
                        onBack = { tab = MusicZoneTab.DISCOVER },
                        showBack = false,
                        onGoSources = { goSources() },
                        onReload = { discoverReload++ })
                    tab == MusicZoneTab.LIBRARY -> LibraryTab(
                        repository, player,
                        onOpenFavorites = { showFavorites = true },
                        onOpenPlaylist = { openUserPlaylist = it },
                        onMessage = { message = it })
                    tab == MusicZoneTab.MINE -> MineTab(
                        repository, player,
                        favoritesCount = favorites.size,
                        historyCount = history.size,
                        playlistsCount = userPlaylists.size,
                        onOpenFavorites = { showFavorites = true },
                        onOpenHistory = { showHistory = true },
                        onOpenLibrary = { goTab(MusicZoneTab.LIBRARY) },
                        onOpenNas = { openNas = it },
                        onMessage = { message = it })
                }
            }
            if (playerState.current != null && !showSongDetail) {
                MusicMiniBar(player, onOpen = { showSongDetail = true },
                    modifier = Modifier.padding(horizontal = YzSpace.page))
                Spacer(Modifier.height(10.dp))
            }
            // 专区自己的底栏常驻（子页里点任一页签先清子页再切页）。
            if (!showSongDetail) {
                MusicBottomBar(tab = tab, onSelect = { goTab(it) }, onExit = onExit)
            }
        }
        if (showSongDetail) {
            MusicSongDetailScreen(repository, player,
                onClose = { showSongDetail = false },
                onMessage = { message = it })
        }
    }
}

/**
 * 专区顶栏：与主页/推荐/HTML/设置同一 YzPageHeader（强调线+眉题+大标题，
 * 氛围光晕从根层透出），动作收进玻璃圆钮/胶囊；底栏仍是主页同款 dock。
 */
@Composable
private fun MusicZoneTopBar(
    onExit: () -> Unit,
    onSearch: () -> Unit,
    onSources: () -> Unit,
) {
    YzPageHeader(
        title = "音乐",
        modifier = Modifier.statusBarsPadding(),
        eyebrow = "音乐专区",
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 按频率排：返回主页/音源低频靠左，搜索高频贴右缘拇指热区。
            ZoneHeaderPill("返回主页", "arrow", onExit)
            YzIconButton("source", "音源管理", onClick = onSources)
            YzIconButton("search", "搜索歌曲", onClick = onSearch)
        }
    }
}

/**
 * 专区底栏：直接复用主页面 GlassBottomBar（居中悬浮玻璃 dock，
 * 跟随主题导航样式 liquid/frosted/minimal、同一高度与 NavLift 间距），
 * 不再自绘整宽实色条——用户反馈与主页底栏不匹配的根因就是两套实现。
 * 四页签 + 末位「返回主页」（分隔线隔开的退出动作，与阅读/短剧同口径）；
 * 子页打开时仍显示，点页签清子页切页（与 LX/InnerTune 同口径）。
 */
@Composable
private fun MusicBottomBar(
    tab: MusicZoneTab, onSelect: (MusicZoneTab) -> Unit,
    onExit: () -> Unit = {},
) {
    dev.yingzhou.app.ui.GlassBottomBar(
        selectedIndex = tab.ordinal,
        onSelect = { index ->
            if (index == MusicZoneTab.entries.size) onExit()
            else onSelect(MusicZoneTab.entries[index])
        },
        modifier = Modifier.navigationBarsPadding(),
        style = dev.yingzhou.app.ui.LocalThemeNavigation.current,
        music = true,
    )
}

/**
 * 「我的」页：收藏/最近/自建歌单真计数入口 + 音源管理 + 优先音质。
 * 原「音源」页签内容整体收进来，功能不丢、入口不假。
 */
@Composable
private fun MineTab(
    repository: MusicRepository, player: MusicPlayer,
    favoritesCount: Int, historyCount: Int, playlistsCount: Int,
    onOpenFavorites: () -> Unit, onOpenHistory: () -> Unit,
    onOpenLibrary: () -> Unit, onOpenNas: (NasServer) -> Unit,
    onMessage: (String) -> Unit,
) {
    val enabledCount = repository.enabledPlugins().size
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            // 计数只在各入口行出现一次，页头不再汇总重复一遍。
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                dev.yingzhou.app.ui.YzWakeMark(height = 22.dp)
                Text("我的音乐",
                    style = MaterialTheme.typography.titleLarge.copy(
                        letterSpacing = (-.3).sp),
                    fontWeight = FontWeight.Black)
                Text(if (enabledCount > 0) "音源 $enabledCount 已启用"
                    else "未导入音源",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MineEntryRow("heart-filled", "我的收藏",
                    "$favoritesCount 首喜欢的歌", onOpenFavorites)
                MineEntryRow("history", "历史收听",
                    "$historyCount 首，接着上次听", onOpenHistory)
                MineEntryRow("list", "我的歌单",
                    "$playlistsCount 个自建歌单", onOpenLibrary)
            }
        }
        item { MusicSourceSection(repository, onMessage) }
        item { NasMusicSection(repository, onMessage, onOpenNas) }
        item { QualitySection(repository, onMessage) }
        item { EqualizerSection(player, onMessage) }
    }
}

/**
 * 均衡器预设（与详情页同一入口口径）：选中即下发系统 Equalizer
 * 并持久化；未播放时首播生效，本机不支持时如实提示降级原声。
 */
@Composable
private fun EqualizerSection(player: MusicPlayer, onMessage: (String) -> Unit) {
    val playerState by player.state.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("均衡器", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(dev.yingzhou.app.music.EqualizerPresetPolicy.PRESETS,
                key = { it.name }) { preset ->
                YzChip(preset.name,
                    selected = playerState.equalizerPreset == preset.name,
                    onClick = {
                        if (player.setEqualizerPreset(preset.name)) {
                            onMessage(
                                if (player.state.value.equalizerFailed)
                                    "本机不支持均衡器，已保持原声"
                                else "均衡器：${preset.name}")
                        }
                    })
            }
        }
        if (playerState.equalizerFailed) {
            Text("本机不支持系统均衡器，当前为原声播放",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MineEntryRow(
    icon: String, title: String, subtitle: String, onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().musicGlassCard()
            .clickable { onClick() }
            .padding(horizontal = YzSpace.page, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).clip(MusicBowControl)
            .background(Brush.linearGradient(listOf(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.tertiaryContainer)))
            .musicGradientBorder(MusicBowControl),
            contentAlignment = Alignment.Center) {
            SvgIcon(icon, null, Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SvgIcon("chevron", "打开$title", Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QualitySection(repository: MusicRepository, onMessage: (String) -> Unit) {
    var quality by remember { mutableStateOf(repository.library.preferredQuality) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("优先音质", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(QUALITIES, key = { it }) { q ->
                dev.yingzhou.app.ui.YzChip(q, selected = quality == q, onClick = {
                    quality = q; repository.library.preferredQuality = q
                    onMessage("优先音质已设为 $q")
                })
            }
        }
    }
}

@Composable
private fun DiscoverTab(
    repository: MusicRepository, player: MusicPlayer,
    groups: List<MusicTopGroup>, sheets: List<MusicPlaylist>,
    chartSheet: MusicPlaylist?, chartSongs: List<MusicSong>,
    recommendSongs: List<MusicSong>, dailySongs: List<MusicSong>,
    hasLocalRecommend: Boolean,
    favorites: List<MusicSong>, history: List<MusicSong>,
    loading: Boolean, note: String,
    onReload: () -> Unit,
    onOpenSheet: (MusicPlaylist) -> Unit, onMessage: (String) -> Unit,
    onGoSources: () -> Unit,
    onGoSearch: (String) -> Unit,
    onOpenSong: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenDaily: () -> Unit = {},
    onOpenCharts: () -> Unit = {},
    onOpenSheets: () -> Unit = {},
) {
    val searchWords = remember { repository.library.searchHistory() }
    val enabledSourceCount = repository.enabledPlugins().size
    val chartCount = groups.sumOf { it.items.size }
    // 每日推荐由上层按当日种子从榜单池稳定抽 30 首，点开列表页
    // （可整队播放/逐首点播），同一天打开是同一份。
    val shortcuts = listOf(
        MusicShortcut("calendar", "每日推荐",
            if (dailySongs.isNotEmpty()) "今日 ${dailySongs.size} 首"
            else if (loading) "加载中…" else "暂无歌曲", 0) {
            if (dailySongs.isNotEmpty()) onOpenDaily()
            else onMessage(
                if (loading) "每日推荐还在加载，稍等一下"
                else "暂无可推荐的歌曲，先导入音源或听几首歌")
        },
        MusicShortcut("heart", "我的收藏", "${favorites.size} 首", 1, onOpenFavorites),
        MusicShortcut("history", "最近播放", "${history.size} 首", 2, onOpenHistory),
        MusicShortcut("chart", "排行榜",
            if (chartCount > 0) "$chartCount 个榜单"
            else if (loading) "加载中…" else "暂无榜单", 1, onOpenCharts),
        MusicShortcut("grid", "推荐歌单",
            if (sheets.isNotEmpty()) "${sheets.size} 个歌单"
            else if (loading) "加载中…" else "暂无歌单", 2, onOpenSheets),
        MusicShortcut("source", "音源",
            if (enabledSourceCount > 0) "$enabledSourceCount 个已启用"
            else "未导入，点此导入", 0, onGoSources),
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(key = "search-capsule") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SearchCapsule(
                    hint = searchWords.firstOrNull()
                        ?.let { "搜索：$it" } ?: "搜歌曲 / 歌手 / 歌单",
                    onClick = { onGoSearch("") },
                )
                if (searchWords.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(searchWords.take(8), key = { it }) { word ->
                            YzChip(word, selected = false,
                                onClick = { onGoSearch(word) })
                        }
                    }
                }
            }
        }
        item(key = "shortcuts") { ShortcutGrid(shortcuts) }
        // 今日主打横幅：第一张榜的真歌曲（或首个推荐歌单），整卡可播/可开。
        if (chartSongs.isNotEmpty() && chartSheet != null) {
            item(key = "hero") {
                MusicHeroBanner(
                    eyebrow = "今日主打 · ${chartSheet.title}",
                    title = chartSongs.first().title,
                    subtitle = listOf(chartSongs.first().artist,
                        chartSongs.first().album)
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    coverCandidates = listOf(chartSongs.first().cover,
                        dev.yingzhou.app.music.MusicCover
                            .fromRaw(chartSongs.first().raw)),
                    actionLabel = "播放榜单",
                ) { player.playQueue(chartSongs, 0); onOpenSong() }
            }
        } else if (sheets.isNotEmpty()) {
            item(key = "hero") {
                val sheet = sheets.first()
                MusicHeroBanner(
                    eyebrow = "推荐歌单",
                    title = sheet.title,
                    subtitle = listOf(sheet.source, sheet.description)
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    coverCandidates = listOf(sheet.cover),
                    actionLabel = "打开歌单",
                ) { onOpenSheet(sheet) }
            }
        }
        if (note.isNotBlank()) item(key = "note") {
            Box(Modifier.fillMaxWidth().musicGlassCard()) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SvgIcon("music-note", null, Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Text(note, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    if (enabledSourceCount == 0) {
                        TextButton(onClick = onGoSources) { Text("去导入音源") }
                    }
                    TextButton(onClick = onReload) { Text("刷新") }
                }
            }
        }
        if (loading) item(key = "loading") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ZoneLoadingRow("正在加载榜单与推荐…")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(4) {
                        Box(Modifier.width(118.dp).aspectRatio(1f)
                            .clip(MusicBowSmall)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow))
                    }
                }
            }
        }
        // 推荐歌单网格：首页预览 6 个，全部进子页。
        if (sheets.isNotEmpty()) {
            item(key = "sheets-title") {
                MusicSectionTitle(
                    "推荐歌单", "",
                    actionLabel = if (sheets.size > 6) "全部" else "",
                    onAction = onOpenSheets, index = "01",
                )
            }
            items(sheets.take(6).chunked(3),
                key = { row -> row.joinToString { it.id } }) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEachIndexed { index, sheet ->
                        Box(Modifier.weight(1f)) {
                            PlaylistCard(sheet, fill = true, accent = index + 1) {
                                onOpenSheet(sheet)
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        // 排行榜：先带名次的歌曲行（第一张榜真数据），再各分组榜单卡行预览。
        if (chartSongs.isNotEmpty() || groups.isNotEmpty()) {
            item(key = "charts-title") {
                MusicSectionTitle(
                    "排行榜", "",
                    actionLabel = if (groups.isNotEmpty()) "全部榜单" else "",
                    onAction = onOpenCharts, index = "02",
                )
            }
            if (chartSongs.isNotEmpty()) {
                item(key = "chart-ranked") {
                    Box(Modifier.fillMaxWidth().musicGlassCard()) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        chartSongs.take(5).forEachIndexed { index, song ->
                            RankedSongRow(
                                rank = index + 1, song = song,
                                isCurrent = player.state.value.current?.key == song.key,
                            ) {
                                player.playQueue(chartSongs, index); onOpenSong()
                            }
                            if (index < minOf(4, chartSongs.size - 1)) {
                                Spacer(Modifier.height(2.dp))
                            }
                        }
                        if (chartSheet != null) {
                            TextButton(
                                onClick = { onOpenSheet(chartSheet) },
                                modifier = Modifier.fillMaxWidth()
                                    .heightIn(min = 48.dp),
                            ) { Text("查看完整榜单") }
                        }
                    }
                    }
                }
            }
            groups.forEachIndexed { groupIndex, group ->
                item(key = "group:$groupIndex:${group.title}") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(group.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement =
                            Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(group.items.take(6),
                                key = { i, sheet -> "$i:${sheet.id}" }) { index, sheet ->
                                Box(Modifier.width(272.dp)) {
                                    ChartSheetRow(sheet, accent = index) {
                                        onOpenSheet(sheet)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // 为你推荐横滑（保留原有真数据口径）。
        if (recommendSongs.isNotEmpty()) {
            item(key = "recommend-title") {
                MusicSectionTitle(
                    "为你推荐",
                    MusicRecommend.subtitle(
                        hasLocalRecommend, chartSheet?.title.orEmpty()),
                    index = "03",
                )
            }
            item(key = "recommend-row") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(recommendSongs, key = { _, s -> s.key }) { index, song ->
                        RecommendSongCard(song) {
                            player.playQueue(recommendSongs, index); onOpenSong()
                        }
                    }
                }
            }
        }
        if (!loading && groups.isEmpty() && recommendSongs.isEmpty()) item(key = "empty") {
            InlineEmptyState(
                "榜单暂时没拿到",
                "网络恢复后点刷新；也可以先导入音源再搜歌播放。",
                icon = dev.yingzhou.app.ui.appGlyph("music-note"),
                actionLabel = "去导入音源", onAction = onGoSources,
            )
            TextButton(onClick = onReload,
                modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
        }
        if (history.isNotEmpty()) {
            item(key = "history-title") {
                MusicSectionTitle(
                    "最近播放", "",
                    actionLabel = "全部", onAction = onOpenHistory, index = "04",
                )
            }
            item(key = "history-list") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    history.take(5).forEachIndexed { index, song ->
                        SongRow(song, repository, player,
                            isCurrent = player.state.value.current?.key == song.key,
                            onPlay = { player.playQueue(history, index) },
                            onMessage = onMessage, onOpenDetail = onOpenSong)
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicSectionTitle(
    title: String, subtitle: String = "",
    actionLabel: String = "", onAction: (() -> Unit)? = null,
    index: String = "",
) {
    // 与主页 YzSectionHeader 同一层级：渐变锚点条 + titleMedium 粗体 +
    // 弱化副题同行 + 主色动作；页边距已由列表 contentPadding 给，不重复垫。
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap)) {
        // 夜航编号索引：01/02/03 大字领起区块，替代千篇一律的竖条。
        if (index.isNotBlank()) Text(index,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp),
            fontWeight = FontWeight.Black, color = colors.primary.copy(alpha = .45f),
            maxLines = 1)
        Text(title,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
            fontWeight = FontWeight.Black, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotBlank()) Text(subtitle,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
        // 水痕引线：标题到动作的渐隐发丝线（与 YzSectionHeader 同源）。
        Box(Modifier.weight(1f).height(1.dp).background(
            Brush.horizontalGradient(listOf(
                colors.primary.copy(alpha = .35f),
                colors.outlineVariant.copy(alpha = YzAlpha.hairline),
                Color.Transparent))))
        if (actionLabel.isNotBlank() && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(actionLabel)
                SvgIcon("chevron", null, Modifier.size(16.dp))
            }
        }
    }
}

/** 酷狗式顶部搜索胶囊：整条可点进搜索页，提示词用最近一次真搜索词。 */
@Composable
private fun SearchCapsule(hint: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().musicGlassCard(MusicBowControl)
            .clickable { onClick() }
            .padding(horizontal = YzSpace.page, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SvgIcon("search", null, Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(hint, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        Row(Modifier.clip(MusicBowControl)
            .background(dev.yingzhou.app.ui.yzSelectedBrush(
                MaterialTheme.colorScheme.primary))
            .border(1.dp, Color.White.copy(alpha = .28f), MusicBowControl)
            .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("搜索", style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

private data class MusicShortcut(
    val icon: String, val label: String, val sub: String,
    val accent: Int, val onClick: () -> Unit,
)

/** 快捷入口单行图标行（酷狗式）：6 入口一排，副字真计数收进无障碍标签。 */
@Composable
private fun ShortcutGrid(shortcuts: List<MusicShortcut>) {
    Row(Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween) {
        shortcuts.forEachIndexed { index, shortcut ->
            // 奇数格下沉 10dp，水面错落，不再一排齐平图标。
            Box(Modifier.weight(1f)
                .padding(top = if (index % 2 == 1) 10.dp else 0.dp)) {
                ShortcutCell(shortcut)
            }
        }
    }
}

@Composable
private fun ShortcutCell(shortcut: MusicShortcut) {
    val (container, onContainer) = when (shortcut.accent % 3) {
        0 -> MaterialTheme.colorScheme.primaryContainer to
            MaterialTheme.colorScheme.onPrimaryContainer
        1 -> MaterialTheme.colorScheme.secondaryContainer to
            MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.tertiaryContainer to
            MaterialTheme.colorScheme.onTertiaryContainer
    }
    Column(
        Modifier.fillMaxWidth().clip(MusicBowControl)
            .semantics { contentDescription = "${shortcut.label}，${shortcut.sub}" }
            .clickable { shortcut.onClick() }
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(50.dp)
            .shadow(YzElevation.card, MusicBowControl, clip = false,
                ambientColor = onContainer.copy(alpha = .25f),
                spotColor = onContainer.copy(alpha = .16f))
            .clip(MusicBowControl)
            .background(Brush.linearGradient(listOf(
                container, container.copy(alpha = .72f))))
            .musicGradientBorder(MusicBowControl),
            contentAlignment = Alignment.Center) {
            SvgIcon(shortcut.icon, "${shortcut.label}，${shortcut.sub}",
                Modifier.size(24.dp), tint = onContainer)
        }
        // 副字计数与下方各区块重复，只进无障碍标签（图标 contentDescription 已带）。
        Text(shortcut.label, style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

/** 今日主打横幅：渐变底 + 左文案/播放胶囊 + 右封面，数据全真。 */
@Composable
private fun MusicHeroBanner(
    eyebrow: String, title: String, subtitle: String,
    coverCandidates: List<String>, actionLabel: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier.fillMaxWidth()
            .shadow(YzElevation.raised, MusicBow, clip = false,
                ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .34f),
                spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .22f))
            .clip(MusicBow)
            .background(Brush.linearGradient(listOf(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.tertiaryContainer,
            )))
            .musicGradientBorder(MusicBow)
            .clickable { onClick() },
    ) {
        Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
            Color.White.copy(alpha = .14f), Color.Transparent,
            MaterialTheme.colorScheme.primary.copy(alpha = .07f)))))
        MusicWaterLines(Modifier.fillMaxWidth().height(84.dp)
            .align(Alignment.BottomEnd),
            MaterialTheme.colorScheme.onPrimaryContainer)
        Box(Modifier.padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(eyebrow, style = MaterialTheme.typography.labelMedium
                        .copy(letterSpacing = 1.6.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                        .copy(alpha = 0.75f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(title,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 27.sp, letterSpacing = (-.4).sp),
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                            .copy(alpha = 0.8f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(2.dp))
                Row(
                    Modifier.clip(MusicBowControl)
                        .background(dev.yingzhou.app.ui.yzSelectedBrush(
                            MaterialTheme.colorScheme.primary))
                        .border(1.dp, Color.White.copy(alpha = .28f),
                            MusicBowControl)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SvgIcon("play", null, Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onPrimary)
                    Text(actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Box(Modifier.size(112.dp)
                .shadow(YzElevation.raised, MusicBowSmall, clip = false,
                    ambientColor = Color.Black.copy(alpha = .35f),
                    spotColor = Color.Black.copy(alpha = .25f))
                .clip(MusicBowSmall)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .musicGradientBorder(MusicBowSmall),
                contentAlignment = Alignment.Center) {
                MusicCoverImage(coverCandidates, title,
                    Modifier.fillMaxSize()
                        .musicCoverFade(coverCandidates.firstOrNull().orEmpty()),
                    placeholderSize = 40.dp)
            }
        }
        }
    }
}

/** 排行榜带名次歌曲行：名次大字 + 封面 + 歌名/歌手，点按整榜队列播放。 */
@Composable
private fun RankedSongRow(
    rank: Int, song: MusicSong, isCurrent: Boolean, onClick: () -> Unit,
) {
    val rankColor = when (rank) {
        1 -> MaterialTheme.colorScheme.primary
        2 -> MaterialTheme.colorScheme.secondary
        3 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().clip(MusicBowSmall)
            .background(if (isCurrent) Brush.linearGradient(listOf(
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = .65f),
                    MaterialTheme.colorScheme.surfaceContainerHigh))
                else Brush.linearGradient(listOf(
                    Color.Transparent, Color.Transparent)))
            .clickable { onClick() }
            .heightIn(min = 70.dp)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(rank.toString().padStart(2, '0'),
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp),
            fontWeight = FontWeight.Black, color = rankColor,
            modifier = Modifier.width(42.dp))
        Box(Modifier.size(54.dp).clip(MusicBowSmall)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .musicGradientBorder(MusicBowSmall),
            contentAlignment = Alignment.Center) {
            MusicCoverImage(
                listOf(song.cover,
                    dev.yingzhou.app.music.MusicCover.fromRaw(song.raw)),
                song.title, Modifier.fillMaxSize().musicCoverFade(song.key),
                placeholderSize = 22.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface)
            Text(listOf(song.artist, song.album)
                .filter { it.isNotBlank() }.distinct().joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (song.durationSec > 0) {
            Text(formatDuration(song.durationSec * 1000L),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SvgIcon(if (isCurrent) "equalizer" else "play-circle",
            "播放${song.title}", Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.primary)
    }
}

/** 榜单卡行：封面/榜名块 + 榜名 + 来源与首数，点开完整榜单。 */
@Composable
private fun ChartSheetRow(
    sheet: MusicPlaylist, accent: Int, onClick: () -> Unit,
) {
    val gradient = when (accent % 3) {
        0 -> listOf(MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.secondaryContainer)
        1 -> listOf(MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.tertiaryContainer)
        else -> listOf(MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.primaryContainer)
    }
    Row(
        Modifier.fillMaxWidth().musicGlassCard()
            .clickable { onClick() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(54.dp).clip(MusicBowSmall).musicGradientBorder(MusicBowSmall)
            .background(Brush.linearGradient(gradient)),
            contentAlignment = Alignment.Center) {
            if (sheet.cover.isNotBlank()) {
                MusicCoverImage(listOf(sheet.cover), sheet.title,
                    Modifier.fillMaxSize().musicCoverFade(sheet.id),
                    placeholderSize = 24.dp)
            } else {
                SvgIcon("chart", null, Modifier.size(26.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(sheet.title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            val meta = listOf(
                sheet.source,
                if (sheet.songCount > 0) "${sheet.songCount} 首" else "",
                sheet.description.takeIf { it != sheet.title }.orEmpty(),
            ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        SvgIcon("chevron", "打开${sheet.title}", Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SubPageHeader(
    title: String, subtitle: String, onBack: () -> Unit,
    showBack: Boolean = true,
) {
    // 子页头与专区大标题分级：玻璃返回圆钮 + titleLarge + 弱化副题，
    // 左缘与列表页边距对齐（返回钮 48dp 内图标居中，标题不贴边）。
    Row(Modifier.fillMaxWidth()
        .padding(start = YzSpace.page - 12.dp, end = YzSpace.page, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showBack) YzIconButton("arrow", "返回发现页", onClick = onBack)
        else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 排行榜全部子页：各分组全部榜单卡行，与首页共用同一份 groups 数据。 */
@Composable
private fun ChartsPage(
    groups: List<MusicTopGroup>, loading: Boolean,
    onOpenSheet: (MusicPlaylist) -> Unit, onBack: () -> Unit,
    onGoSources: () -> Unit, onReload: () -> Unit,
    /** 作为底栏页签时不显示返回箭头（底栏本身就是导航）。 */
    showBack: Boolean = true,
) {
    Column(Modifier.fillMaxSize()) {
        SubPageHeader("排行榜",
            if (groups.isNotEmpty()) "共 ${groups.sumOf { it.items.size }} 个榜单"
            else "", onBack, showBack = showBack)
        if (loading) ZoneLoadingRow("正在加载榜单…")
        if (!loading && groups.isEmpty()) {
            InlineEmptyState(
                "榜单暂时没拿到",
                "网络恢复后点重试；也可以先导入音源再搜歌播放。",
                icon = dev.yingzhou.app.ui.appGlyph("chart"),
                actionLabel = "去导入音源", onAction = onGoSources,
                modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp),
            )
            TextButton(onClick = onReload,
                modifier = Modifier.padding(horizontal = YzSpace.page)
                    .heightIn(min = 48.dp)) { Text("重试") }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            groups.forEachIndexed { groupIndex, group ->
                item(key = "charts-group:$groupIndex:${group.title}") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(group.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        group.items.forEachIndexed { index, sheet ->
                            ChartSheetRow(sheet, accent = index) {
                                onOpenSheet(sheet)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 推荐歌单全部子页：3 列网格，与首页共用同一份 sheets 数据。 */
@Composable
private fun SheetsPage(
    sheets: List<MusicPlaylist>, loading: Boolean,
    onOpenSheet: (MusicPlaylist) -> Unit, onBack: () -> Unit,
    onGoSources: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        SubPageHeader("推荐歌单",
            if (sheets.isNotEmpty()) "共 ${sheets.size} 个 · 来自已导入音源"
            else "", onBack)
        if (loading) ZoneLoadingRow("正在加载歌单…")
        if (!loading && sheets.isEmpty()) {
            InlineEmptyState(
                "暂无推荐歌单",
                "已导入音源没有返回推荐歌单，可去「我的」页音源管理检查，或用搜索找歌。",
                icon = dev.yingzhou.app.ui.appGlyph("grid"),
                actionLabel = "去音源管理", onAction = onGoSources,
                modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp),
            )
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(sheets.chunked(3),
                key = { row -> row.joinToString { it.id } }) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEachIndexed { index, sheet ->
                        Box(Modifier.weight(1f)) {
                            PlaylistCard(sheet, fill = true, accent = index + 1) {
                                onOpenSheet(sheet)
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun RecommendSongCard(song: MusicSong, onClick: () -> Unit) {
    Column(Modifier.width(104.dp).clip(MusicBowSmall)
        .clickable { onClick() },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)
            .shadow(YzElevation.raised, MusicBowSmall, clip = false,
                ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .28f),
                spotColor = Color.Black.copy(alpha = .28f))
            .clip(MusicBowSmall)
            .background(Brush.linearGradient(listOf(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.tertiaryContainer,
            )))
            .musicGradientBorder(MusicBowSmall),
            contentAlignment = Alignment.Center) {
            MusicCoverImage(
                listOf(song.cover,
                    dev.yingzhou.app.music.MusicCover.fromRaw(song.raw)),
                song.title, Modifier.fillMaxSize().musicCoverFade(song.key),
                placeholderSize = 36.dp)
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)
                .size(36.dp).clip(MusicBowControl)
                .background(dev.yingzhou.app.ui.yzSelectedBrush(
                    MaterialTheme.colorScheme.primary))
                .border(1.dp, Color.White.copy(alpha = .28f), MusicBowControl),
                contentAlignment = Alignment.Center) {
                SvgIcon("play", "播放", Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Text(song.title, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text(song.artist.ifBlank { song.album },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlaylistCard(
    sheet: MusicPlaylist, fill: Boolean = false, accent: Int = 0,
    onClick: () -> Unit,
) {
    val gradient = when (accent % 3) {
        0 -> listOf(MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.secondaryContainer)
        1 -> listOf(MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.tertiaryContainer)
        else -> listOf(MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.primaryContainer)
    }
    Column(Modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier.width(132.dp))
        .clip(MusicBowSmall)
        .clickable { onClick() },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)
            .shadow(YzElevation.raised, MusicBowSmall, clip = false,
                ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .26f),
                spotColor = Color.Black.copy(alpha = .26f))
            .clip(MusicBowSmall)
            .background(Brush.linearGradient(gradient))
            .musicGradientBorder(MusicBowSmall),
            contentAlignment = Alignment.Center) {
            if (sheet.cover.isNotBlank()) {
                MusicCoverImage(listOf(sheet.cover), sheet.title,
                    Modifier.fillMaxSize().musicCoverFade(sheet.id),
                    placeholderSize = 30.dp)
                Box(Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(
                        Color.Transparent,
                        MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f),
                    ))))
            } else {
                // 无封面占位只给图标+水痕：榜名已在卡下，不重复大字。
                MusicWaterLines(Modifier.fillMaxWidth().height(56.dp)
                    .align(Alignment.BottomEnd),
                    MaterialTheme.colorScheme.onPrimaryContainer)
                SvgIcon("music-note", null, Modifier.size(34.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            // 角标是「打开歌单」不是播放：点卡进详情，播放全部在详情里。
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)
                .size(36.dp).clip(MusicBowControl)
                .background(dev.yingzhou.app.ui.yzSelectedBrush(
                    MaterialTheme.colorScheme.primary))
                .border(1.dp, Color.White.copy(alpha = .28f), MusicBowControl),
                contentAlignment = Alignment.Center) {
                SvgIcon("list", "打开${sheet.title}", Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Text(sheet.title, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        val meta = listOf(
            sheet.source,
            if (sheet.songCount > 0) "${sheet.songCount} 首" else "",
        ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(meta, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SearchTab(
    repository: MusicRepository, player: MusicPlayer,
    onMessage: (String) -> Unit, onGoSources: () -> Unit,
    onOpenSong: () -> Unit = {},
    onBack: () -> Unit = {},
    /** 首页搜索胶囊下最近搜索词点按带入，进页即真搜索。 */
    initialQuery: String = "",
) {
    var query by remember { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<MusicSong>>(emptyList()) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(1) }
    var lastQuery by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun doSearch(q: String) {
        val text = q.trim(); if (text.isBlank() || searching) return
        searching = true; searched = true; page = 1; lastQuery = text
        scope.launch {
            // 异常不能让 searching 永 true 卡死搜索键。
            try {
                repository.library.recordSearch(text)
                val (songs, errs) = repository.search(text)
                results = songs.distinctBy { it.key }; errors = errs
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { errors = listOf("搜索失败：" + dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "网络异常")) }
            finally { searching = false }
        }
    }
    LaunchedEffect(Unit) {
        if (initialQuery.isNotBlank()) doSearch(initialQuery)
    }
    fun loadMore() {
        if (searching || lastQuery.isBlank()) return
        searching = true
        scope.launch {
            try {
                val (songs, errs) = repository.search(lastQuery, page + 1)
                if (songs.isNotEmpty()) {
                    page += 1
                    results = (results + songs).distinctBy { it.key }
                } else if (errs.isEmpty()) {
                    errors = listOf("没有更多结果了")
                } else errors = errs
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { errors = listOf("加载更多失败：" + dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "网络异常")) }
            finally { searching = false }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            YzIconButton("arrow", "返回发现页", onClick = onBack)
            Text("搜索",
                style = MaterialTheme.typography.titleLarge.copy(
                    letterSpacing = (-.3).sp),
                fontWeight = FontWeight.Black)
        }
        OutlinedTextField(query, { query = it },
            placeholder = { Text("搜歌曲 / 歌手 / 专辑") },
            leadingIcon = {
                SvgIcon("search", null, Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            singleLine = true, shape = MusicBowControl,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor =
                    MaterialTheme.colorScheme.surfaceContainerLow,
                focusedContainerColor =
                    MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedBorderColor = Color.Transparent),
            trailingIcon = {
                IconButton(onClick = { doSearch(query) }, enabled = !searching) {
                    SvgIcon("search", "搜索", Modifier.size(22.dp))
                }
            },
            modifier = Modifier.fillMaxWidth())
        val history = repository.library.searchHistory()
        if (history.isNotEmpty() && results.isEmpty() && !searching) {
            Text("最近搜索", style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(history, key = { it }) { word ->
                    YzChip(word, selected = false, onClick = { query = word; doSearch(word) })
                }
            }
        }
        if (searching) ZoneLoadingRow("正在跨音源搜索…")
        errors.forEach { error ->
            Text(dev.yingzhou.app.music.MusicErrorHumanizer
                    .humanize(error.substringAfter("：", error)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
        if (searched && !searching && results.isEmpty()) {
            InlineEmptyState(
                if (errors.isEmpty()) "没有搜到" else "音源暂不可用",
                if (errors.isEmpty()) "换个关键词试试。" else repository.noSourceHint(),
                icon = dev.yingzhou.app.ui.appGlyph("search"),
                actionLabel = "去音源管理", onAction = onGoSources,
            )
        }
        if (results.isNotEmpty()) {
            Text("找到 ${results.size} 首",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(results, key = { _, song -> song.key }) { index, song ->
                SongRow(song, repository, player,
                    isCurrent = player.state.value.current?.key == song.key,
                    onPlay = { player.playQueue(results, index) },
                    onMessage = onMessage, onOpenDetail = onOpenSong)
            }
            if (results.isNotEmpty()) item(key = "more") {
                dev.yingzhou.app.ui.YzTonalButton(
                    if (searching) "加载中…" else "加载更多",
                    { loadMore() }, Modifier.fillMaxWidth(),
                    enabled = !searching)
            }
        }
    }
}

@Composable
private fun LibraryTab(
    repository: MusicRepository, player: MusicPlayer,
    onOpenFavorites: () -> Unit, onOpenPlaylist: (UserPlaylist) -> Unit,
    onMessage: (String) -> Unit,
) {
    // 随本地库变更代次刷新：其他入口收藏/加歌单后本页数量与列表同步。
    val libraryChanges by repository.library.changes.collectAsStateWithLifecycle()
    var playlists by remember(libraryChanges) {
        mutableStateOf(repository.library.playlists()) }
    var showCreate by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    val favorites = remember(libraryChanges) { repository.library.favorites() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            // 收藏主卡：渐变横幅（酷我「我喜欢」式），整卡进收藏列表。
            Box(Modifier.fillMaxWidth()
                .shadow(YzElevation.raised, MusicBow, clip = false,
                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .32f),
                    spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .20f))
                .clip(MusicBow)
                .background(Brush.linearGradient(listOf(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.secondaryContainer)))
                .musicGradientBorder(MusicBow)
                .clickable { onOpenFavorites() }.padding(18.dp)) {
                MusicWaterLines(Modifier.fillMaxWidth().height(64.dp)
                    .align(Alignment.BottomEnd),
                    MaterialTheme.colorScheme.onPrimaryContainer)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(52.dp).clip(MusicBowControl)
                        .background(dev.yingzhou.app.ui.yzSelectedBrush(
                            MaterialTheme.colorScheme.primary))
                        .border(1.dp, Color.White.copy(alpha = .28f),
                            MusicBowControl),
                        contentAlignment = Alignment.Center) {
                        SvgIcon("heart-filled", null, Modifier.size(26.dp),
                            tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("我的收藏",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme
                                .onPrimaryContainer)
                        Text("${favorites.size} 首喜欢的歌",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onPrimaryContainer.copy(alpha = 0.8f))
                    }
                    SvgIcon("chevron", "打开我的收藏", Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("我的歌单", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { showCreate = true }) { Text("新建歌单") }
            }
        }
        if (playlists.isEmpty()) item {
            InlineEmptyState(
                "暂无自建歌单", "在歌曲菜单里「加入歌单」，或先新建一个。",
                icon = dev.yingzhou.app.ui.appGlyph("list"),
                actionLabel = "新建歌单", onAction = { showCreate = true },
            )
        }
        // 自建歌单双列封面网格（不再单列长条）。
        items(playlists.chunked(2),
            key = { row -> row.joinToString { it.id } }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { playlist ->
                    Column(Modifier.weight(1f).clip(MusicBowSmall)
                        .clickable { onOpenPlaylist(playlist) },
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1.35f)
                            .shadow(YzElevation.raised, MusicBowSmall, clip = false,
                                ambientColor = MaterialTheme.colorScheme.primary
                                    .copy(alpha = .26f),
                                spotColor = Color.Black.copy(alpha = .26f))
                            .clip(MusicBowSmall)
                            .background(Brush.linearGradient(listOf(
                                MaterialTheme.colorScheme
                                    .secondaryContainer,
                                MaterialTheme.colorScheme
                                    .tertiaryContainer)))
                            .musicGradientBorder(MusicBowSmall),
                            contentAlignment = Alignment.Center) {
                            MusicCoverImage(
                                MusicCover.collectionCandidates(
                                    null, playlist.songs),
                                playlist.title,
                                Modifier.fillMaxSize()
                                    .musicCoverFade(playlist.id),
                                placeholderSize = 32.dp)
                            Box(Modifier.align(Alignment.BottomEnd)
                                .padding(8.dp).size(36.dp).clip(MusicBowControl)
                                .background(dev.yingzhou.app.ui.yzSelectedBrush(
                                    MaterialTheme.colorScheme.primary))
                                .border(1.dp, Color.White.copy(alpha = .28f),
                                    MusicBowControl),
                                contentAlignment = Alignment.Center) {
                                SvgIcon("list", "打开${playlist.title}",
                                    Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                        Text(playlist.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${playlist.songs.size} 首",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                repository.library.deletePlaylist(playlist.id)
                                playlists = repository.library.playlists()
                                onMessage("歌单已删除")
                            }, colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error)) {
                                Text("删除") }
                        }
                    }
                }
                repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if (showCreate) {
        AlertDialog(onDismissRequest = { showCreate = false },
            title = { Text("新建歌单") },
            text = {
                OutlinedTextField(newTitle, { newTitle = it }, label = { Text("歌单名") },
                    singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newTitle.isNotBlank()) {
                        repository.library.createPlaylist(newTitle)
                        playlists = repository.library.playlists()
                        newTitle = ""; showCreate = false
                        onMessage("歌单已创建")
                    }
                }) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("取消") }
            })
    }
}


/** 歌单/榜单详情封面头（酷我式）：渐变底+封面+标题元信息+播放全部胶囊。 */
@Composable
private fun MusicListHero(
    title: String, subtitle: String, count: Int,
    coverCandidates: List<String>,
    onBack: () -> Unit, onPlayAll: (() -> Unit)?,
) {
    Box(Modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 8.dp)
        .shadow(YzElevation.raised, MusicBow, clip = false,
            ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .34f),
            spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .22f))
        .clip(MusicBow)
        .background(Brush.linearGradient(listOf(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.tertiaryContainer)))
        .musicGradientBorder(MusicBow)) {
        Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
            Color.White.copy(alpha = .13f), Color.Transparent,
            MaterialTheme.colorScheme.primary.copy(alpha = .07f)))))
        MusicWaterLines(Modifier.fillMaxWidth().height(80.dp)
            .align(Alignment.BottomEnd),
            MaterialTheme.colorScheme.onPrimaryContainer)
        Box(Modifier.padding(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(88.dp)
                    .shadow(YzElevation.raised, MusicBowSmall, clip = false,
                        ambientColor = Color.Black.copy(alpha = .35f),
                        spotColor = Color.Black.copy(alpha = .25f))
                    .clip(MusicBowSmall)
                    .background(MaterialTheme.colorScheme
                        .surfaceContainerHigh)
                    .musicGradientBorder(MusicBowSmall),
                    contentAlignment = Alignment.Center) {
                    MusicCoverImage(coverCandidates, title,
                        Modifier.fillMaxSize()
                            .musicCoverFade(coverCandidates.firstOrNull().orEmpty()),
                        placeholderSize = 34.dp)
                }
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    if (subtitle.isNotBlank()) {
                        Text(subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onPrimaryContainer.copy(alpha = 0.8f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(if (count > 0) "共 $count 首" else "加载中…",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                            .copy(alpha = 0.75f))
                }
            }
            // 按键按频率排：返回低频靠左，播放全部拉满右下拇指热区、高 52。
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = onBack,
                    modifier = Modifier.heightIn(min = 52.dp)) {
                    SvgIcon("arrow", null, Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.width(4.dp))
                    Text("返回", color = MaterialTheme.colorScheme
                        .onPrimaryContainer)
                }
                if (onPlayAll != null) {
                    Row(Modifier.weight(1f)
                        .shadow(YzElevation.card, MusicBowControl, clip = false,
                            ambientColor = MaterialTheme.colorScheme.primary
                                .copy(alpha = .40f),
                            spotColor = MaterialTheme.colorScheme.primary
                                .copy(alpha = .26f))
                        .clip(MusicBowControl)
                        .background(dev.yingzhou.app.ui.yzSelectedBrush(
                            MaterialTheme.colorScheme.primary))
                        .border(1.dp, Color.White.copy(alpha = .28f),
                            MusicBowControl)
                        .clickable { onPlayAll() }
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center) {
                        SvgIcon("play", null, Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(7.dp))
                        Text("播放全部",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
        }
    }
}
@Composable
private fun SheetDetail(
    repository: MusicRepository, player: MusicPlayer, sheet: MusicPlaylist,
    onBack: () -> Unit, onMessage: (String) -> Unit,
    onOpenSong: () -> Unit = {},
) {
    val sheetKey = sheet.pluginId + "|" + sheet.id
    var songs by remember(sheetKey) { mutableStateOf<List<MusicSong>>(emptyList()) }
    var loading by remember(sheetKey) { mutableStateOf(true) }
    var error by remember(sheetKey) { mutableStateOf("") }
    var reload by remember(sheetKey) { mutableIntStateOf(0) }
    var page by remember(sheetKey) { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(sheetKey, reload) {
        loading = true; error = ""; page = 1
        try {
            songs = repository.sheetSongs(sheet).distinctBy { it.key }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            error = dev.yingzhou.app.music.MusicErrorHumanizer
                .humanize(e.message)
        } finally { loading = false }
    }
    fun loadMoreSheet() {
        if (loading) return
        loading = true
        scope.launch {
            try {
                val more = repository.sheetSongs(sheet, page + 1)
                if (more.isNotEmpty()) {
                    page += 1
                    songs = (songs + more).distinctBy { it.key }
                } else onMessage("没有更多歌曲了")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                onMessage(dev.yingzhou.app.music.MusicErrorHumanizer
                    .humanize(e.message))
            } finally { loading = false }
        }
    }
    Column(Modifier.fillMaxSize()) {
        MusicListHero(
            title = sheet.title,
            subtitle = listOf(sheet.source,
                sheet.description.takeIf { it != sheet.title }.orEmpty())
                .filter { it.isNotBlank() }.distinct().joinToString(" · "),
            count = songs.size,
            coverCandidates = MusicCover.collectionCandidates(
                sheet.cover, songs),
            onBack = onBack,
            onPlayAll = if (songs.isNotEmpty())
                ({ player.playQueue(songs, 0) }) else null,
        )
        if (loading) ZoneLoadingRow("正在加载歌曲…")
        if (error.isNotBlank()) Surface(
            Modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 8.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = MusicBowCard) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(error, Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { reload++ }) { Text("重试") }
            }
        }
        if (!loading && error.isBlank() && songs.isEmpty()) {
            InlineEmptyState("这个榜单暂时没有歌", "换个榜单看看，或稍后重试。",
                icon = dev.yingzhou.app.ui.appGlyph("music-note"),
                actionLabel = "重试", onAction = { reload++ },
                modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp))
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(songs, key = { _, song -> song.key }) { index, song ->
                SongRow(song, repository, player,
                    isCurrent = player.state.value.current?.key == song.key,
                    onPlay = { player.playQueue(songs, index) },
                    onMessage = onMessage, onOpenDetail = onOpenSong)
            }
            if (songs.isNotEmpty()) item(key = "sheet-more") {
                dev.yingzhou.app.ui.YzTonalButton(
                    if (loading) "加载中…" else "加载更多",
                    { loadMoreSheet() }, Modifier.fillMaxWidth(),
                    enabled = !loading)
            }
        }
    }
}

@Composable
private fun SongListPage(
    title: String, songs: List<MusicSong>,
    repository: MusicRepository, player: MusicPlayer,
    onBack: () -> Unit, onMessage: (String) -> Unit,
    onOpenSong: () -> Unit = {},
    onRemove: ((MusicSong) -> Unit)? = null,
    onRemoveLabel: String = "移出歌单",
    /** 历史收听清空（10 条）。 */
    onClearAll: (() -> Unit)? = null,
    songMeta: ((MusicSong) -> String)? = null,
    /** 收藏页取消收藏后该行立即消失，不等退出重进。 */
    removeOnUnfavorite: Boolean = false,
) {
    var visibleSongs by remember(songs) { mutableStateOf(songs) }
    Column(Modifier.fillMaxSize()) {
        MusicListHero(
            title = title,
            subtitle = "",
            count = visibleSongs.size,
            coverCandidates = MusicCover.collectionCandidates(
                null, visibleSongs),
            onBack = onBack,
            onPlayAll = if (visibleSongs.isNotEmpty())
                ({ player.playQueue(visibleSongs, 0) }) else null,
        )
        if (onClearAll != null && visibleSongs.isNotEmpty()) {
            Row(Modifier.fillMaxWidth()
                .padding(horizontal = YzSpace.page, vertical = 4.dp),
                horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {
                    onClearAll(); visibleSongs = emptyList()
                }) { Text("清空历史") }
            }
        }
        if (visibleSongs.isEmpty()) {
            InlineEmptyState(
                "暂无歌曲", "去榜单或搜索里点一首，这里就会有歌了。",
                icon = dev.yingzhou.app.ui.appGlyph("headphones"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                actionLabel = "返回去找歌", onAction = onBack,
            )
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(visibleSongs, key = { _, song -> song.key }) { index, song ->
                SongRow(song, repository, player,
                    isCurrent = player.state.value.current?.key == song.key,
                    onPlay = { player.playQueue(visibleSongs, index) },
                    onMessage = onMessage, onOpenDetail = onOpenSong,
                    onFavoriteChanged = if (removeOnUnfavorite) {
                        { fav -> if (!fav) visibleSongs =
                            visibleSongs.filterNot { it.key == song.key } }
                    } else null,
                    onRemove = onRemove?.let { remove -> {
                        remove(song)
                        visibleSongs = visibleSongs.filterNot { it.key == song.key }
                    } },
                    onRemoveLabel = onRemoveLabel,
                    metaText = songMeta?.invoke(song).orEmpty())
            }
        }
    }
}

@Composable
fun SongRow(
    song: MusicSong, repository: MusicRepository, player: MusicPlayer,
    isCurrent: Boolean, onPlay: () -> Unit, onMessage: (String) -> Unit,
    onRemove: (() -> Unit)? = null,
    onRemoveLabel: String = "移出歌单",
    onFavoriteChanged: ((Boolean) -> Unit)? = null,
    metaText: String = "",
    /** 点歌曲进歌曲详情（队列内点歌不传，只切歌不重复打开）。 */
    onOpenDetail: (() -> Unit)? = null,
) {
    val libraryChanges by repository.library.changes.collectAsStateWithLifecycle()
    var favorite by remember(song.key, libraryChanges) {
        mutableStateOf(repository.library.isFavorite(song))
    }
    var showMenu by remember { mutableStateOf(false) }
    // 列表封面懒补：自带封面为空/死链时按仓储候选链补图
    // （酷我 rid_pic 等），收藏/历史旧歌也不再一片占位。
    var resolvedCover by remember(song.key) {
        mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(song.key) {
        if (song.cover.isBlank() &&
            dev.yingzhou.app.music.MusicCover.fromRaw(song.raw).isBlank()) {
            resolvedCover = runCatching {
                repository.coverCandidates(song) }.getOrDefault(emptyList())
        }
    }
    Row(Modifier.fillMaxWidth().clip(MusicBowSmall)
        .background(if (isCurrent) Brush.linearGradient(listOf(
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = .65f),
                MaterialTheme.colorScheme.surfaceContainerHigh))
            else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
        .clickable { onPlay(); onOpenDetail?.invoke() }
        .heightIn(min = 72.dp)
        .padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(56.dp).clip(MusicBowSmall)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .musicGradientBorder(MusicBowSmall),
            contentAlignment = Alignment.Center) {
            MusicCoverImage(
                if (isCurrent) player.state.value.coverCandidates
                    .ifEmpty { listOf(song.cover) }
                else resolvedCover.ifEmpty {
                    listOf(song.cover,
                        dev.yingzhou.app.music.MusicCover.fromRaw(song.raw))
                },
                song.title, Modifier.fillMaxSize().musicCoverFade(song.key),
                placeholderSize = 24.dp,
                onCandidateFailed = if (isCurrent) player::onCoverFailed
                    else null)
            if (isCurrent) {
                Box(Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center) {
                    SvgIcon(if (player.state.value.wantPlay) "pause" else "play",
                        null, Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface)
            // metaText 可能已带 source（历史页），distinct 去重不再出现两次。
            Text(listOf(song.artist, song.album, song.source, metaText)
                .filter { it.isNotBlank() }.distinct().joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (song.durationSec > 0) {
            Text(formatDuration(song.durationSec * 1000L),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = { showMenu = true }) {
                SvgIcon("more", "更多", Modifier.size(22.dp))
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(text = { Text("立即播放") }, onClick = {
                    showMenu = false; onPlay()
                })
                if (onOpenDetail != null) {
                    DropdownMenuItem(text = { Text("歌曲详情 / 歌词") }, onClick = {
                        showMenu = false; onPlay(); onOpenDetail()
                    })
                }
                DropdownMenuItem(text = { Text("下一首播放") }, onClick = {
                    showMenu = false; player.playNext(song)
                    onMessage("已设为下一首：${song.title}")
                })
                DropdownMenuItem(text = { Text("加入播放队列") }, onClick = {
                    showMenu = false
                    onMessage(if (player.addToQueue(song)) "已加入队列"
                        else "队列里已有这首")
                })
                val playlists = repository.library.playlists()
                playlists.forEach { playlist ->
                    DropdownMenuItem(
                        text = { Text("加入歌单：${playlist.title}") },
                        onClick = {
                            showMenu = false
                            val added = repository.library.addToPlaylist(playlist.id, song)
                            onMessage(if (added) "已加入「${playlist.title}」"
                                      else "歌单里已有这首")
                        })
                }
                if (playlists.isEmpty()) {
                    DropdownMenuItem(text = { Text("加入歌单（先新建）") },
                        onClick = {
                            showMenu = false
                            onMessage("先到底栏「歌单」页新建歌单，再回来加入")
                        })
                }
                if (onRemove != null) {
                    DropdownMenuItem(text = { Text(onRemoveLabel) }, onClick = {
                        showMenu = false; onRemove()
                    })
                }
            }
        }
        IconButton(onClick = {
            favorite = repository.library.toggleFavorite(song)
            onFavoriteChanged?.invoke(favorite)
            onMessage(if (favorite) "已收藏" else "已取消收藏")
        }, modifier = Modifier.clip(MusicBowControl)
            .background(if (favorite) MaterialTheme.colorScheme
                .primaryContainer.copy(alpha = .65f) else Color.Transparent)) {
            SvgIcon(if (favorite) "heart-filled" else "heart",
                if (favorite) "取消收藏" else "收藏", Modifier.size(22.dp),
                tint = if (favorite) MaterialTheme.colorScheme.primary
                       else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 专区内迷你播放条：点开进歌曲详情，上一首/暂停/下一首齐全。 */
@Composable
fun MusicMiniBar(player: MusicPlayer, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val state by player.state.collectAsStateWithLifecycle()
    val song = state.current ?: return
    // 迷你条与底栏 dock 同为悬浮玻璃面（YzRadius.dock），不再是实色 Card。
    Box(modifier.fillMaxWidth()
        .shadow(YzElevation.raised, MusicBow, clip = false,
            ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .38f),
            spotColor = Color.Black.copy(alpha = .30f))
        .clip(MusicBow)
        .background(Brush.linearGradient(listOf(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = .62f),
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .96f))))
        .musicGradientBorder(MusicBow)
        .clickable { onOpen() }) {
        MusicWaterLines(Modifier.fillMaxWidth().height(44.dp)
            .align(Alignment.BottomEnd), MaterialTheme.colorScheme.primary)
        Column {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(54.dp).clip(MusicBowSmall)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .musicGradientBorder(MusicBowSmall),
                    contentAlignment = Alignment.Center) {
                    MusicCoverImage(
                        state.coverCandidates
                            .ifEmpty { listOf(song.cover, state.coverUrl) },
                        song.title, Modifier.fillMaxSize().musicCoverFade(song.key),
                        placeholderIcon = "headphones", placeholderSize = 22.dp,
                        onCandidateFailed = player::onCoverFailed)
                }
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // 底栏带当前歌词行：有歌词显歌词，无则退歌手，错误优先。
                    Text(state.error.ifBlank {
                        state.lyricLines.getOrNull(state.lyricIndex)?.text
                            ?.takeIf { it.isNotBlank() } ?: song.artist },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.error.isNotBlank())
                            MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { player.previous() },
                    modifier = Modifier.size(48.dp)) {
                    SvgIcon("previous", "上一首", Modifier.size(24.dp))
                }
                // 圆形主色暂停钮（酷狗式），加载中转圈不换位。
                FilledIconButton(onClick = { player.togglePlay() },
                    modifier = Modifier.size(56.dp)
                        .shadow(YzElevation.raised, CircleShape, clip = false,
                            ambientColor = MaterialTheme.colorScheme.primary
                                .copy(alpha = .45f),
                            spotColor = MaterialTheme.colorScheme.primary
                                .copy(alpha = .30f)),
                    shape = CircleShape) {
                    if (state.isLoading && state.wantPlay) {
                        CircularProgressIndicator(Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp)
                    } else {
                        SvgIcon(if (state.wantPlay) "pause" else "play",
                            if (state.wantPlay) "暂停" else "播放",
                            Modifier.size(26.dp))
                    }
                }
                IconButton(onClick = { player.next() },
                    modifier = Modifier.size(48.dp)) {
                    SvgIcon("next", "下一首", Modifier.size(24.dp))
                }
            }
            if (state.durationMs > 0) {
                LinearProgressIndicator(
                    progress = { (state.positionMs.toFloat() / state.durationMs)
                        .coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 28.dp).height(2.dp))
            }
        }
    }
}

/** 播放/列表时长：m:ss，超一小时 h:mm:ss（与 MusicDetailRules 口径一致；
 *  0 仍显示 0:00，进度条左端需要真实零点，不用 --:--）。 */
fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val sec = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec)
    else "%d:%02d".format(m, sec)
}
