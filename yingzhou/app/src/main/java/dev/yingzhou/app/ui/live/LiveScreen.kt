package dev.yingzhou.app.ui.live
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.subscription.AdapterKind
import dev.yingzhou.app.subscription.LiveSourceRepository
import dev.yingzhou.app.subscription.SubscriptionSite
import dev.yingzhou.app.ui.EmptyBlock
import dev.yingzhou.app.ui.ErrorBlock
import dev.yingzhou.app.ui.LoadingBlock
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.medialist.MediaAction
import dev.yingzhou.app.ui.medialist.MediaQuery
import dev.yingzhou.app.ui.medialist.MediaTopBar
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 「映舟·夜航」直播形制：直接取共享 YzShape 船头令牌（方向恒向右，
 * 不再自绘对角圆角与全 App 识别点打架）；个性只留在水痕与 LIVE 红。
 */
private val liveBowHero = dev.yingzhou.app.ui.YzShape.prow
private val liveBowCard = dev.yingzhou.app.ui.YzShape.prowCard
private val liveBowChip = dev.yingzhou.app.ui.YzShape.prowControl

/** 渐变描边：左上受光、右下回落，玻璃卡的「光影边」而非一圈死线。 */
@Composable
private fun Modifier.liveGradientBorder(shape: androidx.compose.ui.graphics.Shape): Modifier {
    val c = MaterialTheme.colorScheme
    return border(1.dp, Brush.linearGradient(listOf(
        Color.White.copy(alpha = .34f),
        c.primary.copy(alpha = .30f),
        c.outlineVariant.copy(alpha = dev.yingzhou.app.ui.YzAlpha.hairline),
        c.tertiary.copy(alpha = .22f))), shape)
}

/** 台标渐入：换台/首载时 260ms 淡入，不硬跳；只动 alpha 不改布局。 */
@Composable
private fun Modifier.liveCoverFade(key: String): Modifier {
    val alpha = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { alpha.animateTo(1f, tween(260)) }
    return graphicsLayer { this.alpha = alpha.value }
}

@Composable
private fun LiveWaterlines(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        listOf(.06f to .94f, .28f to .74f, .50f to .54f).forEachIndexed { i, (a, b) ->
            drawLine(color.copy(alpha = .5f - i * .14f),
                Offset(w * a, h), Offset(w * b, 0f),
                strokeWidth = 3.2f - i * .8f, cap = StrokeCap.Round)
        }
    }
}

private enum class LiveTab(val label: String) { ALL("频道"), FAVORITES("收藏"), RECENT("最近"), SOURCES("源管理") }

/** 「全部」伪分组标识（区别于 null=推荐前 60 与真实分组名）。 */
private const val GROUP_ALL = "__yingzhou_all__"

/** 带所属源的频道：跨源搜索/收藏/最近都靠它从原源播放，不串源。 */
private data class OwnedVod(val owner: SubscriptionSite?, val vod: Vod)
private data class OwnedRow(val owner: SubscriptionSite?, val row: LiveChannelRow)

/**
 * 直播专区大升级：独立布局（源切换+分组计数+网格/列表双布局）、
 * 源管理（检查全部源/设为默认/结果持久化）、EPG（正在播进度/节目单弹窗
 * 直达播放/按节目名搜）、频道收藏与最近（清空/单删）、三档搜索
 * （当前源/全部源/搜节目）、同名线路合并与选线路、排序与只看有节目单、
 * 滚动自动加载更多、刷新真失效缓存。播放走快照交接，不切换首页当前源。
 * 入口显隐见设置「专区显示」；偏好见 LivePrefs，纯逻辑见 LiveRules。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(onBack: (() -> Unit)? = null, onManageInterfaces: () -> Unit,
    onPlay: (SubscriptionSite, Vod) -> Unit) {
    val subscriptions = AppGraph.content.subscriptions
    val state by subscriptions.state.collectAsState()
    val repo = remember { LiveSourceRepository(subscriptions) }
    val scope = rememberCoroutineScope()
    val liveContext = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(liveContext) { LivePrefs(liveContext) }
    val sources = remember(state.configs) {
        state.configs.flatMap { config ->
            config.sites.filter { it.kind == AdapterKind.LIVE_M3U || it.kind == AdapterKind.LIVE_TXT }
                .map { Triple(config.label, config.id, it) }
        }
    }
    var sourceId by remember { mutableStateOf<String?>(null) }
    // 进专区先开默认源（源管理可设），默认源被删则回退首源。
    val current = sources.firstOrNull { it.third.id == sourceId }
        ?: sources.firstOrNull { it.third.id == prefs.defaultSourceId }
        ?: sources.firstOrNull()
    var tab by remember { mutableStateOf(LiveTab.ALL) }
    var group by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var groups by remember { mutableStateOf<List<String>>(emptyList()) }
    var groupCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var channels by remember { mutableStateOf<List<Vod>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var pageCount by remember { mutableIntStateOf(1) }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var favTick by remember { mutableIntStateOf(0) }
    var epg by remember { mutableStateOf<dev.yingzhou.app.subscription.EpgGuide?>(null) }
    var epgLoading by remember { mutableStateOf(false) }
    var programmeOf by remember { mutableStateOf<OwnedVod?>(null) }
    var linesOf by remember { mutableStateOf<OwnedRow?>(null) }
    var searchOwned by remember { mutableStateOf<List<OwnedVod>?>(null) }
    var programmeHits by remember {
        mutableStateOf<List<Pair<String, dev.yingzhou.app.subscription.EpgProgramme>>?>(null)
    }
    var searching by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf<LiveTab?>(null) }
    // 偏好（布局/排序/合并/只看节目单/搜索范围）即改即存。
    var layout by remember { mutableStateOf(prefs.layout) }
    var sort by remember { mutableStateOf(prefs.sort) }
    var mergeLines by remember { mutableStateOf(prefs.mergeLines) }
    var onlyProgramme by remember { mutableStateOf(prefs.onlyProgramme) }
    var searchScope by remember { mutableStateOf(prefs.searchScope) }
    // 夜航回望记忆（上次/上一个频道）：播放时即时更新，回列表立刻能切回。
    var lastChannel by remember { mutableStateOf(prefs.lastChannel) }
    var previousChannel by remember { mutableStateOf(prefs.previousChannel) }
    // 排序/合并/只看节目单默认折叠成一枚摘要 chip，频道列表更早露头。
    var showSort by rememberSaveable { mutableStateOf(false) }
    // EPG「正在播」每 30 秒刷新一次，不用手动刷页。
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { kotlinx.coroutines.delay(30_000); nowMillis = System.currentTimeMillis() }
    }
    val library = AppGraph.library
    // 直播分组顺序/隐藏（编辑入口已删，默认布局）。
    val groupStore = remember(liveContext) {
        dev.yingzhou.app.convenience.SectionEditStore(liveContext) }
    LaunchedEffect(groups) {
        if (groups.isNotEmpty()) groupStore.noteSeen(
            dev.yingzhou.app.convenience.SectionCatalogs.PAGE_LIVE_GROUPS, groups)
    }
    val shownGroups = remember(groups) {
        groupStore.read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_LIVE_GROUPS)
            .applyDynamic(groups)
    }

    // 加载代际：快速切源/切分组时旧请求回来不能覆盖新列表（竞态）。
    var loadGen by remember { mutableIntStateOf(0) }
    var epgGen by remember { mutableIntStateOf(0) }
    var epgFailed by remember { mutableStateOf(false) }
    fun load(site: SubscriptionSite, targetGroup: String?, targetPage: Int, append: Boolean) {
        val gen = ++loadGen
        scope.launch {
            loading = true; if (!append) error = ""
            try {
                if (gen != loadGen) return@launch
                when (targetGroup) {
                    null -> {
                        val home = repo.home(site)
                        if (gen != loadGen) return@launch
                        groups = home.classes.map { it.typeName }
                        channels = home.list; page = 1; pageCount = 1
                        total = home.list.size
                        val counts = runCatching { repo.groupCounts(site) }
                            .getOrDefault(emptyMap())
                        if (gen == loadGen && counts.isNotEmpty()) {
                            groupCounts = counts; total = counts.values.sum()
                        }
                    }
                    GROUP_ALL -> {
                        val data = repo.all(site, targetPage)
                        if (gen != loadGen) return@launch
                        channels = if (append) (channels + data.list).distinctBy { it.vodId } else data.list
                        page = data.page; pageCount = data.pageCount; total = data.total
                    }
                    else -> {
                        val data = repo.category(site, targetGroup, targetPage)
                        if (gen != loadGen) return@launch
                        channels = if (append) (channels + data.list).distinctBy { it.vodId } else data.list
                        page = data.page; pageCount = data.pageCount; total = data.total
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == loadGen) {
                    error = dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "直播源加载失败") + "。可切换其他直播源，或在接口管理更新该接口。"
                    if (!append) channels = emptyList()
                }
            } finally { if (gen == loadGen) loading = false }
        }
    }

    fun loadEpg(site: SubscriptionSite) {
        val gen = ++epgGen
        scope.launch {
            epgLoading = true; epgFailed = false
            val result = runCatching { repo.epg(site, prefs.customEpgUrl) }
            // 切源后旧源节目单不能套到新源频道上；失败与未声明分开说。
            if (gen == epgGen) {
                epg = result.getOrNull()
                epgFailed = result.isFailure
                epgLoading = false
            }
        }
    }

    /** 顶栏刷新：真失效播放列表+节目单缓存后重拉（旧版只重读 5 分钟缓存）。 */
    fun refresh() {
        val site = current?.third ?: return
        repo.invalidate(site)
        epg = null
        load(site, group, 1, false)
        loadEpg(site)
    }

    LaunchedEffect(current?.third?.id) {
        val site = current?.third ?: return@LaunchedEffect
        group = null; epg = null; load(site, null, 1, false)
        loadEpg(site)
    }
    // 三档搜索：当前源全表 / 全部源并行 / 节目单按节目名。防抖 250ms。
    LaunchedEffect(query, current?.third?.id, tab, searchScope, epg) {
        val site = current?.third
        if (tab != LiveTab.ALL || query.isBlank() || site == null) {
            searchOwned = null; programmeHits = null; searching = false
            return@LaunchedEffect
        }
        searching = true
        kotlinx.coroutines.delay(250)
        when (searchScope) {
            LiveSearchScope.CURRENT -> {
                programmeHits = null
                searchOwned = runCatching { repo.search(site, query.trim(), 1).list }
                    .getOrElse {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        emptyList()
                    }.map { OwnedVod(site, it) }
            }
            LiveSearchScope.ALL_SOURCES -> {
                programmeHits = null
                searchOwned = runCatching {
                    repo.searchAcross(sources.map { it.third }, query.trim())
                }.getOrElse {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    emptyList()
                }
                    .flatMap { (owner, list) -> list.map { OwnedVod(owner, it) } }
                    .take(240)
            }
            LiveSearchScope.PROGRAMME -> {
                searchOwned = null
                programmeHits = epg?.searchProgrammes(query.trim(), System.currentTimeMillis())
                    ?: emptyList()
            }
        }
        searching = false
    }

    val favorites = remember(favTick, sources) {
        val ids = sources.map { it.third.id }.toSet()
        library.favorites().filter { it.sourceId in ids }
    }
    val recent = remember(favTick, sources) {
        val ids = sources.map { it.third.id }.toSet()
        library.history().filter { it.sourceId in ids }
    }
    fun siteOf(id: String) = sources.firstOrNull { it.third.id == id }?.third
    val searchingNow = tab == LiveTab.ALL && query.isNotBlank() &&
        searchScope != LiveSearchScope.PROGRAMME
    val owned: List<OwnedVod> = when (tab) {
        LiveTab.ALL -> if (searchingNow) searchOwned.orEmpty()
            else channels.map { OwnedVod(current?.third, it) }
        LiveTab.FAVORITES -> favorites.map {
            OwnedVod(siteOf(it.sourceId),
                Vod(it.vodId, it.vodName, it.vodPic, typeName = it.typeName))
        }.filter { query.isBlank() || it.vod.vodName.contains(query, true) }
        LiveTab.RECENT -> recent.map {
            OwnedVod(siteOf(it.sourceId),
                Vod(it.vodId, it.vodName, it.vodPic, typeName = it.typeName))
        }.filter { query.isBlank() || it.vod.vodName.contains(query, true) }
        LiveTab.SOURCES -> emptyList()
    }
    // 同名合并只在同一源内做（跨源同名是不同源的频道，不合并）。
    val rows: List<OwnedRow> = remember(
        owned, mergeLines, sort, onlyProgramme, epg, favTick, nowMillis) {
        val merged = owned.groupBy { it.owner?.id.orEmpty() }.values.flatMap { sameOwner ->
            LiveRules.mergeLines(sameOwner.map { it.vod }, mergeLines)
                .map { OwnedRow(sameOwner.first().owner, it) }
        }
        val filtered = if (onlyProgramme && epg != null) merged.filter {
            epg!!.nowNext(it.row.vod.tvgId, it.row.vod.vodName, nowMillis).first != null
        } else merged
        // 在 OwnedRow 层排序（跨源同名同址频道不因 Vod 相等而丢行），
        // 口径与 LiveRules.sort 一致：稳定排序、名称自然序。
        when (sort) {
            LiveSort.SOURCE -> filtered
            LiveSort.FAVORITES -> filtered.sortedByDescending {
                it.owner?.let { owner -> library.isFavorite(owner.id, it.row.vod.vodId) } == true
            }
            LiveSort.EPG -> filtered.sortedByDescending {
                epg?.nowNext(it.row.vod.tvgId, it.row.vod.vodName, nowMillis)?.first != null
            }
            LiveSort.NAME -> filtered.sortedWith { a, b ->
                LiveRules.naturalCompare(a.row.vod.vodName, b.row.vod.vodName)
            }
        }
    }

    /**
     * 直播播放统一入口：先记夜航回望（上次/上一个频道）与按频道上次线路，
     * 再走原 onPlay 快照通路。recordLine=false 用于节目单等非主动选线入口，
     * 不冲掉用户选好的线路；回看点播不走这里（不是直播频道，不进回望）。
     */
    fun playLive(site: SubscriptionSite, vod: Vod, recordLine: Boolean = true) {
        val (last, previous) = prefs.recordPlayed(
            LiveChannelMemory(site.id, vod.vodId, vod.vodName, vod.vodPic,
                vod.typeName), recordLine)
        lastChannel = last; previousChannel = previous
        onPlay(site, vod)
    }

    /**
     * 合并行直点优先播该频道上次线路：当前列表里找到同源同频道合并行才替换，
     * 关合并时逐行是用户明确点的那条、不替换；记住的线路已失效回退原行。
     */
    fun preferredVod(site: SubscriptionSite, vod: Vod): Vod {
        val row = rows.firstOrNull { ownedRow ->
            ownedRow.owner?.id == site.id && ownedRow.row.lines > 1 &&
                (ownedRow.row.alternatives.any { it.vodId == vod.vodId } ||
                    LiveRules.normalizeName(ownedRow.row.vod.vodName) ==
                        LiveRules.normalizeName(vod.vodName))
        }?.row ?: return vod
        return LiveRules.preferredLine(
            row, prefs.lastLineVodId(site.id, row.vod.vodName), vod.vodId)
    }

    /** 夜航回望切回/继续：所属源已被删则不播（入口处已隐藏，这里兜底）。 */
    fun playMemory(memory: LiveChannelMemory) {
        val site = siteOf(memory.siteId) ?: return
        val base = Vod(memory.vodId, memory.name, memory.pic,
            typeName = memory.typeName)
        playLive(site, preferredVod(site, base))
    }

    // 返回分层（与设置搜索同口径）：搜索中先清 query，分组中先回推荐，
    // 状态清完再按才由上层回首页，不一次退到底。
    BackHandler(enabled = query.isNotBlank() || group != null) {
        when {
            query.isNotBlank() -> query = ""
            group != null -> {
                group = null
                current?.third?.let { load(it, null, 1, false) }
            }
        }
    }
    // 头部随滑收起：上滑先把主视觉+源/页签/搜索/分组整段收掉，
    // 频道列表拿到全屏；列表滑回顶部再下拉才展开，不抢正常回滚。
    var headerFraction by rememberSaveable { mutableFloatStateOf(1f) }
    var headerFullPx by remember { mutableIntStateOf(0) }
    var headerAnimJob by remember { mutableStateOf<Job?>(null) }
    fun animateHeader(target: Float) {
        headerAnimJob?.cancel()
        headerAnimJob = scope.launch {
            Animatable(headerFraction).animateTo(target, tween(280)) {
                headerFraction = value
            }
        }
    }
    val headerScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f || headerFraction <= 0f || headerFullPx <= 0)
                    return Offset.Zero
                headerAnimJob?.cancel()
                val consume = minOf(-available.y, headerFraction * headerFullPx)
                headerFraction = (headerFraction - consume / headerFullPx).coerceIn(0f, 1f)
                return Offset(0f, -consume)
            }
            override fun onPostScroll(consumed: Offset, available: Offset,
                source: NestedScrollSource): Offset {
                if (available.y <= 0f || headerFraction >= 1f || headerFullPx <= 0)
                    return Offset.Zero
                headerAnimJob?.cancel()
                val consume = minOf(available.y, (1f - headerFraction) * headerFullPx)
                headerFraction = (headerFraction + consume / headerFullPx).coerceIn(0f, 1f)
                return Offset(0f, consume)
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (headerFraction in 0.02f..0.98f) {
                    animateHeader(when {
                        available.y < -200f -> 0f
                        available.y > 200f -> 1f
                        headerFraction < 0.5f -> 0f
                        else -> 1f
                    })
                }
                return Velocity.Zero
            }
        }
    }
    Scaffold(containerColor = Color.Transparent, topBar = {
        MediaTopBar("直播专区", onBack,
            count = if (tab == LiveTab.SOURCES) sources.size else rows.size) {
            // 接口管理在「源管理」页签里，顶栏不重复放；添加/布局/刷新。
            MediaAction(appGlyph("add"), "添加直播源") { adding = true }
            MediaAction(
                appGlyph(if (layout == LiveLayout.GRID) "list" else "grid"),
                if (layout == LiveLayout.GRID) "切换列表布局" else "切换网格布局",
            ) {
                layout = if (layout == LiveLayout.GRID) LiveLayout.LIST else LiveLayout.GRID
                prefs.layout = layout
            }
            MediaAction(appGlyph("refresh"), "刷新直播源（重新拉取）",
                enabled = current != null && !loading) { refresh() }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)
            .nestedScroll(headerScroll)
            .padding(bottom = dev.yingzhou.app.ui.LocalBottomBarClearance.current)) {
            if (dev.yingzhou.app.ui.rememberIsOffline()) {
                dev.yingzhou.app.ui.YzOfflineBanner(
                    Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp))
            }
            if (sources.isEmpty()) {
                // 空态只占剩余空间，按钮行不再被 fillMaxSize 挤出屏外。
                EmptyBlock("还没有直播源", "添加 M3U/TXT 直播地址，或导入含直播站的接口后回到这里。",
                    modifier = Modifier.weight(1f))
                // 主行动靠右拇指、次行动靠左（旧版主左次右与热区反着）。
                Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalArrangement = Arrangement.Center) {
                    dev.yingzhou.app.ui.YzTonalButton("去接口管理", onManageInterfaces)
                    Spacer(Modifier.width(12.dp))
                    dev.yingzhou.app.ui.YzPrimaryButton("添加直播源", { adding = true })
                }
                return@Column
            }
            // 可收起头部：高度随 headerFraction 缩小并裁剪，内容上移淡出，
            // 收完只剩下方细条，频道列表全屏滑动（旧版整段固定占半屏）。
            val headerDensity = LocalDensity.current
            val headerFullDp = with(headerDensity) { headerFullPx.toDp() }
            Box(Modifier.fillMaxWidth()
                .then(if (headerFullPx > 0)
                    Modifier.height(headerFullDp * headerFraction) else Modifier)
                .clipToBounds()) {
                Column(Modifier.fillMaxWidth()
                    // 以内在高度量头部全高：外层 Box 裁剪收起，
                    // 排序行展开等内容增高时全高随之更新、不被裁掉。
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(
                            constraints.copy(maxHeight = Int.MAX_VALUE))
                        layout(constraints.maxWidth, placeable.height) {
                            placeable.place(0, 0)
                        }
                    }
                    .graphicsLayer {
                        alpha = 0.25f + 0.75f * headerFraction
                        translationY = -(1f - headerFraction) * headerFullPx * 0.35f
                    }
                    .onSizeChanged {
                        if (it.height > 0) headerFullPx = it.height
                    }) {
            // 直播主视觉：呼吸 LIVE 点 + 当前源 + 时钟 + 真实规模/节目单状态，
            // 一眼知道在看哪个源、有多少频道、节目单对没对上（不编数据）。
            LiveHero(
                sourceName = current?.third?.name.orEmpty(),
                groupCount = shownGroups.size,
                channelTotal = total,
                epgText = when {
                    epgLoading -> "节目单加载中…"
                    epg != null -> "节目单 ${epg!!.channelCount} 频道"
                    epgFailed -> "节目单加载失败 · 点刷新重试"
                    else -> "该源未声明节目单"
                },
                nowMillis = nowMillis,
                onCollapse = { animateHeader(0f) },
            )
            // 源切换条（多源才出现，单源不占行）；默认源带标记。
            if (sources.size > 1) LazyRow(Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sources, key = { it.third.id }) { (label, _, site) ->
                    val selected = site.id == current?.third?.id
                    val isDefault = site.id == prefs.defaultSourceId
                    dev.yingzhou.app.ui.YzChip(
                        (if (label == site.name) site.name else "$label · ${site.name}") +
                            if (isDefault) " · 默认" else "",
                        selected = selected,
                        onClick = { sourceId = site.id; tab = LiveTab.ALL })
                }
            }
            // 视图页签：文字下划线式，与下方源/分组的筛选 chip 区分层级。
            dev.yingzhou.app.ui.YzTextTabs(
                LiveTab.entries.map { item -> when (item) {
                    LiveTab.ALL -> item.label
                    LiveTab.FAVORITES -> "${item.label} ${favorites.size}"
                    LiveTab.RECENT -> "${item.label} ${recent.size}"
                    LiveTab.SOURCES -> item.label
                } },
                selected = tab.ordinal,
                onSelect = { tab = LiveTab.entries[it] },
            )
            if (tab != LiveTab.SOURCES) {
                MediaQuery(query, { query = it },
                    if (tab == LiveTab.ALL && searchScope == LiveSearchScope.PROGRAMME)
                        "搜索节目名（如：新闻联播）" else "搜索频道",
                    Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp))
            }
            // 排序/筛选摘要 chip：默认折叠，挂在分组行尾（搜时挂范围行尾），
            // 不再独占一行把频道往下推；摘要如实带当前排序与已开的筛选。
            val sortActive = sort != LiveSort.SOURCE || mergeLines ||
                (onlyProgramme && epg != null)
            val sortChip: @Composable () -> Unit = {
                dev.yingzhou.app.ui.YzChip(
                    "排序筛选 · " + sort.label +
                        (if (mergeLines) " · 合并" else "") +
                        (if (onlyProgramme && epg != null) " · 有节目单" else "") +
                        (if (showSort) " · 收起" else " · 展开"),
                    selected = showSort || sortActive,
                    onClick = { showSort = !showSort })
            }
            // 搜索范围三档只在真搜索时出现（空搜时无意义，默认省一行）：
            // 当前源全表 / 全部源并行 / 节目单节目名。
            if (tab == LiveTab.ALL && query.isNotBlank()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    LiveSearchScope.entries.forEach { item ->
                        dev.yingzhou.app.ui.YzChip(item.label, selected = searchScope == item,
                            onClick = { searchScope = item; prefs.searchScope = item })
                    }
                    sortChip()
                    if (searching) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("搜索中…", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text(LiveRules.countLabel(
                            if (searchScope == LiveSearchScope.PROGRAMME)
                                programmeHits.orEmpty().size else rows.size,
                            searching = true, scope = searchScope),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (tab == LiveTab.ALL && query.isBlank()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (shownGroups.isNotEmpty()) {
                        dev.yingzhou.app.ui.YzChip("推荐", selected = group == null,
                            onClick = { group = null; current?.third?.let { load(it, null, 1, false) } })
                        dev.yingzhou.app.ui.YzChip(LiveRules.groupLabel("全部", total),
                            selected = group == GROUP_ALL,
                            onClick = { group = GROUP_ALL; current?.third?.let { load(it, GROUP_ALL, 1, false) } })
                        // 排序筛选紧跟推荐/全部，不埋在长分组列尾够不着。
                        sortChip()
                        shownGroups.forEach { name ->
                            dev.yingzhou.app.ui.YzChip(LiveRules.groupLabel(name, groupCounts[name]),
                                selected = group == name,
                                onClick = { group = name; current?.third?.let { load(it, name, 1, false) } })
                        }
                    }
                    if (shownGroups.isEmpty()) sortChip()
                }
            }
            // 展开的排序/合并/只看节目单工具条（频道页签；偏好持久化）。
            if (tab == LiveTab.ALL && showSort) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    LiveSort.entries.forEach { item ->
                        dev.yingzhou.app.ui.YzChip(item.label, selected = sort == item,
                            onClick = { sort = item; prefs.sort = item })
                    }
                    dev.yingzhou.app.ui.YzChip("合并线路", selected = mergeLines,
                        onClick = { mergeLines = !mergeLines; prefs.mergeLines = mergeLines })
                    dev.yingzhou.app.ui.YzChip(
                        when {
                            epg != null -> "只看有节目单"
                            onlyProgramme -> "只看有节目单（未生效·无节目单）"
                            else -> "只看有节目单（无节目单）"
                        },
                        // 无节目单时筛选实际没生效，不亮选中态骗人；仍可点关掉偏好。
                        selected = onlyProgramme && epg != null,
                        enabled = epg != null || onlyProgramme,
                        onClick = {
                            onlyProgramme = !onlyProgramme
                            prefs.onlyProgramme = onlyProgramme
                        })
                }
            }
            // 收藏/最近的清空入口（只清直播源的记录，不动影视收藏历史）。
            if ((tab == LiveTab.FAVORITES && favorites.isNotEmpty()) ||
                (tab == LiveTab.RECENT && recent.isNotEmpty())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
                    horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { confirmClear = tab }, modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error)) {
                        Text(if (tab == LiveTab.FAVORITES) "清空直播收藏" else "清空直播历史")
                    }
                }
            }
                }
            }
            // 收起后的细条：源名+频道数+展开钮，不占列表滑动空间。
            AnimatedVisibility(headerFraction < 0.02f,
                enter = expandVertically(tween(220)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(180))) {
                Row(Modifier.fillMaxWidth()
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp)
                    .clip(liveBowChip)
                    .background(dev.yingzhou.app.ui.yzQuietBrush(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.surfaceContainer))
                    .liveGradientBorder(liveBowChip)
                    .clickable { animateHeader(1f) }
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LivePulseDot(7.dp)
                    Text(current?.third?.name.orEmpty().ifBlank { "直播源" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    Text("${rows.size} 频道", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    dev.yingzhou.app.ui.YzIconButton("expand", "展开直播头部",
                        onClick = { animateHeader(1f) })
                }
            }
            // 夜航回望条：上一个频道一键切回（与上次互换，可来回切），
            // 兼「继续上次」；所属源已删/搜索中/源管理页不出现，不占列表。
            val memoryLast = lastChannel?.takeIf { siteOf(it.siteId) != null }
            val memoryPrev = previousChannel?.takeIf {
                siteOf(it.siteId) != null &&
                    LiveRules.canReturn(memoryLast, it)
            }
            if (memoryLast != null && tab != LiveTab.SOURCES && query.isBlank()) {
                Row(Modifier.fillMaxWidth()
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page,
                        vertical = 4.dp)
                    .clip(liveBowChip)
                    .background(dev.yingzhou.app.ui.yzQuietBrush(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.surfaceContainer))
                    .liveGradientBorder(liveBowChip)
                    .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(appGlyph(if (memoryPrev != null) "undo" else "history"),
                        null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text("夜航回望 · " +
                            if (memoryPrev != null) "上一个频道" else "上次观看",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary)
                        Text((memoryPrev ?: memoryLast).name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (memoryPrev != null) Text("上次看 ${memoryLast.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (memoryPrev != null) {
                        dev.yingzhou.app.ui.YzChip("继续上次", selected = false,
                            icon = "play",
                            onClick = { playMemory(memoryLast) })
                        dev.yingzhou.app.ui.YzChip("切回", selected = true,
                            icon = "undo",
                            onClick = { playMemory(memoryPrev) })
                    } else {
                        dev.yingzhou.app.ui.YzChip("继续播放", selected = true,
                            icon = "play",
                            onClick = { playMemory(memoryLast) })
                    }
                }
            }
            when {
                tab == LiveTab.SOURCES -> LiveSourceManager(
                    sources, current?.third?.id, repo, prefs,
                    onSwitch = { sourceId = it; tab = LiveTab.ALL },
                    onAdd = { adding = true }, onManageInterfaces = onManageInterfaces)
                tab == LiveTab.ALL && query.isNotBlank() &&
                    searchScope == LiveSearchScope.PROGRAMME ->
                    ProgrammeHits(programmeHits.orEmpty(), epg != null, nowMillis,
                        onPlayChannel = { displayName ->
                            val site = current?.third
                            if (site != null) scope.launch {
                                val hit = runCatching {
                                    repo.search(site, displayName, 1).list
                                }.getOrDefault(emptyList())
                                // 只播同名对齐的频道：匹配不上就明说，
                                // 绝不拿搜索首条冒充（点 A 播 B）。
                                val vod = hit.firstOrNull {
                                    LiveRules.normalizeName(it.vodName) ==
                                        LiveRules.normalizeName(displayName)
                                }
                                if (vod != null) playLive(
                                    site, preferredVod(site, vod),
                                    recordLine = false)
                                else error = "节目单频道「$displayName」在当前源里没对齐到频道，换个源或搜频道名试试。"
                            }
                        },
                        onClearQuery = { query = "" })
                loading && channels.isEmpty() && !searchingNow ->
                    LoadingBlock("正在加载频道…")
                // 筛选后本页为空但还有下一页：给继续加载入口，不误报「暂无频道」堵死分页。
                rows.isEmpty() && tab == LiveTab.ALL && query.isBlank() &&
                    group != null && page < pageCount && !loading ->
                    EmptyBlock("已加载的频道里暂无匹配",
                        "当前筛选下这一页没有频道，后续页面可能还有。",
                        actionLabel = "继续加载下一页（$page/$pageCount）",
                        onAction = {
                            current?.third?.let { load(it, group, page + 1, true) }
                        })
                error.isNotBlank() && rows.isEmpty() -> ErrorBlock(error, onRetry = {
                    error = ""; refresh()
                })
                rows.isEmpty() -> EmptyBlock(
                    if (query.isNotBlank()) "没有匹配的频道" else "暂无频道",
                    when {
                        query.isNotBlank() && searchScope == LiveSearchScope.CURRENT ->
                            "当前源没搜到，可切到「全部源」再搜。"
                        tab == LiveTab.FAVORITES -> "点频道卡片上的星标收藏常用频道。"
                        tab == LiveTab.RECENT -> "播放过的频道会出现在这里。"
                        onlyProgramme && epg != null ->
                            "当前列表没有正在播节目的频道，关掉「只看有节目单」看看。"
                        else -> "换个分组或切换直播源试试。"
                    },
                    actionLabel = when {
                        query.isNotBlank() -> "清除搜索"
                        tab == LiveTab.FAVORITES || tab == LiveTab.RECENT -> "去全部频道"
                        onlyProgramme && epg != null -> "显示全部频道"
                        else -> "刷新直播源"
                    },
                    onAction = when {
                        query.isNotBlank() -> ({ query = "" })
                        tab == LiveTab.FAVORITES || tab == LiveTab.RECENT ->
                            ({ tab = LiveTab.ALL })
                        onlyProgramme && epg != null -> ({ onlyProgramme = false })
                        else -> ({ refresh() })
                    })
                else -> ChannelList(
                    rows = rows, layout = layout, epg = epg, nowMillis = nowMillis,
                    showOwner = searchingNow && searchScope == LiveSearchScope.ALL_SOURCES,
                    isFavorite = { owner, vod ->
                        owner?.let { library.isFavorite(it.id, vod.vodId) } == true
                    },
                    onPlay = { owner, vod ->
                        owner?.let { playLive(it, preferredVod(it, vod)) }
                    },
                    onToggleFavorite = { owner, vod ->
                        owner?.let { site ->
                            if (library.isFavorite(site.id, vod.vodId))
                                library.removeFavorite(site.id, vod.vodId)
                            else library.addFavorite(LibraryStore.FavoriteEntry(
                                site.id, vod.vodId, vod.vodName, vod.vodPic,
                                typeName = vod.typeName,
                                createdAt = System.currentTimeMillis()))
                            favTick++
                        }
                    },
                    onProgramme = { owner, vod -> programmeOf = OwnedVod(owner, vod) },
                    onLines = { ownedRow -> linesOf = ownedRow },
                    onRemove = if (tab == LiveTab.RECENT) ({ owner, vod ->
                        owner?.let { library.removeHistory(it.id, vod.vodId); favTick++ }
                    }) else null,
                    canLoadMore = tab == LiveTab.ALL && query.isBlank() &&
                        group != null && page < pageCount,
                    loadingMore = loading,
                    pageLabel = "$page/$pageCount",
                    onLoadMore = {
                        if (!loading) current?.third?.let { load(it, group, page + 1, true) }
                    },
                )
            }
        }
    }
    if (adding) AddLiveSourceDialog(prefs, onDismiss = { adding = false },
        onDone = { adding = false; current?.third?.let { loadEpg(it) } })
    confirmClear?.let { clearTab ->
        AlertDialog(onDismissRequest = { confirmClear = null },
            title = { Text(if (clearTab == LiveTab.FAVORITES) "清空直播收藏" else "清空直播历史") },
            text = { Text("只清除直播源的${if (clearTab == LiveTab.FAVORITES) "收藏" else "播放历史"}，影视收藏与历史不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    if (clearTab == LiveTab.FAVORITES) favorites.forEach {
                        library.removeFavorite(it.sourceId, it.vodId)
                    } else recent.forEach { library.removeHistory(it.sourceId, it.vodId) }
                    favTick++; confirmClear = null
                }, colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error)) { Text("清空") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = null }) { Text("取消") } })
    }
    linesOf?.let { ownedRow ->
        // 该频道上次线路标出来：直点频道默认播它，选别的会更新记忆。
        val rememberedLineId = ownedRow.owner?.let {
            prefs.lastLineVodId(it.id, ownedRow.row.vod.vodName)
        }.orEmpty()
        AlertDialog(onDismissRequest = { linesOf = null },
            title = { Text("${ownedRow.row.vod.vodName} · 选线路（${ownedRow.row.lines} 条）") },
            text = {
                Column(Modifier.heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ownedRow.row.alternatives.forEachIndexed { index, vod ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .clip(liveBowChip)
                            .background(dev.yingzhou.app.ui.yzQuietBrush(
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                                MaterialTheme.colorScheme.surfaceContainer))
                            .liveGradientBorder(liveBowChip)
                            .clickable {
                                linesOf = null
                                ownedRow.owner?.let { playLive(it, vod) }
                            }.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(appGlyph("live"), null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text("线路 ${index + 1}" +
                                    vod.typeName.takeIf { it.isNotBlank() }
                                        ?.let { " · $it" }.orEmpty() +
                                    if (vod.vodId == rememberedLineId)
                                        " · 上次线路" else "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold)
                                // 备注与分组同文时不重复第二行。
                                if (vod.vodRemarks.isNotBlank() &&
                                    vod.vodRemarks != vod.typeName) Text(vod.vodRemarks,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(appGlyph("play"), "播放此线路", Modifier.size(20.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { linesOf = null }) { Text("关闭") } })
    }
    programmeOf?.let { owned ->
        ProgrammeDialog(owned = owned, epg = epg, nowMillis = nowMillis, repo = repo,
            onDismiss = { programmeOf = null },
            onPlay = { site, playVod, isCatchup ->
                programmeOf = null
                // 回看点播不是直播频道，不进夜航回望、不记线路；
                // 直播进回望且优先上次线路，但不冲掉已选线路记忆。
                if (isCatchup) onPlay(site, playVod)
                else playLive(site, preferredVod(site, playVod),
                    recordLine = false)
            })
    }
}

/**
 * 节目单弹窗（含回看）：窗口按频道回看天数放宽（不支持只留近 1 小时已播明示），
 * 已播且在窗口内可点生成回看地址走 onPlay，正在播可点进直播，
 * 不支持/超窗/未播出不可点并逐条明示。回看能力向所属源异步确认，
 * 确认前不冒充「不支持」。
 */
@Composable
private fun ProgrammeDialog(
    owned: OwnedVod,
    epg: dev.yingzhou.app.subscription.EpgGuide?,
    nowMillis: Long,
    repo: LiveSourceRepository,
    onDismiss: () -> Unit,
    /** 第三参 isCatchup：回看点播与直播分开，调用方据此决定是否记频道记忆。 */
    onPlay: (SubscriptionSite, Vod, Boolean) -> Unit,
) {
    val vod = owned.vod
    val scope = rememberCoroutineScope()
    // null=确认中，-1=确认失败/无所属源，0=不支持，>0=有效回看天数。
    var catchupDays by remember(owned) { mutableStateOf<Int?>(null) }
    var dialogError by remember(owned) { mutableStateOf("") }
    var resolving by remember(owned) { mutableStateOf(false) }
    LaunchedEffect(owned) {
        val site = owned.owner
        catchupDays = if (site == null) -1
            else runCatching { repo.catchupDays(site, vod.vodId) }.getOrElse { -1 }
    }
    val list = remember(epg, vod) {
        epg?.programmesFor(vod.tvgId, vod.vodName).orEmpty()
            .sortedBy { it.startMillis }
    }
    val visible = remember(list, catchupDays, nowMillis) {
        val from = LiveRules.programmeWindowStartMs(nowMillis, catchupDays)
        val until = LiveRules.programmeWindowEndMs(nowMillis)
        list.filter { it.stopMillis > from && it.startMillis < until }
    }
    // 打开先定位正在播（无则第一条未播），回看天数确认后窗口变化再定位一次。
    val focusIndex = visible.indexOfFirst { it.stopMillis > nowMillis }
        .takeIf { it >= 0 } ?: (visible.size - 1).coerceAtLeast(0)
    val timeFmt = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA) }
    val dayFmt = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA) }
    fun stamp(ms: Long): String {
        val sameDay = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.CHINA)
            .format(java.util.Date(ms)) ==
            java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.CHINA)
                .format(java.util.Date(nowMillis))
        return (if (sameDay) timeFmt else dayFmt).format(java.util.Date(ms))
    }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("${vod.vodName} · 节目单") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(when {
                    catchupDays == null -> "正在确认该频道回看能力…"
                    catchupDays!! > 0 -> "支持回看 · 近 ${catchupDays} 天已播节目可点播"
                    catchupDays == 0 -> "该频道不支持回看，已播节目不可点"
                    owned.owner == null -> "无所属源信息，无法确认回看，已播节目不可点"
                    else -> "回看能力确认失败，已播节目暂不可点"
                }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (dialogError.isNotBlank()) Text(dialogError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
                if (list.isEmpty()) dev.yingzhou.app.ui.InlineEmptyState("节目单里没有这个频道",
                        "该源节目单未与频道对齐（tvg-id/频道名不一致），换个源或直接播放频道。",
                        icon = dev.yingzhou.app.ui.appGlyph("live"))
                else if (visible.isEmpty()) dev.yingzhou.app.ui.InlineEmptyState(
                        "窗口内没有节目",
                        "节目单里这个频道近期没有节目记录，可直接播放频道。",
                        icon = dev.yingzhou.app.ui.appGlyph("live"))
                else key(catchupDays == null) {
                    LazyColumn(
                        state = rememberLazyListState(
                            initialFirstVisibleItemIndex = focusIndex),
                        modifier = Modifier.heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(visible,
                            key = { index, item -> "$index-${item.startMillis}-${item.stopMillis}" }) { _, item ->
                            val state = LiveRules.programmeState(
                                item.startMillis, item.stopMillis, nowMillis, catchupDays)
                            val clickable = !resolving && owned.owner != null &&
                                (state == LiveRules.ProgrammeState.PAST_CATCHUP ||
                                    state == LiveRules.ProgrammeState.LIVE)
                            val dim = state != LiveRules.ProgrammeState.LIVE &&
                                state != LiveRules.ProgrammeState.PAST_CATCHUP
                            Column(Modifier.fillMaxWidth()
                                .clip(liveBowChip)
                                .then(if (clickable) Modifier.clickable {
                                    val site = owned.owner ?: return@clickable
                                    if (state == LiveRules.ProgrammeState.LIVE) {
                                        onPlay(site, vod, false)
                                    } else {
                                        resolving = true; dialogError = ""
                                        scope.launch {
                                            val result = runCatching {
                                                repo.catchupVod(site, vod.vodId, item.title,
                                                    item.startMillis, item.stopMillis)
                                            }
                                            resolving = false
                                            val catchupVod = result.getOrNull()
                                            when {
                                                catchupVod != null -> onPlay(site, catchupVod, true)
                                                result.isFailure -> dialogError =
                                                    dev.yingzhou.app.diagnostics.HumanError.sanitize(
                                                        result.exceptionOrNull()?.message,
                                                        "回看地址生成失败") +
                                                        "。可直接播放频道，或稍后重试回看。"
                                                else -> dialogError =
                                                    "该节目无法生成回看地址（可能刚超出回看窗口，或源的回看模板不支持），可直接播放频道。"
                                            }
                                        }
                                    }
                                } else Modifier)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${stamp(item.startMillis)}–${stamp(item.stopMillis)}  ${item.title}",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (state == LiveRules.ProgrammeState.LIVE)
                                            FontWeight.SemiBold else FontWeight.Normal,
                                        color = when {
                                            state == LiveRules.ProgrammeState.LIVE ->
                                                MaterialTheme.colorScheme.primary
                                            dim -> MaterialTheme.colorScheme.onSurfaceVariant
                                            else -> MaterialTheme.colorScheme.onSurface
                                        })
                                    when (state) {
                                        LiveRules.ProgrammeState.PAST_CATCHUP -> Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Icon(appGlyph("play"), "回看此节目",
                                                Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary)
                                            Text("回看", style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary)
                                        }
                                        LiveRules.ProgrammeState.LIVE -> Text("正在播",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary)
                                        LiveRules.ProgrammeState.PAST_NO_CATCHUP -> Text("不支持回看",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        LiveRules.ProgrammeState.PAST_EXPIRED -> Text("已超出回看天数",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        LiveRules.ProgrammeState.PAST_UNKNOWN -> Text("回看待确认",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        LiveRules.ProgrammeState.FUTURE -> Text("未播出",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (state == LiveRules.ProgrammeState.LIVE && epg != null) {
                                    LinearProgressIndicator(
                                        progress = { epg.progressOf(item, nowMillis) },
                                        modifier = Modifier.fillMaxWidth().height(3.dp))
                                }
                                if (item.description.isNotBlank()) {
                                    Text(item.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("关闭") }
                Button(shape = liveBowChip, onClick = {
                    owned.owner?.let { onPlay(it, vod, false) }
                }, enabled = owned.owner != null) { Text("播放此频道") }
            }
        })
}

/** 频道列表：网格/列表双布局共用行数据与按键；滚近尾部自动加载更多。 */
@Composable
private fun ChannelList(
    rows: List<OwnedRow>,
    layout: LiveLayout,
    epg: dev.yingzhou.app.subscription.EpgGuide?,
    nowMillis: Long,
    showOwner: Boolean,
    isFavorite: (SubscriptionSite?, Vod) -> Boolean,
    onPlay: (SubscriptionSite?, Vod) -> Unit,
    onToggleFavorite: (SubscriptionSite?, Vod) -> Unit,
    onProgramme: (SubscriptionSite?, Vod) -> Unit,
    onLines: (OwnedRow) -> Unit,
    onRemove: ((SubscriptionSite?, Vod) -> Unit)?,
    canLoadMore: Boolean,
    loadingMore: Boolean,
    pageLabel: String,
    onLoadMore: () -> Unit,
) {
    val keyOf = { owned: OwnedRow ->
        (owned.owner?.id.orEmpty()) + "|" + owned.row.vod.vodId + "|" + owned.row.vod.vodName
    }
    if (layout == LiveLayout.GRID) {
        val gridState = rememberLazyGridState()
        LaunchedEffect(gridState, rows.size, canLoadMore) {
            snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .collect { last ->
                    if (canLoadMore && LiveRules.nearEnd(last, rows.size)) onLoadMore()
                }
        }
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(),
            state = gridState,
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap),
            verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap)) {
            itemsIndexed(rows, key = { _, owned -> keyOf(owned) }) { index, owned ->
                ChannelCard(owned, epg, nowMillis, showOwner, index = index,
                    favorite = isFavorite(owned.owner, owned.row.vod),
                    onPlay = { onPlay(owned.owner, owned.row.vod) },
                    onToggleFavorite = { onToggleFavorite(owned.owner, owned.row.vod) },
                    onProgramme = { onProgramme(owned.owner, owned.row.vod) },
                    onLines = { onLines(owned) },
                    onRemove = onRemove?.let { remove ->
                        { remove(owned.owner, owned.row.vod) }
                    })
            }
            if (canLoadMore) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    dev.yingzhou.app.ui.YzTonalButton(
                        if (loadingMore) "加载中…"
                        else "加载更多频道（$pageLabel，滚动也会自动加载）",
                        onLoadMore, Modifier.fillMaxWidth(), enabled = !loadingMore)
                }
            }
        }
    } else {
        val listState = rememberLazyListState()
        LaunchedEffect(listState, rows.size, canLoadMore) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .collect { last ->
                    if (canLoadMore && LiveRules.nearEnd(last, rows.size)) onLoadMore()
                }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState,
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(rows, key = { _, owned -> keyOf(owned) }) { index, owned ->
                ChannelRowItem(owned, epg, nowMillis, showOwner, index = index,
                    favorite = isFavorite(owned.owner, owned.row.vod),
                    onPlay = { onPlay(owned.owner, owned.row.vod) },
                    onToggleFavorite = { onToggleFavorite(owned.owner, owned.row.vod) },
                    onProgramme = { onProgramme(owned.owner, owned.row.vod) },
                    onLines = { onLines(owned) },
                    onRemove = onRemove?.let { remove ->
                        { remove(owned.owner, owned.row.vod) }
                    })
            }
            if (canLoadMore) {
                item {
                    dev.yingzhou.app.ui.YzTonalButton(
                        if (loadingMore) "加载中…"
                        else "加载更多频道（$pageLabel，滚动也会自动加载）",
                        onLoadMore, Modifier.fillMaxWidth(), enabled = !loadingMore)
                }
            }
        }
    }
}

@Composable
private fun ChannelLogo(vod: Vod, size: androidx.compose.ui.unit.Dp) {
    val c = MaterialTheme.colorScheme
    val shape = liveBowChip
    Box(Modifier.size(size).shadow(3.dp, shape, clip = false,
            ambientColor = c.primary.copy(alpha = .22f),
            spotColor = c.primary.copy(alpha = .16f))
        .clip(shape)
        .background(Brush.linearGradient(listOf(
            lerp(c.surfaceContainerHigh, c.primary, .28f),
            lerp(c.surfaceContainer, c.tertiary, .22f))))
        .liveGradientBorder(shape),
        contentAlignment = Alignment.Center) {
        if (vod.vodPic.isNotBlank()) coil.compose.AsyncImage(vod.vodPic, vod.vodName,
            Modifier.fillMaxSize().padding(3.dp).clip(liveBowChip)
                .liveCoverFade(vod.vodPic),
            contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        else Text(vod.vodName.take(1).ifBlank { "视" }, color = c.onSurface,
            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

/** 呼吸 LIVE 点：直播身份的活气，只动透明度与光晕，不抢频道名。 */
@Composable
private fun LivePulseDot(size: androidx.compose.ui.unit.Dp = 9.dp) {
    val c = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "live-pulse")
    val alpha by transition.animateFloat(
        initialValue = .45f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "live-pulse-alpha")
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.size(size * 2.1f).clip(CircleShape)
            .background(c.error.copy(alpha = .20f * alpha)))
        Box(Modifier.size(size).clip(CircleShape)
            .background(c.error.copy(alpha = alpha))
            .border(1.dp, Color.White.copy(alpha = .55f), CircleShape))
    }
}

/** LIVE 角标：红渐变胶囊 + 呼吸点，网格/列表/主视觉共用。 */
@Composable
private fun LiveBadge() {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(liveBowChip)
        .background(Brush.horizontalGradient(listOf(
            lerp(c.error, Color.White, .12f), c.error,
            lerp(c.error, Color.Black, .16f))))
        .border(1.dp, Color.White.copy(alpha = .28f), liveBowChip)
        .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White))
        Text("LIVE", fontFamily = FontFamily.Monospace, fontSize = 10.sp,
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.Bold, color = Color.White)
    }
}

/**
 * 直播主视觉卡（瘦身版）：两行讲清源名/时钟/频道分组/节目单，
 * 右上收起钮一键把整段头部收掉让频道列表全屏；也可上滑列表随滑收起。
 * 数据全来自当前源实况，不编。
 */
@Composable
private fun LiveHero(
    sourceName: String, groupCount: Int,
    channelTotal: Int, epgText: String, nowMillis: Long,
    onCollapse: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
        .format(java.util.Date(nowMillis))
    Box(Modifier.fillMaxWidth()
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp)
        .shadow(dev.yingzhou.app.ui.YzElevation.raised, liveBowHero, clip = false,
            ambientColor = c.primary.copy(alpha = .30f),
            spotColor = c.primary.copy(alpha = .20f))
        .clip(liveBowHero)
        .background(Brush.linearGradient(listOf(
            lerp(c.surfaceContainerHigh, c.primary, .42f),
            lerp(c.surfaceContainer, c.tertiary, .26f),
            c.surfaceContainerLow.copy(alpha = .96f))))
        .liveGradientBorder(liveBowHero)
        .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)) {
        Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
            Color.White.copy(alpha = .13f), Color.Transparent,
            c.primary.copy(alpha = .06f)))))
        LiveWaterlines(c.primary,
            Modifier.align(Alignment.BottomEnd).size(width = 120.dp, height = 52.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LivePulseDot(8.dp)
                Text("LIVE", fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp, letterSpacing = 1.8.sp,
                    fontWeight = FontWeight.Bold, color = c.error)
                Text(sourceName.ifBlank { "直播源" },
                    fontSize = 19.sp, lineHeight = 24.sp,
                    letterSpacing = (-.3).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                Text(clock, fontFamily = FontFamily.Monospace,
                    fontSize = 20.sp, lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold)
                dev.yingzhou.app.ui.YzIconButton("collapse",
                    "收起头部，频道列表全屏", onClick = onCollapse)
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$channelTotal 频道 · $groupCount 分组",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold, color = c.primary)
                Text(epgText, style = MaterialTheme.typography.labelSmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun NowNextText(
    epg: dev.yingzhou.app.subscription.EpgGuide?, vod: Vod, nowMillis: Long,
) {
    val c = MaterialTheme.colorScheme
    val nowNext = epg?.nowNext(vod.tvgId, vod.vodName, nowMillis) ?: return
    val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
    nowNext.first?.let { current ->
        Text("正在播 ${fmt.format(java.util.Date(current.startMillis))} ${current.title}",
            style = MaterialTheme.typography.bodySmall, color = c.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        // EPG 进度：渐变填充 + 静默轨道，一眼看出这档节目播到哪。
        Box(Modifier.fillMaxWidth().height(4.dp)
            .clip(liveBowChip)
            .background(c.surfaceContainerHighest.copy(alpha = .65f))) {
            Box(Modifier.fillMaxWidth(
                    epg.progressOf(current, nowMillis).coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(liveBowChip)
                .background(dev.yingzhou.app.ui.yzAccentBrush(c.primary, c.tertiary)))
        }
        nowNext.second?.let { next ->
            Text("接下来 ${fmt.format(java.util.Date(next.startMillis))} ${next.title}",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelCard(
    owned: OwnedRow,
    epg: dev.yingzhou.app.subscription.EpgGuide?,
    nowMillis: Long,
    showOwner: Boolean,
    index: Int = 0,
    favorite: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onProgramme: () -> Unit,
    onLines: () -> Unit,
    onRemove: (() -> Unit)?,
) {
    val vod = owned.row.vod
    val c = MaterialTheme.colorScheme
    val cardShape = liveBowCard
    Box(Modifier.shadow(dev.yingzhou.app.ui.YzElevation.raised, cardShape, clip = false,
            ambientColor = c.primary.copy(alpha = .26f),
            spotColor = c.primary.copy(alpha = .18f))
        .clip(cardShape)
        .background(dev.yingzhou.app.ui.yzCardBrush(
            c.surfaceContainerHigh, c.surfaceContainer))
        .liveGradientBorder(cardShape)
        .clickable(onClick = onPlay)) {
        // 顶缘水痕光（与 YzGlassCard 同识别点）。
        Box(Modifier.align(Alignment.TopStart).padding(start = 22.dp)
            .width(46.dp).height(3.dp).clip(liveBowChip)
            .background(dev.yingzhou.app.ui.yzAccentBrush(c.primary, c.tertiary)))
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelLogo(vod, 46.dp)
                Spacer(Modifier.width(9.dp))
                LiveBadge()
                Spacer(Modifier.weight(1f))
                // 编号索引靠右上：扫网格先认序号，再认台名。
                Text(String.format(java.util.Locale.ROOT, "%02d", index + 1),
                    fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.onSurfaceVariant.copy(alpha = .65f))
            }
            Text(vod.vodName, fontSize = 16.sp, lineHeight = 21.sp,
                fontWeight = FontWeight.Bold,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // LIVE 角标已表明直播身份，这里只写真分组/所属源，无则整行不占位。
            val meta = listOf(vod.typeName,
                if (showOwner) owned.owner?.name.orEmpty() else "")
                .filter { it.isNotBlank() }.distinct().joinToString(" · ")
            if (meta.isNotBlank()) Text(meta,
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            NowNextText(epg, vod, nowMillis)
            // 按键落卡片底行拇指区：移除（低频/破坏性）最左弱化，
            // 节目单→线路→收藏向右递增，收藏最右（旧版收藏在卡顶右够不着）。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (onRemove != null) {
                    dev.yingzhou.app.ui.YzIconButton(
                        "close", "移除这条历史", onRemove, tint = c.onSurfaceVariant)
                }
                Spacer(Modifier.weight(1f))
                dev.yingzhou.app.ui.YzIconButton("calendar", "节目单", onProgramme)
                if (owned.row.lines > 1) {
                    dev.yingzhou.app.ui.YzChip("${owned.row.lines} 线路", selected = false, onClick = onLines)
                }
                dev.yingzhou.app.ui.YzIconButton(
                    if (favorite) "favorite-filled" else "favorite",
                    if (favorite) "取消收藏" else "收藏频道", onToggleFavorite,
                    selected = favorite,
                    tint = if (favorite) c.primary else c.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelRowItem(
    owned: OwnedRow,
    epg: dev.yingzhou.app.subscription.EpgGuide?,
    nowMillis: Long,
    showOwner: Boolean,
    index: Int = 0,
    favorite: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onProgramme: () -> Unit,
    onLines: () -> Unit,
    onRemove: (() -> Unit)?,
) {
    val vod = owned.row.vod
    val c = MaterialTheme.colorScheme
    val rowShape = liveBowCard
    val hasNow = epg?.nowNext(vod.tvgId, vod.vodName, nowMillis)?.first != null
    Box(Modifier.shadow(dev.yingzhou.app.ui.YzElevation.raised, rowShape, clip = false,
            ambientColor = c.primary.copy(alpha = .22f),
            spotColor = c.primary.copy(alpha = .15f))
        .clip(rowShape)
        .background(dev.yingzhou.app.ui.yzCardBrush(
            c.surfaceContainerHigh, c.surfaceContainer))
        .liveGradientBorder(rowShape)
        .clickable(onClick = onPlay)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 有正在播节目的频道左缘亮一条强调线，扫列表先看到能看的。
            Box(Modifier.width(4.dp).height(44.dp)
                .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip))
                .background(if (hasNow)
                    dev.yingzhou.app.ui.yzAccentBrush(c.primary, c.tertiary)
                    else Brush.verticalGradient(listOf(
                        c.outlineVariant.copy(alpha = 0f),
                        c.outlineVariant.copy(alpha = 0f)))))
            Text(String.format(java.util.Locale.ROOT, "%02d", index + 1),
                fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = c.onSurfaceVariant.copy(alpha = .65f))
            ChannelLogo(vod, 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(vod.vodName, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                val meta = listOf(vod.typeName,
                    if (showOwner) owned.owner?.name.orEmpty() else "")
                    .filter { it.isNotBlank() }.distinct().joinToString(" · ")
                if (meta.isNotBlank()) Text(meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                NowNextText(epg, vod, nowMillis)
            }
            // 右侧按键向拇指递增：移除最内弱化，节目单→线路→收藏最右
            // （旧版移除在最右，拇指最容易误触破坏性键）。
            if (onRemove != null) {
                dev.yingzhou.app.ui.YzIconButton(
                    "close", "移除这条历史", onRemove, tint = c.onSurfaceVariant)
            }
            dev.yingzhou.app.ui.YzIconButton("calendar", "节目单", onProgramme)
            if (owned.row.lines > 1) {
                dev.yingzhou.app.ui.YzChip("${owned.row.lines} 线路", selected = false, onClick = onLines)
            }
            dev.yingzhou.app.ui.YzIconButton(
                if (favorite) "favorite-filled" else "favorite",
                if (favorite) "取消收藏" else "收藏频道", onToggleFavorite,
                selected = favorite,
                tint = if (favorite) c.primary else c.onSurfaceVariant)
        }
    }
}

/** 搜节目结果：节目名命中行，点「播放」对齐到当前源频道直接播。 */
@Composable
private fun ProgrammeHits(
    hits: List<Pair<String, dev.yingzhou.app.subscription.EpgProgramme>>,
    hasEpg: Boolean,
    nowMillis: Long,
    onPlayChannel: (String) -> Unit,
    onClearQuery: () -> Unit,
) {
    if (!hasEpg) {
        EmptyBlock("当前源没有节目单", "搜节目需要源声明节目单（x-tvg-url），可切换到有节目单的源，或改搜频道名。",
            actionLabel = "清除搜索", onAction = onClearQuery)
        return
    }
    if (hits.isEmpty()) {
        EmptyBlock("节目单里没有这个节目", "只搜未结束的节目，换个节目名或切到「当前源」搜频道。",
            actionLabel = "清除搜索", onAction = onClearQuery)
        return
    }
    val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(hits, key = { it.first + it.second.startMillis + it.second.title }) { (channel, item) ->
            val live = nowMillis in item.startMillis until item.stopMillis
            Box(Modifier.shadow(dev.yingzhou.app.ui.YzElevation.raised, liveBowCard,
                    clip = false,
                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .20f),
                    spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .14f))
                .clip(liveBowCard)
                .background(dev.yingzhou.app.ui.yzCardBrush(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.colorScheme.surfaceContainer))
                .liveGradientBorder(liveBowCard)) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text("$channel · ${fmt.format(java.util.Date(item.startMillis))}" +
                            if (live) " · 正在播" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (live) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    dev.yingzhou.app.ui.YzPrimaryButton("播放频道",
                        { onPlayChannel(channel) })
                }
            }
        }
    }
}

@Composable
private fun AddLiveSourceDialog(prefs: LivePrefs, onDismiss: () -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    // 与接口入口同一粘贴清洗：整段文字提取地址、中文路径不截断（23 条）。
    val cleanedUrl = dev.yingzhou.app.subscription.SubscriptionUrls.cleanInput(url)
    val urlValid = cleanedUrl.startsWith("http://", true) ||
        cleanedUrl.startsWith("https://", true)
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    AlertDialog(onDismissRequest = { if (!busy || busyEscape) onDismiss() }, title = { Text("添加直播源") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("填 M3U/TXT 直播地址、含直播站的接口地址，或 EPG 节目单地址（XMLTV/.xml.gz，存为备用节目单）。名称可不填，按地址自动命名。",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(name, { if (it.length <= 80) name = it },
                    label = { Text("名称（可不填）") },
                    placeholder = { Text("例如：我的直播") }, singleLine = true, enabled = !busy)
                OutlinedTextField(url, { url = it }, label = { Text("直播源地址") },
                    placeholder = { Text("https://…/live.m3u") }, singleLine = true,
                    enabled = !busy,
                    isError = url.isNotBlank() && !urlValid,
                    supportingText = if (url.isNotBlank() && !urlValid)
                        ({ Text("地址须以 http:// 或 https:// 开头") }) else null)
                OutlinedButton(onClick = {
                    val pasted = clipboard.getText()?.text.orEmpty().trim()
                    if (pasted.isBlank()) error = "剪贴板里没有文本，先复制直播源地址再粘贴。"
                    else {
                        url = dev.yingzhou.app.subscription.SubscriptionUrls.cleanInput(pasted)
                        error = ""
                    }
                }, enabled = !busy) {
                    Icon(appGlyph("paste"), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("粘贴剪贴板地址")
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(enabled = !busy && urlValid, shape = liveBowChip, onClick = {
                busy = true; error = ""
                scope.launch {
                    try {
                        val label = name.trim().ifBlank { LiveRules.hostLabel(cleanedUrl) }
                        val imported = AppGraph.content.subscriptions.edit("", label, cleanedUrl)
                        if (imported.liveCount > 0) onDone()
                        else error = "这是点播接口，已导入接口管理，可在首页选择站点；" +
                            "直播区块没有新增频道，直播请填 M3U/TXT 地址"
                    } catch (e: dev.yingzhou.app.subscription.SubscriptionFailure) {
                        if (e.code == "EPG_XMLTV") {
                            // 节目单不是频道源：存为备用 EPG 并立即给当前源加载，不再误判加密配置。
                            prefs.customEpgUrl = cleanedUrl; onDone()
                        } else error = dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "导入失败，请检查地址")
                    } catch (e: Exception) {
                        error = dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "导入失败，请检查地址")
                    } finally { busy = false }
                }
            }) { Text(if (busy) "导入中…" else "导入") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy || busyEscape) { Text("取消") } })
}

@Composable
private fun LiveSourceManager(
    sources: List<Triple<String, String, SubscriptionSite>>,
    currentId: String?,
    repo: LiveSourceRepository,
    prefs: LivePrefs,
    onSwitch: (String) -> Unit,
    onAdd: () -> Unit,
    onManageInterfaces: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var stats by remember(sources) {
        mutableStateOf(sources.associate { it.third.id to prefs.sourceStat(it.third.id) }
            .filterValues { it.isNotBlank() })
    }
    var testing by remember { mutableStateOf<String?>(null) }
    var testingAll by remember { mutableStateOf(false) }
    var defaultId by remember { mutableStateOf(prefs.defaultSourceId) }
    var deleting by remember { mutableStateOf<Triple<String, String, SubscriptionSite>?>(null) }
    var addingPreset by remember { mutableStateOf<String?>(null) }
    var presetError by remember { mutableStateOf("") }

    suspend fun testOne(site: SubscriptionSite) {
        testing = site.id
        // 检查先失效缓存，看的是源当前状态不是 5 分钟前的快照。
        repo.invalidate(site)
        val text = try {
            val info = repo.stats(site)
            "${info.channels} 频道 · ${info.groups} 分组 · " +
                if (info.epgUrl.isNotBlank())
                    "节目单 ${LiveRules.hostLabel(info.epgUrl)}" else "无节目单声明"
        } catch (e: Exception) { "加载失败：" + dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "未知错误") }
        stats = stats + (site.id to text)
        prefs.putSourceStat(site.id, text)
        testing = null
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            dev.yingzhou.app.ui.YzPrimaryButton("添加直播源", onAdd)
            dev.yingzhou.app.ui.YzTonalButton("接口管理", onManageInterfaces)
            OutlinedButton(enabled = !testingAll && testing == null,
                shape = liveBowChip, onClick = {
                testingAll = true
                scope.launch {
                    // 逐个测（不并行轰源），结果逐个落盘显示。
                    sources.forEach { testOne(it.third) }
                    testingAll = false
                }
            }) { Text(if (testingAll) "检查全部源中…" else "检查全部源") }
        }
        Text("默认源是进直播专区先打开的源；检查结果会保留；它只说明频道表能拉取，不代表播放不卡。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        sources.forEach { entry ->
            val (label, _, site) = entry
            Box(Modifier.shadow(dev.yingzhou.app.ui.YzElevation.raised, liveBowCard,
                    clip = false,
                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .20f),
                    spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .14f))
                .clip(liveBowCard)
                .background(dev.yingzhou.app.ui.yzCardBrush(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.colorScheme.surfaceContainer))
                .liveGradientBorder(liveBowCard)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (label == site.name) site.name else "$label · ${site.name}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (site.id == currentId) Text("使用中",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold)
                        if (site.id == defaultId) Text(" · 默认",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium)
                    }
                    Text(
                        (if (site.kind == AdapterKind.LIVE_TXT) "TXT" else "M3U") +
                            " · ${LiveRules.hostLabel(site.api)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stats[site.id] ?: "未检查 · 点「检查」看频道数与节目单",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // 主行动「切换」实心、检查/默认描边、删除弱红文字，三档分明。
                        Button(onClick = { onSwitch(site.id) },
                            enabled = site.id != currentId,
                            shape = liveBowChip) { Text("切换") }
                        OutlinedButton(enabled = testing == null && !testingAll, onClick = {
                            scope.launch { testOne(site) }
                        }) { Text(if (testing == site.id) "检查中…" else "检查") }
                        OutlinedButton(enabled = site.id != defaultId, onClick = {
                            prefs.defaultSourceId = site.id; defaultId = site.id
                        }) { Text("设为默认") }
                        TextButton(onClick = { deleting = entry },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error)) { Text("删除") }
                    }
                }
            }
        }
        // 预置直播源（实测收录，见 LivePresets）：一键导入，已添加的不重复加。
        Text("预置直播源", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold)
        Text("频道数为收录时实测，源方每日更新；🪜需梯子的国内直连打不开，GitHub 托管源国内可能不稳。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (presetError.isNotBlank()) Text(presetError,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
        val addedUrls = sources.map { it.third.api }.toSet()
        LivePresets.groups.forEach { group ->
            Text(group, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary)
            LivePresets.all.filter { it.group == group }.forEach { preset ->
                val added = preset.url in addedUrls
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(preset.name, style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text("${preset.network} · 约 ${preset.channels} 频道" +
                            if (preset.epg) " · 有节目单" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(enabled = !added && addingPreset == null,
                        shape = liveBowChip, onClick = {
                            addingPreset = preset.url; presetError = ""
                            scope.launch {
                                try {
                                    val imported = AppGraph.content.subscriptions
                                        .edit("", preset.label, preset.url)
                                    if (imported.liveCount == 0)
                                        presetError = "「${preset.name}」导入后无直播频道，源可能已失效"
                                } catch (e: Exception) {
                                    presetError = "「${preset.name}」添加失败：" +
                                        dev.yingzhou.app.diagnostics.HumanError
                                            .sanitize(e.message, "请检查网络")
                                } finally { addingPreset = null }
                            }
                        }) {
                        Text(when {
                            added -> "已添加"
                            addingPreset == preset.url -> "添加中…"
                            else -> "添加"
                        })
                    }
                }
            }
        }
    }
    deleting?.let { (label, configId, site) ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除直播源") },
            text = { Text("删除「$label」整个接口配置？其中其他站点也会一并移除，收藏与历史保留。") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    if (prefs.defaultSourceId == site.id) {
                        prefs.defaultSourceId = ""; defaultId = ""
                    }
                    scope.launch { runCatching { AppGraph.content.subscriptions.remove(configId) } }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}
