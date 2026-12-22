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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.YzPageHeader
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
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

/**
 * 音乐区本地 chip（优化24 对齐 10/11 口径）：选中只染 1.5dp 主色描边
 * + 圆点 + 微 tint，不整面平涂主色；未选中静默玻璃发丝描边。
 * 共享 YzChip 选中仍是平涂面，音乐区先按新口径走，不动共享文件
 * （21 并行施工中）。
 */
@Composable
internal fun MusicChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier
            .then(if (onClick != null)
                Modifier.minimumInteractiveComponentSize() else Modifier)
            .clip(MusicBowControl)
            .background(if (selected)
                c.primary.copy(alpha = .10f)
            else c.surfaceContainerHigh.copy(alpha = .55f))
            .border(if (selected) 1.5.dp else 1.dp,
                if (selected) c.primary
                else c.outlineVariant.copy(alpha = YzAlpha.hairline),
                MusicBowControl)
            .then(if (onClick != null) Modifier
                .semantics { this.selected = selected }
                .clickable(role = Role.Button, enabled = enabled,
                    onClick = onClick) else Modifier)
            .heightIn(min = 38.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (selected) Box(Modifier.size(6.dp).clip(CircleShape)
            .background(c.primary))
        Text(label, style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                !enabled -> c.onSurfaceVariant.copy(alpha = YzAlpha.disabled)
                selected -> c.primary
                else -> c.onSurfaceVariant
            },
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 区块内小标题（我的/音源/NAS/偏好共用）：标题 + 弱化说明同行。 */
@Composable
internal fun MusicBlockTitle(title: String, note: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, maxLines = 1)
        if (note.isNotBlank()) Text(note,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, false))
        Box(Modifier.weight(1f).height(1.dp).background(
            Brush.horizontalGradient(listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = .30f),
                MaterialTheme.colorScheme.outlineVariant
                    .copy(alpha = YzAlpha.hairline),
                Color.Transparent))))
    }
}

/**
 * 状态提示卡（空/错/提示统一面）：玻璃发丝描边 + 图标座 + 文案 +
 * 可选动作 chip。错误不整面平涂 errorContainer，只染图标与描边。
 */
@Composable
internal fun MusicNoticeCard(
    text: String,
    modifier: Modifier = Modifier,
    icon: String = "music-note",
    isError: Boolean = false,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
    secondActionLabel: String = "",
    onSecondAction: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().musicGlassCard()
            .then(if (isError) Modifier.border(1.dp,
                c.error.copy(alpha = .55f), MusicBowCard) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(36.dp).clip(MusicBowControl)
            .background((if (isError) c.error else c.primary)
                .copy(alpha = .12f))
            .border(1.dp, (if (isError) c.error else c.primary)
                .copy(alpha = .45f), MusicBowControl),
            contentAlignment = Alignment.Center) {
            SvgIcon(icon, null, Modifier.size(18.dp),
                tint = if (isError) c.error else c.primary)
        }
        Text(text, style = MaterialTheme.typography.bodySmall,
            color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (actionLabel.isNotBlank() && onAction != null) {
            MusicChip(actionLabel, selected = false, onClick = onAction)
        }
        if (secondActionLabel.isNotBlank() && onSecondAction != null) {
            MusicChip(secondActionLabel, selected = true,
                onClick = onSecondAction)
        }
    }
}

/**
 * 当前曲 key 订阅（优化17 隔离延续）：列表只在切歌时重组，
 * 250ms 进度 ticker 不进列表。旧版各列表读 player.state.value
 * 快照，切歌后高亮不刷新（须等别的重组顺带带出）。
 */
@Composable
internal fun rememberMusicCurrentKey(player: MusicPlayer): String? {
    val key by remember(player) {
        player.state.map { it.current?.key }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(null)
    return key
}

/** 播放量真数据文案：无数据（<=0）返回空串不画假数。 */
internal fun musicPlayCountLabel(count: Long): String = when {
    count <= 0L -> ""
    count < 10_000L -> "${count}次播放"
    count < 100_000_000L -> {
        val wan = count / 10_000.0
        val num = if (wan >= 100) "%.0f".format(wan)
            else "%.1f".format(wan).removeSuffix(".0")
        num + "万次播放"
    }
    else -> "%.1f亿次播放".format(count / 100_000_000.0)
        .replace(".0亿", "亿")
}

/** 音质档位短标（列表最高档/播放页当前档共用一份映射）。 */
internal fun musicQualityLabel(quality: String): String =
    when (quality.lowercase().trim()) {
        "" -> "音质"
        "128k" -> "128K"
        "192k" -> "192K"
        "320k" -> "320K"
        "flac" -> "FLAC"
        "flac24bit", "24bit", "flac24", "24-bit" -> "24bit"
        "hires" -> "Hi-Res"
        "atmos", "atmos_plus" -> "全景声"
        "master" -> "母带"
        else -> quality.uppercase()
    }

/** 歌曲声明的最高音质短标；未声明返回空串（不编音质）。 */
internal fun musicTopQualityLabel(qualities: List<String>): String {
    val top = qualities.maxByOrNull {
        dev.yingzhou.app.music.MusicQuality.rank(it) } ?: return ""
    return if (dev.yingzhou.app.music.MusicQuality.rank(top) > 0)
        musicQualityLabel(top) else ""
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
    // 优化17：专区根只订阅「有没有当前曲」布尔。播放进度每 250ms 发射
    // 一次全量状态，此前根部直接 collect，整个音乐专区（发现列表等）
    // 每秒重组 4 次；迷你条自己 collect 全量状态，不受影响。
    val hasCurrentSong by remember(player) {
        player.state.map { it.current != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(false)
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
            // 优化24：子页（搜索/歌单详情/收藏/历史/NAS 等）自带返回头，
            // 专区页头只在四个页签页出现，不再双页头叠高（15 紧凑口径）。
            if (!inSubPage) MusicZoneTopBar(
                tab = tab,
                onSearch = { clearSubPages(); searchSeed = ""; showSearch = true },
                onSources = { goSources() },
            )
            if (dev.yingzhou.app.ui.rememberIsOffline()) {
                dev.yingzhou.app.ui.YzOfflineBanner(
                    Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp))
            }
            if (message.isNotBlank()) {
                Row(
                    Modifier.padding(horizontal = YzSpace.page, vertical = 6.dp)
                        .fillMaxWidth().musicGlassCard(MusicBowControl)
                        .clickable(role = Role.Button,
                            onClickLabel = "关闭提示") { message = "" }
                        .padding(start = 14.dp, end = 6.dp,
                            top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary))
                    Text(message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    SvgIcon("close", "关闭提示", Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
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
            if (hasCurrentSong && !showSongDetail) {
                MusicMiniBar(player, onOpen = { showSongDetail = true },
                    modifier = Modifier.padding(horizontal = YzSpace.page))
                Spacer(Modifier.height(8.dp))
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
 * 专区顶栏：与主页/推荐/HTML/设置同一紧凑 YzPageHeader（优化15/24，
 * 氛围光晕从根层透出），动作收进玻璃圆钮/胶囊；底栏仍是主页同款 dock。
 */
@Composable
private fun MusicZoneTopBar(
    tab: MusicZoneTab,
    onSearch: () -> Unit,
    onSources: () -> Unit,
) {
    // 页头标题=当前页签（发现/榜单/歌单/我的），眉题恒「音乐专区」；
    // 旧版标题恒「音乐」与各页自带标题重复两层。
    YzPageHeader(
        title = tab.label,
        modifier = Modifier.statusBarsPadding(),
        eyebrow = "音乐专区",
        subtitle = when (tab) {
            MusicZoneTab.DISCOVER -> "每日推荐 · 歌单 · 排行榜"
            MusicZoneTab.CHARTS -> "各音源排行榜"
            MusicZoneTab.LIBRARY -> "收藏与自建歌单"
            MusicZoneTab.MINE -> "音源 · 音质 · NAS 曲库"
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 优化15/16：返回主页只留底栏末位；音源低频靠左、搜索恒最右。
            // 「我的」页本身就是音源管理，不再重复音源键（19 删冗余）。
            if (tab != MusicZoneTab.MINE) {
                YzIconButton("source", "音源管理", onClick = onSources)
            }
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
    // 优化24：「我的」页头已由专区页头承担（标题「我的」+副题），
    // 本页不再重复大标题行；收藏/历史/歌单三入口收进一张玻璃卡
    // 发丝分隔（去三盒子感），计数右对齐只出现一次。
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MusicBlockTitle("我的音乐")
                Column(Modifier.fillMaxWidth().musicGlassCard()) {
                    MineEntryRow("heart-filled", "我的收藏",
                        favoritesCount, "首", onOpenFavorites)
                    MineDivider()
                    MineEntryRow("history", "历史收听",
                        historyCount, "首", onOpenHistory)
                    MineDivider()
                    MineEntryRow("list", "我的歌单",
                        playlistsCount, "个", onOpenLibrary)
                }
            }
        }
        item { MusicSourceSection(repository, onMessage) }
        item { NasMusicSection(repository, onMessage, onOpenNas) }
        item { PlaybackPreferenceSection(repository, player, onMessage) }
    }
}

@Composable
private fun MineDivider() {
    Box(Modifier.fillMaxWidth()
        .padding(start = 70.dp, end = YzSpace.page)
        .height(1.dp)
        .background(MaterialTheme.colorScheme.outlineVariant
            .copy(alpha = YzAlpha.hairline)))
}

/**
 * 播放偏好（优化24 合并）：优先音质 + 均衡器预设一张玻璃卡两行，
 * 不再两个裸标题区块。均衡器选中即下发系统 Equalizer 并持久化；
 * 未播放时首播生效，本机不支持时如实提示降级原声。
 * 订阅隔离：只订预设名/失败布尔，进度 ticker 不进「我的」页。
 */
@Composable
private fun PlaybackPreferenceSection(
    repository: MusicRepository, player: MusicPlayer,
    onMessage: (String) -> Unit,
) {
    var quality by remember { mutableStateOf(repository.library.preferredQuality) }
    val eqState by remember(player) {
        player.state.map { it.equalizerPreset to it.equalizerFailed }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        player.state.value.equalizerPreset to
            player.state.value.equalizerFailed)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MusicBlockTitle("播放偏好", "优先音质 · 均衡器")
        Column(
            Modifier.fillMaxWidth().musicGlassCard()
                .padding(horizontal = YzSpace.page, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("优先音质",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f))
                    Text("当前 ${musicQualityLabel(quality)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(QUALITIES, key = { it }) { q ->
                        MusicChip(musicQualityLabel(q),
                            selected = quality == q, onClick = {
                                quality = q
                                repository.library.preferredQuality = q
                                onMessage("优先音质已设为 ${musicQualityLabel(q)}，取链失败自动降档")
                            })
                    }
                }
                Text("歌曲不支持所选档时自动逐档降档，不跳歌。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.fillMaxWidth().height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant
                    .copy(alpha = YzAlpha.hairline)))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("均衡器",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f))
                    Text(eqState.first,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(dev.yingzhou.app.music.EqualizerPresetPolicy.PRESETS,
                        key = { it.name }) { preset ->
                        MusicChip(preset.name,
                            selected = eqState.first == preset.name,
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
                if (eqState.second) {
                    Text("本机不支持系统均衡器，当前为原声播放",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun MineEntryRow(
    icon: String, title: String, count: Int, unit: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "打开$title") {
                onClick() }
            .heightIn(min = 64.dp)
            .padding(horizontal = YzSpace.page, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(42.dp).clip(MusicBowControl)
            .background(MaterialTheme.colorScheme.primary
                .copy(alpha = .10f))
            .border(1.dp, MaterialTheme.colorScheme.primary
                .copy(alpha = .40f), MusicBowControl),
            contentAlignment = Alignment.Center) {
            SvgIcon(icon, null, Modifier.size(21.dp),
                tint = MaterialTheme.colorScheme.primary)
        }
        Text(title, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f), maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text("$count $unit",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        SvgIcon("chevron", null, Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val currentKey = rememberMusicCurrentKey(player)
    // 优化24 结构重排（学网易云/酷我层级、不照抄）：
    // 搜索 → 个人三入口（每日/收藏/最近，真计数）→ 今日主打 →
    // 推荐歌单 → 排行榜速览 → 为你推荐 → 最近播放。
    // 旧六格快捷行删三格：排行榜=底栏页签、推荐歌单=下方区块、
    // 音源=页头键+「我的」页，重复入口按 19 口径删（功能都在原处）。
    // 榜单分组预览行同样删：完整分组在底栏「榜单」页一键可达，
    // 发现页只留带名次速览，避免与榜单页整页重复。
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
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
                            MusicChip(word, selected = false,
                                onClick = { onGoSearch(word) })
                        }
                    }
                }
            }
        }
        item(key = "personal") {
            PersonalTrio(
                dailyCount = dailySongs.size, loading = loading,
                favoritesCount = favorites.size,
                historyCount = history.size,
                onOpenDaily = {
                    if (dailySongs.isNotEmpty()) onOpenDaily()
                    else onMessage(
                        if (loading) "每日推荐还在加载，稍等一下"
                        else "暂无可推荐的歌曲，先导入音源或听几首歌")
                },
                onOpenFavorites = onOpenFavorites,
                onOpenHistory = onOpenHistory,
            )
        }
        // 今日主打横幅：第一张榜的真歌曲（或首个推荐歌单），整卡可播/可开。
        if (chartSongs.isNotEmpty() && chartSheet != null) {
            item(key = "hero") {
                MusicHeroBanner(
                    eyebrow = "今日主打 · ${chartSheet.title}",
                    title = chartSongs.first().title,
                    subtitle = listOf(chartSongs.first().artist,
                        chartSongs.first().album)
                        .filter { it.isNotBlank() }.distinct()
                        .joinToString(" · "),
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
                        .filter { it.isNotBlank() }.distinct()
                        .joinToString(" · "),
                    coverCandidates = listOf(sheet.cover),
                    actionLabel = "打开歌单",
                ) { onOpenSheet(sheet) }
            }
        }
        if (note.isNotBlank()) item(key = "note") {
            MusicNoticeCard(
                text = note,
                actionLabel = if (enabledSourceCount == 0)
                    "去导入音源" else "",
                onAction = if (enabledSourceCount == 0)
                    onGoSources else null,
                secondActionLabel = "刷新", onSecondAction = onReload,
            )
        }
        if (loading && sheets.isEmpty() && chartSongs.isEmpty()) {
            item(key = "loading") { DiscoverSkeleton() }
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
        // 排行榜速览：第一张榜带名次真歌曲行，完整榜单/全部分组一键进。
        if (chartSongs.isNotEmpty() || groups.isNotEmpty()) {
            item(key = "charts-title") {
                MusicSectionTitle(
                    "排行榜",
                    chartSheet?.title.orEmpty(),
                    actionLabel = if (groups.isNotEmpty()) "全部榜单" else "",
                    onAction = onOpenCharts, index = "02",
                )
            }
            if (chartSongs.isNotEmpty()) {
                item(key = "chart-ranked") {
                    Column(Modifier.fillMaxWidth().musicGlassCard()
                        .padding(horizontal = 8.dp, vertical = 6.dp)) {
                        chartSongs.take(5).forEachIndexed { index, song ->
                            RankedSongRow(
                                rank = index + 1, song = song,
                                isCurrent = currentKey == song.key,
                            ) {
                                player.playQueue(chartSongs, index)
                                onOpenSong()
                            }
                        }
                        if (chartSheet != null) {
                            Row(Modifier.fillMaxWidth()
                                .padding(top = 2.dp),
                                horizontalArrangement =
                                    Arrangement.Center) {
                                MusicChip("查看完整榜单",
                                    selected = false,
                                    onClick = { onOpenSheet(chartSheet) })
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
                        RecommendSongCard(song,
                            isCurrent = currentKey == song.key) {
                            player.playQueue(recommendSongs, index)
                            onOpenSong()
                        }
                    }
                }
            }
        }
        if (!loading && groups.isEmpty() && recommendSongs.isEmpty() &&
            sheets.isEmpty()) item(key = "empty") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InlineEmptyState(
                    "榜单暂时没拿到",
                    if (enabledSourceCount == 0)
                        "还没有可用音源，导入洛雪 / MusicFree 脚本后即可搜歌播放。"
                    else "音源没有返回榜单，网络恢复后点重试，或先用搜索找歌。",
                    icon = dev.yingzhou.app.ui.appGlyph("music-note"),
                    actionLabel = "去导入音源", onAction = onGoSources,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MusicChip("重试", selected = true, onClick = onReload)
                    MusicChip("去搜索", selected = false,
                        onClick = { onGoSearch("") })
                }
            }
        }
        if (history.isNotEmpty()) {
            item(key = "history-title") {
                MusicSectionTitle(
                    "最近播放", "",
                    actionLabel = "全部", onAction = onOpenHistory,
                    index = "04",
                )
            }
            item(key = "history-list") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    history.take(5).forEachIndexed { index, song ->
                        SongRow(song, repository, player,
                            isCurrent = currentKey == song.key,
                            onPlay = { player.playQueue(history, index) },
                            onMessage = onMessage,
                            onOpenDetail = onOpenSong)
                    }
                }
            }
        }
    }
}

/** 个人三入口：一张玻璃卡三等分发丝分隔，真计数在标签下。 */
@Composable
private fun PersonalTrio(
    dailyCount: Int, loading: Boolean,
    favoritesCount: Int, historyCount: Int,
    onOpenDaily: () -> Unit, onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().musicGlassCard()
        .padding(vertical = 6.dp)) {
        PersonalCell("calendar", "每日推荐",
            when {
                dailyCount > 0 -> "今日 $dailyCount 首"
                loading -> "加载中…"
                else -> "暂无歌曲"
            }, Modifier.weight(1f), onOpenDaily)
        PersonalDivider(Modifier.align(Alignment.CenterVertically))
        PersonalCell("heart", "我的收藏", "$favoritesCount 首",
            Modifier.weight(1f), onOpenFavorites)
        PersonalDivider(Modifier.align(Alignment.CenterVertically))
        PersonalCell("history", "最近播放", "$historyCount 首",
            Modifier.weight(1f), onOpenHistory)
    }
}

@Composable
private fun PersonalDivider(modifier: Modifier = Modifier) {
    Box(modifier.width(1.dp).height(52.dp)
        .background(MaterialTheme.colorScheme.outlineVariant
            .copy(alpha = YzAlpha.hairline)))
}

@Composable
private fun PersonalCell(
    icon: String, label: String, sub: String,
    modifier: Modifier, onClick: () -> Unit,
) {
    Column(
        modifier.clip(MusicBowControl)
            .semantics { contentDescription = "$label，$sub" }
            .clickable(role = Role.Button) { onClick() }
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SvgIcon(icon, null, Modifier.size(23.dp),
            tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text(sub, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 发现页首载骨架：歌单方块 + 歌曲行静态占位（无动画，不耗电）。 */
@Composable
private fun DiscoverSkeleton() {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ZoneLoadingRow("正在加载榜单与推荐…")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) {
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f)
                        .clip(MusicBowSmall)
                        .background(c.surfaceContainerLow)
                        .border(1.dp, c.outlineVariant
                            .copy(alpha = YzAlpha.hairline),
                            MusicBowSmall))
                    Box(Modifier.fillMaxWidth(.8f).height(12.dp)
                        .clip(MusicBowControl)
                        .background(c.surfaceContainerLow))
                }
            }
        }
        repeat(3) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(52.dp).clip(MusicBowSmall)
                    .background(c.surfaceContainerLow))
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth(.55f).height(13.dp)
                        .clip(MusicBowControl)
                        .background(c.surfaceContainerLow))
                    Box(Modifier.fillMaxWidth(.35f).height(11.dp)
                        .clip(MusicBowControl)
                        .background(c.surfaceContainerLow))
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
    // 优化24：编号索引收成小眉题（旧 24sp 大字与标题抢层级），
    // 标题 19sp + 弱化副题 + 水痕引线 + 动作 chip，密度与主页对齐。
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (index.isNotBlank()) Text(index,
            style = MaterialTheme.typography.labelLarge
                .copy(letterSpacing = 1.6.sp),
            fontWeight = FontWeight.Black,
            color = colors.primary.copy(alpha = .60f), maxLines = 1)
        Text(title,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
            fontWeight = FontWeight.Black, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotBlank()) Text(subtitle,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, false))
        Box(Modifier.weight(1f).height(1.dp).background(
            Brush.horizontalGradient(listOf(
                colors.primary.copy(alpha = .32f),
                colors.outlineVariant.copy(alpha = YzAlpha.hairline),
                Color.Transparent))))
        if (actionLabel.isNotBlank() && onAction != null) {
            MusicChip(actionLabel, selected = false, onClick = onAction)
        }
    }
}

/** 顶部搜索胶囊：整条可点进搜索页，提示词用最近一次真搜索词。 */
@Composable
private fun SearchCapsule(hint: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().musicGlassCard(MusicBowControl)
            .clickable(role = Role.Button, onClickLabel = "搜索歌曲") {
                onClick() }
            .heightIn(min = 54.dp)
            .padding(start = YzSpace.page, end = 8.dp,
                top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SvgIcon("search", null, Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(hint, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        // 右端玻璃描边座（旧版整面平涂主色「搜索」丸与 10 口径相悖）。
        Box(Modifier.size(38.dp).clip(MusicBowControl)
            .background(MaterialTheme.colorScheme.primary
                .copy(alpha = .10f))
            .border(1.5.dp, MaterialTheme.colorScheme.primary,
                MusicBowControl),
            contentAlignment = Alignment.Center) {
            SvgIcon("search", null, Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** 今日主打横幅：渐变底 + 左文案/播放描边胶囊 + 右封面，数据全真。 */
@Composable
private fun MusicHeroBanner(
    eyebrow: String, title: String, subtitle: String,
    coverCandidates: List<String>, actionLabel: String,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth()
            .shadow(YzElevation.raised, MusicBow, clip = false,
                ambientColor = c.primary.copy(alpha = .30f),
                spotColor = c.primary.copy(alpha = .18f))
            .clip(MusicBow)
            .background(Brush.linearGradient(listOf(
                c.primaryContainer, c.tertiaryContainer)))
            .musicGradientBorder(MusicBow)
            .clickable(role = Role.Button, onClickLabel = actionLabel) {
                onClick() },
    ) {
        Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
            Color.White.copy(alpha = .13f), Color.Transparent,
            c.primary.copy(alpha = .06f)))))
        MusicWaterLines(Modifier.fillMaxWidth().height(72.dp)
            .align(Alignment.BottomEnd), c.onPrimaryContainer)
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(eyebrow, style = MaterialTheme.typography.labelMedium
                        .copy(letterSpacing = 1.6.sp),
                    fontWeight = FontWeight.Bold,
                    color = c.onPrimaryContainer.copy(alpha = 0.75f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(title,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 24.sp, lineHeight = 28.sp,
                        letterSpacing = (-.4).sp),
                    fontWeight = FontWeight.Black,
                    color = c.onPrimaryContainer,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall,
                        color = c.onPrimaryContainer.copy(alpha = 0.8f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(3.dp))
                Row(
                    Modifier.clip(MusicBowControl)
                        .background(c.surface.copy(alpha = .38f))
                        .border(1.5.dp, c.primary, MusicBowControl)
                        .heightIn(min = 44.dp)
                        .padding(start = 8.dp, end = 16.dp,
                            top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(30.dp).clip(CircleShape)
                        .background(c.primary),
                        contentAlignment = Alignment.Center) {
                        SvgIcon("play", null, Modifier.size(14.dp),
                            tint = c.onPrimary)
                    }
                    Text(actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = c.onPrimaryContainer)
                }
            }
            Box(Modifier.size(100.dp)
                .shadow(YzElevation.raised, MusicBowSmall, clip = false,
                    ambientColor = Color.Black.copy(alpha = .32f),
                    spotColor = Color.Black.copy(alpha = .22f))
                .clip(MusicBowSmall)
                .background(c.surfaceContainerHigh)
                .musicGradientBorder(MusicBowSmall),
                contentAlignment = Alignment.Center) {
                MusicCoverImage(coverCandidates, title,
                    Modifier.fillMaxSize()
                        .musicCoverFade(coverCandidates.firstOrNull().orEmpty()),
                    placeholderSize = 38.dp)
            }
        }
    }
}

/** 排行榜带名次歌曲行：名次 + 封面 + 歌名/歌手，点按整榜队列播放。
 *  当前曲只染描边+圆点（10 口径），不整行平涂。 */
@Composable
private fun RankedSongRow(
    rank: Int, song: MusicSong, isCurrent: Boolean, onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val rankColor = when (rank) {
        1 -> c.primary
        2 -> c.secondary
        3 -> c.tertiary
        else -> c.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().clip(MusicBowSmall)
            .background(if (isCurrent) c.primary.copy(alpha = .08f)
                else Color.Transparent)
            .then(if (isCurrent) Modifier.border(1.dp,
                c.primary.copy(alpha = .65f), MusicBowSmall)
                else Modifier)
            .clickable(role = Role.Button,
                onClickLabel = "播放${song.title}") { onClick() }
            .heightIn(min = 64.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(rank.toString().padStart(2, '0'),
            style = MaterialTheme.typography.headlineSmall
                .copy(fontSize = 22.sp),
            fontWeight = FontWeight.Black, color = rankColor,
            modifier = Modifier.width(36.dp))
        Box(Modifier.size(50.dp).clip(MusicBowSmall)
            .background(c.surfaceContainerHigh)
            .musicGradientBorder(MusicBowSmall),
            contentAlignment = Alignment.Center) {
            MusicCoverImage(
                listOf(song.cover,
                    dev.yingzhou.app.music.MusicCover.fromRaw(song.raw)),
                song.title, Modifier.fillMaxSize().musicCoverFade(song.key),
                placeholderSize = 20.dp)
        }
        Column(Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isCurrent) Box(Modifier.size(6.dp)
                    .clip(CircleShape).background(c.primary))
                Text(song.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.Bold
                        else FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (isCurrent) c.primary else c.onSurface)
            }
            Text(listOf(song.artist, song.album)
                .filter { it.isNotBlank() }.distinct().joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (song.durationSec > 0) {
            Text(formatDuration(song.durationSec * 1000L),
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant)
        }
        SvgIcon(if (isCurrent) "equalizer" else "play-circle",
            null, Modifier.size(22.dp), tint = c.primary)
    }
}

/** 榜单卡行：封面 + 榜名 + 来源/首数/播放量（真数据才显），点开完整榜单。 */
@Composable
private fun ChartSheetRow(
    sheet: MusicPlaylist, accent: Int, onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val gradient = when (accent % 3) {
        0 -> listOf(c.primaryContainer, c.secondaryContainer)
        1 -> listOf(c.secondaryContainer, c.tertiaryContainer)
        else -> listOf(c.tertiaryContainer, c.primaryContainer)
    }
    Row(
        Modifier.fillMaxWidth().musicGlassCard()
            .clickable(role = Role.Button,
                onClickLabel = "打开${sheet.title}") { onClick() }
            .heightIn(min = 72.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(52.dp).clip(MusicBowSmall)
            .musicGradientBorder(MusicBowSmall)
            .background(Brush.linearGradient(gradient)),
            contentAlignment = Alignment.Center) {
            if (sheet.cover.isNotBlank()) {
                MusicCoverImage(listOf(sheet.cover), sheet.title,
                    Modifier.fillMaxSize().musicCoverFade(sheet.id),
                    placeholderSize = 22.dp)
            } else {
                SvgIcon("chart", null, Modifier.size(24.dp),
                    tint = c.onPrimaryContainer)
            }
        }
        Column(Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(sheet.title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            val meta = listOf(
                sheet.source,
                if (sheet.songCount > 0) "${sheet.songCount} 首" else "",
                musicPlayCountLabel(sheet.playCount),
                sheet.description.takeIf { it != sheet.title }.orEmpty(),
            ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        SvgIcon("chevron", null, Modifier.size(18.dp),
            tint = c.onSurfaceVariant)
    }
}

@Composable
private fun SubPageHeader(
    title: String, subtitle: String, onBack: () -> Unit,
    showBack: Boolean = true,
) {
    // 子页头（专区页头已隐藏，不双叠）：返回座左置（16 位置规则）+
    // 标题/副题，左缘与列表页边距对齐。
    Row(Modifier.fillMaxWidth()
        .padding(start = YzSpace.page - 12.dp, end = YzSpace.page,
            top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showBack) YzIconButton("arrow", "返回", onClick = onBack)
        else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title,
                style = MaterialTheme.typography.titleLarge
                    .copy(fontSize = 20.sp),
                fontWeight = FontWeight.Black, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 排行榜页：底栏页签形态（页头由专区承担）/ 子页形态共用同一份 groups。 */
@Composable
private fun ChartsPage(
    groups: List<MusicTopGroup>, loading: Boolean,
    onOpenSheet: (MusicPlaylist) -> Unit, onBack: () -> Unit,
    onGoSources: () -> Unit, onReload: () -> Unit,
    /** 作为底栏页签时不显示子页头（专区页头+底栏本身就是导航）。 */
    showBack: Boolean = true,
) {
    val chartCount = groups.sumOf { it.items.size }
    Column(Modifier.fillMaxSize()
        .then(if (showBack) Modifier.statusBarsPadding()
            else Modifier)) {
        if (showBack) {
            SubPageHeader("排行榜",
                if (chartCount > 0) "共 $chartCount 个榜单" else "",
                onBack, showBack = true)
        } else if (chartCount > 0) {
            // 页签形态只留一行真计数，不再重复「排行榜」大标题。
            Text("共 $chartCount 个榜单 · 点开看带名次歌曲",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = YzSpace.page, vertical = 4.dp))
        }
        if (loading && groups.isEmpty()) {
            Box(Modifier.padding(horizontal = YzSpace.page)) {
                DiscoverSkeleton()
            }
        }
        if (!loading && groups.isEmpty()) {
            Column(
                Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InlineEmptyState(
                    "榜单暂时没拿到",
                    "音源没有返回榜单：网络恢复后重试，或先导入音源再搜歌播放。",
                    icon = dev.yingzhou.app.ui.appGlyph("chart"),
                    actionLabel = "去导入音源", onAction = onGoSources,
                )
                MusicChip("重试", selected = true, onClick = onReload)
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            groups.forEachIndexed { groupIndex, group ->
                item(key = "charts-group:$groupIndex:${group.title}") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MusicBlockTitle(group.title,
                            "${group.items.size} 个榜单")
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
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SubPageHeader("推荐歌单",
            if (sheets.isNotEmpty()) "共 ${sheets.size} 个 · 来自已导入音源"
            else "", onBack)
        if (loading && sheets.isEmpty()) {
            Box(Modifier.padding(horizontal = YzSpace.page)) {
                DiscoverSkeleton()
            }
        }
        if (!loading && sheets.isEmpty()) {
            InlineEmptyState(
                "暂无推荐歌单",
                "已导入音源没有返回推荐歌单，可去「我的」页音源管理检查，或用搜索找歌。",
                icon = dev.yingzhou.app.ui.appGlyph("grid"),
                actionLabel = "去音源管理", onAction = onGoSources,
                modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp),
            )
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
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

/** 封面角标座：深色玻璃+发丝描边（旧版整面平涂主色丸，10 口径改）。 */
@Composable
private fun CoverBadge(icon: String, description: String?) {
    Box(Modifier.size(34.dp).clip(MusicBowControl)
        .background(MaterialTheme.colorScheme.scrim.copy(alpha = .52f))
        .border(1.dp, Color.White.copy(alpha = .38f), MusicBowControl),
        contentAlignment = Alignment.Center) {
        SvgIcon(icon, description, Modifier.size(15.dp),
            tint = Color.White)
    }
}

@Composable
private fun RecommendSongCard(
    song: MusicSong, isCurrent: Boolean = false, onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.width(108.dp).clip(MusicBowSmall)
        .clickable(role = Role.Button,
            onClickLabel = "播放${song.title}") { onClick() },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)
            .shadow(YzElevation.raised, MusicBowSmall, clip = false,
                ambientColor = c.primary.copy(alpha = .24f),
                spotColor = Color.Black.copy(alpha = .24f))
            .clip(MusicBowSmall)
            .background(Brush.linearGradient(listOf(
                c.primaryContainer, c.tertiaryContainer)))
            .then(if (isCurrent) Modifier.border(1.5.dp, c.primary,
                MusicBowSmall) else Modifier.musicGradientBorder(MusicBowSmall)),
            contentAlignment = Alignment.Center) {
            MusicCoverImage(
                listOf(song.cover,
                    dev.yingzhou.app.music.MusicCover.fromRaw(song.raw)),
                song.title, Modifier.fillMaxSize().musicCoverFade(song.key),
                placeholderSize = 34.dp)
            Box(Modifier.align(Alignment.BottomEnd).padding(7.dp)) {
                CoverBadge(if (isCurrent) "equalizer" else "play",
                    if (isCurrent) "正在播放" else "播放")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (isCurrent) Box(Modifier.size(6.dp).clip(CircleShape)
                .background(c.primary))
            Text(song.title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isCurrent) c.primary else c.onSurface)
        }
        Text(listOf(song.artist.ifBlank { song.album },
                musicTopQualityLabel(song.qualities))
                .filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlaylistCard(
    sheet: MusicPlaylist, fill: Boolean = false, accent: Int = 0,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val gradient = when (accent % 3) {
        0 -> listOf(c.primaryContainer, c.secondaryContainer)
        1 -> listOf(c.secondaryContainer, c.tertiaryContainer)
        else -> listOf(c.tertiaryContainer, c.primaryContainer)
    }
    Column(Modifier.then(if (fill) Modifier.fillMaxWidth()
            else Modifier.width(132.dp))
        .clip(MusicBowSmall)
        .clickable(role = Role.Button,
            onClickLabel = "打开${sheet.title}") { onClick() },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)
            .shadow(YzElevation.raised, MusicBowSmall, clip = false,
                ambientColor = c.primary.copy(alpha = .22f),
                spotColor = Color.Black.copy(alpha = .22f))
            .clip(MusicBowSmall)
            .background(Brush.linearGradient(gradient))
            .musicGradientBorder(MusicBowSmall),
            contentAlignment = Alignment.Center) {
            if (sheet.cover.isNotBlank()) {
                MusicCoverImage(listOf(sheet.cover), sheet.title,
                    Modifier.fillMaxSize().musicCoverFade(sheet.id),
                    placeholderSize = 28.dp)
                Box(Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(
                        Color.Transparent,
                        c.scrim.copy(alpha = 0.38f)))))
            } else {
                MusicWaterLines(Modifier.fillMaxWidth().height(52.dp)
                    .align(Alignment.BottomEnd), c.onPrimaryContainer)
                SvgIcon("music-note", null, Modifier.size(32.dp),
                    tint = c.onPrimaryContainer)
            }
            // 角标是「打开歌单」不是播放：点卡进详情，播放全部在详情里。
            Box(Modifier.align(Alignment.BottomEnd).padding(7.dp)) {
                CoverBadge("list", "打开${sheet.title}")
            }
            val playLabel = musicPlayCountLabel(sheet.playCount)
            if (playLabel.isNotBlank()) {
                Text(playLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold, color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .padding(7.dp).clip(MusicBowControl)
                        .background(c.scrim.copy(alpha = .52f))
                        .border(1.dp, Color.White.copy(alpha = .30f),
                            MusicBowControl)
                        .padding(horizontal = 7.dp, vertical = 3.dp))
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
                color = c.onSurfaceVariant, maxLines = 1,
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
    val currentKey = rememberMusicCurrentKey(player)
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
    Column(Modifier.fillMaxSize().statusBarsPadding()
        .padding(horizontal = YzSpace.page),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.offset(x = (-12).dp)) {
            YzIconButton("arrow", "返回发现页", onClick = onBack)
            Column(Modifier.weight(1f)) {
                Text("搜索歌曲",
                    style = MaterialTheme.typography.titleLarge
                        .copy(fontSize = 20.sp),
                    fontWeight = FontWeight.Black, maxLines = 1)
                Text("跨已启用音源搜歌曲 / 歌手 / 专辑",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        OutlinedTextField(query, { query = it },
            placeholder = { Text("搜歌曲 / 歌手 / 专辑") },
            leadingIcon = {
                SvgIcon("search", null, Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            singleLine = true, shape = MusicBowControl,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { doSearch(query) }),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor =
                    MaterialTheme.colorScheme.surfaceContainerLow,
                focusedContainerColor =
                    MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedBorderColor = MaterialTheme.colorScheme
                    .outlineVariant.copy(alpha = YzAlpha.hairline),
                focusedBorderColor = MaterialTheme.colorScheme.primary),
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (query.isNotBlank() && !searching) {
                        IconButton(onClick = { query = "" }) {
                            SvgIcon("close", "清空搜索词",
                                Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme
                                    .onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = { doSearch(query) },
                        enabled = !searching && query.isNotBlank()) {
                        SvgIcon("search", "搜索", Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth())
        val history = repository.library.searchHistory()
        if (history.isNotEmpty() && results.isEmpty() && !searching) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MusicBlockTitle("最近搜索")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(history, key = { it }) { word ->
                        MusicChip(word, selected = false,
                            onClick = { query = word; doSearch(word) })
                    }
                }
            }
        }
        if (!searched && history.isEmpty() && !searching) {
            MusicNoticeCard(
                "输入歌名或歌手开始搜索；结果按音源返回顺序合并，点任意一首即播。",
                icon = "search")
        }
        if (searching && results.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ZoneLoadingRow("正在跨音源搜索「$lastQuery」…")
                repeat(4) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(52.dp).clip(MusicBowSmall)
                            .background(MaterialTheme.colorScheme
                                .surfaceContainerLow))
                        Column(Modifier.weight(1f),
                            verticalArrangement =
                                Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.fillMaxWidth(.55f).height(13.dp)
                                .clip(MusicBowControl)
                                .background(MaterialTheme.colorScheme
                                    .surfaceContainerLow))
                            Box(Modifier.fillMaxWidth(.35f).height(11.dp)
                                .clip(MusicBowControl)
                                .background(MaterialTheme.colorScheme
                                    .surfaceContainerLow))
                        }
                    }
                }
            }
        }
        // 音源错误汇总成一张卡（旧版逐条红字刷屏）：首条人话 + 家数，
        // 有结果时降为提示、无结果时给去音源管理动作。
        val humanErrors = errors.map {
            dev.yingzhou.app.music.MusicErrorHumanizer
                .humanize(it.substringAfter("：", it)) }
            .distinct().filter { it.isNotBlank() }
        if (humanErrors.isNotEmpty() && !searching) {
            MusicNoticeCard(
                text = humanErrors.first() +
                    if (humanErrors.size > 1)
                        "（另有 ${humanErrors.size - 1} 条音源提示）"
                    else "",
                icon = "source", isError = results.isEmpty(),
                actionLabel = if (results.isEmpty()) "去音源管理" else "",
                onAction = if (results.isEmpty()) onGoSources else null,
            )
        }
        if (searched && !searching && results.isEmpty() &&
            humanErrors.isEmpty()) {
            InlineEmptyState(
                "没有搜到「$lastQuery」",
                "换个关键词，或只搜歌名/歌手名试试。",
                icon = dev.yingzhou.app.ui.appGlyph("search"),
                actionLabel = "去音源管理", onAction = onGoSources,
            )
        }
        if (results.isNotEmpty()) {
            val sourceCount = results.map { it.source }
                .filter { it.isNotBlank() }.distinct().size
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("找到 ${results.size} 首",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold)
                if (sourceCount > 0) Text("来自 $sourceCount 个来源",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (searching) Text("加载中…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        LazyColumn(Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(results, key = { _, song -> song.key }) { index, song ->
                SongRow(song, repository, player,
                    isCurrent = currentKey == song.key,
                    onPlay = { player.playQueue(results, index) },
                    onMessage = onMessage, onOpenDetail = onOpenSong)
            }
            if (results.isNotEmpty()) item(key = "more") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center) {
                    MusicChip(if (searching) "加载中…" else "加载更多",
                        selected = false, enabled = !searching,
                        onClick = { loadMore() })
                }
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            // 收藏主卡：渐变横幅，整卡进收藏列表（与发现页三入口同去向，
            // 本页是歌单主场保留大卡，发现页只留小入口）。
            Box(Modifier.fillMaxWidth()
                .shadow(YzElevation.raised, MusicBow, clip = false,
                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .32f),
                    spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .20f))
                .clip(MusicBow)
                .background(Brush.linearGradient(listOf(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.secondaryContainer)))
                .musicGradientBorder(MusicBow)
                .clickable(role = Role.Button, onClickLabel = "打开我的收藏") { onOpenFavorites() }.padding(16.dp)) {
                MusicWaterLines(Modifier.fillMaxWidth().height(64.dp)
                    .align(Alignment.BottomEnd),
                    MaterialTheme.colorScheme.onPrimaryContainer)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(50.dp).clip(MusicBowControl)
                        .background(MaterialTheme.colorScheme.surface
                            .copy(alpha = .38f))
                        .border(1.5.dp, MaterialTheme.colorScheme.primary,
                            MusicBowControl),
                        contentAlignment = Alignment.Center) {
                        SvgIcon("heart-filled", null, Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.primary)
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
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    MusicBlockTitle("我的歌单",
                        if (playlists.isNotEmpty())
                            "${playlists.size} 个" else "")
                }
                MusicChip("新建歌单", selected = false,
                    onClick = { showCreate = true })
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
                        .clickable(role = Role.Button,
                            onClickLabel = "打开${playlist.title}") {
                            onOpenPlaylist(playlist) },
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
                                .padding(7.dp)) {
                                CoverBadge("list", "打开${playlist.title}")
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


/** 歌单/榜单详情封面头：渐变底+封面+标题元信息+播放全部。
 *  播放全部=玻璃描边+主色播放圆座（10 口径，不整面平涂）；
 *  返回低频靠左、播放全部拉满右下拇指热区。 */
@Composable
private fun MusicListHero(
    title: String, subtitle: String, count: Int,
    coverCandidates: List<String>,
    onBack: () -> Unit, onPlayAll: (() -> Unit)?,
    countLabel: String = "",
) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()
        .padding(horizontal = YzSpace.page, vertical = 8.dp)
        .shadow(YzElevation.raised, MusicBow, clip = false,
            ambientColor = c.primary.copy(alpha = .30f),
            spotColor = c.primary.copy(alpha = .18f))
        .clip(MusicBow)
        .background(Brush.linearGradient(listOf(
            c.primaryContainer, c.tertiaryContainer)))
        .musicGradientBorder(MusicBow)) {
        Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
            Color.White.copy(alpha = .12f), Color.Transparent,
            c.primary.copy(alpha = .06f)))))
        MusicWaterLines(Modifier.fillMaxWidth().height(68.dp)
            .align(Alignment.BottomEnd), c.onPrimaryContainer)
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(82.dp)
                    .shadow(YzElevation.raised, MusicBowSmall, clip = false,
                        ambientColor = Color.Black.copy(alpha = .32f),
                        spotColor = Color.Black.copy(alpha = .22f))
                    .clip(MusicBowSmall)
                    .background(c.surfaceContainerHigh)
                    .musicGradientBorder(MusicBowSmall),
                    contentAlignment = Alignment.Center) {
                    MusicCoverImage(coverCandidates, title,
                        Modifier.fillMaxSize()
                            .musicCoverFade(
                                coverCandidates.firstOrNull().orEmpty()),
                        placeholderSize = 32.dp)
                }
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title,
                        style = MaterialTheme.typography.titleLarge
                            .copy(fontSize = 22.sp, lineHeight = 26.sp),
                        fontWeight = FontWeight.Black, maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = c.onPrimaryContainer)
                    if (subtitle.isNotBlank()) {
                        Text(subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.onPrimaryContainer.copy(alpha = 0.8f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(countLabel.ifBlank {
                            if (count > 0) "共 $count 首" else "加载中…" },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.primary,
                        modifier = Modifier.clip(MusicBowControl)
                            .background(c.surface.copy(alpha = .38f))
                            .border(1.dp, c.primary.copy(alpha = .55f),
                                MusicBowControl)
                            .padding(horizontal = 9.dp, vertical = 3.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.clip(MusicBowControl)
                        .clickable(role = Role.Button,
                            onClickLabel = "返回") { onBack() }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SvgIcon("arrow", null, Modifier.size(16.dp),
                        tint = c.onPrimaryContainer)
                    Text("返回", color = c.onPrimaryContainer,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold)
                }
                if (onPlayAll != null) {
                    Row(Modifier.weight(1f)
                        .clip(MusicBowControl)
                        .background(c.surface.copy(alpha = .38f))
                        .border(1.5.dp, c.primary, MusicBowControl)
                        .clickable(role = Role.Button,
                            onClickLabel = "播放全部") { onPlayAll() }
                        .heightIn(min = 50.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center) {
                        Box(Modifier.size(32.dp).clip(CircleShape)
                            .background(c.primary),
                            contentAlignment = Alignment.Center) {
                            SvgIcon("play", null, Modifier.size(15.dp),
                                tint = c.onPrimary)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("播放全部",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = c.onPrimaryContainer)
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
    val currentKey = rememberMusicCurrentKey(player)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        MusicListHero(
            title = sheet.title,
            subtitle = listOf(sheet.source,
                sheet.description.takeIf { it != sheet.title }.orEmpty())
                .filter { it.isNotBlank() }.distinct().joinToString(" · "),
            count = songs.size,
            countLabel = listOf(
                if (songs.isNotEmpty()) "共 ${songs.size} 首" else "",
                musicPlayCountLabel(sheet.playCount),
            ).filter { it.isNotBlank() }.joinToString(" · "),
            coverCandidates = MusicCover.collectionCandidates(
                sheet.cover, songs),
            onBack = onBack,
            onPlayAll = if (songs.isNotEmpty())
                ({ player.playQueue(songs, 0) }) else null,
        )
        if (loading && songs.isEmpty()) {
            Box(Modifier.padding(horizontal = YzSpace.page)) {
                ZoneLoadingRow("正在加载歌曲…")
            }
        }
        if (error.isNotBlank()) {
            MusicNoticeCard(
                text = error, icon = "source", isError = true,
                actionLabel = "重试", onAction = { reload++ },
                modifier = Modifier.padding(
                    horizontal = YzSpace.page, vertical = 8.dp))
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
                    isCurrent = currentKey == song.key,
                    onPlay = { player.playQueue(songs, index) },
                    onMessage = onMessage, onOpenDetail = onOpenSong)
            }
            if (songs.isNotEmpty()) item(key = "sheet-more") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center) {
                    MusicChip(if (loading) "加载中…" else "加载更多",
                        selected = false, enabled = !loading,
                        onClick = { loadMoreSheet() })
                }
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
    val currentKey = rememberMusicCurrentKey(player)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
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
                .padding(horizontal = YzSpace.page, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("点任意一首接着听",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f))
                MusicChip("清空历史", selected = false, onClick = {
                    onClearAll(); visibleSongs = emptyList()
                })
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
                    isCurrent = currentKey == song.key,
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
    val c = MaterialTheme.colorScheme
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
    // 当前曲的播放意图/封面链单独订阅（distinct 隔离 ticker）：
    // 旧版直读 player.state.value 快照，暂停/切歌后行内图标不刷新。
    val currentWantPlay by remember(player, song.key) {
        player.state.map {
            it.current?.key == song.key && it.wantPlay
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(false)
    val currentCovers by remember(player, song.key) {
        player.state.map {
            if (it.current?.key == song.key) it.coverCandidates
            else emptyList()
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(emptyList())
    Row(Modifier.fillMaxWidth().clip(MusicBowSmall)
        .background(if (isCurrent) c.primary.copy(alpha = .08f)
            else Color.Transparent)
        .then(if (isCurrent) Modifier.border(1.dp,
            c.primary.copy(alpha = .65f), MusicBowSmall) else Modifier)
        .clickable(role = Role.Button,
            onClickLabel = "播放${song.title}") {
            onPlay(); onOpenDetail?.invoke() }
        .heightIn(min = 68.dp)
        .padding(start = 10.dp, end = 0.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(Modifier.size(52.dp).clip(MusicBowSmall)
            .background(c.surfaceContainerHigh)
            .musicGradientBorder(MusicBowSmall),
            contentAlignment = Alignment.Center) {
            MusicCoverImage(
                if (isCurrent) currentCovers
                    .ifEmpty { listOf(song.cover) }
                else resolvedCover.ifEmpty {
                    listOf(song.cover,
                        dev.yingzhou.app.music.MusicCover.fromRaw(song.raw))
                },
                song.title, Modifier.fillMaxSize().musicCoverFade(song.key),
                placeholderSize = 22.dp,
                onCandidateFailed = if (isCurrent) player::onCoverFailed
                    else null)
            if (isCurrent) {
                Box(Modifier.fillMaxSize()
                    .background(c.scrim.copy(alpha = 0.42f)),
                    contentAlignment = Alignment.Center) {
                    SvgIcon(if (currentWantPlay) "equalizer" else "play",
                        null, Modifier.size(22.dp), tint = Color.White)
                }
            }
        }
        Column(Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isCurrent) Box(Modifier.size(6.dp)
                    .clip(CircleShape).background(c.primary))
                Text(song.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.Bold
                        else FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (isCurrent) c.primary else c.onSurface)
            }
            // metaText 可能已带 source（历史页），distinct 去重不再出现两次；
            // 最高声明音质是真数据才拼（未声明不编）。
            Text(listOf(song.artist, song.album, song.source, metaText,
                    musicTopQualityLabel(song.qualities))
                .filter { it.isNotBlank() }.distinct().joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (song.durationSec > 0) {
            Text(formatDuration(song.durationSec * 1000L),
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = { showMenu = true },
                modifier = Modifier.size(44.dp)) {
                SvgIcon("more", "更多操作", Modifier.size(21.dp),
                    tint = c.onSurfaceVariant)
            }
            DropdownMenu(expanded = showMenu,
                onDismissRequest = { showMenu = false }) {
                // 19 删冗余：旧菜单「立即播放/歌曲详情」与点行本身
                // 完全重复，删入口只留行点不到的动作。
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
                            val added = repository.library
                                .addToPlaylist(playlist.id, song)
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
                    DropdownMenuItem(text = { Text(onRemoveLabel) },
                        onClick = {
                            showMenu = false; onRemove()
                        })
                }
            }
        }
        IconButton(onClick = {
            favorite = repository.library.toggleFavorite(song)
            onFavoriteChanged?.invoke(favorite)
            onMessage(if (favorite) "已收藏" else "已取消收藏")
        }, modifier = Modifier.size(44.dp).clip(MusicBowControl)
            .background(if (favorite) c.primary.copy(alpha = .10f)
                else Color.Transparent)
            .then(if (favorite) Modifier.border(1.dp,
                c.primary.copy(alpha = .55f), MusicBowControl)
                else Modifier)) {
            SvgIcon(if (favorite) "heart-filled" else "heart",
                if (favorite) "取消收藏" else "收藏",
                Modifier.size(21.dp),
                tint = if (favorite) c.primary else c.onSurfaceVariant)
        }
    }
}

/** 迷你条非进度状态（ticker 隔离：进度单独组合订阅，见下）。 */
private data class MiniBarUi(
    val song: MusicSong?,
    val wantPlay: Boolean,
    val isLoading: Boolean,
    val error: String,
    val lyricLine: String,
    val coverCandidates: List<String>,
    val quality: String,
)

/**
 * 专区内迷你播放条：悬浮玻璃 dock 同面，坐在底栏上方 8dp，
 * 左右页边距与内容对齐。点开进歌曲详情，上一首/暂停/下一首齐全。
 * 进度发丝线独立组合订阅 position/duration（17 隔离），
 * 整条不随 250ms ticker 重组。
 */
@Composable
fun MusicMiniBar(player: MusicPlayer, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val ui by remember(player) {
        player.state.map { st ->
            MiniBarUi(
                song = st.current,
                wantPlay = st.wantPlay,
                isLoading = st.isLoading,
                error = st.error,
                lyricLine = st.lyricLines.getOrNull(st.lyricIndex)
                    ?.text.orEmpty(),
                coverCandidates = st.coverCandidates,
                quality = st.quality,
            )
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        MiniBarUi(null, false, false, "", "", emptyList(), ""))
    val song = ui.song ?: return
    val c = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth()
        .shadow(YzElevation.raised, MusicBow, clip = false,
            ambientColor = c.primary.copy(alpha = .34f),
            spotColor = Color.Black.copy(alpha = .26f))
        .clip(MusicBow)
        .background(Brush.linearGradient(listOf(
            c.primaryContainer.copy(alpha = .55f),
            c.surfaceContainerHigh.copy(alpha = .97f))))
        .musicGradientBorder(MusicBow)
        .clickable(role = Role.Button,
            onClickLabel = "打开正在播放") { onOpen() }) {
        Column {
            Row(Modifier.padding(start = 10.dp, end = 8.dp,
                    top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(Modifier.size(50.dp).clip(MusicBowSmall)
                    .background(c.surfaceContainerHighest)
                    .musicGradientBorder(MusicBowSmall),
                    contentAlignment = Alignment.Center) {
                    MusicCoverImage(
                        ui.coverCandidates.ifEmpty { listOf(song.cover) },
                        song.title,
                        Modifier.fillMaxSize().musicCoverFade(song.key),
                        placeholderIcon = "headphones",
                        placeholderSize = 20.dp,
                        onCandidateFailed = player::onCoverFailed)
                }
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(song.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, false))
                        if (ui.quality.isNotBlank()) {
                            Text(musicQualityLabel(ui.quality),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = c.primary, maxLines = 1,
                                modifier = Modifier.clip(MusicBowControl)
                                    .border(1.dp,
                                        c.primary.copy(alpha = .55f),
                                        MusicBowControl)
                                    .padding(horizontal = 6.dp,
                                        vertical = 2.dp))
                        }
                    }
                    // 副行优先级：失败原因 > 取链中 > 当前歌词 > 歌手。
                    Text(when {
                            ui.error.isNotBlank() -> ui.error
                            ui.isLoading && ui.wantPlay -> "取链中…"
                            ui.lyricLine.isNotBlank() -> ui.lyricLine
                            else -> song.artist
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ui.error.isNotBlank()) c.error
                            else c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { player.previous() },
                    modifier = Modifier.size(48.dp)) {
                    SvgIcon("previous", "上一首", Modifier.size(22.dp))
                }
                FilledIconButton(onClick = { player.togglePlay() },
                    modifier = Modifier.size(52.dp)
                        .shadow(YzElevation.card, CircleShape, clip = false,
                            ambientColor = c.primary.copy(alpha = .42f),
                            spotColor = c.primary.copy(alpha = .28f))
                        .border(1.dp, Color.White.copy(alpha = .30f),
                            CircleShape),
                    shape = CircleShape) {
                    if (ui.isLoading && ui.wantPlay) {
                        CircularProgressIndicator(Modifier.size(21.dp),
                            color = c.onPrimary, strokeWidth = 2.dp)
                    } else {
                        SvgIcon(if (ui.wantPlay) "pause" else "play",
                            if (ui.wantPlay) "暂停" else "播放",
                            Modifier.size(24.dp))
                    }
                }
                IconButton(onClick = { player.next() },
                    modifier = Modifier.size(48.dp)) {
                    SvgIcon("next", "下一首", Modifier.size(22.dp))
                }
            }
            MiniBarProgress(player)
        }
    }
}

/** 迷你条进度发丝线：唯一订阅 position 的小组合（17 ticker 隔离）。 */
@Composable
private fun MiniBarProgress(player: MusicPlayer) {
    val progress by remember(player) {
        player.state.map {
            if (it.durationMs > 0)
                (it.positionMs.toFloat() / it.durationMs)
                    .coerceIn(0f, 1f)
            else -1f
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(-1f)
    if (progress >= 0f) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 16.dp).height(2.5.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = .18f),
        )
        Spacer(Modifier.height(7.dp))
    } else {
        Spacer(Modifier.height(2.dp))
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
