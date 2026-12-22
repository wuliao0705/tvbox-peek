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

/**
 * 直播筛选 chip（10-16 设计系统）：玻璃面+发丝描边，选中只染
 * 1.5dp 主色描边+圆点、不平涂；计数弱化为尾随小字，不与名称抢层级。
 * 分组/源/排序/搜索范围/线路/回望动作共用一支笔。
 */
@Composable
private fun LiveFilterChip(
    label: String, selected: Boolean, modifier: Modifier = Modifier,
    count: Int? = null, icon: String? = null, enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(modifier.heightIn(min = 40.dp)
        .clip(liveBowChip)
        .background(dev.yingzhou.app.ui.yzQuietBrush(
            c.surfaceContainerHigh, c.surfaceContainer))
        .border(if (selected) 1.5.dp else 1.dp,
            if (selected) c.primary
            else c.outlineVariant.copy(alpha = dev.yingzhou.app.ui.YzAlpha.hairline),
            liveBowChip)
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selected) Box(Modifier.size(6.dp).clip(CircleShape)
            .background(c.primary))
        if (icon != null) Icon(appGlyph(icon), null, Modifier.size(16.dp),
            tint = if (selected) c.primary else c.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                !enabled -> c.onSurfaceVariant.copy(alpha = .45f)
                selected -> c.onSurface
                else -> c.onSurfaceVariant
            },
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null && count > 0) Text(count.toString(),
            fontFamily = FontFamily.Monospace, fontSize = 11.sp,
            color = c.onSurfaceVariant.copy(alpha = .75f))
    }
}

/** 真实小标（清晰度/上次观看/使用中/默认）：描边小舱，无数据不画。 */
@Composable
private fun LiveTag(text: String, accent: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(liveBowChip)
        .border(1.dp,
            if (accent) c.primary.copy(alpha = .65f)
            else c.outlineVariant.copy(alpha = dev.yingzhou.app.ui.YzAlpha.hairline),
            liveBowChip)
        .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (accent) Box(Modifier.size(5.dp).clip(CircleShape)
            .background(c.primary))
        Text(text, fontSize = 10.sp, lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (accent) c.primary else c.onSurfaceVariant,
            maxLines = 1)
    }
}

/** 卡内安静动作：图标+小字、40dp 触摸高，不再三枚 48 图标座抢卡面。 */
@Composable
private fun LiveCardAction(
    icon: String, label: String, description: String = label,
    accent: Boolean = false, onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.heightIn(min = 40.dp).clip(liveBowChip)
        .clickable(onClick = onClick)
        .padding(horizontal = 5.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(appGlyph(icon), description, Modifier.size(16.dp),
            tint = if (accent) c.primary else c.onSurfaceVariant)
        if (label.isNotEmpty()) Text(label, fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (accent) c.primary else c.onSurfaceVariant,
            maxLines = 1)
    }
}

private enum class LiveTab(val label: String) { ALL("频道"), FAVORITES("收藏"), RECENT("最近"), SOURCES("源管理") }

/** 「全部」伪分组标识（区别于 null=推荐前 60 与真实分组名）。 */
private const val GROUP_ALL = "__yingzhou_all__"

/**
 * 直播错误横幅是否显示（纯函数便于单测）：源管理页不打扰；
 * 空列表整页错误由 ErrorBlock 承担不重复；其余（有频道/节目单分支/
 * 筛选空页还有下一页）错误只能靠横幅，旧版被吞。
 */
internal fun liveErrorBannerVisible(
    error: String, rowsEmpty: Boolean, programmeBranch: Boolean,
    filteredContinue: Boolean, sourcesTab: Boolean,
): Boolean = error.isNotBlank() && !sourcesTab &&
    (!rowsEmpty || programmeBranch || filteredContinue)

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
    // 22轮4：源总频道数与当前分组数分开记——旧版共用 total，点进
    // 分组后「全部」chip 与头部总数被分组数覆盖，口径漂移。
    var allTotal by remember { mutableIntStateOf(0) }
    // 22轮新扫：频道搜索失败与真无匹配分开说，可重试。
    var searchFailed by remember { mutableStateOf(false) }
    var searchRetry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    // 错误横幅口径：追加（下一页）失败重试仍走下一页不回第一页；
    // 节目单没对齐这类非加载错误不可重试，只给关闭。
    var errorAppend by remember { mutableStateOf(false) }
    var errorRetryable by remember { mutableStateOf(false) }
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
    // 搜索框默认收起为页签行最右搜索键（16 功能键规则：搜索恒最右），
    // 点开才占一行；有查询词时恒展开，不把正在搜的状态藏起来。
    var showSearch by rememberSaveable { mutableStateOf(false) }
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
            // 追加重试也清旧错误：成功后不留过期横幅，失败会重新写入。
            loading = true; error = ""; errorAppend = false; errorRetryable = false
            try {
                if (gen != loadGen) return@launch
                when (targetGroup) {
                    null -> {
                        val home = repo.home(site)
                        if (gen != loadGen) return@launch
                        groups = home.classes.map { it.typeName }
                        channels = home.list; page = 1; pageCount = 1
                        total = home.list.size
                        val counts = try { repo.groupCounts(site) }
                            catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { emptyMap() }
                        if (gen == loadGen && counts.isNotEmpty()) {
                            groupCounts = counts
                            total = counts.values.sum(); allTotal = total
                        }
                    }
                    GROUP_ALL -> {
                        val data = repo.all(site, targetPage)
                        if (gen != loadGen) return@launch
                        channels = if (append) (channels + data.list).distinctBy { it.vodId } else data.list
                        page = data.page; pageCount = data.pageCount; total = data.total
                        allTotal = data.total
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
                    errorAppend = append; errorRetryable = true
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
        // 22轮4：换源先清旧源分组/计数/频道，不让旧内容挂在新源名下。
        group = null; epg = null; groups = emptyList(); groupCounts = emptyMap()
        channels = emptyList(); page = 1; pageCount = 1; total = 0; allTotal = 0
        error = ""; searchOwned = null; programmeHits = null; searchFailed = false
        load(site, null, 1, false)
        loadEpg(site)
    }
    // 三档搜索：当前源全表 / 全部源并行 / 节目单按节目名。防抖 250ms。
    LaunchedEffect(query, current?.third?.id, tab, searchScope, epg, searchRetry) {
        val site = current?.third
        if (tab != LiveTab.ALL || query.isBlank() || site == null) {
            searchOwned = null; programmeHits = null; searching = false
            searchFailed = false
            return@LaunchedEffect
        }
        searching = true; searchFailed = false
        kotlinx.coroutines.delay(250)
        when (searchScope) {
            LiveSearchScope.CURRENT -> {
                programmeHits = null
                searchOwned = try {
                    repo.search(site, query.trim(), 1).list
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { searchFailed = true; emptyList() }
                    .map { OwnedVod(site, it) }
            }
            LiveSearchScope.ALL_SOURCES -> {
                programmeHits = null
                searchOwned = try {
                    repo.searchAcross(sources.map { it.third }, query.trim())
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { searchFailed = true; emptyList() }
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
        owned, mergeLines, sort, onlyProgramme, epg, favTick, nowMillis, tab) {
        val merged = owned.groupBy { it.owner?.id.orEmpty() }.values.flatMap { sameOwner ->
            LiveRules.mergeLines(sameOwner.map { it.vod }, mergeLines)
                .map { OwnedRow(sameOwner.first().owner, it) }
        }
        // 22轮9：「只看有节目单」只筛频道页，收藏/最近不被它藏掉。
        val filtered = if (tab == LiveTab.ALL && onlyProgramme && epg != null) merged.filter {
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
    BackHandler(enabled = query.isNotBlank() || group != null ||
        tab != LiveTab.ALL) {
        when {
            query.isNotBlank() -> query = ""
            // 22轮37：收藏/最近/源管理页签先回频道页，再按才回首页。
            tab != LiveTab.ALL -> tab = LiveTab.ALL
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
            // 直播状态条（替旧 80dp LIVE 大卡）：呼吸点+源名+时钟一行，
            // 规模/节目单状态一行小字；无卡盒无阴影，层级靠字号与留白。
            LiveStatusStrip(
                sourceName = current?.third?.name.orEmpty(),
                groupCount = shownGroups.size,
                channelTotal = if (allTotal > 0) allTotal else total,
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
                    LiveFilterChip(
                        (if (label == site.name) site.name else "$label · ${site.name}") +
                            if (isDefault) " · 默认" else "",
                        selected = selected,
                        onClick = { sourceId = site.id; tab = LiveTab.ALL })
                }
            }
                }
            }
            // 吸顶筛选区：页签+搜索键+分组轨不随头部收起，
            // 滑到频道墙深处也能换分组/搜频道（旧版整段收掉够不着）。
            // 视图页签：文字下划线式，与下方分组筛选 chip 区分层级；
            // 搜索键恒在行尾最右（16 规则），点开才展开搜索框。
            Row(Modifier.fillMaxWidth()
                .padding(end = dev.yingzhou.app.ui.YzSpace.page - 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                dev.yingzhou.app.ui.YzTextTabs(
                    LiveTab.entries.map { item -> when (item) {
                        LiveTab.ALL -> item.label
                        LiveTab.FAVORITES -> "${item.label} ${favorites.size}"
                        LiveTab.RECENT -> "${item.label} ${recent.size}"
                        LiveTab.SOURCES -> item.label
                    } },
                    selected = tab.ordinal,
                    onSelect = { tab = LiveTab.entries[it] },
                    modifier = Modifier.weight(1f),
                    horizontalPadding = dev.yingzhou.app.ui.YzSpace.page,
                )
                if (tab != LiveTab.SOURCES) {
                    dev.yingzhou.app.ui.YzIconButton("search",
                        if (showSearch || query.isNotBlank()) "收起搜索" else "搜索频道",
                        onClick = {
                            if (query.isBlank()) showSearch = !showSearch
                            else showSearch = true
                        },
                        selected = showSearch || query.isNotBlank())
                }
            }
            AnimatedVisibility(tab != LiveTab.SOURCES &&
                    (showSearch || query.isNotBlank()),
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(160))) {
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
                LiveFilterChip(
                    "排序 · " + sort.label +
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
                        LiveFilterChip(item.label, selected = searchScope == item,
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
                        LiveFilterChip("推荐", selected = group == null,
                            onClick = { group = null; current?.third?.let { load(it, null, 1, false) } })
                        LiveFilterChip("全部", count = if (allTotal > 0) allTotal else total,
                            selected = group == GROUP_ALL,
                            onClick = { group = GROUP_ALL; current?.third?.let { load(it, GROUP_ALL, 1, false) } })
                        // 排序筛选紧跟推荐/全部，不埋在长分组列尾够不着。
                        sortChip()
                        shownGroups.forEach { name ->
                            LiveFilterChip(name, count = groupCounts[name],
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
                        LiveFilterChip(item.label, selected = sort == item,
                            onClick = { sort = item; prefs.sort = item })
                    }
                    LiveFilterChip("合并线路", selected = mergeLines,
                        onClick = { mergeLines = !mergeLines; prefs.mergeLines = mergeLines })
                    LiveFilterChip(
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
                    ChannelLogo(Vod(vodId = (memoryPrev ?: memoryLast).vodId,
                        vodName = (memoryPrev ?: memoryLast).name,
                        vodPic = (memoryPrev ?: memoryLast).pic), 38.dp)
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
                        LiveFilterChip("继续上次", selected = false,
                            icon = "play",
                            onClick = { playMemory(memoryLast) })
                        LiveFilterChip("切回", selected = true,
                            icon = "undo",
                            onClick = { playMemory(memoryPrev) })
                    } else {
                        LiveFilterChip("继续播放", selected = true,
                            icon = "play",
                            onClick = { playMemory(memoryLast) })
                    }
                }
            }
            // 错误横幅（列表上方）：有频道时加载/追加失败、节目单分支、
            // 筛选后空页还有下一页时都显示（旧版只在 rows 为空走 ErrorBlock，
            // 其余情况错误被吞）；空列表整页错误仍走下方 ErrorBlock 不重复。
            val programmeBranch = tab == LiveTab.ALL && query.isNotBlank() &&
                searchScope == LiveSearchScope.PROGRAMME
            val filteredContinue = rows.isEmpty() && tab == LiveTab.ALL &&
                query.isBlank() && group != null && page < pageCount && !loading
            if (liveErrorBannerVisible(error, rows.isEmpty(), programmeBranch,
                    filteredContinue, tab == LiveTab.SOURCES)) {
                val canRetryNext = errorAppend && group != null && page < pageCount
                Row(Modifier.fillMaxWidth()
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp)
                    .clip(liveBowChip)
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = .75f))
                    .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = .35f), liveBowChip)
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(appGlyph("alert"), null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(Modifier.width(8.dp))
                    Text(error, Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer)
                    if (errorRetryable) TextButton(
                        onClick = {
                            if (canRetryNext) current?.third?.let {
                                load(it, group, page + 1, true)
                            } else refresh()
                        },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (canRetryNext) "重试下一页" else "重试")
                    }
                    IconButton(onClick = { error = "" },
                        modifier = Modifier.size(48.dp)) {
                        Icon(appGlyph("close"), "关闭错误提示", Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
            when {
                tab == LiveTab.SOURCES -> LiveSourceManager(
                    sources, current?.third?.id, repo, prefs,
                    onSwitch = { sourceId = it; tab = LiveTab.ALL },
                    onManageInterfaces = onManageInterfaces,
                    onEpgChanged = { current?.third?.let { loadEpg(it) } })
                tab == LiveTab.ALL && query.isNotBlank() &&
                    searchScope == LiveSearchScope.PROGRAMME ->
                    ProgrammeHits(programmeHits.orEmpty(), epg != null, nowMillis,
                        onPlayChannel = { displayName ->
                            val site = current?.third
                            if (site != null) scope.launch {
                                var alignFailed = false
                                val hit = try {
                                    repo.search(site, displayName, 1).list
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    alignFailed = true; emptyList()
                                }
                                // 只播同名对齐的频道：匹配不上就明说，
                                // 绝不拿搜索首条冒充（点 A 播 B）。
                                val vod = hit.firstOrNull {
                                    LiveRules.normalizeName(it.vodName) ==
                                        LiveRules.normalizeName(displayName)
                                }
                                if (vod != null) playLive(
                                    site, preferredVod(site, vod),
                                    recordLine = false)
                                else {
                                    // 节目单分支不走 ErrorBlock，靠列表上方横幅显示（旧版被分支吞掉）。
                                    error = if (alignFailed)
                                        "对齐频道「$displayName」时搜索失败（源站或网络问题），稍后再点一次试试。"
                                    else
                                        "节目单频道「$displayName」在当前源里没对齐到频道，换个源或搜频道名试试。"
                                    errorAppend = false; errorRetryable = false
                                }
                            }
                        },
                        onClearQuery = { query = "" })
                searching && rows.isEmpty() &&
                    !(tab == LiveTab.ALL && query.isNotBlank() &&
                        searchScope == LiveSearchScope.PROGRAMME) ->
                    LoadingBlock(if (searchScope == LiveSearchScope.ALL_SOURCES)
                        "正在全部直播源里搜索…" else "正在搜索频道…")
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
                    when {
                        searchFailed && query.isNotBlank() -> "搜索失败"
                        query.isNotBlank() -> "没有匹配的频道"
                        else -> "暂无频道"
                    },
                    when {
                        searchFailed && query.isNotBlank() ->
                            "频道搜索没跑通（源站或网络问题），不是没这个频道，可重试。"
                        query.isNotBlank() && searchScope == LiveSearchScope.CURRENT ->
                            "当前源没搜到，可切到「全部源」再搜。"
                        tab == LiveTab.FAVORITES -> "点频道卡片上的星标收藏常用频道。"
                        tab == LiveTab.RECENT -> "播放过的频道会出现在这里。"
                        onlyProgramme && epg != null ->
                            "当前列表没有正在播节目的频道，关掉「只看有节目单」看看。"
                        else -> "换个分组或切换直播源试试。"
                    },
                    actionLabel = when {
                        searchFailed && query.isNotBlank() -> "重试搜索"
                        query.isNotBlank() -> "清除搜索"
                        tab == LiveTab.FAVORITES || tab == LiveTab.RECENT -> "去全部频道"
                        onlyProgramme && epg != null -> "显示全部频道"
                        else -> "刷新直播源"
                    },
                    onAction = when {
                        searchFailed && query.isNotBlank() -> ({ searchRetry++ })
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
                    lastChannel = lastChannel,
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
                        val remembered = vod.vodId == rememberedLineId
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .clip(liveBowChip)
                            .background(dev.yingzhou.app.ui.yzQuietBrush(
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                                MaterialTheme.colorScheme.surfaceContainer))
                            .then(if (remembered) Modifier.border(1.5.dp,
                                MaterialTheme.colorScheme.primary, liveBowChip)
                                else Modifier.liveGradientBorder(liveBowChip))
                            .clickable {
                                linesOf = null
                                ownedRow.owner?.let { playLive(it, vod) }
                            }.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(appGlyph("live"), null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text("线路 ${index + 1}" +
                                        vod.typeName.takeIf { it.isNotBlank() }
                                            ?.let { " · $it" }.orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false))
                                    if (remembered) LiveTag("上次线路", accent = true)
                                    LiveRules.qualityLabel(
                                        vod.vodName, vod.vodRemarks)
                                        ?.let { LiveTag(it) }
                                }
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
                                .then(if (state == LiveRules.ProgrammeState.LIVE)
                                    Modifier.border(1.5.dp,
                                        MaterialTheme.colorScheme.primary,
                                        liveBowChip)
                                    else Modifier)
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
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${stamp(item.startMillis)}–${stamp(item.stopMillis)}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        maxLines = 1)
                                    Text(item.title,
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
    lastChannel: LiveChannelMemory?,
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
        LazyVerticalGrid(GridCells.Adaptive(148.dp), Modifier.fillMaxSize(),
            state = gridState,
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap),
            verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap)) {
            itemsIndexed(rows, key = { _, owned -> keyOf(owned) }) { index, owned ->
                ChannelCard(owned, epg, nowMillis, showOwner,
                    lastWatched = LiveRules.isMemoryChannel(
                        lastChannel, owned.owner?.id, owned.row.vod.vodName),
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
                ChannelRowItem(owned, epg, nowMillis, showOwner,
                    lastWatched = LiveRules.isMemoryChannel(
                        lastChannel, owned.owner?.id, owned.row.vod.vodName),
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
    // 优化17：呼吸值只在图层阶段读，不逐帧重组（同详情光晕口径）。
    val alpha = transition.animateFloat(
        initialValue = .45f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "live-pulse-alpha")
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.size(size * 2.1f).graphicsLayer { this.alpha = alpha.value }
            .clip(CircleShape)
            .background(c.error.copy(alpha = .20f)))
        Box(Modifier.size(size).graphicsLayer { this.alpha = alpha.value }
            .clip(CircleShape)
            .background(c.error))
        Box(Modifier.size(size)
            .border(1.dp, Color.White.copy(alpha = .55f), CircleShape))
    }
}

/**
 * 直播状态条：无卡盒——呼吸 LIVE 点+源名+时钟一行定身份，
 * 频道/分组规模与节目单状态一行小字定实况，右端收起钮把
 * 状态条+源行收掉让频道墙全屏（分组轨吸顶不受影响）。
 * 数据全来自当前源实况，不编。
 */
@Composable
private fun LiveStatusStrip(
    sourceName: String, groupCount: Int,
    channelTotal: Int, epgText: String, nowMillis: Long,
    onCollapse: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
        .format(java.util.Date(nowMillis))
    Row(Modifier.fillMaxWidth()
        .padding(start = dev.yingzhou.app.ui.YzSpace.page,
            end = dev.yingzhou.app.ui.YzSpace.page - 6.dp,
            top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LivePulseDot(8.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("LIVE", fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp, letterSpacing = 1.8.sp,
                    fontWeight = FontWeight.Bold, color = c.error)
                Text(sourceName.ifBlank { "直播源" },
                    fontSize = 17.sp, lineHeight = 21.sp,
                    letterSpacing = (-.3).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
            }
            Text("$channelTotal 频道 · $groupCount 分组 · $epgText",
                style = MaterialTheme.typography.labelSmall,
                color = c.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(clock, fontFamily = FontFamily.Monospace,
            fontSize = 17.sp, lineHeight = 21.sp,
            fontWeight = FontWeight.Bold,
            color = c.onSurfaceVariant)
        dev.yingzhou.app.ui.YzIconButton("collapse",
            "收起状态条与源行，频道列表全屏", onClick = onCollapse)
    }
}

/**
 * 当前/下一节目（真实 EPG）：正在播一行（呼吸点+起始时刻+节目名+进度），
 * 下一档一行弱化。源有节目单但本频道未对齐时明说「暂无节目信息」并
 * 预留同高，网格行不参差；源无节目单整块不占位，不画假节目。
 */
@Composable
private fun NowNextText(
    epg: dev.yingzhou.app.subscription.EpgGuide?, vod: Vod, nowMillis: Long,
) {
    val c = MaterialTheme.colorScheme
    if (epg == null) return
    val nowNext = epg.nowNext(vod.tvgId, vod.vodName, nowMillis)
    val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        val current = nowNext.first
        if (current == null) {
            Text("暂无节目信息", fontSize = 12.sp,
                color = c.onSurfaceVariant.copy(alpha = .7f),
                maxLines = 1)
            // 与有节目卡同高预留（进度+下一档），网格对齐不跳。
            Spacer(Modifier.height(19.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(5.dp).clip(CircleShape)
                    .background(c.error))
                Text(fmt.format(java.util.Date(current.startMillis)),
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, color = c.primary)
                Text(current.title, fontSize = 12.5.sp, lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold, color = c.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
            }
            Box(Modifier.fillMaxWidth().height(3.dp)
                .clip(liveBowChip)
                .background(c.surfaceContainerHighest.copy(alpha = .65f))) {
                Box(Modifier.fillMaxWidth(
                        epg.progressOf(current, nowMillis).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(liveBowChip)
                    .background(dev.yingzhou.app.ui.yzAccentBrush(
                        c.primary, c.tertiary)))
            }
            val next = nowNext.second
            if (next != null) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Spacer(Modifier.width(10.dp))
                Text(fmt.format(java.util.Date(next.startMillis)),
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    color = c.onSurfaceVariant)
                Text(next.title, fontSize = 12.sp, lineHeight = 16.sp,
                    color = c.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
            } else Spacer(Modifier.height(16.dp))
        }
    }
}

/** 频道元信息行：清晰度标（明写才有）+上次观看标+分组/所属源，弱化不抢台名。 */
@Composable
private fun ChannelMetaLine(owned: OwnedRow, showOwner: Boolean,
    lastWatched: Boolean, reserve: Boolean = false) {
    val vod = owned.row.vod
    val c = MaterialTheme.colorScheme
    val quality = LiveRules.qualityLabel(vod.vodName, vod.vodRemarks)
    val meta = listOf(vod.typeName,
        if (showOwner) owned.owner?.name.orEmpty() else "")
        .filter { it.isNotBlank() }.distinct().joinToString(" · ")
    if (quality == null && !lastWatched && meta.isBlank()) {
        // 网格预留同高，行内卡片底缘对齐；列表不预留省高。
        if (reserve) Spacer(Modifier.height(17.dp))
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (lastWatched) LiveTag("上次观看", accent = true)
        if (quality != null) LiveTag(quality)
        if (meta.isNotBlank()) Text(meta, fontSize = 11.5.sp,
            color = c.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
    }
}

/**
 * 网格频道卡：台标+台名同行定身份，元信息/节目单逐行降层，
 * 底行安静动作（节目单/线路/收藏）。删每卡 LIVE 角标（整页皆直播，
 * 重复噪音）与假频道号（只是列表位置）；上次观看卡主色描边+圆点标。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChannelCard(
    owned: OwnedRow,
    epg: dev.yingzhou.app.subscription.EpgGuide?,
    nowMillis: Long,
    showOwner: Boolean,
    lastWatched: Boolean,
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
    Box(Modifier.shadow(dev.yingzhou.app.ui.YzElevation.card, cardShape,
            clip = false,
            ambientColor = c.primary.copy(alpha = .16f),
            spotColor = c.primary.copy(alpha = .10f))
        .clip(cardShape)
        .background(dev.yingzhou.app.ui.yzCardBrush(
            c.surfaceContainerHigh, c.surfaceContainer))
        .then(if (lastWatched)
            Modifier.border(1.5.dp, c.primary, cardShape)
            else Modifier.liveGradientBorder(cardShape))
        .clickable(onClick = onPlay)) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp,
                top = 12.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChannelLogo(vod, 44.dp)
                Text(vod.vodName, fontSize = 15.sp, lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                    minLines = 2, maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
            }
            ChannelMetaLine(owned, showOwner, lastWatched, reserve = true)
            NowNextText(epg, vod, nowMillis)
            Box(Modifier.fillMaxWidth().height(1.dp)
                .background(c.outlineVariant.copy(
                    alpha = dev.yingzhou.app.ui.YzAlpha.hairline * .6f)))
            // 底行拇指区：移除（破坏性）最左弱化，节目单/线路居中，
            // 收藏最右；安静小字动作不再三枚图标座。
            // 22轮10：窄卡底行按键总宽超卡内宽，改可换行不裁切。
            FlowRow(Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.Center) {
                if (onRemove != null) LiveCardAction("close", "",
                    "移除这条历史", onClick = onRemove)
                LiveCardAction("calendar", "节目单", onClick = onProgramme)
                if (owned.row.lines > 1) LiveCardAction("live",
                    "${owned.row.lines}",
                    "选线路，共 ${owned.row.lines} 条", onClick = onLines)
                LiveCardAction(
                    if (favorite) "favorite-filled" else "favorite", "",
                    if (favorite) "取消收藏" else "收藏频道",
                    accent = favorite, onClick = onToggleFavorite)
            }
        }
    }
}

/**
 * 列表频道行：台标定左缘，台名/元信息/当前节目/下一节目逐行降层，
 * 右列收藏上、节目单下（拇指竖排），线路进元信息行右侧小字动作。
 * 有正在播节目左缘亮强调线；上次观看主色描边。
 */
@Composable
private fun ChannelRowItem(
    owned: OwnedRow,
    epg: dev.yingzhou.app.subscription.EpgGuide?,
    nowMillis: Long,
    showOwner: Boolean,
    lastWatched: Boolean,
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
    Box(Modifier.shadow(dev.yingzhou.app.ui.YzElevation.card, rowShape,
            clip = false,
            ambientColor = c.primary.copy(alpha = .14f),
            spotColor = c.primary.copy(alpha = .09f))
        .clip(rowShape)
        .background(dev.yingzhou.app.ui.yzCardBrush(
            c.surfaceContainerHigh, c.surfaceContainer))
        .then(if (lastWatched)
            Modifier.border(1.5.dp, c.primary, rowShape)
            else Modifier.liveGradientBorder(rowShape))
        .clickable(onClick = onPlay)) {
        Row(Modifier.padding(start = 12.dp, end = 6.dp,
                top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Box(Modifier.width(3.dp).height(46.dp)
                .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip))
                .background(if (hasNow)
                    dev.yingzhou.app.ui.yzAccentBrush(c.primary, c.tertiary)
                    else Brush.verticalGradient(listOf(
                        Color.Transparent, Color.Transparent))))
            ChannelLogo(vod, 50.dp)
            Column(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(vod.vodName, fontSize = 15.5.sp, lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.weight(1f, fill = false)) {
                        ChannelMetaLine(owned, showOwner, lastWatched)
                    }
                    if (owned.row.lines > 1) LiveCardAction("live",
                        "${owned.row.lines} 线路", "选线路", onClick = onLines)
                }
                NowNextText(epg, vod, nowMillis)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LiveCardAction(
                    if (favorite) "favorite-filled" else "favorite", "",
                    if (favorite) "取消收藏" else "收藏频道",
                    accent = favorite, onClick = onToggleFavorite)
                LiveCardAction("calendar", "", "节目单",
                    onClick = onProgramme)
                if (onRemove != null) LiveCardAction("close", "",
                    "移除这条历史", onClick = onRemove)
            }
        }
    }
}

/**
 * 搜节目结果：节目名命中行整行可点，对齐到当前源频道直接播；
 * 正在播的行主色描边+呼吸点+「正在播」标，未播只给起止时刻。
 */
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
    val c = MaterialTheme.colorScheme
    val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
    val endFmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = dev.yingzhou.app.ui.YzSpace.page,
            end = dev.yingzhou.app.ui.YzSpace.page,
            top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(hits, key = { it.first + it.second.startMillis + it.second.title }) { (channel, item) ->
            val live = nowMillis in item.startMillis until item.stopMillis
            Box(Modifier.shadow(dev.yingzhou.app.ui.YzElevation.card,
                    liveBowCard, clip = false,
                    ambientColor = c.primary.copy(alpha = .14f),
                    spotColor = c.primary.copy(alpha = .09f))
                .clip(liveBowCard)
                .background(dev.yingzhou.app.ui.yzCardBrush(
                    c.surfaceContainerHigh, c.surfaceContainer))
                .then(if (live) Modifier.border(1.5.dp, c.primary, liveBowCard)
                    else Modifier.liveGradientBorder(liveBowCard))
                .clickable { onPlayChannel(channel) }) {
                Row(Modifier.padding(start = 14.dp, end = 8.dp,
                        top = 11.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(item.title, fontSize = 15.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false))
                            if (live) LiveTag("正在播", accent = true)
                        }
                        Text("$channel · ${fmt.format(java.util.Date(item.startMillis))}" +
                            "–${endFmt.format(java.util.Date(item.stopMillis))}",
                            fontSize = 12.sp, color = c.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    dev.yingzhou.app.ui.YzIconButton("play",
                        "播放频道 $channel",
                        onClick = { onPlayChannel(channel) },
                        selected = live)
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
    onManageInterfaces: () -> Unit,
    onEpgChanged: () -> Unit,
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
    var customEpg by remember { mutableStateOf(prefs.customEpgUrl) }
    val c = MaterialTheme.colorScheme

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
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 添加入口只留顶栏「+」一处（19 删冗余）；这里只做管理动作。
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            LiveFilterChip("接口管理", selected = false,
                icon = "settings", onClick = onManageInterfaces)
            LiveFilterChip(
                if (testingAll) "检查全部源中…" else "检查全部源",
                selected = testingAll,
                enabled = !testingAll && testing == null,
                icon = "refresh",
                onClick = {
                    testingAll = true
                    scope.launch {
                        // 逐个测（不并行轰源），结果逐个落盘显示。
                        sources.forEach { testOne(it.third) }
                        testingAll = false
                    }
                })
        }
        Text("默认源是进直播专区先打开的源；检查结果会保留；它只说明频道表能拉取，不代表播放不卡。添加新源点右上角「+」。",
            style = MaterialTheme.typography.bodySmall,
            color = c.onSurfaceVariant)
        if (customEpg.isNotBlank()) {
            // 备用节目单状态可见可清（旧版存了就看不见、清不掉）。
            Row(Modifier.fillMaxWidth().clip(liveBowCard)
                .background(dev.yingzhou.app.ui.yzQuietBrush(
                    c.surfaceContainerHigh, c.surfaceContainer))
                .liveGradientBorder(liveBowCard)
                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("备用节目单", fontSize = 14.sp,
                        fontWeight = FontWeight.Bold)
                    Text("${LiveRules.hostLabel(customEpg)} · 源未声明节目单时使用",
                        fontSize = 12.sp, color = c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                LiveFilterChip("清除", selected = false, onClick = {
                    prefs.customEpgUrl = ""; customEpg = ""
                    onEpgChanged()
                })
            }
        }
        sources.forEach { entry ->
            val (label, _, site) = entry
            val isCurrent = site.id == currentId
            val stat = stats[site.id]
            val failed = stat?.startsWith("加载失败") == true
            Box(Modifier.shadow(dev.yingzhou.app.ui.YzElevation.card,
                    liveBowCard, clip = false,
                    ambientColor = c.primary.copy(alpha = .14f),
                    spotColor = c.primary.copy(alpha = .09f))
                .clip(liveBowCard)
                .background(dev.yingzhou.app.ui.yzCardBrush(
                    c.surfaceContainerHigh, c.surfaceContainer))
                .then(if (isCurrent)
                    Modifier.border(1.5.dp, c.primary, liveBowCard)
                    else Modifier.liveGradientBorder(liveBowCard))) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp,
                        top = 12.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(if (label == site.name) site.name
                            else "$label · ${site.name}",
                            fontSize = 15.5.sp, lineHeight = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (isCurrent) LiveTag("使用中", accent = true)
                        if (site.id == defaultId) LiveTag("默认")
                    }
                    Text(
                        (if (site.kind == AdapterKind.LIVE_TXT) "TXT" else "M3U") +
                            " · ${LiveRules.hostLabel(site.api)}",
                        fontSize = 12.sp, color = c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stat ?: "未检查 · 点「检查」看频道数与节目单",
                        fontSize = 12.5.sp,
                        color = if (failed) c.error else c.onSurfaceVariant)
                    Box(Modifier.fillMaxWidth().height(1.dp)
                        .background(c.outlineVariant.copy(
                            alpha = dev.yingzhou.app.ui.YzAlpha.hairline * .6f)))
                    // 动作行：切换主行动（当前源禁用并明示），检查/设为默认
                    // 安静小字，删除最右弱红、远离主行动防误触。
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveCardAction("play",
                            if (isCurrent) "正在使用" else "切换到此源",
                            accent = !isCurrent,
                            onClick = { if (!isCurrent) onSwitch(site.id) })
                        LiveCardAction("refresh",
                            if (testing == site.id) "检查中…" else "检查",
                            onClick = {
                                if (testing == null && !testingAll)
                                    scope.launch { testOne(site) }
                            })
                        if (site.id != defaultId) LiveCardAction(
                            "favorite", "设为默认",
                            onClick = {
                                prefs.defaultSourceId = site.id
                                defaultId = site.id
                            })
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { deleting = entry },
                            modifier = Modifier.heightIn(min = 40.dp),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = c.error.copy(alpha = .85f))) {
                            Text("删除", fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
        // 预置直播源（实测收录，见 LivePresets）：一键导入，已添加的不重复加。
        Spacer(Modifier.height(6.dp))
        Text("预置直播源", fontSize = 17.sp, lineHeight = 22.sp,
            fontWeight = FontWeight.Bold)
        Text("频道数为收录时实测，源方每日更新；🪜需梯子的国内直连打不开，GitHub 托管源国内可能不稳。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (presetError.isNotBlank()) Text(presetError,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
        val addedUrls = sources.map { it.third.api }.toSet()
        LivePresets.groups.forEach { group ->
            Text(group, fontSize = 12.sp, letterSpacing = 1.2.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp))
            LivePresets.all.filter { it.group == group }.forEach { preset ->
                val added = preset.url in addedUrls
                Row(Modifier.fillMaxWidth().clip(liveBowCard)
                    .background(dev.yingzhou.app.ui.yzQuietBrush(
                        c.surfaceContainerHigh, c.surfaceContainer))
                    .liveGradientBorder(liveBowCard)
                    .padding(start = 14.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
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
                    LiveFilterChip(
                        when {
                            added -> "已添加"
                            addingPreset == preset.url -> "添加中…"
                            else -> "添加"
                        },
                        selected = added,
                        enabled = !added && addingPreset == null,
                        icon = if (added) null else "add",
                        onClick = {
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
                        })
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
