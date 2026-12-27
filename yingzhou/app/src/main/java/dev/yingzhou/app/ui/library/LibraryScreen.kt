package dev.yingzhou.app.ui.library

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.saveable.rememberSaveable
import dev.yingzhou.app.data.ContinueWatchingRules
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.ui.UiErrorBlock
import dev.yingzhou.app.ui.LoadingBlock
import dev.yingzhou.app.ui.LocalBottomBarClearance
import dev.yingzhou.app.ui.YzRadius
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzLiquidGlassBackdrop
import dev.yingzhou.app.ui.appearance.ZoneEmptyState
import dev.yingzhou.app.ui.appearance.ZoneSubHeader
import dev.yingzhou.app.ui.medialist.*

/** 收藏库卡形：统一对称圆角 12（小件 8），与 YzShape 同值；旧对角大弧退役。 */
private val LibBow = RoundedCornerShape(12.dp)
private val LibBowMirror = RoundedCornerShape(12.dp)
private val LibBowSmall = RoundedCornerShape(8.dp)

/** 夜航卡面：斜向渐变玻璃 + 发丝描边，替代统一圆角玻璃卡。 */
@Composable
private fun Modifier.libBowCard(mirror: Boolean = false): Modifier {
    val c = MaterialTheme.colorScheme
    val shape = if (mirror) LibBowMirror else LibBow
    return this
        .shadow(3.dp, shape, clip = false,
            ambientColor = c.primary.copy(alpha = .18f),
            spotColor = c.primary.copy(alpha = .13f))
        .clip(shape)
        .background(Brush.linearGradient(listOf(
            c.primaryContainer.copy(alpha = .34f),
            c.surfaceContainerHigh.copy(alpha = .92f),
            c.surfaceContainerLow.copy(alpha = .96f))))
        .border(1.dp, Brush.linearGradient(listOf(
            c.primary.copy(alpha = .34f),
            c.outlineVariant.copy(alpha = .16f),
            c.tertiary.copy(alpha = .24f))), shape)
}

/** 编号角标：01/02… 压海报左上，网格有了索引感。 */
@Composable
// 22轮12：编号徽标放海报左下——左上是 MediaPoster 质量角标，
// 右上是操作键，右下是续播，四角不重叠。
private fun LibIndexBadge(index: Int, modifier: Modifier = Modifier) {
    Box(modifier.clip(LibBowSmall)
        .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = .72f))
        .padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text((index + 1).toString().padStart(2, '0'),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.inverseOnSurface, maxLines = 1)
    }
}

/** 卡片「…」按钮（04 补充）：视觉座 34dp/图标 18dp 不喧宾夺主，触控区仍 48dp。 */
@Composable
private fun LibMoreButton(description: String, overlay: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp)
        .semantics { contentDescription = description }
        .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).clip(LibBowSmall)
            .background(if (overlay) MaterialTheme.colorScheme.inverseSurface.copy(alpha = .62f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f)),
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph("more"), null, Modifier.size(18.dp),
                tint = if (overlay) MaterialTheme.colorScheme.inverseOnSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * 片库页签：只有历史 / 收藏有入口（首页 onOpenHistory/onOpenFavorites）。
 * R7：旧 LIBRARY（片库合并页）与 MINE（我的）从未被任何路由构造，
 * 已删枚举值与对应分支/MineBody，避免不可达页签冒充功能；零引用已核实。
 */
enum class LibraryTab { HISTORY, FAVORITES, PY_SHELF, FOLLOW }

@Composable
fun LibraryScreen(
    tab: LibraryTab,
    onOpenDetail: (sourceId: String, vodId: String) -> Unit,
    onResumePlay: (sourceId: String, vodId: String) -> Unit,
    onOpenSearch: () -> Unit = {},
    onSearchTitle: (String) -> Unit = {},
    onSwitchTab: (LibraryTab) -> Unit = {},
    onContinuePyShelf: (dev.yingzhou.app.data.PyShelfStore.Entry) -> Unit = {},
    vm: LibraryViewModel = viewModel(),
) {
    val history by vm.history.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val loadState by vm.loadState.collectAsState()
    // 损坏横幅关掉后本页不再 nag（rememberSaveable 扛旋转；重进页面会再提示，
    // 隔离数据没抢救前不该彻底消失）。
    var quarantineDismissed by rememberSaveable { mutableStateOf(false) }
    // 四个功能页统一默认三卡一行（哥哥 2026-12-26）：换 v2 键让旧存量
    // 列表/双列偏好不压过新默认，之后用户切列表/双列照常落盘保留。
    val (historyLayout, setHistoryLayout) = rememberMediaListLayout(
        preferenceFile = "library_ui", key = "history_layout_v2", default = MediaListLayout.THREE)
    val (favoritesLayout, setFavoritesLayout) = rememberMediaListLayout(
        preferenceFile = "library_ui", key = "favorites_layout_v2", default = MediaListLayout.THREE)
    val (pyShelfLayout, setPyShelfLayout) = rememberMediaListLayout(
        preferenceFile = "library_ui", key = "pyshelf_layout_v2", default = MediaListLayout.THREE)
    val (followLayout, setFollowLayout) = rememberMediaListLayout(
        preferenceFile = "library_ui", key = "follow_layout_v2", default = MediaListLayout.THREE)

    // 首次挂载与切 tab 都由这一条触发（旧版两条 Effect 首帧重复刷新）。
    LaunchedEffect(tab) { vm.refresh() }
    val context = androidx.compose.ui.platform.LocalContext.current
    var pyShelfCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(tab) {
        if (tab == LibraryTab.PY_SHELF) pyShelfCount =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    dev.yingzhou.app.data.PyShelfStore.get(context).entries().size
                }.getOrDefault(0)
            }
    }
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val count = when (tab) {
        LibraryTab.HISTORY -> history.size
        LibraryTab.FAVORITES -> favorites.size
        LibraryTab.PY_SHELF -> pyShelfCount
        LibraryTab.FOLLOW -> 0
    }
    val title = when (tab) {
        LibraryTab.HISTORY -> "观看历史"
        LibraryTab.FAVORITES -> "收藏"
        LibraryTab.PY_SHELF -> "书阁"
        LibraryTab.FOLLOW -> "追剧更新"
    }
    val tabError = when (tab) {
        LibraryTab.HISTORY -> loadState.historyError
        LibraryTab.FAVORITES -> loadState.favoritesError
        LibraryTab.PY_SHELF -> null
        LibraryTab.FOLLOW -> null
    }
    // 追剧中心自带加载/空态，不走片库三态（count 恒 0 会误报空）。
    val bodyState = if (tab == LibraryTab.FOLLOW || tab == LibraryTab.PY_SHELF) LibraryBodyState.LIST
        else libraryBodyState(loadState.loading, tabError, count)
    // 横屏页签/布局行与列表同收进最大宽（网格靠增列，见 InnerPageRules）。
    val sidePadding = InnerPageRules.sidePaddingDp(
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
        YzSpace.page.value.toInt()).dp
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
        // 统一紧凑页头：只留返回+标题，这几页顶部删除键/搜索键不显示（哥哥 2026-12-26）。
        ZoneSubHeader(
            title = title,
            subtitle = when {
                count > 0 -> "共 $count 部 · 只保存在本机"
                // 首载/失败时副标题也不冒充空态（旧版首帧闪「看过的影片会留在这里」）。
                bodyState == LibraryBodyState.LOADING -> "正在读取本机记录…"
                bodyState == LibraryBodyState.ERROR -> "读取失败 · 可在下方重试"
                tab == LibraryTab.HISTORY -> "看过的影片会留在这里"
                tab == LibraryTab.FOLLOW -> "有新集的剧会置顶在这里"
                tab == LibraryTab.PY_SHELF -> "py 小说/漫画独立书架，与阅读书架分开"
                else -> "喜欢的作品会留在这里"
            },
            eyebrow = "片库",
            onBack = dispatcher?.let { ({ it.onBackPressed() }) },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)
            .yzLiquidGlassBackdrop(MaterialTheme.colorScheme)) {
            // 片库三页签：历史/收藏/追剧更新中心（自主想法28）同处切换。
            Row(Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = sidePadding, end = sidePadding, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // 页签与全 App 筛选同一选中态：YzChip 实心面 + ✓，触控 ≥48dp
                // （旧 M3 FilterChip 40dp、无对勾、与其它内页两套语言）。
                listOf(
                    Triple(LibraryTab.HISTORY, "观看历史", "timer"),
                    Triple(LibraryTab.FAVORITES, "收藏", "heart"),
                    Triple(LibraryTab.PY_SHELF, "书阁", "bookshelf"),
                    Triple(LibraryTab.FOLLOW, "追剧更新", "bookmark"),
                ).forEach { (value, label, icon) ->
                    dev.yingzhou.app.ui.YzChip(
                        InnerPageRules.selectedLabel(label, tab == value),
                        selected = tab == value, icon = icon,
                        onClick = {
                            if (tab != value) onSwitchTab(value)
                        })
                }
            }
            // 每行项数只在有列表时出现：空/载/错态摆布局开关是冗余入口（优化19）。
            if (bodyState == LibraryBodyState.LIST &&
                (count > 0 || tab == LibraryTab.FOLLOW)) Row(Modifier.fillMaxWidth()
                .padding(start = sidePadding, end = sidePadding, top = 8.dp, bottom = 2.dp)
                .clip(LibBowSmall)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f), LibBowSmall)
                .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("每行项数", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (tab) {
                    LibraryTab.HISTORY -> MediaLayoutPicker(historyLayout, setHistoryLayout)
                    LibraryTab.FAVORITES -> MediaLayoutPicker(favoritesLayout, setFavoritesLayout)
                    LibraryTab.PY_SHELF -> MediaLayoutPicker(pyShelfLayout, setPyShelfLayout)
                    LibraryTab.FOLLOW -> MediaLayoutPicker(followLayout, setFollowLayout)
                }
            }
            // 损坏隔离横幅：原文已隔离保存不会被新记录覆盖、可抢救，
            // 但当前列表可能不完整，必须明说（旧版 hasQuarantinedCorruption 零调用）。
            if (loadState.quarantined && !quarantineDismissed) {
                LibraryBanner(
                    text = "检测到损坏的片库数据，原文已隔离保存、不会被新记录覆盖，之后可抢救；当前列表可能不完整。",
                    warning = true,
                    onDismiss = { quarantineDismissed = true },
                )
            }
            // 有旧列表时读取失败不遮列表，横幅报原因+重试（空列表失败走下方 ErrorBlock）。
            if (tabError != null && count > 0) {
                LibraryBanner(
                    text = tabError,
                    actionLabel = "重试",
                    onAction = { vm.refresh() },
                )
            }
            when (bodyState) {
                LibraryBodyState.LOADING -> LoadingBlock(
                    if (tab == LibraryTab.HISTORY) "正在读取观看历史…" else "正在读取收藏…",
                    Modifier.weight(1f))
                LibraryBodyState.ERROR -> UiErrorBlock(
                    dev.yingzhou.app.diagnostics.UiErrors.fromMessage(
                        tabError.orEmpty(),
                        detail = "记录还在本机，只是这次没读出来；重试仍失败可重启应用再看。",
                        scope = "library", fallbackTitle = "记录没读出来"),
                    onPrimary = { vm.refresh() },
                    modifier = Modifier.weight(1f))
                LibraryBodyState.LIST -> when (tab) {
                    LibraryTab.HISTORY -> HistoryList(
                        history = history,
                        onOpenDetail = onOpenDetail,
                        onResumePlay = onResumePlay,
                        onRemove = vm::removeHistory,
                        layout = historyLayout,
                        onOpenSearch = onOpenSearch,
                    )
                    LibraryTab.FAVORITES -> FavoritesList(
                        favorites = favorites,
                        onOpenDetail = onOpenDetail,
                        onRemove = vm::removeFavorite,
                        layout = favoritesLayout,
                        onOpenSearch = onOpenSearch,
                    )
                    LibraryTab.PY_SHELF -> dev.yingzhou.app.ui.reader.PyShelfBody(
                        layout = pyShelfLayout,
                        onContinue = onContinuePyShelf,
                        modifier = Modifier.weight(1f),
                        refreshKey = tab,
                    )
                    LibraryTab.FOLLOW -> FollowCenterBody(
                        layout = followLayout,
                        history = history,
                        favorites = favorites,
                        onSearchTitle = { title ->
                            if (title.isNotBlank()) onSearchTitle(title)
                            else onOpenSearch()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryList(
    history: List<LibraryStore.HistoryEntry>,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
    layout: MediaListLayout,
    onOpenSearch: () -> Unit = {},
) {
    if (history.isEmpty()) {
        // 优化27-A：空态给下一步，不只描述状态让人自己找路。
        LibraryEmpty(dev.yingzhou.app.ui.appGlyph("history"), "还没有观看历史",
            "打开影片后，可以在这里继续观看。", actionLabel = "去搜索找片", onAction = onOpenSearch)
        return
    }
    val sidePadding = InnerPageRules.sidePaddingDp(
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
        YzSpace.page.value.toInt()).dp
    // 继续观看大卡置顶（大升级骨架）：最近可续播一部升横卡，主角从下方列表剔除。
    val heroIndex = LibraryShelfRules.continueHeroIndex(
        history.map { it.positionMs }, history.map { it.durationMs })
    val hero = history.getOrNull(heroIndex)
    val restRaw = history.filterIndexed { index, _ -> index != heroIndex }
    // 跨源合并呈现（自主想法05）：同剧多源合成一卡，数据不删；
    // primary 为最近真播放条目，卡上标注来源数。
    val merged = dev.yingzhou.app.data.CrossSourceHistory.groupAll(restRaw)
    val rest = merged.map { it.primary }
    val sourceCounts = merged.associate {
        (it.primary.sourceId to it.primary.vodId) to it.sourceCount
    }
    if (layout.columns == 1) {
        val now = System.currentTimeMillis()
        val grouped = rest.groupBy { historyDateGroup(it.updatedAt, now) }
        LazyColumn(Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(YzSpace.rowGap),
            contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 8.dp, bottom = 22.dp + LocalBottomBarClearance.current)) {
            if (hero != null) item(key = "continue-hero", contentType = "continue-hero") {
                ContinueHeroCard(hero, onOpenDetail, onResumePlay)
            }
            var runningIndex = 0
            for ((group, entries) in grouped) {
                item(key = "history-group:$group", contentType = "history-group") {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)) {
                        YzWakeMark(height = 14.dp)
                        Text(group, style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${entries.size} 部",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                .copy(alpha = .75f))
                    }
                }
                val base = runningIndex
                itemsIndexed(entries, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, e ->
                    Box(Modifier.animateItem()) {
                        HistoryRow(e, base + index, onOpenDetail, onResumePlay, onRemove,
                            sourceCount = sourceCounts[e.sourceId to e.vodId] ?: 1)
                    }
                }
                runningIndex += entries.size
            }
        }
    } else {
        LazyVerticalGrid(columns = GridCells.Fixed(InnerPageRules.gridColumns(
                androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp, layout.columns)),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 8.dp, bottom = 22.dp + LocalBottomBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(YzSpace.cardGap), verticalArrangement = Arrangement.spacedBy(YzSpace.cardGap)) {
            if (hero != null) item(key = "continue-hero", span = { GridItemSpan(maxLineSpan) },
                contentType = { "continue-hero" }) {
                ContinueHeroCard(hero, onOpenDetail, onResumePlay)
            }
            itemsIndexed(rest, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, e ->
                Box(Modifier.animateItem().fillMaxHeight()) { HistoryGridItem(e, index, InnerPageRules.gridColumns(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp, layout.columns), onOpenDetail, onResumePlay, onRemove,
                    sourceCount = sourceCounts[e.sourceId to e.vodId] ?: 1) }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    e: LibraryStore.HistoryEntry, index: Int,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
    sourceCount: Int = 1,
) {
    val fraction = ContinueWatchingRules.fraction(e.positionMs, e.durationMs)
    Row(Modifier.fillMaxWidth().libBowCard(mirror = index % 2 == 1)
        .clickable { onOpenDetail(e.sourceId, e.vodId) }
        .padding(start = 10.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            MediaPoster(e.vodPic, e.vodName, Modifier.width(60.dp), dev.yingzhou.app.data.MediaBadges.of(e.vodName, e.vodRemarks))
            LibIndexBadge(index, Modifier.align(Alignment.BottomStart).padding(4.dp))
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            MediaTitle(e.vodName)
            MediaCaption(listOf(e.episodeName.ifBlank { e.vodRemarks }, e.typeName,
                if (sourceCount > 1) "$sourceCount 个源看过" else "")
                .filter { it.isNotBlank() }.distinct().joinToString(" · "))
            if (e.positionMs > 0) {
                Spacer(Modifier.height(8.dp))
                val time = playbackTime(e.positionMs)
                // 剩余量决定点不点续播（Netflix/Jellyfin 口径）；时长未知不编剩余。
                val progressLabel = ContinueWatchingRules.remainingLabel(e.positionMs, e.durationMs)
                    ?.let { "$it · $time / ${playbackTime(e.durationMs)}" } ?: "已看至 $time"
                Text(progressLabel,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (e.durationMs > 0) {
                    Spacer(Modifier.height(4.dp))
                    LibProgress(fraction)
                }
            }
        }
        // 按键层级：移除收进「…」次级菜单，续播是唯一主行动——
        // 渐变船头药丸贴右缘拇指热区，带文字不用猜图标。
        HistoryActions(e, onRemove, overlay = false)
        if (ContinueWatchingRules.canResume(e.positionMs, e.durationMs)) LibResumePill(e.vodName) { onResumePlay(e.sourceId, e.vodId) }
    }
}

@Composable
private fun HistoryGridItem(
    e: LibraryStore.HistoryEntry, index: Int, columns: Int,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
    sourceCount: Int = 1,
) {
    val fraction = ContinueWatchingRules.fraction(e.positionMs, e.durationMs)
    // 网格对齐排布，不再奇数列下沉错落。
    Column(Modifier.fillMaxWidth().fillMaxHeight()
        .libBowCard(mirror = index % 2 == 1)
        .clickable { onOpenDetail(e.sourceId, e.vodId) }.padding(8.dp)) {
        Box {
            MediaPoster(e.vodPic, e.vodName, Modifier.fillMaxWidth(),
                dev.yingzhou.app.data.MediaBadges.of(e.vodName, e.vodRemarks), badgeMinRows = 1)
            LibIndexBadge(index, Modifier.align(Alignment.BottomStart).padding(5.dp))
            HistoryActions(e, onRemove, Modifier.align(Alignment.TopEnd).padding(2.dp))
            if (ContinueWatchingRules.canResume(e.positionMs, e.durationMs)) LibResumePill(e.vodName,
                Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                onResumePlay(e.sourceId, e.vodId)
            }
        }
        Text(e.vodName, Modifier.fillMaxWidth().padding(top = 6.dp)
            .height(LibraryShelfRules.CARD_TITLE_HEIGHT_DP.dp),
            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 20.sp),
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOf(e.episodeName.ifBlank { e.vodRemarks },
            if (sourceCount > 1) "$sourceCount 个源看过" else "")
            .filter { it.isNotBlank() }.joinToString(" · "),
            Modifier.fillMaxWidth().height(LibraryShelfRules.CARD_CAPTION_HEIGHT_DP.dp),
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        // 进度区恒占位：没进度/没时长的卡也同高，不再一高一矮。
        Column(Modifier.fillMaxWidth().height(LibraryShelfRules.CARD_PROGRESS_ZONE_DP.dp),
            verticalArrangement = Arrangement.Bottom) {
            if (e.positionMs > 0 && e.durationMs > 0) LibProgress(fraction)
            if (e.positionMs > 0) Text(
                ContinueWatchingRules.remainingLabel(e.positionMs, e.durationMs)
                    ?: "已看至 ${playbackTime(e.positionMs)}",
                Modifier.fillMaxWidth().padding(top = 4.dp),
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HistoryActions(
    e: LibraryStore.HistoryEntry,
    onRemove: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    overlay: Boolean = true,
) {
    var expanded by remember(e.sourceId, e.vodId) { mutableStateOf(false) }
    Box(modifier) {
        LibMoreButton("更多操作：${e.vodName}", overlay) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("移除历史") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("delete"), null, Modifier.size(18.dp)) },
                onClick = { expanded = false; onRemove(e.sourceId, e.vodId) })
        }
    }
}

private fun playbackTime(ms: Long): String {
    val seconds = ms / 1000
    val minutes = seconds / 60
    val leading = if (minutes >= 60) "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}" else "$minutes"
    return "$leading:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
private fun FavoritesList(
    favorites: List<LibraryStore.FavoriteEntry>,
    onOpenDetail: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
    layout: MediaListLayout,
    onOpenSearch: () -> Unit = {},
) {
    // 优化27-A 防误触：海报角/行尾心形贴着点开详情的热区，误触即删且
    // 无撤销——先确认并写清片名，确认后才真移除。
    var pendingRemove by remember { mutableStateOf<LibraryStore.FavoriteEntry?>(null) }
    if (favorites.isEmpty()) {
        LibraryEmpty(dev.yingzhou.app.ui.appGlyph("heart"), "还没有收藏",
            "在影片详情中点收藏，喜欢的作品就会出现在这里。",
            actionLabel = "去搜索找片", onAction = onOpenSearch)
        return
    }
    pendingRemove?.let { target ->
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "取消收藏？",
            body = "《${target.vodName}》将从收藏中移除，观看历史不受影响。",
            confirmLabel = "取消收藏", destructive = true,
            onConfirm = { onRemove(target.sourceId, target.vodId); pendingRemove = null },
            onDismiss = { pendingRemove = null })
    }
    // 收藏分类轨（大升级骨架）：真实类型计数 chips 真筛选，海报墙/列表同口径。
    val sidePadding = InnerPageRules.sidePaddingDp(
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
        YzSpace.page.value.toInt()).dp
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val categories = remember(favorites) {
        LibraryShelfRules.favoriteCategories(favorites.map { it.typeName }) }
    // 选中分类被删空/失效时回落全部，不留空白页（按键审计）。
    val effectiveCategory = LibraryShelfRules.effectiveFavoriteCategory(
        category, categories.map { it.first })
    val shown = LibraryShelfRules.filterFavorites(favorites, effectiveCategory) { it.typeName }
    Column(Modifier.fillMaxSize()) {
    if (categories.isNotEmpty()) LazyRow(
        Modifier.fillMaxWidth().padding(horizontal = sidePadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "fav-cat-all") {
            dev.yingzhou.app.ui.YzChip(
                InnerPageRules.selectedLabel("全部 ${favorites.size}", effectiveCategory == null),
                selected = effectiveCategory == null, onClick = { category = null })
        }
        items(categories, key = { "fav-cat:" + it.first }) { (name, count) ->
            dev.yingzhou.app.ui.YzChip(
                InnerPageRules.selectedLabel("$name $count", effectiveCategory == name),
                selected = effectiveCategory == name,
                onClick = { category = if (effectiveCategory == name) null else name })
        }
    }
    if (shown.isEmpty()) {
        LibraryEmpty(dev.yingzhou.app.ui.appGlyph("heart"), "这个分类下还没有收藏",
            "切回全部看看，或去搜索找片收藏。",
            actionLabel = "查看全部收藏", onAction = { category = null })
        return@Column
    }
    val listMode = layout.columns == 1
    if (listMode) {
        LazyColumn(Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(YzSpace.rowGap),
            contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 8.dp,
                bottom = 22.dp + LocalBottomBarClearance.current)) {
            itemsIndexed(shown, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, f ->
                Box(Modifier.animateItem()) { FavoriteRow(f, index, onOpenDetail) { _, _ -> pendingRemove = f } }
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(InnerPageRules.gridColumns(
                androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp, layout.columns)), modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 8.dp,
                bottom = 22.dp + LocalBottomBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(YzSpace.cardGap), verticalArrangement = Arrangement.spacedBy(YzSpace.cardGap),
        ) {
            itemsIndexed(shown, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, f ->
                Box(Modifier.animateItem().fillMaxHeight()) { FavoriteGridItem(f, index, InnerPageRules.gridColumns(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp, layout.columns), onOpenDetail) { _, _ -> pendingRemove = f } }
            }
        }
    }
    }
}

@Composable
private fun FavoriteRow(
    f: LibraryStore.FavoriteEntry, index: Int,
    onOpenDetail: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    Row(Modifier.fillMaxWidth().libBowCard(mirror = index % 2 == 1)
        .clickable { onOpenDetail(f.sourceId, f.vodId) }
        .padding(start = 10.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            MediaPoster(f.vodPic, f.vodName, Modifier.width(60.dp), dev.yingzhou.app.data.MediaBadges.of(f.vodName, f.vodRemarks))
            LibIndexBadge(index, Modifier.align(Alignment.BottomStart).padding(4.dp))
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            MediaTitle(f.vodName)
            MediaCaption(f.vodRemarks.ifBlank { f.typeName })
        }
        MediaAction(dev.yingzhou.app.ui.appGlyph("heart-filled"), "取消收藏 ${f.vodName}",
            tint = MaterialTheme.colorScheme.primary) { onRemove(f.sourceId, f.vodId) }
    }
}

@Composable
private fun FavoriteGridItem(
    f: LibraryStore.FavoriteEntry, index: Int, columns: Int,
    onOpenDetail: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().fillMaxHeight()
        .libBowCard(mirror = index % 2 == 1)
        .clickable { onOpenDetail(f.sourceId, f.vodId) }.padding(8.dp)) {
        Box {
            MediaPoster(f.vodPic, f.vodName, Modifier.fillMaxWidth(),
                dev.yingzhou.app.data.MediaBadges.of(f.vodName, f.vodRemarks), badgeMinRows = 1)
            LibIndexBadge(index, Modifier.align(Alignment.BottomStart).padding(5.dp))
            FavoriteActions(f, onRemove, Modifier.align(Alignment.TopEnd).padding(2.dp))
        }
        Text(f.vodName, Modifier.fillMaxWidth().padding(top = 6.dp)
            .height(LibraryShelfRules.CARD_TITLE_HEIGHT_DP.dp),
            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 20.sp),
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(f.vodRemarks.ifBlank { f.typeName },
            Modifier.fillMaxWidth().height(LibraryShelfRules.CARD_CAPTION_HEIGHT_DP.dp),
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(LibraryShelfRules.CARD_PROGRESS_ZONE_DP.dp))
    }
}

@Composable
private fun FavoriteActions(
    f: LibraryStore.FavoriteEntry,
    onRemove: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 与列表行一致：心形直达取消收藏，不再绕一层「…」菜单。
    Box(modifier.size(48.dp)
        .semantics { contentDescription = "取消收藏 ${f.vodName}" }
        .clickable(role = Role.Button) { onRemove(f.sourceId, f.vodId) },
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).clip(LibBowSmall)
            .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = .62f))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .45f), LibBowSmall),
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph("heart-filled"), null, Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** 片库横幅：损坏隔离（警告色+可关）与读取失败（错误色+重试）共用。 */
@Composable
private fun LibraryBanner(
    text: String,
    warning: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()
        .padding(start = YzSpace.page, end = YzSpace.page, top = 8.dp)
        .clip(LibBowSmall)
        .background(if (warning) c.tertiaryContainer.copy(alpha = .75f)
            else c.errorContainer.copy(alpha = .75f))
        .border(1.dp, (if (warning) c.tertiary else c.error).copy(alpha = .35f), LibBowSmall)
        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(dev.yingzhou.app.ui.appGlyph("alert"), null, Modifier.size(18.dp),
            tint = if (warning) c.onTertiaryContainer else c.onErrorContainer)
        Spacer(Modifier.width(8.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = if (warning) c.onTertiaryContainer else c.onErrorContainer)
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(actionLabel)
            }
        }
        if (onDismiss != null) {
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭提示", Modifier.size(18.dp),
                    tint = if (warning) c.onTertiaryContainer else c.onErrorContainer)
            }
        }
    }
}

@Composable
private fun LibraryEmpty(
    icon: ImageVector, title: String, hint: String,
    actionLabel: String = "", onAction: (() -> Unit)? = null,
) {
    // 与音乐/HTML/短剧/设置同一空态（ZoneEmptyState），不再自绘光晕圆。
    ZoneEmptyState(title = title, hint = hint, icon = icon,
        actionLabel = actionLabel, onAction = onAction)
}

/** 续播主行动药丸：渐变船头形 + 播放图标 + 文字，48dp 触控高。 */
@Composable
private fun LibResumePill(name: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(modifier.heightIn(min = 48.dp)
        .shadow(6.dp, LibBowSmall, clip = false,
            ambientColor = c.primary.copy(alpha = .28f),
            spotColor = c.primary.copy(alpha = .20f))
        .clip(LibBowSmall)
        .background(dev.yingzhou.app.ui.yzSelectedBrush(c.primary))
        .border(1.dp, Color.White.copy(alpha = .28f), LibBowSmall)
        .semantics { contentDescription = "续播 $name" }
        .clickable(role = Role.Button, onClick = onClick)
        .padding(start = 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(dev.yingzhou.app.ui.appGlyph("play"), null, Modifier.size(18.dp),
            tint = c.onPrimary)
        Text("续播", style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold, color = c.onPrimary, maxLines = 1)
    }
}

/** 观看进度：主色→三级色渐变填充 + 发丝轨道，全片库同式。 */
@Composable
private fun LibProgress(fraction: Float) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(YzRadius.chip))
        .background(c.outlineVariant.copy(alpha = .55f))) {
        if (fraction > 0f) Spacer(
            Modifier.fillMaxWidth(fraction).height(5.dp)
                .clip(RoundedCornerShape(YzRadius.chip))
                .background(Brush.horizontalGradient(listOf(c.primary, c.tertiary))))
    }
}


/**
 * 历史日期分组（纯函数便于单测）：按本地自然日差分今天/昨天/本周/本月/更早。
 * updatedAt 缺失（旧数据 0）或未来时间归「更早」不编造日期。
 */
internal fun historyDateGroup(updatedAt: Long, now: Long): String {
    if (updatedAt <= 0L || updatedAt > now) return "更早"
    fun dayStart(ms: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = ms
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
    val days = ((dayStart(now) - dayStart(updatedAt) + 43_200_000L) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "今天"
        days == 1 -> "昨天"
        days < 7 -> "本周"
        days < 30 -> "本月"
        else -> "更早"
    }
}

/** 继续观看大横卡：海报+片名/集数+进度条+续播主钮，点卡进详情。 */
@Composable
private fun ContinueHeroCard(
    e: LibraryStore.HistoryEntry,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
) {
    val fraction = ContinueWatchingRules.fraction(e.positionMs, e.durationMs)
    Column(Modifier.fillMaxWidth().libBowCard()
        .clickable { onOpenDetail(e.sourceId, e.vodId) }
        .padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            YzWakeMark(height = 14.dp)
            Text("继续观看", style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(historyDateGroup(e.updatedAt, System.currentTimeMillis()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            MediaPoster(e.vodPic, e.vodName, Modifier.width(64.dp),
                dev.yingzhou.app.data.MediaBadges.of(e.vodName, e.vodRemarks))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(e.vodName, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                MediaCaption(listOf(e.episodeName.ifBlank { e.vodRemarks }, e.typeName)
                    .filter { it.isNotBlank() }.distinct().joinToString(" · "))
                if (e.positionMs > 0) Text(
                    ContinueWatchingRules.remainingLabel(e.positionMs, e.durationMs)
                        ?.let { "$it · ${playbackTime(e.positionMs)} / ${playbackTime(e.durationMs)}" }
                        ?: "已看至 ${playbackTime(e.positionMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (ContinueWatchingRules.canResume(e.positionMs, e.durationMs))
                LibResumePill(e.vodName) { onResumePlay(e.sourceId, e.vodId) }
        }
        if (e.positionMs > 0 && e.durationMs > 0) LibProgress(fraction)
    }
}
