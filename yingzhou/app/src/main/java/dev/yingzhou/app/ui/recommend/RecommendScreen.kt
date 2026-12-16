package dev.yingzhou.app.ui.recommend

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.rotate
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import dev.yingzhou.app.recommendation.*
import dev.yingzhou.app.ui.InlineEmptyState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecommendScreen(onPlay: (dev.yingzhou.app.ui.player.SourceSearchResult) -> Unit,
    vm: RecommendViewModel = rememberRecommendViewModel()) {
    val state by vm.state.collectAsState()
    val query = state.query
    var showSettings by remember { mutableStateOf(false) }
    LaunchedEffect(vm) { vm.load() }
    DisposableEffect(vm) { onDispose { vm.cancelPlaybackSearch() } }
    val detail = state.selected
    val list = rememberLazyListState()
    BackHandler(enabled = detail != null && !showSettings) { vm.closeDetail() }
    // 区块编辑模式：货架顺序/隐藏来自便捷中心。
    val shelfContext = LocalContext.current
    val shelfStore = remember(shelfContext) {
        dev.yingzhou.app.convenience.SectionEditStore(shelfContext) }
    val presentShelves = state.shelves
        .filter { it.items.isNotEmpty() || it.error.isNotBlank() || it.calendarDay > 0 }
    LaunchedEffect(presentShelves.map { it.title }) {
        if (presentShelves.isNotEmpty()) shelfStore.noteSeen(
            dev.yingzhou.app.convenience.SectionCatalogs.PAGE_RECOMMEND,
            presentShelves.map { it.title })
    }
    val orderedShelves = remember(presentShelves) {
        val byTitle = presentShelves.associateBy { it.title }
        shelfStore.read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_RECOMMEND)
            .applyDynamic(presentShelves.map { it.title }).mapNotNull { byTitle[it] }
    }
    if (detail != null) RecommendDetailScreen(detail, state.detail, state.detailLoading, state.playback,
        state.playbackLoading, state.playbackError, state.selectedSeason, state.seasonLoading, vm::loadSeason,
        onCancel = vm::cancelPlaybackSearch, onBack = vm::closeDetail,
        onFind = { vm.findPlayback(detail) }, onPlay = { result -> vm.play(result); vm.takePlayback()?.let(onPlay) },
        state = state, vm = vm)
    else Scaffold(containerColor = Color.Transparent, topBar = {
        dev.yingzhou.app.ui.YzPageHeader("推荐", "豆瓣 / TMDB 榜单与资料",
            Modifier.statusBarsPadding()) {
            dev.yingzhou.app.ui.YzIconButton("globe", "影视资料设置", { showSettings = true })
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item(key = "search") {
                // 打字不搜索：只有点「搜索」或键盘搜索键才真正搜，平时只看榜单货架。
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { vm.onQueryChange(it) }, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text("搜索电影、剧集、动漫…") }, leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton({ vm.clearSearch() }) {
                            Icon(dev.yingzhou.app.ui.appGlyph("close"), "清除搜索")
                        } }, shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { vm.submitSearch() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
                            unfocusedBorderColor = Color.Transparent,
                            focusedBorderColor = MaterialTheme.colorScheme.outlineVariant))
                    Button(onClick = { vm.submitSearch() },
                        enabled = query.isNotBlank() && !state.searching,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (state.searching) "搜索中" else "搜索")
                    }
                }
                if (state.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.submittedQuery.isNotBlank() && !state.searching && state.search.isEmpty()) {
                    InlineEmptyState(
                        "没有找到匹配影视", "换个片名或只输入关键词试试。",
                        icon = dev.yingzhou.app.ui.appGlyph("search"),
                        modifier = Modifier.padding(top = 12.dp),
                        actionLabel = "清除搜索", onAction = { vm.clearSearch() },
                    )
                }
                if (state.submittedQuery.isBlank() && state.error.isNotBlank() && state.shelves.none { it.items.isNotEmpty() }) {
                    InlineEmptyState(
                        "推荐加载失败", state.error,
                        icon = dev.yingzhou.app.ui.appGlyph("alert"),
                        modifier = Modifier.padding(top = 12.dp),
                        actionLabel = "重试", onAction = { vm.load(true) },
                    )
                }
                if (state.submittedQuery.isBlank() && state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (state.submittedQuery.isBlank()) item(key = "hero") {
                state.shelves.firstOrNull { it.items.isNotEmpty() }?.items?.firstOrNull()?.let { HeroCard(it) { vm.open(it) } }
            }
            // 搜索结果走懒加载条目（旧版塞在 hero item 里 forEach 全量组合，敲字即整页重排卡顿）；
            // 搜索时不渲染货架，避免横滑行与结果抢主线程。
            if (state.submittedQuery.isNotBlank()) {
                items(state.search, key = { "search:${it.key}" }) { item -> TitleRow(item) { vm.open(item) } }
                if (state.searchHasMore || state.searchLoadingMore) item(key = "search-more") {
                    TextButton(onClick = { vm.loadMoreSearch() }, enabled = !state.searchLoadingMore,
                        modifier = Modifier.fillMaxWidth()) {
                        Text(if (state.searchLoadingMore) "加载中…" else "加载更多结果")
                    }
                }
            }
            if (state.submittedQuery.isBlank()) orderedShelves.forEach { shelf ->
                item(key = shelf.key) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(shelf.title, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text("${shelf.items.size} 条", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (shelf.error.isNotBlank()) Text(shelf.error, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                    androidx.compose.foundation.lazy.LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(shelf.items, key = { it.key }) { title ->
                            if (state.tmdbStyle == TmdbStyle.STYLE2) WideTitleCard(title) { vm.open(title) }
                            else PosterCard(title, Modifier.width(112.dp)) { vm.open(title) }
                        }
                    }
                }
            }
            if (state.submittedQuery.isBlank()) item { TextButton(onClick = { vm.load(true) }, enabled = !state.refreshing) {
                Text(if (state.refreshing) "正在更新…" else "刷新推荐")
            } }
        }
    }
    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 720.dp).verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("影视资料与 TMDB", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showSettings = false }) { Text("完成") }
                }
                dev.yingzhou.app.ui.settings.TmdbSettingsSection(onSaved = { vm.applyConfig(it) })
                Text("片源使用现有播放器打开，并保留原接口与线路。", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun HeroCard(title: DiscoverTitle, click: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(216.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = click)) {
        if (title.backdrop.isNotBlank()) AsyncImage(title.backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (title.poster.isNotBlank()) AsyncImage(title.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.72f)))))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title.title, style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (title.rating.isNotBlank())
                    dev.yingzhou.app.ui.YzRating(title.rating, tint = Color.White)
                Text(listOf(title.year, title.kind.name).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(.82f))
            }
        }
    }
}

@Composable
private fun PosterCard(title: DiscoverTitle, modifier: Modifier = Modifier, click: () -> Unit) {
    Column(modifier.clickable(onClick = click), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.poster)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            Text(title.title.take(2), style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (title.poster.isNotBlank()) AsyncImage(title.poster, title.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            title.rating.takeIf { it.isNotBlank() }?.let { rating ->
                Box(Modifier.align(Alignment.TopStart).padding(6.dp)
                    .background(Color.Black.copy(.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp)) {
                    dev.yingzhou.app.ui.YzRating(rating, tint = Color.White)
                }
            }
        }
        Text(title.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (title.year.isNotBlank()) Text(title.year, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 样式二：横版大图卡（backdrop 优先，无大图回落海报），标题/评分压图底。 */
@Composable
private fun WideTitleCard(title: DiscoverTitle, click: () -> Unit) {
    Box(Modifier.width(228.dp).aspectRatio(16f / 9f)
        .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.poster))
        .background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = click)) {
        val image = title.backdrop.ifBlank { title.poster }
        if (image.isNotBlank()) AsyncImage(image, title.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(Color.Transparent, Color.Black.copy(.72f)))))
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title.title, style = MaterialTheme.typography.bodyMedium, color = Color.White,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (title.rating.isNotBlank()) dev.yingzhou.app.ui.YzRating(title.rating, tint = Color.White)
                if (title.year.isNotBlank()) Text(title.year,
                    style = MaterialTheme.typography.labelSmall, color = Color.White.copy(.82f))
            }
        }
    }
}

@Composable
private fun TitleRow(title: DiscoverTitle, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.poster)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            Text(title.title.take(1), style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (title.poster.isNotBlank()) AsyncImage(title.poster, title.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(listOf(title.year, title.kind.name).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (title.rating.isNotBlank()) dev.yingzhou.app.ui.YzRating(title.rating)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecommendDetailScreen(title: DiscoverTitle, detail: DiscoverDetail?, loading: Boolean,
    groups: List<dev.yingzhou.app.ui.player.SourceSearchGroup>, searching: Boolean, error: String,
    selectedSeason: DiscoverSeason?, seasonLoading: Boolean, onSeason: (Int) -> Unit,
    onCancel: () -> Unit, onBack: () -> Unit, onFind: () -> Unit,
    onPlay: (dev.yingzhou.app.ui.player.SourceSearchResult) -> Unit,
    state: RecommendState, vm: RecommendViewModel) {
    val info = detail?.title ?: title
    Scaffold(containerColor = Color.Transparent, topBar = { TopAppBar(title = { Text(title.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回") } }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 104.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(240.dp)) {
                    val image = detail?.title?.backdrop?.ifBlank { detail.title.poster }.orEmpty().ifBlank { title.backdrop.ifBlank { title.poster } }
                    if (image.isNotBlank()) AsyncImage(image, title.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface.copy(alpha = .97f)))))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PosterCard(detail?.title ?: title, Modifier.width(104.dp)) { }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(title.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (info.rating.isNotBlank()) dev.yingzhou.app.ui.YzRating(info.rating)
                            Text(listOf(info.year, info.genres.joinToString(" / ")).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(info.overview.ifBlank { if (loading) "正在载入影视资料…" else "暂无简介" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
                        Button(onClick = if (searching) onCancel else onFind) {
                            Text(if (searching) "停止找源" else "按所选范围找源播放")
                        }
                        if (!searching && groups.isEmpty() && error.isBlank() && state.playbackTotal == 0)
                            Text("不会自动搜索播放源，点上方按钮才开始找源。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                if (detail?.error?.isNotBlank() == true) Text(detail.error, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    RecommendSourceScopeBar(state, vm)
                    if (searching || state.playbackTotal > 0) {
                        Spacer(Modifier.height(8.dp))
                        val found = groups.sumOf { it.items.size }
                        Text(if (searching)
                            "正在找源 ${state.playbackSearched}/${state.playbackTotal} 个站源 · 已找到 $found 条"
                            else "已搜 ${state.playbackSearched}/${state.playbackTotal} 个站源 · 找到 $found 条",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (searching && state.playbackTotal > 0) LinearProgressIndicator(
                            progress = { state.playbackSearched.toFloat() / state.playbackTotal },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                }
            }
            if (error.isNotBlank()) item { Text(error, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            // 有结果的组逐组展示（精确命中标出）；失败/空组折叠成一行，不刷屏。
            groups.filter { it.items.isNotEmpty() }.forEach { group ->
                item(key = "playback:${group.source.id}") {
                    Text("${group.source.groupName} · ${group.source.name} · ${group.items.size} 项",
                        Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    group.items.forEach { result ->
                        TextButton(onClick = { onPlay(result) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp)) {
                            Icon(dev.yingzhou.app.ui.appGlyph("play"), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("${result.vod.vodName} · ${result.vod.typeName}" +
                                if (discoverTitleScore(title, result.vod) >= 100) " · 精确匹配" else "",
                                Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            val failedGroups = groups.count { it.items.isEmpty() && it.error != null }
            if (failedGroups > 0 && !searching) item(key = "playback-failed") {
                Text("$failedGroups 个站源无结果或搜索失败（超时/失效），可换范围重试",
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            detail?.let { d ->
                if (d.cast.isNotEmpty()) item {
                    Text("演员", Modifier.padding(start = 16.dp, top = 24.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(d.cast, key = { it.name + "|" + it.role }) { person -> PersonCard(person.name, person.role, person.photo) }
                    }
                }
                if (d.crew.isNotEmpty()) item { Text("导演 · " + d.crew.joinToString("、") { it.name }, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (d.seasons.isNotEmpty()) item {
                    Text("剧季与集数", Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    d.seasons.forEach { season ->
                        val expanded = selectedSeason?.number == season.number
                        Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable { onSeason(season.number) }, color = Color.Transparent,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(season.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        Text("${season.episodes} 集 · ${season.airDate}", style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (seasonLoading && expanded) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    else Icon(dev.yingzhou.app.ui.appGlyph("expand"), if (expanded) "收起分集" else "展开分集",
                                        Modifier.size(20.dp).rotate(if (expanded) 180f else 0f))
                                }
                                if (expanded) {
                                    Spacer(Modifier.height(8.dp))
                    if (selectedSeason?.episodeDetails.isNullOrEmpty() && !seasonLoading)
                        Text("暂无可用分集资料", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp))
                                    selectedSeason?.episodeDetails.orEmpty().forEach { episode ->
                                        ListItem(headlineContent = { Text("${episode.number}. ${episode.name}") },
                                            supportingContent = { Text(listOf(episode.airDate, episode.rating.takeIf { it.isNotBlank() }?.let { "评分 $it" } ?: "").filter { it.isNotBlank() }.joinToString(" · ")) },
                                            modifier = Modifier.fillMaxWidth(), tonalElevation = 0.dp)
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Text("剧情与资料", Modifier.padding(start = 16.dp, top = 24.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(d.title.overview.ifBlank { "暂无简介" }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(listOf(d.status, d.runtime, d.countries, d.nextAir).filter { it.isNotBlank() }.joinToString(" · "), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PersonCard(name: String, role: String, photo: String) {
    Column(Modifier.width(72.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (photo.isNotBlank()) AsyncImage(photo, name, Modifier.size(60.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        Text(role, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun rememberRecommendViewModel(): RecommendViewModel {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { DiscoverPreferences(context) }
    val config = remember { prefs.read() }
    return viewModel(key = "public-film-discovery", factory = object : androidx.lifecycle.ViewModelProvider.Factory {
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(RecommendViewModel::class.java))
            @Suppress("UNCHECKED_CAST")
            return RecommendViewModel(DiscoverRepository(context, config)) as T
        }
    })
}
