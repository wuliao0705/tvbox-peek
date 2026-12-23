package dev.yingzhou.app.ui.drama

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.home.VideoFilterPanel
import dev.yingzhou.app.ui.medialist.MediaQuery
import kotlinx.coroutines.*

/**
 * 「映舟·夜航」短剧形制：取共享 YzShape 船头令牌（方向恒向右），
 * 个性留在舞台深底 + Spark 暖光 + 水痕，不再自绘对角圆角。
 */
private val dramaBrowseBow = dev.yingzhou.app.ui.YzShape.prowPoster
private val dramaBrowseChip = dev.yingzhou.app.ui.YzShape.prowControl

/** 渐变描边（浏览/舞台共用）：左上暖光、右下回落，深底上立得住。 */
internal fun Modifier.dramaGradientBorder(
    shape: androidx.compose.ui.graphics.Shape, accent: Color = Spark,
): Modifier = border(1.dp, Brush.linearGradient(listOf(
    Color.White.copy(alpha = .30f), accent.copy(alpha = .34f),
    Color.White.copy(alpha = .08f), accent.copy(alpha = .16f))), shape)

/** 水痕斜线（浏览页头/舞台底共用）：三道渐隐斜线沉在右下。 */
@Composable
internal fun DramaWaterLines(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        listOf(.08f to .92f, .30f to .72f, .52f to .52f).forEachIndexed { i, (a, b) ->
            drawLine(color.copy(alpha = .42f - i * .12f),
                Offset(w * a, h), Offset(w * b, 0f),
                strokeWidth = 3f - i * .7f, cap = StrokeCap.Round)
        }
    }
}

/** 封面渐入：换图 300ms 淡入，只动 alpha。 */
@Composable
internal fun Modifier.dramaCoverFade(key: String): Modifier {
    val alpha = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { alpha.animateTo(1f, tween(300)) }
    return graphicsLayer { this.alpha = alpha.value }
}

internal class DramaPosition {
    // History promotes a played card to the front. Restore the viewport, not that card's new rank.
    var index = 0
    var offset = 0
}

internal class DramaBrowseState {
    val history = DramaPosition()
    val collection = DramaPosition()
    val categories = LazyListState()
    val shelfTabs = LazyListState()
    var favorites by mutableStateOf(false)
    var query by mutableStateOf("")
    var filters by mutableStateOf(false)
}

@Composable
internal fun DramaBrowse(catalog: DramaCatalog, site: DramaSite, shelf: Boolean, search: Boolean,
    browsing: DramaBrowseState, theater: DramaPosition,
    onSearch: (Boolean) -> Unit, onSites: () -> Unit, open: (Vod) -> Unit, explore: () -> Unit,
    onOpenFolder: () -> Unit = {}) {
    val data = catalog.list
    val favorites = browsing.favorites
    val position = if (!shelf) theater else if (favorites) browsing.collection else browsing.history
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    // 追剧两页签一次读齐（历史 to 收藏）：页签带真实计数，切页签不重读库。
    val saved by key(site, shelf, attempt) {
        produceState<Result<Pair<List<Vod>, List<Vod>>>?>(null) {
            if (shelf) value = try {
                Result.success(withContext(Dispatchers.IO) {
                    val library = AppGraph.library
                    val id = site.origin.sourceId
                    val history = library.history().filter { it.sourceId == id }.map {
                        Vod(it.vodId, it.vodName, it.vodPic,
                            "看到${it.episodeName.ifBlank { "第${it.episodeIndex + 1}集" }}",
                            vodTag = it.vodTag) }
                    val collected = library.favorites().filter { it.sourceId == id }.map {
                        Vod(it.vodId, it.vodName, it.vodPic, it.vodRemarks, vodTag = it.vodTag) }
                    DramaRules.cards(history) to DramaRules.cards(collected)
                })
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) { Result.failure(e) }
        }
    }
    val shelfLists = saved?.getOrNull()
    val cards = if (shelf) {
        if (favorites) shelfLists?.second.orEmpty() else shelfLists?.first.orEmpty()
    } else data.cards
    val rankingCategory = !shelf && data.keyword.isBlank() &&
        catalog.classes.firstOrNull { it.typeId == data.category }?.let { DramaRules.isRankingClass(it.typeName) } == true
    fun category(id: String) {
        focus.clearFocus()
        browsing.query = ""; browsing.filters = false; onSearch(false)
        catalog.category(id)
        if (id.isEmpty()) scope.launch { browsing.categories.scrollToItem(0) }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                // 与全 App 页头同源：强调线 + 眉题 + 大标题（短剧页签在下方，
                // 标题收一档 headlineMedium，不与分类页签抢层级）。
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.width(20.dp).height(4.dp)
                        .clip(dramaBrowseChip)
                        .background(dev.yingzhou.app.ui.yzAccentBrush(Spark, Color(0xffff6b8a))))
                    Text(ImportZoneRules.classify(site.record.name, site.adapter, catalog.classes.map { it.typeName }).title + "专区",
                        style = MaterialTheme.typography.labelMedium.copy(
                            letterSpacing = 2.sp),
                        fontWeight = FontWeight.Bold, color = Spark, maxLines = 1)
                }
                Text(if (shelf) "收藏" else "浏览",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        letterSpacing = (-.5).sp),
                    fontWeight = FontWeight.Black, maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp))
            }
            Row(Modifier.weight(1f, false).heightIn(min = 48.dp)
                .clip(dramaBrowseChip)
                .background(Brush.linearGradient(listOf(
                    Color.White.copy(alpha = .11f),
                    Color.White.copy(alpha = .05f))))
                .dramaGradientBorder(dramaBrowseChip)
                .clickable(onClick = onSites)
                .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(site.record.name.substringAfterLast('·').ifBlank { "导入源" },
                    Modifier.weight(1f, false), color = Pearl,
                    style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Icon(dev.yingzhou.app.ui.appGlyph("expand"), "选择导入源", Modifier.size(16.dp), tint = Pearl)
            }
            Spacer(Modifier.weight(1f))
            if (!shelf) {
                IconButton(catalog::refresh, enabled = !data.busy,
                    modifier = Modifier.clip(dramaBrowseChip)
                        .background(Color.White.copy(alpha = .07f))
                        .border(1.dp, Color.White.copy(alpha = .10f),
                            dramaBrowseChip)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新浏览", Modifier.size(22.dp)) }
                // 搜索是页头最高频键：Spark 暖光座贴右缘，刷新保持静默玻璃。
                IconButton({ onSearch(!search) },
                    modifier = Modifier.clip(dramaBrowseChip)
                        .background(if (search) Spark.copy(alpha = .30f)
                            else Spark.copy(alpha = .16f))
                        .dramaGradientBorder(dramaBrowseChip)) {
                    if (search) Icon(dev.yingzhou.app.ui.appGlyph("close"), "收起搜索", Modifier.size(22.dp)) else Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索剧名", Modifier.size(22.dp))
                }
            }
        }
        if (!shelf && search) {
            MediaQuery(browsing.query, { browsing.query = it.take(80) }, ImportZoneRules.classify(site.record.name, site.adapter, catalog.classes.map { it.typeName }).searchHint, onSubmit = {
                focus.clearFocus(); browsing.filters = false
                catalog.search(browsing.query)
            })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), state = if (shelf) browsing.shelfTabs else browsing.categories,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shelf) {
                    item { DramaTab(
                        "继续看" + (shelfLists?.let { " ${it.first.size}" } ?: ""),
                        !favorites) { browsing.favorites = false } }
                    item { DramaTab(
                        "我的收藏" + (shelfLists?.let { " ${it.second.size}" } ?: ""),
                        favorites) { browsing.favorites = true } }
                } else {
                    item { DramaTab("精选", data.category.isEmpty() && data.keyword.isEmpty()) { category("") } }
                    items(catalog.classes, key = { it.typeId }) { item ->
                        DramaTab(item.typeName, item.typeId == data.category) { category(item.typeId) }
                    }
                }
            }
            if (!shelf && data.filters.isNotEmpty()) IconButton({
                browsing.filters = !browsing.filters
                if (browsing.filters) { position.index = 0; position.offset = 0 }
            }, modifier = Modifier.clip(dramaBrowseChip)
                .background(if (browsing.filters || data.picks.isNotEmpty())
                    Spark else Color.White.copy(alpha = .06f))
                .dramaGradientBorder(dramaBrowseChip)
                .semantics { selected = browsing.filters }) {
                Icon(dev.yingzhou.app.ui.appGlyph("filter"), "展开或收起筛选", Modifier.size(22.dp), tint = if (browsing.filters || data.picks.isNotEmpty()) Color(0xff33110c) else Pearl)
            }
        }
        val loading = if (shelf) saved == null else data.busy
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        else Spacer(Modifier.height(2.dp))
        // Never attach the saved position to the temporary, single-row loading state.
        // 追剧/收藏首读给加载行，不留白（旧版只有 2dp 进度条，下方整片空白）。
        if (shelf && saved == null) {
            dev.yingzhou.app.ui.appearance.ZoneLoadingRow(
                if (favorites) "正在读取收藏…" else "正在读取追剧记录…")
            return@Column
        }
        val panel = !shelf && browsing.filters && data.filters.isNotEmpty()
        val grid = remember(position, panel) { LazyGridState(position.index, position.offset) }
        DisposableEffect(grid) {
            onDispose {
                position.index = grid.firstVisibleItemIndex
                position.offset = grid.firstVisibleItemScrollOffset
            }
        }
        // 保持分类样式：land 横版宽格、rect 按源 ratio；追剧/搜索用默认竖版。
        val styleClass = if (!shelf && data.keyword.isBlank())
            catalog.classes.firstOrNull { it.typeId == data.category } else null
        val (posterRatio, cellDp) = DramaRules.posterLayout(
            styleClass?.styleType.orEmpty(), styleClass?.ratio ?: 0f)
        // 内页重设53：列数按可用宽算（横屏必加列），与旧 Adaptive 同口径可单测。
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        LazyVerticalGrid(
            GridCells.Fixed(dramaPosterColumns(
                maxWidth.value.toInt(), cellDp)),
            state = grid, modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
            // 底栏避让由 DramaWorkspace 的 contentInset(=bottomBarClearance) 给足，这里再留 28dp，末行标题不贴 dock 阴影。
            contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp)) {
            if (panel) item(span = { GridItemSpan(maxLineSpan) }) {
                VideoFilterPanel(data.filters, data.picks, catalog::filter) { catalog.category(data.category) }
            }
            if (!shelf && data.folderTitle.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(dev.yingzhou.app.ui.appGlyph("folder"), null,
                        tint = Spark, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(data.folderTitle, Modifier.weight(1f), color = Color.White,
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton({ category("") }, Modifier.heightIn(min = 48.dp)) { Text("返回精选") }
                }
            }
            if (!shelf && data.keyword.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("搜索结果 · ${data.keyword}", Modifier.weight(1f), color = Pearl, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    TextButton({ category("") }, Modifier.heightIn(min = 48.dp)) { Text("返回精选") }
                }
            }
            itemsIndexed(cards, key = { _, card -> "show:${card.vodId}" }, contentType = { _, _ -> "poster" }) { index, card ->
                DramaPoster(card, posterRatio, rank = if (rankingCategory) index + 1 else null) {
                    // 文件夹卡（主播/播单）进子列表，普通剧卡进剧场。
                    if (card.isFolder) { catalog.openFolder(card); onOpenFolder() } else open(card)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                when {
                    loading -> dev.yingzhou.app.ui.appearance.ZoneLoadingRow(
                        if (cards.isEmpty()) "正在加载剧目…" else "正在加载更多…")
                    shelf && saved?.isFailure == true -> DramaNotice("读取追剧记录失败", "请稍后再试。", "重新读取", { attempt++ })
                    shelf && cards.isEmpty() -> DramaNotice(if (favorites) "还没有收藏" else "还没有观看记录",
                        if (favorites) "播放时点「收藏」，就能在这里找到它。" else "看过的内容会按最近观看时间排列。", "去浏览", explore)
                    !shelf && data.error.isNotBlank() && cards.isNotEmpty() ->
                        TextButton(catalog::retry, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("加载更多失败，点此重试") }
                    !shelf && data.error.isNotBlank() -> DramaNotice("剧目加载失败", data.error, "重新加载", catalog::retry, onSites)
                    !shelf && data.more -> TextButton(catalog::more, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("更多内容") }
                    cards.isEmpty() && data.keyword.isNotEmpty() -> DramaNotice("没找到这部剧", "换个关键词，或只输入剧名的一部分。", "修改关键词", { onSearch(true) })
                    cards.isEmpty() && data.picks.isNotEmpty() -> DramaNotice("没有符合条件的剧目", "试试减少筛选条件。", "重置筛选", { category(data.category) })
                    cards.isEmpty() && data.category.isNotEmpty() -> DramaNotice("这个分类暂无内容", "换个分类，或看看精选。", "返回精选", { category("") })
                    cards.isEmpty() -> DramaNotice("暂无精选内容", "试试其他来源，或稍后重新加载。", "重新加载", catalog::refresh, onSites)
                }
            }
        }
        }
    }
}

// This is an item in a lazy grid. The grid alone owns vertical scrolling.
@Composable
private fun DramaNotice(title: String, note: String, label: String, action: () -> Unit, sites: (() -> Unit)? = null) {
    // 与全 App 同一空/错状态（深色舞台 scheme 下自动适配）。
    dev.yingzhou.app.ui.appearance.ZoneEmptyState(
        title = title, hint = note,
        icon = dev.yingzhou.app.ui.appGlyph("film"),
        actionLabel = label, onAction = action,
        secondaryLabel = if (sites != null) "切换导入源" else "",
        onSecondary = sites)
}

@Composable
private fun DramaTab(name: String, active: Boolean, choose: () -> Unit) {
    Box(Modifier.padding(vertical = 2.dp).heightIn(min = 48.dp)
        .clip(dramaBrowseChip)
        .semantics { role = Role.Tab; selected = active }
        .clickable(onClick = choose),
        contentAlignment = Alignment.Center) {
      Box(Modifier
        .then(if (active) Modifier.shadow(
            dev.yingzhou.app.ui.YzElevation.raised, dramaBrowseChip, clip = false,
            ambientColor = Spark.copy(alpha = .45f),
            spotColor = Spark.copy(alpha = .32f)) else Modifier)
        .clip(dramaBrowseChip)
        .background(if (active) dev.yingzhou.app.ui.yzSelectedBrush(Spark)
            else Brush.horizontalGradient(listOf(
                Color.White.copy(alpha = .08f), Color.White.copy(alpha = .05f))))
        .then(if (active) Modifier.border(1.dp,
            Color.White.copy(alpha = .30f), dramaBrowseChip)
            else Modifier.dramaGradientBorder(dramaBrowseChip))
        .widthIn(min = 56.dp, max = 188.dp)
        .heightIn(min = DRAMA_INNER_MIN_TOUCH_DP.dp)
        .padding(horizontal = 16.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
        // 内页重设53：选中实心（原有）+ ✓，触控高 ≥48dp。
        Text(if (active) "✓ $name" else name,
            color = if (active) Color(0xff33110c) else Pearl,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
}

@Composable
private fun DramaPoster(card: Vod, ratio: Float = .71f, rank: Int? = null, open: () -> Unit) {
    Column(Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.poster))
        .clickable(onClick = open)) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio)
            .shadow(dev.yingzhou.app.ui.YzElevation.raised, dramaBrowseBow,
                clip = false, ambientColor = Spark.copy(alpha = .22f),
                spotColor = Color.Black.copy(alpha = .45f))
            .clip(dramaBrowseBow)
            .background(Brush.linearGradient(listOf(
                Slate, Color(0xff17181d))))
            .dramaGradientBorder(dramaBrowseBow)) {
            Icon(dev.yingzhou.app.ui.appGlyph("film"), null, Modifier.size(32.dp).align(Alignment.Center), tint = Pearl)
            if (card.vodPic.isNotBlank()) {
                val context = LocalContext.current
                var attempt by remember(card.vodPic) { mutableIntStateOf(0) }
                AsyncImage(model = remember(context, card.vodPic, card.vodPicHeaders, attempt) {
                        dev.yingzhou.app.ui.imaging.CoverUrl.request(context, card.vodPic,
                            card.vodPicHeaders, attempt = attempt,
                            onError = { if (attempt == 0) attempt = 1 })
                    }, contentDescription = null,
                    Modifier.fillMaxSize().dramaCoverFade(card.vodPic),
                    contentScale = ContentScale.Crop)
            }
            // 顶部玻璃斜光 + 底部渐变幕：封面有光影层次，集数药丸压在暗部上。
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(.34f)
                .background(Brush.linearGradient(listOf(
                    Color.White.copy(alpha = .14f), Color.Transparent))))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.42f)
                .background(Brush.verticalGradient(listOf(
                    Color.Transparent, Color.Black.copy(alpha = .62f)))))
            if (rank != null) Text(
                String.format(java.util.Locale.ROOT, "%02d", rank),
                Modifier.align(Alignment.TopStart).padding(6.dp)
                .clip(dramaBrowseChip)
                .background(if (rank <= 3) Spark else Color.Black.copy(.62f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
                color = if (rank <= 3) Color(0xff33110c) else Color.White,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            // 集数只做左下紧凑药丸（高约20dp、宽≤72%）：横卡双列封面高仅约92dp，
            // 旧整宽渐变条(top22+bottom8+字高≈50dp)遮掉过半封面。
            if (card.isFolder) Row(
                Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .clip(dramaBrowseChip).background(Color.Black.copy(.55f))
                    .border(1.dp, Color.White.copy(alpha = .16f), dramaBrowseChip)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("folder"), null,
                    tint = Color.White, modifier = Modifier.size(12.dp))
                Text("文件夹", color = Color.White,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            if (card.vodRemarks.isNotBlank() &&
                card.vodRemarks != card.vodName) Text(card.vodRemarks,
                Modifier.align(Alignment.BottomStart).padding(7.dp).fillMaxWidth(.72f)
                    .clip(dramaBrowseChip).background(Color.Black.copy(.55f))
                    .border(1.dp, Color.White.copy(alpha = .16f), dramaBrowseChip)
                    .padding(horizontal = 8.dp, vertical = 3.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
        Text(card.vodName, Modifier.padding(start = 2.dp, end = 2.dp, top = 9.dp),
            style = MaterialTheme.typography.labelLarge.copy(
                letterSpacing = (-.2).sp),
            fontWeight = FontWeight.SemiBold,
            color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
