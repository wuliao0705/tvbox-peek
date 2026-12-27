package dev.yingzhou.app.ui.live

import dev.yingzhou.app.ui.yzLiquidGlassBackdrop

import dev.yingzhou.app.ui.yzLiquidGlassPanel

import dev.yingzhou.app.ui.yzLiquidGlass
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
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
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import dev.yingzhou.app.ui.YzMarqueeText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.subscription.AdapterKind
import dev.yingzhou.app.subscription.LiveSourceRepository
import dev.yingzhou.app.subscription.SubscriptionSite
import dev.yingzhou.app.ui.EmptyBlock
import dev.yingzhou.app.ui.UiErrorBlock
import dev.yingzhou.app.ui.LoadingBlock
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.medialist.MediaAction
import dev.yingzhou.app.ui.medialist.MediaQuery
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 「映舟·夜航」直播形制：直接取共享 YzShape 船头令牌（方向恒向右，
 * 不再自绘对角圆角与全 App 识别点打架）；个性只留在水痕与 LIVE 红。
 */
// 一种主题：对称圆角12–14（不再不对称船头），与阅读/音乐/导入源同令牌。
private val liveBowCard = RoundedCornerShape(LiveZoneUpgrade.CARD_RADIUS_DP.dp)
private val liveBowChip = RoundedCornerShape(LiveZoneUpgrade.CHIP_RADIUS_DP.dp)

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

/**
 * 左分类轨（参考图）：收藏置顶，其下推荐/全部/真实分组竖排，
 * 选中暖金面+✓，计数真实；宽度92dp给右侧频道行留足台名空间。
 */
@Composable
private fun LiveCategoryRail(
    groups: List<String>, counts: Map<String, Int>, group: String?,
    allCount: Int, onFavorites: () -> Unit, onSelect: (String?) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    LazyColumn(Modifier.width(92.dp).fillMaxSize()
        .padding(start = 12.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "rail-favorites", contentType = "rail") {
            LiveRailItem("收藏", selected = false, icon = "favorite", onClick = onFavorites)
        }
        item(key = "rail-recommend", contentType = "rail") {
            LiveRailItem("推荐", selected = group == null) { onSelect(null) }
        }
        item(key = "rail-all", contentType = "rail") {
            LiveRailItem("全部", count = allCount,
                selected = group == GROUP_ALL) { onSelect(GROUP_ALL) }
        }
        items(groups, key = { "rail:$it" }, contentType = { "rail" }) { name ->
            LiveRailItem(name, count = counts[name] ?: 0,
                selected = group == name) { onSelect(name) }
        }
    }
}

@Composable
private fun LiveRailItem(label: String, selected: Boolean,
    icon: String? = null, count: Int = 0, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    // 液态玻璃轨项（哥哥 2026-12-26 直播大升级）：选中玻璃金、未选
    // 静默玻璃，不再实心金平涂；计数独立小徽章，不与台名挤一行换行。
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .yzLiquidGlass(c, liveBowChip, selected = selected,
            elevation = if (selected) 5.dp else 1.dp)
        .semantics { this.selected = selected }
        .clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (icon != null) Icon(appGlyph(icon), null, Modifier.size(15.dp),
                tint = if (selected) c.onPrimary else c.onSurfaceVariant)
            // 长分组名单向跑马灯看完整，不再两行省略号截断。
            YzMarqueeText(if (selected) "✓ $label" else label,
                style = TextStyle(fontSize = 13.sp, lineHeight = 17.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                // 未选字压透壁纸玻璃上用 onSurface，variant 小字易糊。
                color = if (selected) c.onPrimary else c.onSurface,
                modifier = Modifier.weight(1f))
        }
        if (count > 0) Text(count.toString(),
            fontFamily = FontFamily.Monospace, fontSize = 10.5.sp,
            lineHeight = 13.sp,
            color = if (selected) c.onPrimary.copy(alpha = .85f)
                else c.onSurface.copy(alpha = .72f))
    }
}

/**
 * 直播筛选片（内页重设53统一口径）：触控高 ≥48dp；选中态实心
 * 主色面 + ✓ + onPrimary 字（旧版 40dp+描边+圆点，弱且不够触控），
 * 未选中玻璃面+发丝描边；计数尾随小字随选中态反色。
 * 分组/源/排序/搜索范围/线路/回望动作共用一支笔，回调不变。
 */
@Composable
private fun LiveFilterChip(
    label: String, selected: Boolean, modifier: Modifier = Modifier,
    count: Int? = null, icon: String? = null, enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(modifier.heightIn(min = LIVE_INNER_MIN_TOUCH_DP.dp)
        .yzLiquidGlass(c, liveBowChip, selected = selected,
            elevation = if (selected) 5.dp else 1.dp)
        .semantics { this.selected = selected }
        .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selected) Text("✓", fontSize = 14.sp, lineHeight = 16.sp,
            fontWeight = FontWeight.Bold, color = c.onPrimary)
        if (icon != null) Icon(appGlyph(icon), null, Modifier.size(16.dp),
            tint = if (selected) c.onPrimary else c.onSurfaceVariant)
        Text(label, fontSize = 13.sp, lineHeight = 17.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                !enabled -> c.onSurfaceVariant.copy(alpha = .45f)
                selected -> c.onPrimary
                else -> c.onSurface
            },
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null && count > 0) Text(count.toString(),
            fontFamily = FontFamily.Monospace, fontSize = 11.sp,
            color = if (selected) c.onPrimary.copy(alpha = .85f)
                else c.onSurface.copy(alpha = .72f))
    }
}

/** 真实小标（清晰度/上次观看/使用中/默认）：描边小舱，无数据不画。 */
@Composable
private fun LiveTag(text: String, accent: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(liveBowChip)
        .background(dev.yingzhou.app.ui.yzQuietBrush(
            c.surfaceContainerHigh, c.surfaceContainer))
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

/** 卡内安静动作（53）：图标+小字，触控 ≥48dp 高、图标座 ≥48dp 宽。 */
@Composable
private fun LiveCardAction(
    icon: String, label: String, description: String = label,
    accent: Boolean = false, onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.heightIn(min = LIVE_INNER_MIN_TOUCH_DP.dp)
        .widthIn(min = LIVE_INNER_MIN_TOUCH_DP.dp).clip(liveBowChip)
        .clickable(onClick = onClick)
        .padding(horizontal = 5.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        LiveIconTile(icon, description, sizeDp = 30)
        if (label.isNotEmpty()) Text(label, fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (accent) c.primary else c.onSurfaceVariant,
            maxLines = 1)
    }
}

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

/**
 * 无直播源时各页签落点：源管理必须真进源管理页（预置源一键添加
 * 就在里面，旧版被空态整页挡住、点源管理只换标题是死键）；
 * 频道/收藏/最近无源无数据，如实空态并给添加/接口管理行动。
 */
internal enum class LiveEmptySourcePage { EMPTY_HINT, SOURCE_MANAGER }

internal fun liveEmptySourcePage(tab: LiveZoneTab): LiveEmptySourcePage =
    if (tab == LiveZoneTab.SOURCES) LiveEmptySourcePage.SOURCE_MANAGER
    else LiveEmptySourcePage.EMPTY_HINT

/** 分类轨是否常驻：频道页无搜索且有真实分组时，加载/空/错误态
 *  也留轨可换分类，不把用户堵在空分组里只剩返回键。 */
internal fun liveCategoryRailVisible(
    tab: LiveZoneTab, queryBlank: Boolean, hasGroups: Boolean,
): Boolean = tab == LiveZoneTab.ALL && queryBlank && hasGroups

/** 带所属源的频道：跨源搜索/收藏/最近都靠它从原源播放，不串源。 */
private data class OwnedVod(val owner: SubscriptionSite?, val vod: Vod)
private data class OwnedRow(val owner: SubscriptionSite?, val row: LiveChannelRow)

/**
 * 直播独立区块（优化35）：与阅读/听歌一样点击入口进入新界面，
 * 不与主界面混排、不叠主底栏；区块自有页头（返回键）与底栏
 * （频道/收藏/最近/源管理+返回主页，LiveBottomBar 复用主界面
 * GlassBottomBar 同一 dock）。返回分层见 LiveNavRules：搜索/子页签/
 * 分组逐层退回频道页（区块首页），再退才经 onExit 回主界面；
 * 播放/接口管理从区块内压栈，返回仍落回区块。区块内功能全保留：
 * 正在播横幅/收藏货架/双列横卡/节目单抽屉/健康分选线与标签、
 * 源切换+分组计数+网格/列表双布局、源管理（检查全部源/设为默认/
 * 结果持久化）、EPG（正在播进度/节目单弹窗直达播放/按节目名搜）、
 * 频道收藏与最近（清空/单删）、三档搜索（当前源/全部源/搜节目）、
 * 同名线路合并与选线路、排序与只看有节目单、滚动自动加载更多、
 * 刷新真失效缓存。播放走快照交接，不切换首页当前源。
 * 入口显隐见设置「专区显示」；偏好见 LivePrefs，纯逻辑见 LiveRules。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(onExit: () -> Unit, onManageInterfaces: () -> Unit,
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
    var tab by remember { mutableStateOf(LiveZoneTab.ALL) }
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
    var showSourceSheet by remember { mutableStateOf(false) }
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
    var confirmClear by remember { mutableStateOf<LiveZoneTab?>(null) }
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
        if (tab != LiveZoneTab.ALL || query.isBlank() || site == null) {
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
    val searchingNow = tab == LiveZoneTab.ALL && query.isNotBlank() &&
        searchScope != LiveSearchScope.PROGRAMME
    val owned: List<OwnedVod> = when (tab) {
        LiveZoneTab.ALL -> if (searchingNow) searchOwned.orEmpty()
            else channels.map { OwnedVod(current?.third, it) }
        LiveZoneTab.FAVORITES -> favorites.map {
            OwnedVod(siteOf(it.sourceId),
                Vod(it.vodId, it.vodName, it.vodPic, typeName = it.typeName))
        }.filter { query.isBlank() || it.vod.vodName.contains(query, true) }
        LiveZoneTab.RECENT -> recent.map {
            OwnedVod(siteOf(it.sourceId),
                Vod(it.vodId, it.vodName, it.vodPic, typeName = it.typeName))
        }.filter { query.isBlank() || it.vod.vodName.contains(query, true) }
        LiveZoneTab.SOURCES -> emptyList()
    }
    // 同名合并只在同一源内做（跨源同名是不同源的频道，不合并）。
    // 性能：合并段与时刻无关单独 remember；30 秒 ticker 只在
    // 「只看有节目单/节目单优先」真生效时才触发筛选排序重算，
    // 其余情况整表合并排序不随 ticker 重跑（审计 ticker 隔离）。
    val mergedRows: List<OwnedRow> = remember(owned, mergeLines) {
        owned.groupBy { it.owner?.id.orEmpty() }.values.flatMap { sameOwner ->
            LiveRules.mergeLines(sameOwner.map { it.vod }, mergeLines)
                .map { OwnedRow(sameOwner.first().owner, it) }
        }
    }
    val rowsNeedNow = LiveRules.rowsNeedNow(
        sort, onlyProgramme, epg != null, tab == LiveZoneTab.ALL)
    val rows: List<OwnedRow> = remember(
        mergedRows, sort, onlyProgramme, epg, favTick, tab,
        if (rowsNeedNow) nowMillis else 0L) {
        val merged = mergedRows
        // 22轮9：「只看有节目单」只筛频道页，收藏/最近不被它藏掉。
        val filtered = if (tab == LiveZoneTab.ALL && onlyProgramme && epg != null) merged.filter {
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
        val preferred = LiveRules.preferredLine(
            row, prefs.lastLineVodId(site.id, row.vod.vodName), vod.vodId)
        // 吸收 F2 健康分选线：上次线路已被实测判坏（≥2 次样本且
        // 健康分<35）且有明显更好的候选时换线；否则尊重用户上次选择。
        val health = dev.yingzhou.app.data.LiveHealthStore(liveContext)
        val pickedId = dev.yingzhou.app.data.LiveHealthStore.pickLine(
            candidateIds = row.alternatives.map { it.vodId },
            scores = row.alternatives.map { health.score(site.id, it.vodId) },
            knownBad = row.alternatives.map { health.isKnownBad(site.id, it.vodId) },
            preferredId = preferred.vodId,
        )
        return row.alternatives.firstOrNull { it.vodId == pickedId } ?: preferred
    }

    /** 夜航回望切回/继续：所属源已被删则不播（入口处已隐藏，这里兜底）。 */
    fun playMemory(memory: LiveChannelMemory) {
        val site = siteOf(memory.siteId) ?: return
        val base = Vod(memory.vodId, memory.name, memory.pic,
            typeName = memory.typeName)
        playLive(site, preferredVod(site, base))
    }

    // 首屏横幅数据（审计重设计）：上次观看优先，无上次则取当前列表里
    // 第一个有正在播节目的频道作「此刻热播」（只扫前 60 行控成本），
    // 都没有只显源实况。旧状态条+夜航回望条两行合并进这一张横幅。
    val memoryLast = lastChannel?.takeIf { siteOf(it.siteId) != null }
    val memoryPrev = previousChannel?.takeIf {
        siteOf(it.siteId) != null && LiveRules.canReturn(memoryLast, it)
    }
    val hotRow = remember(rows, epg, nowMillis) {
        val guide = epg ?: return@remember null
        rows.take(60).firstOrNull {
            guide.nowNext(it.row.vod.tvgId, it.row.vod.vodName, nowMillis)
                .first != null
        }
    }
    val bannerMode = LiveRules.liveBannerMode(
        memoryLast != null, hotRow != null)
    val bannerVod: Vod? = when (bannerMode) {
        LiveRules.LiveBannerMode.LAST -> memoryLast?.let {
            Vod(it.vodId, it.name, it.pic, typeName = it.typeName) }
        LiveRules.LiveBannerMode.HOT -> hotRow?.row?.vod
        LiveRules.LiveBannerMode.SOURCE -> null
    }
    val bannerGuide = epg
    val bannerNowNext = if (bannerVod != null && bannerGuide != null)
        bannerGuide.nowNext(bannerVod.tvgId, bannerVod.vodName, nowMillis)
        else null to null
    val shelfRows: List<OwnedRow> = remember(
        favorites, sources, tab, query, group) {
        if (tab != LiveZoneTab.ALL || query.isNotBlank() || group != null)
            emptyList()
        else LiveRules.shelf(favorites.map {
            OwnedRow(siteOf(it.sourceId),
                LiveChannelRow(Vod(it.vodId, it.vodName, it.vodPic,
                    typeName = it.typeName)))
        })
    }
    val epgStatusText = when {
        epgLoading -> "节目单加载中…"
        epg != null -> "节目单 ${epg!!.channelCount} 频道"
        epgFailed -> "节目单加载失败 · 点刷新重试"
        else -> "该源未声明节目单"
    }

    // 返回分层（优化35，与阅读/听歌同口径）：系统返回键与页头返回键
    // 共用 LiveNavRules 一次退一层——搜索先清词、收藏/最近/源管理先
    // 回频道页（区块首页）、分组先回推荐，状态清完再退才退出区块回
    // 主界面，不一次退到底。系统键只在区块内有层可退时拦截，区块
    // 首页时交上层导航退出（节目单抽屉/弹窗的返回仍归它们自己）；
    // 页头返回键走同一 handleBack，含退出层。
    fun handleBack() {
        when (LiveNavRules.backAction(query.isNotBlank(), tab, group != null)) {
            LiveBackAction.CLEAR_QUERY -> query = ""
            LiveBackAction.GO_CHANNELS -> tab = LiveZoneTab.ALL
            LiveBackAction.CLEAR_GROUP -> {
                group = null
                current?.third?.let { load(it, null, 1, false) }
            }
            LiveBackAction.EXIT_ZONE -> onExit()
        }
    }
    BackHandler(enabled = query.isNotBlank() || group != null ||
        tab != LiveZoneTab.ALL) { handleBack() }
    // 头部随滑收起：上滑先把主视觉+源/页签/搜索/分组整段收掉，
    // 频道列表拿到全屏；列表滑回顶部再下拉才展开，不抢正常回滚。
    // 收起态不跨次保存（哥哥 2026-12-26：有源频道全不显示）：旧版
    // rememberSaveable 把收起的 0 带到下次进专区，头部连同被包进去的
    // 频道列表一起被裁没、细条也在裁剪区里，无路展开。进页恒展开。
    var headerFraction by remember { mutableFloatStateOf(1f) }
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
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
        // 区块自有页头：返回键恒左上（分层退回，见 handleBack），
        // 标题带当前页签（频道页即区块首页只显「直播专区」），计数为
        // 当前页签真数（源管理=源数，其余=当前列表数，含收藏/最近）。
        // 四专区统一页头：眉题直播专区+页名+真实副题（当前源/计数），
        // 返回恒左上、动作贴右缘、搜索恒最右，与音乐/导入源同骨架。
        dev.yingzhou.app.ui.YzZoneHeader(
            zone = dev.yingzhou.app.ui.YzZone.LIVE,
            pageTitle = if (tab == LiveZoneTab.ALL) "频道" else tab.label,
            subtitle = listOf(
                current?.third?.name.orEmpty(),
                dev.yingzhou.app.ui.yzZoneCountLabel(
                    if (tab == LiveZoneTab.SOURCES) sources.size else rows.size,
                    if (tab == LiveZoneTab.SOURCES) "个源" else "频道"),
            ).filter { it.isNotBlank() }.joinToString(" · "),
            leading = { dev.yingzhou.app.ui.YzIconButton("arrow", "返回",
                onClick = { handleBack() }) }) {
            // 接口管理在「源管理」页签里，顶栏不重复放；添加/布局/刷新，
            // 搜索恒最右（16 规则；源管理页无频道搜索，不占位）。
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
            if (tab != LiveZoneTab.SOURCES) {
                MediaAction(appGlyph("search"),
                    if (showSearch || query.isNotBlank()) "收起搜索" else "搜索频道",
                    tint = if (showSearch || query.isNotBlank())
                        MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant) {
                    // 名实一致：标「收起搜索」就真收起——有词先清词
                    // 再收框回频道列表，不再点按无反应。
                    if (query.isNotBlank()) { query = ""; showSearch = false }
                    else showSearch = !showSearch
                }
            }
        }
    }, bottomBar = {
        // 区块自有底栏常驻（空源态也在，退出路恒在）；Scaffold padding
        // 已为底栏让位，内容不再叠主底栏 clearance。
        LiveBottomBar(tab = tab, onSelect = { tab = it }, onExit = onExit)
    }) { padding ->
        var prevTabOrdinal by remember { mutableIntStateOf(tab.ordinal) }
        val tabDirection = liveTabMotionDirection(prevTabOrdinal, tab.ordinal)
        LaunchedEffect(tab) { prevTabOrdinal = tab.ordinal }
        Column(Modifier.fillMaxSize().padding(padding)
            .yzLiquidGlassBackdrop(
                MaterialTheme.colorScheme)
            .liveZoneEnter(tab,
                slideXDp = tabDirection * LIVE_TAB_SLIDE_DP)
            .nestedScroll(headerScroll)) {
            if (dev.yingzhou.app.ui.rememberIsOffline()) {
                dev.yingzhou.app.ui.YzOfflineBanner(
                    Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp))
            }
            if (sources.isEmpty()) {
                if (liveEmptySourcePage(tab) ==
                    LiveEmptySourcePage.SOURCE_MANAGER) {
                    // 无源点源管理真进管理页：预置源一键添加、接口
                    // 管理都在里面，不被空态挡成死键。
                    Box(Modifier.weight(1f)) {
                        LiveSourceManager(
                            sources, null, repo, prefs,
                            onSwitch = { sourceId = it; tab = LiveZoneTab.ALL },
                            onManageInterfaces = onManageInterfaces,
                            onEpgChanged = { })
                    }
                } else {
                    // 空态只占剩余空间，按钮行不再被 fillMaxSize 挤出屏外。
                    EmptyBlock(
                        when (tab) {
                            LiveZoneTab.FAVORITES -> "还没有直播收藏"
                            LiveZoneTab.RECENT -> "还没有直播记录"
                            else -> "还没有直播源"
                        },
                        "添加 M3U/TXT 直播地址，或在源管理里一键添加预置源；导入含直播站的接口也可以。",
                        modifier = Modifier.weight(1f))
                    // 主行动靠右拇指、次行动靠左（旧版主左次右与热区反着）。
                    Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalArrangement = Arrangement.Center) {
                        dev.yingzhou.app.ui.YzTonalButton("去源管理", { tab = LiveZoneTab.SOURCES })
                        Spacer(Modifier.width(12.dp))
                        dev.yingzhou.app.ui.YzPrimaryButton("添加直播源", { adding = true })
                    }
                }
                return@Column
            }
            // 可收起头部：fraction 只在 LiveCollapsibleHeader 子组合里读，
            // 滑动收起不重组整页与频道列表（旧版根部读 fraction，
            // 每帧拖整屏重组）。频道页首屏=正在播横幅，其余页签瘦状态条。
            LiveCollapsibleHeader(
                fraction = { headerFraction },
                onFullHeight = { headerFullPx = it },
            ) {
            if (tab == LiveZoneTab.ALL && query.isBlank()) {
                LiveNowBanner(
                    mode = bannerMode,
                    channel = bannerVod,
                    nowProgramme = bannerNowNext.first,
                    nextProgramme = bannerNowNext.second,
                    progress = bannerNowNext.first?.let {
                        epg?.progressOf(it, nowMillis) ?: 0f } ?: 0f,
                    sourceLine = "${current?.third?.name.orEmpty().ifBlank { "直播源" }} · " +
                        "${if (allTotal > 0) allTotal else total} 频道 · " +
                        "${shownGroups.size} 分组 · $epgStatusText",
                    nowMillis = nowMillis,
                    playLabel = when (bannerMode) {
                        LiveRules.LiveBannerMode.LAST -> "继续播放"
                        LiveRules.LiveBannerMode.HOT -> "播放此频道"
                        LiveRules.LiveBannerMode.SOURCE -> null
                    },
                    onPlay = when (bannerMode) {
                        LiveRules.LiveBannerMode.LAST ->
                            memoryLast?.let { m -> { playMemory(m) } }
                        LiveRules.LiveBannerMode.HOT ->
                            hotRow?.let { r -> {
                                r.owner?.let { playLive(it, preferredVod(it, r.row.vod)) }
                            } }
                        LiveRules.LiveBannerMode.SOURCE -> null
                    },
                    onProgramme = bannerVod?.let { vod -> {
                        programmeOf = OwnedVod(
                            when (bannerMode) {
                                LiveRules.LiveBannerMode.LAST ->
                                    memoryLast?.let { siteOf(it.siteId) }
                                else -> hotRow?.owner
                            }, vod)
                    } },
                    switchBackLabel = memoryPrev?.let { "切回 ${it.name}" },
                    onSwitchBack = memoryPrev?.let { m -> { playMemory(m) } },
                    onCollapse = { animateHeader(0f) },
                    onSources = { showSourceSheet = true },
                )
            } else {
                LiveStatusStrip(
                    sourceName = current?.third?.name.orEmpty(),
                    groupCount = shownGroups.size,
                    channelTotal = if (allTotal > 0) allTotal else total,
                    epgText = epgStatusText,
                    nowMillis = nowMillis,
                    onCollapse = { animateHeader(0f) },
                    onSources = if (sources.size > 1)
                        ({ showSourceSheet = true }) else null,
                )
            }
            // 源切换只留一处：频道页横幅卡右上、其余页状态条右端，
            // 不再横幅下再摆一行源名+选择键重复占高（直播大升级删冗余）。
            // 吸顶筛选区：分组轨/搜索框不随头部收起，滑到频道墙深处
            // 也能换分组（旧版整段收掉够不着）。视图页签已下沉区块
            // 自有底栏（优化35），搜索键上移页头最右，此处不再重复
            // 页签行；收藏/最近计数由页头计数承担（当前页签真数）。
            AnimatedVisibility(tab != LiveZoneTab.SOURCES &&
                    (showSearch || query.isNotBlank()),
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(160))) {
                MediaQuery(query, { query = it },
                    if (tab == LiveZoneTab.ALL && searchScope == LiveSearchScope.PROGRAMME)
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
            if (tab == LiveZoneTab.ALL && query.isNotBlank()) {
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
            if (tab == LiveZoneTab.ALL && query.isBlank()) {
                // 分类改左轨（参考图结构），此处只留排序/筛选摘要一行。
                Row(Modifier.fillMaxWidth()
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(when (group) {
                            null -> "推荐频道"
                            GROUP_ALL -> "全部频道"
                            else -> group.orEmpty()
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    sortChip()
                }
            }
            // 展开的排序/合并/只看节目单工具条（频道页签；偏好持久化）。
            if (tab == LiveZoneTab.ALL && showSort) {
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
            if ((tab == LiveZoneTab.FAVORITES && favorites.isNotEmpty()) ||
                (tab == LiveZoneTab.RECENT && recent.isNotEmpty())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
                    horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { confirmClear = tab }, modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error)) {
                        Text(if (tab == LiveZoneTab.FAVORITES) "清空直播收藏" else "清空直播历史")
                    }
                }
            }
            } // 可收起头部只包横幅/状态条/搜索/排序，频道列表恒在外面
            // 收起后的细条（头部外）：收起时也看得见、点得开，不再被裁没。
            LiveCollapsedStrip(
                fraction = { headerFraction },
                sourceName = current?.third?.name.orEmpty(),
                channelCount = rows.size,
                onExpand = { animateHeader(1f) },
            )
            // 错误横幅（列表上方）：有频道时加载/追加失败、节目单分支、
            // 筛选后空页还有下一页时都显示（旧版只在 rows 为空走 ErrorBlock，
            // 其余情况错误被吞）；空列表整页错误仍走下方 ErrorBlock 不重复。
            val programmeBranch = tab == LiveZoneTab.ALL && query.isNotBlank() &&
                searchScope == LiveSearchScope.PROGRAMME
            val filteredContinue = rows.isEmpty() && tab == LiveZoneTab.ALL &&
                query.isBlank() && group != null && page < pageCount && !loading
            if (liveErrorBannerVisible(error, rows.isEmpty(), programmeBranch,
                    filteredContinue, tab == LiveZoneTab.SOURCES)) {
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
            // 分类轨常驻内容区左侧：加载/空分组/错误态也能换分类，
            // 不再只在有频道行时才出现（空分组堵死只剩返回键）。
            val railVisible = liveCategoryRailVisible(
                tab, query.isBlank(), shownGroups.isNotEmpty())
            Row(Modifier.fillMaxWidth().weight(1f)) {
            if (railVisible) {
                LiveCategoryRail(
                    groups = shownGroups, counts = groupCounts,
                    group = group, allCount = if (allTotal > 0) allTotal else total,
                    onFavorites = { tab = LiveZoneTab.FAVORITES },
                    onSelect = { selected ->
                        group = selected
                        current?.third?.let { load(it, selected, 1, false) }
                    })
            }
            Box(Modifier.weight(1f).fillMaxSize()) {
            when {
                tab == LiveZoneTab.SOURCES -> LiveSourceManager(
                    sources, current?.third?.id, repo, prefs,
                    onSwitch = { sourceId = it; tab = LiveZoneTab.ALL },
                    onManageInterfaces = onManageInterfaces,
                    onEpgChanged = { current?.third?.let { loadEpg(it) } })
                tab == LiveZoneTab.ALL && query.isNotBlank() &&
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
                    !(tab == LiveZoneTab.ALL && query.isNotBlank() &&
                        searchScope == LiveSearchScope.PROGRAMME) ->
                    LoadingBlock(if (searchScope == LiveSearchScope.ALL_SOURCES)
                        "正在全部直播源里搜索…" else "正在搜索频道…")
                loading && channels.isEmpty() && !searchingNow ->
                    LoadingBlock("正在加载频道…")
                // 筛选后本页为空但还有下一页：给继续加载入口，不误报「暂无频道」堵死分页。
                rows.isEmpty() && tab == LiveZoneTab.ALL && query.isBlank() &&
                    group != null && page < pageCount && !loading ->
                    EmptyBlock("已加载的频道里暂无匹配",
                        "当前筛选下这一页没有频道，后续页面可能还有。",
                        actionLabel = "继续加载下一页（$page/$pageCount）",
                        onAction = {
                            current?.third?.let { load(it, group, page + 1, true) }
                        })
                error.isNotBlank() && rows.isEmpty() -> UiErrorBlock(
                    dev.yingzhou.app.diagnostics.UiErrors.fromMessage(
                        error, scope = "live", fallbackTitle = "频道没加载出来"),
                    onPrimary = { error = ""; refresh() })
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
                        tab == LiveZoneTab.FAVORITES -> "点频道卡片上的星标收藏常用频道。"
                        tab == LiveZoneTab.RECENT -> "播放过的频道会出现在这里。"
                        onlyProgramme && epg != null ->
                            "当前列表没有正在播节目的频道，关掉「只看有节目单」看看。"
                        else -> "换个分组或切换直播源试试。"
                    },
                    actionLabel = when {
                        searchFailed && query.isNotBlank() -> "重试搜索"
                        query.isNotBlank() -> "清除搜索"
                        tab == LiveZoneTab.FAVORITES || tab == LiveZoneTab.RECENT -> "去全部频道"
                        onlyProgramme && epg != null -> "显示全部频道"
                        else -> "刷新直播源"
                    },
                    onAction = when {
                        searchFailed && query.isNotBlank() -> ({ searchRetry++ })
                        query.isNotBlank() -> ({ query = "" })
                        tab == LiveZoneTab.FAVORITES || tab == LiveZoneTab.RECENT ->
                            ({ tab = LiveZoneTab.ALL })
                        onlyProgramme && epg != null -> ({ onlyProgramme = false })
                        else -> ({ refresh() })
                    })
                else -> ChannelList(
                    rows = rows, shelf = shelfRows,
                    layout = layout, epg = epg, nowMillis = nowMillis,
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
                    onRemove = if (tab == LiveZoneTab.RECENT) ({ owner, vod ->
                        owner?.let { library.removeHistory(it.id, vod.vodId); favTick++ }
                    }) else null,
                    lastChannel = lastChannel,
                    canLoadMore = tab == LiveZoneTab.ALL && query.isBlank() &&
                        group != null && page < pageCount,
                    loadingMore = loading,
                    pageLabel = "$page/$pageCount",
                    onLoadMore = {
                        if (!loading) current?.third?.let { load(it, group, page + 1, true) }
                    },
                    sidePaddingDp = if (railVisible) 9 else 16,
                    )
            } // when
            } // 内容 Box
            } // 分类轨 Row
        } // Scaffold 内容 Column（弹窗仍在内容 lambda 内）
    if (adding) AddLiveSourceDialog(prefs, onDismiss = { adding = false },
        onDone = { adding = false; current?.third?.let { loadEpg(it) } })
    if (showSourceSheet) {
        // 选择直播源弹层（参考图）：源列表+使用中标记，底部进直播源管理。
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { showSourceSheet = false },
            containerColor = Color.Transparent,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)) {
            Column(Modifier.fillMaxWidth()
                .yzLiquidGlassPanel(
                    MaterialTheme.colorScheme,
                    RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("选择直播源", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
                sources.forEach { (label, _, site) ->
                    val selected = site.id == current?.third?.id
                    val isDefault = site.id == prefs.defaultSourceId
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .yzLiquidGlass(
                            MaterialTheme.colorScheme, liveBowCard,
                            elevation = 2.dp)
                        .then(if (selected) Modifier.border(1.5.dp,
                            MaterialTheme.colorScheme.primary, liveBowCard)
                            else Modifier)
                        .clickable {
                            showSourceSheet = false
                            if (!selected) { sourceId = site.id; tab = LiveZoneTab.ALL }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiveIconTile("live", null, sizeDp = 36)
                        Column(Modifier.weight(1f)) {
                            Text(if (label == site.name) site.name
                                else "$label · ${site.name}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.Bold
                                    else FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOf(
                                    if (selected) "使用中" else "",
                                    if (isDefault) "默认源" else "")
                                .filter { it.isNotBlank() }.joinToString(" · ")
                                .ifBlank { "点按切换" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (selected) Icon(appGlyph("check"), "使用中",
                            Modifier.size(LiveZoneUpgrade.ICON_DP.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .yzLiquidGlass(
                        MaterialTheme.colorScheme, liveBowCard, elevation = 1.dp)
                    .clickable {
                        showSourceSheet = false; tab = LiveZoneTab.SOURCES
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center) {
                    LiveIconTile("settings", null, sizeDp = 36)
                    Spacer(Modifier.width(8.dp))
                    Text("直播源管理", fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    confirmClear?.let { clearTab ->
        AlertDialog(onDismissRequest = { confirmClear = null },
            title = { Text(if (clearTab == LiveZoneTab.FAVORITES) "清空直播收藏" else "清空直播历史") },
            text = { Text("只清除直播源的${if (clearTab == LiveZoneTab.FAVORITES) "收藏" else "播放历史"}，影视收藏与历史不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    if (clearTab == LiveZoneTab.FAVORITES) favorites.forEach {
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
                            .background(if (remembered)
                                androidx.compose.ui.graphics.SolidColor(
                                    MaterialTheme.colorScheme.primaryContainer)
                                else dev.yingzhou.app.ui.yzQuietBrush(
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
                                    if (remembered) LiveTag("✓ 上次线路", accent = true)
                                    // 健康分只在有实测样本时显（F2 回写数据）。
                                    ownedRow.owner?.let { owner ->
                                        val health = dev.yingzhou.app.data
                                            .LiveHealthStore(liveContext)
                                        val sample = health.sample(owner.id, vod.vodId)
                                        if (sample != null && sample.attempts > 0 &&
                                            System.currentTimeMillis() - sample.updatedMs <=
                                                dev.yingzhou.app.data.LiveHealthStore.WINDOW_MS)
                                            LiveTag("健康 ${sample.score(
                                                System.currentTimeMillis())}")
                                    }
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
    } // Scaffold 内容 lambda
} // LiveScreen

/**
 * 优化55·路D 层级入场动效：页签切换按 ordinal 方向横滑淡入，
 * 底栏（Scaffold bottomBar）不在此层内恒定不动。方向在 key 首帧
 * 捕获；只动 graphicsLayer，不双组合频道墙、不改滚动与播放状态。
 */
@Composable
private fun Modifier.liveZoneEnter(
    key: Any?, slideXDp: Int = 0, riseDp: Int = LIVE_TAB_RISE_DP,
    durationMs: Int = LIVE_TAB_ENTER_MS,
): Modifier {
    val slideX = remember(key) { slideXDp }
    val rise = remember(key) { riseDp }
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(durationMs)) }
    return graphicsLayer {
        alpha = progress.value
        translationX = (1f - progress.value) * slideX * density
        translationY = (1f - progress.value) * rise * density
    }
}

/**
 * 区块自有底栏（优化35）：直接复用主页面 GlassBottomBar（居中悬浮
 * 玻璃 dock，跟随主题导航样式、同一高度与悬浮间距，与音乐专区
 * MusicBottomBar 同一实现口径）。四页签（频道/收藏/最近/源管理，
 * 标签图标取 LiveZoneTab）+ 末位「返回主页」（分隔线隔开的退出
 * 动作，与阅读/听歌/导入源同口径，不是页签不参与选中）；进入区块
 * 后主底栏不再叠加，点任一页签直接切页、点返回主页退出区块。
 */
@Composable
private fun LiveBottomBar(
    tab: LiveZoneTab, onSelect: (LiveZoneTab) -> Unit,
    onExit: () -> Unit,
) {
    dev.yingzhou.app.ui.GlassBottomBar(
        selectedIndex = tab.ordinal,
        onSelect = { index ->
            if (index == LiveZoneTab.entries.size) onExit()
            else onSelect(LiveZoneTab.entries[index])
        },
        modifier = Modifier.navigationBarsPadding(),
        style = dev.yingzhou.app.ui.LocalThemeNavigation.current,
        live = true,
    )
}

/**
 * 节目单时间轴抽屉（审计重设计，替旧居中弹窗）：左时刻轨+圆点+竖线，
 * 「现在」标记线插在第一条未结束节目前，正在播行主色描边+进度。
 * 回看口径不变：窗口按频道回看天数放宽，已播且在窗口内可点生成
 * 回看地址，正在播可点进直播，不支持/超窗/未播逐条明示不可点；
 * 回看能力向所属源异步确认，确认前不冒充「不支持」。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val c = MaterialTheme.colorScheme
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
    val focusIndex = remember(visible, nowMillis) {
        visible.indexOfFirst { it.stopMillis > nowMillis }
            .takeIf { it >= 0 } ?: (visible.size - 1).coerceAtLeast(0)
    }
    val markerIndex = remember(visible, nowMillis) {
        LiveRules.timelineMarkerIndex(
            visible.map { it.startMillis to it.stopMillis }, nowMillis)
    }
    // 格式化器 remember 一份：旧版 stamp() 每条节目新建两个
    // SimpleDateFormat，长节目单滚动逐帧分配。
    val timeFmt = remember {
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA) }
    val dayFmt = remember {
        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA) }
    val dateKeyFmt = remember {
        java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.CHINA) }
    val todayKey = remember(nowMillis) {
        dateKeyFmt.format(java.util.Date(nowMillis)) }
    fun stamp(ms: Long): String {
        val sameDay = dateKeyFmt.format(java.util.Date(ms)) == todayKey
        return (if (sameDay) timeFmt else dayFmt).format(java.util.Date(ms))
    }
    ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true),
        containerColor = Color.Transparent,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)) {
        Column(Modifier.fillMaxWidth()
            .yzLiquidGlassPanel(c,
                RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)
            .padding(top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                ChannelLogo(vod, 44.dp)
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("${vod.vodName} · 节目单",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(when {
                        catchupDays == null -> "正在确认该频道回看能力…"
                        catchupDays!! > 0 ->
                            "支持回看 · 近 ${catchupDays} 天已播节目可点播"
                        catchupDays == 0 -> "该频道不支持回看，已播节目不可点"
                        owned.owner == null ->
                            "无所属源信息，无法确认回看，已播节目不可点"
                        else -> "回看能力确认失败，已播节目暂不可点"
                    }, style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                dev.yingzhou.app.ui.YzIconButton("close", "关闭节目单",
                    onClick = onDismiss)
            }
            if (dialogError.isNotBlank()) Text(dialogError,
                style = MaterialTheme.typography.bodySmall,
                color = c.error)
            if (list.isEmpty()) dev.yingzhou.app.ui.InlineEmptyState(
                    "节目单里没有这个频道",
                    "该源节目单未与频道对齐（tvg-id/频道名不一致），换个源或直接播放频道。",
                    icon = dev.yingzhou.app.ui.appGlyph("live"))
            else if (visible.isEmpty()) dev.yingzhou.app.ui.InlineEmptyState(
                    "窗口内没有节目",
                    "节目单里这个频道近期没有节目记录，可直接播放频道。",
                    icon = dev.yingzhou.app.ui.appGlyph("live"))
            else key(catchupDays == null) {
                LazyColumn(
                    state = rememberLazyListState(
                        initialFirstVisibleItemIndex =
                            (focusIndex + if (markerIndex <= focusIndex) 1
                                else 0).coerceAtLeast(0)),
                    modifier = Modifier.heightIn(max = 600.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(visible,
                        key = { index, item ->
                            "$index-${item.startMillis}-${item.stopMillis}" },
                        contentType = { _, _ -> "programme" }) { index, item ->
                        if (index == markerIndex) {
                            // 当前时刻线：横贯时间轴，正在播/下一档分界一眼可见。
                            Row(Modifier.fillMaxWidth()
                                .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("现在 ${timeFmt.format(java.util.Date(nowMillis))}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.error, maxLines = 1)
                                Box(Modifier.weight(1f).height(1.5.dp)
                                    .background(c.error.copy(alpha = .65f)))
                                LivePulseDot(6.dp)
                            }
                        }
                        val state = LiveRules.programmeState(
                            item.startMillis, item.stopMillis, nowMillis,
                            catchupDays)
                        val clickable = !resolving && owned.owner != null &&
                            (state == LiveRules.ProgrammeState.PAST_CATCHUP ||
                                state == LiveRules.ProgrammeState.LIVE)
                        val dim = state != LiveRules.ProgrammeState.LIVE &&
                            state != LiveRules.ProgrammeState.PAST_CATCHUP
                        Row(Modifier.fillMaxWidth()
                            .heightIn(min = LIVE_INNER_MIN_TOUCH_DP.dp)
                            .clip(liveBowChip)
                            .then(if (state ==
                                    LiveRules.ProgrammeState.LIVE)
                                Modifier.border(1.5.dp, c.primary, liveBowChip)
                                else Modifier)
                            .then(if (clickable) Modifier.clickable {
                                val site = owned.owner ?: return@clickable
                                if (state ==
                                        LiveRules.ProgrammeState.LIVE) {
                                    onPlay(site, vod, false)
                                } else {
                                    resolving = true; dialogError = ""
                                    scope.launch {
                                        val result = runCatching {
                                            repo.catchupVod(site, vod.vodId,
                                                item.title, item.startMillis,
                                                item.stopMillis)
                                        }
                                        resolving = false
                                        val catchupVod = result.getOrNull()
                                        when {
                                            catchupVod != null ->
                                                onPlay(site, catchupVod, true)
                                            result.isFailure -> dialogError =
                                                dev.yingzhou.app.diagnostics
                                                    .HumanError.sanitize(
                                                        result.exceptionOrNull()
                                                            ?.message,
                                                        "回看地址生成失败") +
                                                    "。可直接播放频道，或稍后重试回看。"
                                            else -> dialogError =
                                                "该节目无法生成回看地址（可能刚超出回看窗口，或源的回看模板不支持），可直接播放频道。"
                                        }
                                    }
                                }
                            } else Modifier)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            // 时间轴轨：时刻 + 圆点 + 竖线（正在播红点）。
                            Column(Modifier.width(62.dp),
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(stamp(item.startMillis),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = if (state ==
                                            LiveRules.ProgrammeState.LIVE)
                                        FontWeight.Bold else FontWeight.Normal,
                                    color = if (state ==
                                            LiveRules.ProgrammeState.LIVE)
                                        c.primary else c.onSurfaceVariant,
                                    maxLines = 1)
                                Text("–${stamp(item.stopMillis)}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    color = c.onSurfaceVariant
                                        .copy(alpha = .75f),
                                    maxLines = 1)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(9.dp).clip(CircleShape)
                                    .background(when (state) {
                                        LiveRules.ProgrammeState.LIVE -> c.error
                                        LiveRules.ProgrammeState
                                            .PAST_CATCHUP -> c.primary
                                        else -> c.outlineVariant
                                    })
                                    .border(1.dp,
                                        Color.White.copy(alpha = .5f),
                                        CircleShape))
                                Box(Modifier.width(1.5.dp).height(34.dp)
                                    .background(c.outlineVariant
                                        .copy(alpha = .45f)))
                            }
                            Column(Modifier.weight(1f)
                                .padding(top = 0.dp, bottom = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(item.title,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography
                                            .bodyMedium,
                                        fontWeight = if (state ==
                                                LiveRules.ProgrammeState.LIVE)
                                            FontWeight.SemiBold
                                            else FontWeight.Normal,
                                        color = when {
                                            state == LiveRules
                                                .ProgrammeState.LIVE -> c.primary
                                            dim -> c.onSurfaceVariant
                                            else -> c.onSurface
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis)
                                    when (state) {
                                        LiveRules.ProgrammeState
                                            .PAST_CATCHUP -> Row(
                                            verticalAlignment =
                                                Alignment.CenterVertically,
                                            horizontalArrangement =
                                                Arrangement.spacedBy(2.dp)) {
                                            Icon(appGlyph("play"),
                                                "回看此节目",
                                                Modifier.size(16.dp),
                                                tint = c.primary)
                                            Text("回看",
                                                style = MaterialTheme
                                                    .typography.labelSmall,
                                                color = c.primary)
                                        }
                                        LiveRules.ProgrammeState.LIVE ->
                                            Text("正在播 · 还剩 " +
                                                ((item.stopMillis - nowMillis)
                                                    .coerceAtLeast(0L) / 60000L)
                                                    .coerceAtLeast(1L) + " 分钟",
                                                style = MaterialTheme
                                                    .typography.labelSmall,
                                                color = c.primary)
                                        LiveRules.ProgrammeState
                                            .PAST_NO_CATCHUP ->
                                            Text("不支持回看",
                                                style = MaterialTheme
                                                    .typography.labelSmall,
                                                color = c.onSurfaceVariant)
                                        LiveRules.ProgrammeState
                                            .PAST_EXPIRED ->
                                            Text("已超出回看天数",
                                                style = MaterialTheme
                                                    .typography.labelSmall,
                                                color = c.onSurfaceVariant)
                                        LiveRules.ProgrammeState
                                            .PAST_UNKNOWN ->
                                            Text("回看待确认",
                                                style = MaterialTheme
                                                    .typography.labelSmall,
                                                color = c.onSurfaceVariant)
                                        LiveRules.ProgrammeState.FUTURE ->
                                            Text("未播出",
                                                style = MaterialTheme
                                                    .typography.labelSmall,
                                                color = c.onSurfaceVariant)
                                    }
                                }
                                if (state == LiveRules.ProgrammeState.LIVE &&
                                    epg != null) {
                                    LinearProgressIndicator(
                                        progress = {
                                            epg.progressOf(item, nowMillis) },
                                        modifier = Modifier.fillMaxWidth()
                                            .height(3.dp))
                                }
                                if (item.description.isNotBlank()) {
                                    Text(item.description,
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = c.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (markerIndex >= visible.size) {
                        item(key = "now-marker-end",
                            contentType = "now-marker") {
                            Row(Modifier.fillMaxWidth()
                                .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("现在 ${timeFmt.format(java.util.Date(nowMillis))}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.error, maxLines = 1)
                                Box(Modifier.weight(1f).height(1.5.dp)
                                    .background(c.error.copy(alpha = .65f)))
                                LivePulseDot(6.dp)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("关闭") }
                Spacer(Modifier.width(8.dp))
                Button(shape = liveBowChip, onClick = {
                    owned.owner?.let { onPlay(it, vod, false) }
                }, enabled = owned.owner != null) { Text("播放此频道") }
            }
        }
    }
}

/** 频道列表：网格/列表双布局共用行数据与按键；滚近尾部自动加载更多。 */
@Composable
private fun ChannelList(
    rows: List<OwnedRow>,
    shelf: List<OwnedRow> = emptyList(),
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
    sidePaddingDp: Int = 16,
) {
    val keyOf = { owned: OwnedRow ->
        (owned.owner?.id.orEmpty()) + "|" + owned.row.vod.vodId + "|" + owned.row.vod.vodName
    }
    if (layout == LiveLayout.GRID) {
        val gridState = rememberLazyGridState()
        // 双列横卡（审计重设计）：手机恒双列，宽屏 3/4 列；
        // 旧 Adaptive(148) 在窄机退化单列大卡、宽机列数漂移。
        val screenWidthDp = androidx.compose.ui.platform
            .LocalConfiguration.current.screenWidthDp
        val columns = liveGridColumns(screenWidthDp)
        LaunchedEffect(gridState, rows.size, canLoadMore) {
            snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .collect { last ->
                    if (canLoadMore && LiveRules.nearEnd(last, rows.size)) onLoadMore()
                }
        }
        LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize(),
            state = gridState,
            contentPadding = PaddingValues(start = sidePaddingDp.dp, end = sidePaddingDp.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap),
            verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap)) {
            if (shelf.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) },
                    contentType = "fav-shelf") {
                    FavoriteShelf(shelf, epg, nowMillis,
                        onPlay = onPlay, onProgramme = onProgramme,
                        onToggleFavorite = onToggleFavorite)
                }
            }
            itemsIndexed(rows, key = { _, owned -> keyOf(owned) },
                contentType = { _, _ -> "channel-card" }) { index, owned ->
                Box(Modifier.animateItem().liveEnterStagger(index)) { ChannelCard(owned, epg, nowMillis, showOwner,
                    lastWatched = LiveRules.isMemoryChannel(
                        lastChannel, owned.owner?.id, owned.row.vod.vodName),
                    favorite = isFavorite(owned.owner, owned.row.vod),
                    onPlay = { onPlay(owned.owner, owned.row.vod) },
                    onToggleFavorite = { onToggleFavorite(owned.owner, owned.row.vod) },
                    onProgramme = { onProgramme(owned.owner, owned.row.vod) },
                    onLines = { onLines(owned) },
                    onRemove = onRemove?.let { remove ->
                        { remove(owned.owner, owned.row.vod) }
                    }) }
            }
            if (canLoadMore) {
                item(span = { GridItemSpan(maxLineSpan) },
                    contentType = "load-more") {
                    dev.yingzhou.app.ui.YzTonalButton(
                        if (loadingMore) "加载中…"
                        else "加载更多频道（$pageLabel，滚动也会自动加载）",
                        onLoadMore, Modifier.fillMaxWidth(), enabled = !loadingMore)
                }
            }
        }
    } else {
        // 列表布局（53）：竖屏单列、横屏双列并排，不再一列拉满宽屏；
        // 与网格布局共用 LazyVerticalGrid，收藏货架/加载更多整行 span。
        val listState = rememberLazyGridState()
        val listColumns = liveListColumns(
            androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)
        LaunchedEffect(listState, rows.size, canLoadMore) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .collect { last ->
                    if (canLoadMore && LiveRules.nearEnd(last, rows.size)) onLoadMore()
                }
        }
        LazyVerticalGrid(GridCells.Fixed(listColumns), Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(start = sidePaddingDp.dp, end = sidePaddingDp.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (shelf.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) },
                    key = "fav-shelf", contentType = "fav-shelf") {
                    FavoriteShelf(shelf, epg, nowMillis,
                        onPlay = onPlay, onProgramme = onProgramme,
                        onToggleFavorite = onToggleFavorite)
                }
            }
            itemsIndexed(rows, key = { _, owned -> keyOf(owned) },
                contentType = { _, _ -> "channel-row" }) { index, owned ->
                Box(Modifier.animateItem().liveEnterStagger(index)) { ChannelRowItem(owned, index, epg, nowMillis, showOwner,
                    lastWatched = LiveRules.isMemoryChannel(
                        lastChannel, owned.owner?.id, owned.row.vod.vodName),
                    favorite = isFavorite(owned.owner, owned.row.vod),
                    onPlay = { onPlay(owned.owner, owned.row.vod) },
                    onToggleFavorite = { onToggleFavorite(owned.owner, owned.row.vod) },
                    onProgramme = { onProgramme(owned.owner, owned.row.vod) },
                    onLines = { onLines(owned) },
                    onRemove = onRemove?.let { remove ->
                        { remove(owned.owner, owned.row.vod) }
                    }) }
            }
            if (canLoadMore) {
                item(span = { GridItemSpan(maxLineSpan) },
                    key = "load-more", contentType = "load-more") {
                    dev.yingzhou.app.ui.YzTonalButton(
                        if (loadingMore) "加载中…"
                        else "加载更多频道（$pageLabel，滚动也会自动加载）",
                        onLoadMore, Modifier.fillMaxWidth(), enabled = !loadingMore)
                }
            }
        }
    }
}

/**
 * 收藏频道置顶一架（审计重设计）：横滑紧凑卡，台标+台名+正在播一行，
 * 点卡播放、星标取消收藏、节目单图标开时间轴；全量在收藏页签。
 */
@Composable
private fun FavoriteShelf(
    shelf: List<OwnedRow>,
    epg: dev.yingzhou.app.subscription.EpgGuide?,
    nowMillis: Long,
    onPlay: (SubscriptionSite?, Vod) -> Unit,
    onProgramme: (SubscriptionSite?, Vod) -> Unit,
    onToggleFavorite: (SubscriptionSite?, Vod) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.yingzhou.app.ui.YzZoneSectionTitle("收藏频道",
            dev.yingzhou.app.ui.yzZoneCountLabel(shelf.size, "个"))
        val shelfState = rememberLazyListState()
        LazyRow(state = shelfState, flingBehavior = rememberSnapFlingBehavior(shelfState),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(shelf,
                key = { (it.owner?.id.orEmpty()) + "|" + it.row.vod.vodId },
                contentType = { "fav-card" }) { owned ->
                val vod = owned.row.vod
                val nowTitle = epg?.nowNext(vod.tvgId, vod.vodName, nowMillis)
                    ?.first?.title
                Column(Modifier.width(150.dp)
                    .yzLiquidGlass(c, liveBowCard,
                        elevation = 2.dp)
                    .clickable { onPlay(owned.owner, vod) }
                    .padding(start = 11.dp, end = 6.dp,
                        top = 10.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChannelLogo(vod, 36.dp)
                        Text(vod.vodName, fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f))
                    }
                    Text(nowTitle?.let { "正在播 · $it" } ?: "点按播放",
                        fontSize = 11.sp, lineHeight = 15.sp,
                        color = if (nowTitle != null) c.primary
                            else c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveCardAction("calendar", "节目单",
                            onClick = { onProgramme(owned.owner, vod) })
                        Spacer(Modifier.weight(1f))
                        LiveCardAction("favorite-filled", "",
                            "取消收藏", accent = true,
                            onClick = { onToggleFavorite(owned.owner, vod) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelLogo(vod: Vod, size: androidx.compose.ui.unit.Dp) {
    val c = MaterialTheme.colorScheme
    val shape = liveBowChip
    Box(Modifier.size(size)
        .clip(shape)
        .background(Brush.linearGradient(listOf(
            lerp(c.surfaceContainerHigh, c.primary, .28f),
            lerp(c.surfaceContainer, c.tertiary, .22f))))
        .liveGradientBorder(shape),
        contentAlignment = Alignment.Center) {
        var logoFailed by remember(vod.vodPic) { mutableStateOf(false) }
        if (vod.vodPic.isNotBlank() && !logoFailed) {
            val context = androidx.compose.ui.platform.LocalContext.current
            // 定尺寸解码：台标按显示尺寸 3 倍封顶解码，不再全图进内存；
            // targetPx 同时关图片 crossfade，列表滚动不逐卡淡入（审计 P0-3）。
            val targetPx = (size.value * 3).toInt().coerceIn(96, 384)
            coil.compose.AsyncImage(
                model = remember(context, vod.vodPic, vod.vodPicHeaders, targetPx) {
                    dev.yingzhou.app.ui.imaging.CoverUrl.request(
                        context, vod.vodPic,
                        headersJson = vod.vodPicHeaders,
                        targetPx = targetPx)
                },
                contentDescription = vod.vodName,
                modifier = Modifier.fillMaxSize().padding(3.dp)
                    .clip(liveBowChip),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                // 台标加载失败退首字座，不留空白渐变块冒充台标。
                onError = { logoFailed = true })
        } else Text(vod.vodName.take(1).ifBlank { "视" }, color = c.onSurface,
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
 * 可收起头部容器：fraction 经 lambda 传入、只在本组合读，
 * 滑动收起/展开只重组头部本身，不拖整页与频道列表（性能隔离）。
 * 全高在本组合量取并回报告给嵌套滚动连接。
 */
@Composable
private fun LiveCollapsibleHeader(
    fraction: () -> Float,
    onFullHeight: (Int) -> Unit,
    content: @Composable () -> Unit,
) {
    var fullPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val f = fraction()
    val fullDp = with(density) { fullPx.toDp() }
    Box(Modifier.fillMaxWidth()
        .then(if (fullPx > 0) Modifier.height(fullDp * f) else Modifier)
        .clipToBounds()) {
        Column(Modifier.fillMaxWidth()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(
                    constraints.copy(maxHeight = Int.MAX_VALUE))
                layout(constraints.maxWidth, placeable.height) {
                    placeable.place(0, 0)
                }
            }
            .graphicsLayer {
                alpha = 0.25f + 0.75f * f
                translationY = -(1f - f) * fullPx * 0.35f
            }
            .onSizeChanged {
                if (it.height > 0 && it.height != fullPx) {
                    fullPx = it.height
                    onFullHeight(it.height)
                }
            }) {
            content()
        }
    }
}

/** 头部收起后的细条：源名+频道数+展开钮；fraction 只在本组合读。 */
@Composable
private fun LiveCollapsedStrip(
    fraction: () -> Float,
    sourceName: String,
    channelCount: Int,
    onExpand: () -> Unit,
) {
    AnimatedVisibility(liveCollapsedStripVisible(fraction()),
        enter = expandVertically(tween(220)) + fadeIn(tween(220)),
        exit = shrinkVertically(tween(180)) + fadeOut(tween(180))) {
        Row(Modifier.fillMaxWidth()
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp)
            .yzLiquidGlass(
                MaterialTheme.colorScheme, liveBowChip, elevation = 2.dp)
            .clickable { onExpand() }
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LivePulseDot(7.dp)
            Text(sourceName.ifBlank { "直播源" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            Text("$channelCount 频道", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            dev.yingzhou.app.ui.YzIconButton("expand", "展开直播头部",
                onClick = onExpand)
        }
    }
}

/**
 * 直播首屏（2026-12-25 参考图结构，学布局不照抄）：
 * 上半 16:9 播放区（台标底图+LIVE/时钟+中央播放座，点按进真播放器，
 * 不在此假播），下半当前频道卡（台标+频道名+当前/下一节目起止时间+
 * 节目单/选择直播源图标）。无 EPG 不编节目名时间，如实提示。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveNowBanner(
    mode: LiveRules.LiveBannerMode,
    channel: Vod?,
    nowProgramme: dev.yingzhou.app.subscription.EpgProgramme?,
    nextProgramme: dev.yingzhou.app.subscription.EpgProgramme?,
    progress: Float,
    sourceLine: String,
    nowMillis: Long,
    playLabel: String?,
    onPlay: (() -> Unit)?,
    onProgramme: (() -> Unit)?,
    switchBackLabel: String?,
    onSwitchBack: (() -> Unit)?,
    onCollapse: () -> Unit,
    onSources: () -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val timeFmt = remember {
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA) }
    val clock = remember(nowMillis) {
        timeFmt.format(java.util.Date(nowMillis)) }
    fun range(p: dev.yingzhou.app.subscription.EpgProgramme): String =
        "${timeFmt.format(java.util.Date(p.startMillis))} ~ " +
            timeFmt.format(java.util.Date(p.stopMillis))
    Column(Modifier.fillMaxWidth()
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        // 上半播放区
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(LiveZoneUpgrade.CARD_RADIUS_DP.dp))
            .background(Brush.linearGradient(listOf(
                lerp(c.surfaceContainerHigh, c.primary, .16f),
                c.surfaceContainer, c.background)))
            .liveGradientBorder(RoundedCornerShape(LiveZoneUpgrade.CARD_RADIUS_DP.dp))
            .then(if (onPlay != null) Modifier.clickable(
                role = Role.Button, onClickLabel = playLabel ?: "播放") { onPlay() }
                else Modifier),
            contentAlignment = Alignment.Center) {
            if (channel != null && channel.vodPic.isNotBlank()) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                coil.compose.AsyncImage(
                    model = remember(ctx, channel.vodPic, channel.vodPicHeaders) {
                        dev.yingzhou.app.ui.imaging.CoverUrl.request(
                            ctx, channel.vodPic, channel.vodPicHeaders, targetPx = 480)
                    },
                    contentDescription = null,
                    // 台标完整显示不裁切拉伸（卡片全图口径），氛围渐变垫底。
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                    Color.Black.copy(alpha = .35f), Color.Transparent,
                    Color.Black.copy(alpha = .55f)))))
            }
            Row(Modifier.align(Alignment.TopStart)
                .padding(start = 12.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                LivePulseDot(7.dp)
                Text(when (mode) {
                        LiveRules.LiveBannerMode.LAST -> "LIVE · 上次观看"
                        LiveRules.LiveBannerMode.HOT -> "LIVE · 此刻热播"
                        LiveRules.LiveBannerMode.SOURCE -> "LIVE"
                    },
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold,
                    color = Color.White)
                Text(clock, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = .85f))
            }
            Text(sourceLine.substringBefore(" ·"),
                Modifier.align(Alignment.TopEnd)
                    .padding(end = 12.dp, top = 10.dp)
                    .widthIn(max = 140.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = .85f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (onPlay != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(52.dp)
                        .yzLiquidGlass(c, CircleShape,
                            selected = true, elevation = 8.dp),
                        contentAlignment = Alignment.Center) {
                        Icon(appGlyph("play"), playLabel ?: "播放",
                            Modifier.size(23.dp), tint = c.onPrimary)
                    }
                    if (playLabel != null) Text(playLabel, fontSize = 13.sp,
                        fontWeight = FontWeight.Bold, color = Color.White)
                }
            } else {
                Text("选一个频道开始看", fontSize = LIVE_META_SP.sp,
                    color = Color.White.copy(alpha = .85f))
            }
            if (channel != null) Text(channel.vodName,
                Modifier.align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 10.dp, end = 12.dp),
                fontSize = LIVE_BANNER_TITLE_SP.sp, lineHeight = 23.sp,
                fontWeight = FontWeight.Black, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // 下半当前频道卡
        Box(Modifier.fillMaxWidth()
            .yzLiquidGlass(c, liveBowCard, elevation = 3.dp)) {
            Column(Modifier.padding(start = LIVE_CARD_PADDING_DP.dp,
                    end = 6.dp, top = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (channel != null) ChannelLogo(channel, 50.dp)
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(channel?.vodName
                            ?: sourceLine.substringBefore(" ·"),
                            fontSize = LIVE_BANNER_TITLE_SP.sp, lineHeight = 23.sp,
                            fontWeight = FontWeight.Black, color = c.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (nowProgramme != null) {
                            Text("${range(nowProgramme)}  ${nowProgramme.title}",
                                fontSize = 13.sp, lineHeight = 17.sp,
                                fontWeight = FontWeight.SemiBold, color = c.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(Modifier.fillMaxWidth().height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(c.onSurface.copy(alpha = .16f))) {
                                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f))
                                    .fillMaxHeight().clip(RoundedCornerShape(999.dp))
                                    .background(c.primary))
                            }
                            if (nextProgramme != null) Text(
                                "${range(nextProgramme)}  ${nextProgramme.title}",
                                fontSize = 12.sp, color = c.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Text(if (channel != null) "暂无节目信息，点播放直接看"
                                else "暂无节目信息",
                                fontSize = LIVE_META_SP.sp, color = c.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (onProgramme != null) IconButton(onClick = onProgramme,
                        modifier = Modifier.size(48.dp)) {
                        LiveIconTile("calendar", "节目单（回看）", sizeDp = 36)
                    }
                    IconButton(onClick = onSources,
                        modifier = Modifier.size(48.dp)) {
                        LiveIconTile("settings", "选择直播源", sizeDp = 36)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(sourceLine, style = MaterialTheme.typography.labelSmall,
                        color = c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    if (onSwitchBack != null && switchBackLabel != null)
                        LiveFilterChip(switchBackLabel, selected = false,
                            icon = "undo", onClick = onSwitchBack)
                    dev.yingzhou.app.ui.YzIconButton("collapse",
                        "收起播放区，频道列表全屏", onClick = onCollapse)
                }
            }
        }
    }
}

/**
 * 直播状态条（收藏/最近/源管理/搜索时用）：无卡盒——呼吸 LIVE 点+源名+时钟一行定身份，
 * 频道/分组规模与节目单状态一行小字定实况，右端收起钮把
 * 状态条+源行收掉让频道墙全屏（分组轨吸顶不受影响）。
 * 数据全来自当前源实况，不编。
 */
@Composable
private fun LiveStatusStrip(
    sourceName: String, groupCount: Int,
    channelTotal: Int, epgText: String, nowMillis: Long,
    onCollapse: () -> Unit, onSources: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val clockFmt = remember {
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA) }
    val clock = remember(nowMillis) {
        clockFmt.format(java.util.Date(nowMillis)) }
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
            fontSize = 15.sp, lineHeight = 19.sp,
            fontWeight = FontWeight.Bold,
            color = c.onSurfaceVariant)
        if (onSources != null) IconButton(onClick = onSources,
            modifier = Modifier.size(48.dp)) {
            LiveIconTile("settings", "选择直播源", sizeDp = 34)
        }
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
    precomputed: Pair<dev.yingzhou.app.subscription.EpgProgramme?,
        dev.yingzhou.app.subscription.EpgProgramme?>? = null,
) {
    val c = MaterialTheme.colorScheme
    if (epg == null) return
    val nowNext = precomputed
        ?: epg.nowNext(vod.tvgId, vod.vodName, nowMillis)
    val fmt = remember {
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA) }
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
                YzMarqueeText(current.title,
                    style = TextStyle(fontSize = LIVE_META_SP.sp, lineHeight = 16.sp),
                    fontWeight = FontWeight.SemiBold, color = c.onSurface,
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
        if (meta.isNotBlank()) Text(meta, fontSize = 11.sp,
            color = c.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
    }
}

/**
 * 双列横卡（审计重设计）：台标左、台名+元信息右、收藏星标右上，
 * 当前节目+进度条+下一节目整宽，底行节目单/线路安静动作。
 * 列表内不画阴影（审计 P0-2 过绘制），层级靠面色与描边；
 * 上次观看主色描边。无假频道号、无每卡 LIVE 角标。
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
    Box(Modifier.yzLiquidGlass(c, cardShape,
            elevation = 2.dp)
        .then(if (lastWatched) Modifier.border(1.5.dp, c.primary, cardShape)
            else Modifier)
        .clickable(onClick = onPlay)) {
        Column(Modifier.padding(start = 11.dp, end = 6.dp,
                top = 10.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                ChannelLogo(vod, 44.dp)
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(vod.vodName, fontSize = 15.sp, lineHeight = 19.sp,
                        fontWeight = FontWeight.Bold,
                        minLines = 1, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    ChannelMetaLine(owned, showOwner, lastWatched)
                }
                LiveCardAction(
                    if (favorite) "favorite-filled" else "favorite", "",
                    if (favorite) "取消收藏" else "收藏频道",
                    accent = favorite, onClick = onToggleFavorite)
            }
            NowNextText(epg, vod, nowMillis)
            Box(Modifier.fillMaxWidth().height(1.dp)
                .background(c.outlineVariant.copy(
                    alpha = dev.yingzhou.app.ui.YzAlpha.hairline * .6f)))
            // 底行：移除（破坏性）最左弱化，节目单/线路靠右拇指区。
            FlowRow(Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.Center) {
                if (onRemove != null) LiveCardAction("close", "",
                    "移除这条历史", onClick = onRemove)
                Spacer(Modifier.weight(1f))
                LiveCardAction("calendar", "节目单", onClick = onProgramme)
                if (owned.row.lines > 1) LiveCardAction("live",
                    "${owned.row.lines} 线路",
                    "选线路，共 ${owned.row.lines} 条", onClick = onLines)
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
    index: Int = -1,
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
    // nowNext 只算一次：强调线与节目行共用，不双跑 EPG 匹配。
    val nowNext = epg?.nowNext(vod.tvgId, vod.vodName, nowMillis)
    val hasNow = nowNext?.first != null
    Box(Modifier.yzLiquidGlass(c, rowShape,
            elevation = 2.dp)
        .then(if (lastWatched) Modifier.border(1.5.dp, c.primary, rowShape)
            else Modifier)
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
            // 台号位：当前列表真实序号（参考图左列台号），不编造频道号。
            if (index >= 0) Text((index + 1).toString(),
                Modifier.width(30.dp), fontFamily = FontFamily.Monospace,
                fontSize = 13.sp, fontWeight = FontWeight.Bold,
                color = c.onSurfaceVariant, maxLines = 1)
            ChannelLogo(vod, 46.dp)
            Column(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                YzMarqueeText(vod.vodName,
                    style = TextStyle(fontSize = LIVE_CHANNEL_TITLE_SP.sp,
                        lineHeight = 19.sp),
                    color = c.onSurface,
                    fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.weight(1f, fill = false)) {
                        ChannelMetaLine(owned, showOwner, lastWatched)
                    }
                    if (owned.row.lines > 1) LiveCardAction("live",
                        "${owned.row.lines} 线路", "选线路", onClick = onLines)
                }
                NowNextText(epg, vod, nowMillis, precomputed = nowNext)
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
    val fmt = remember {
        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA) }
    val endFmt = remember {
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA) }
    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = dev.yingzhou.app.ui.YzSpace.page,
            end = dev.yingzhou.app.ui.YzSpace.page,
            top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(hits, key = { it.first + it.second.startMillis + it.second.title },
            contentType = { "programme-hit" }) { (channel, item) ->
            val live = nowMillis in item.startMillis until item.stopMillis
            Box(Modifier.yzLiquidGlass(c, liveBowCard,
                    elevation = 2.dp)
                .then(if (live) Modifier.border(1.5.dp, c.primary, liveBowCard)
                    else Modifier)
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
                    // 整行可点播放，不再叠一枚同义播放钮（删冗余入口）。
                    Icon(appGlyph("play"), "播放频道 $channel",
                        Modifier.size(20.dp),
                        tint = if (live) c.primary else c.onSurfaceVariant)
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
    // 导入中返回键/取消真退出（与接口导入同口径）：旧版 busy 时
    // onDismissRequest 与取消键全锁死，只能等 30 秒逃生口，
    // 镜像/TLS 阶梯转多久就锁多久。
    var importJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun cancelImport() {
        importJob?.cancel(); importJob = null
        AppGraph.content.subscriptions.cancelActiveDownloads()
        busy = false
        onDismiss()
    }
    AlertDialog(onDismissRequest = { if (busy) cancelImport() else onDismiss() },
        title = { Text("添加直播源") },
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
                if (busy) Text("导入中…点「取消导入」或按返回键可退出",
                    style = MaterialTheme.typography.bodySmall)
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(enabled = !busy && urlValid, shape = liveBowChip, onClick = {
                busy = true; error = ""
                importJob = scope.launch {
                    try {
                        val label = name.trim().ifBlank { LiveRules.hostLabel(cleanedUrl) }
                        val imported = AppGraph.content.subscriptions.edit("", label, cleanedUrl)
                        if (imported.liveCount > 0) onDone()
                        else error = "这是点播接口，已导入接口管理，可在首页选择站点；" +
                            "直播区块没有新增频道，直播请填 M3U/TXT 地址"
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: dev.yingzhou.app.subscription.SubscriptionFailure) {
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
        dismissButton = { TextButton(onClick = { if (busy) cancelImport() else onDismiss() }) {
            Text(if (busy) "取消导入" else "取消") } })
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

    val addedUrls = sources.map { it.third.api }.toSet()
    // 优化55：源卡与预置只组合可见项，且横屏双列（旧版 LazyColumn
    // 横屏一列拉满宽屏）；页头/分组题整行 span。
    LazyVerticalGrid(
        GridCells.Fixed(liveSourceColumns(
            androidx.compose.ui.platform.LocalConfiguration
                .current.screenWidthDp)),
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(span = { GridItemSpan(maxLineSpan) },
            key = "manager-head", contentType = "head") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
        }
        }
        items(sources, key = { it.third.id },
            contentType = { "source" }) { entry ->
            val (label, _, site) = entry
            val isCurrent = site.id == currentId
            val stat = stats[site.id]
            val failed = stat?.startsWith("加载失败") == true
            Box(Modifier.yzLiquidGlass(c, liveBowCard,
                    elevation = 2.dp)
                .then(if (isCurrent)
                    Modifier.border(1.5.dp, c.primary, liveBowCard)
                    else Modifier)
                .then(if (isCurrent) Modifier
                    else Modifier.clickable { onSwitch(site.id) })) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp,
                        top = 12.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(if (label == site.name) site.name
                            else "$label · ${site.name}",
                            fontSize = LIVE_CHANNEL_TITLE_SP.sp, lineHeight = 19.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (isCurrent) LiveTag("✓ 使用中", accent = true)
                        if (site.id == defaultId) LiveTag("默认")
                    }
                    Text(
                        (if (site.kind == AdapterKind.LIVE_TXT) "TXT" else "M3U") +
                            " · ${LiveRules.hostLabel(site.api)}",
                        fontSize = 12.sp, color = c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stat ?: "未检查 · 点「检查」看频道数与节目单",
                        fontSize = LIVE_META_SP.sp,
                        color = if (failed) c.error else c.onSurfaceVariant)
                    Box(Modifier.fillMaxWidth().height(1.dp)
                        .background(c.outlineVariant.copy(
                            alpha = dev.yingzhou.app.ui.YzAlpha.hairline * .6f)))
                    // 动作行：整卡点按切换（不再叠「切换到此源」重复钮），
                    // 检查/设为默认安静小字，删除最右弱红防误触。
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!isCurrent) Text("点卡切换到此源",
                            fontSize = 12.sp, color = c.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(end = 6.dp))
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
                            modifier = Modifier.heightIn(min = LIVE_INNER_MIN_TOUCH_DP.dp),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = c.error.copy(alpha = .85f))) {
                            Text("删除", fontSize = LIVE_META_SP.sp)
                        }
                    }
                }
            }
        }
        // 预置直播源（实测收录，见 LivePresets）：一键导入，已添加的不重复加。
        item(span = { GridItemSpan(maxLineSpan) },
            key = "presets-head", contentType = "head") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Spacer(Modifier.height(6.dp))
        Text("预置直播源", fontSize = 17.sp, lineHeight = 22.sp,
            fontWeight = FontWeight.Bold)
        Text("频道数为收录时实测，源方每日更新；🪜需梯子的国内直连打不开，GitHub 托管源国内可能不稳。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (presetError.isNotBlank()) Text(presetError,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
        }
        }
        LivePresets.groups.forEach { group ->
            item(span = { GridItemSpan(maxLineSpan) },
                key = "preset-group:$group",
                contentType = "preset-group") {
                Text(group, fontSize = 12.sp, letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp))
            }
            items(LivePresets.byGroup[group].orEmpty(),
                key = { it.url }, contentType = { "preset" }) { preset ->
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
