package dev.yingzhou.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.ui.medialist.MediaAction
import dev.yingzhou.app.ui.medialist.MediaQuery
import dev.yingzhou.app.ui.medialist.MediaTopBar
import kotlinx.coroutines.launch

private enum class LiveTab(val label: String) { ALL("全部频道"), FAVORITES("收藏"), RECENT("最近观看") }

/**
 * 直播区块：源切换（已导入接口中的直播站）+ 分组导航 + 频道网格 + 搜索/收藏/最近。
 * 播放走快照交接，不切换首页当前源。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(onBack: () -> Unit, onManageInterfaces: () -> Unit,
    onPlay: (SubscriptionSite, Vod) -> Unit) {
    val subscriptions = AppGraph.content.subscriptions
    val state by subscriptions.state.collectAsState()
    val repo = remember { LiveSourceRepository(subscriptions) }
    val scope = rememberCoroutineScope()
    val sources = remember(state.configs) {
        state.configs.flatMap { config ->
            config.sites.filter { it.kind == AdapterKind.LIVE_M3U || it.kind == AdapterKind.LIVE_TXT }
                .map { config.label to it }
        }
    }
    var sourceId by remember { mutableStateOf<String?>(null) }
    val current = sources.firstOrNull { it.second.id == sourceId } ?: sources.firstOrNull()
    var tab by remember { mutableStateOf(LiveTab.ALL) }
    var group by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var groups by remember { mutableStateOf<List<String>>(emptyList()) }
    var channels by remember { mutableStateOf<List<Vod>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var pageCount by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var favTick by remember { mutableIntStateOf(0) }
    val library = AppGraph.library
    // 区块编辑模式：直播分组顺序/隐藏来自便捷中心。
    val liveContext = androidx.compose.ui.platform.LocalContext.current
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

    fun load(site: SubscriptionSite, targetGroup: String?, targetPage: Int, append: Boolean) {
        scope.launch {
            loading = true; if (!append) error = ""
            try {
                if (targetGroup == null) {
                    val home = repo.home(site)
                    groups = home.classes.map { it.typeName }
                    channels = home.list; page = 1; pageCount = 1
                } else {
                    val data = repo.category(site, targetGroup, targetPage)
                    channels = if (append) channels + data.list else data.list
                    page = data.page; pageCount = data.pageCount
                }
            } catch (e: Exception) {
                error = (e.message ?: "直播源加载失败") + "。可切换其他直播源，或在接口管理更新该接口。"
                if (!append) channels = emptyList()
            } finally { loading = false }
        }
    }

    LaunchedEffect(current?.second?.id) {
        val site = current?.second ?: return@LaunchedEffect
        group = null; load(site, null, 1, false)
    }

    val favorites = remember(favTick, sources) {
        val ids = sources.map { it.second.id }.toSet()
        library.favorites().filter { it.sourceId in ids }
    }
    val recent = remember(favTick, sources) {
        val ids = sources.map { it.second.id }.toSet()
        library.history().filter { it.sourceId in ids }
    }
    fun siteOf(id: String) = sources.firstOrNull { it.second.id == id }?.second
    val shown = when (tab) {
        LiveTab.ALL -> channels.filter { query.isBlank() || it.vodName.contains(query, true) }
        LiveTab.FAVORITES -> favorites.map { Vod(it.vodId, it.vodName, it.vodPic, typeName = it.typeName) }
            .filter { query.isBlank() || it.vodName.contains(query, true) }
        LiveTab.RECENT -> recent.map { Vod(it.vodId, it.vodName, it.vodPic, typeName = it.typeName) }
            .filter { query.isBlank() || it.vodName.contains(query, true) }
    }

    Scaffold(containerColor = Color.Transparent, topBar = {
        MediaTopBar("直播", onBack, count = if (tab == LiveTab.ALL) channels.size else shown.size) {
            MediaAction(appGlyph("add"), "添加直播源") { adding = true }
            MediaAction(appGlyph("interfaces"), "管理接口", onClick = onManageInterfaces)
            MediaAction(appGlyph("refresh"), "刷新直播源", enabled = current != null && !loading) {
                current?.second?.let { load(it, group, 1, false) }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (sources.isEmpty()) {
                EmptyBlock("还没有直播源", "添加 M3U/TXT 直播地址，或导入含直播站的接口后回到这里。")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Button(onClick = { adding = true }) { Text("添加直播源") }
                    Spacer(Modifier.width(12.dp))
                    OutlinedButton(onClick = onManageInterfaces) { Text("去接口管理") }
                }
                return@Column
            }
            // 源切换条
            LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sources, key = { it.second.id }) { (label, site) ->
                    val selected = site.id == current?.second?.id
                    FilterChip(selected = selected, onClick = { sourceId = site.id; tab = LiveTab.ALL },
                        label = { Text(if (label == site.name) site.name else "$label · ${site.name}", maxLines = 1) },
                        leadingIcon = if (selected) ({ Icon(appGlyph("check"), null, Modifier.size(16.dp)) }) else null)
                }
            }
            // 视图页签
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiveTab.entries.forEach { item ->
                    FilterChip(selected = tab == item, onClick = { tab = item },
                        label = { Text(when (item) {
                            LiveTab.ALL -> item.label
                            LiveTab.FAVORITES -> "${item.label} ${favorites.size}"
                            LiveTab.RECENT -> "${item.label} ${recent.size}"
                        }) })
                }
            }
            MediaQuery(query, { query = it }, "搜索频道", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (tab == LiveTab.ALL && shownGroups.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = group == null, onClick = {
                        group = null; current?.second?.let { load(it, null, 1, false) }
                    }, label = { Text("推荐") })
                    shownGroups.forEach { name ->
                        FilterChip(selected = group == name, onClick = {
                            group = name; current?.second?.let { load(it, name, 1, false) }
                        }, label = { Text(name, maxLines = 1) })
                    }
                }
            }
            if (loading && channels.isEmpty()) LoadingBlock("正在加载频道…")
            else if (error.isNotBlank() && shown.isEmpty()) ErrorBlock(error, onRetry = {
                current?.second?.let { load(it, group, 1, false) }
            })
            else if (shown.isEmpty()) EmptyBlock(
                if (query.isNotBlank()) "没有匹配的频道" else "暂无频道",
                if (tab == LiveTab.FAVORITES) "点频道卡片上的星标收藏常用频道。"
                else if (tab == LiveTab.RECENT) "播放过的频道会出现在这里。"
                else "换个分组或切换直播源试试。")
            else LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(shown, key = { it.vodId + it.vodName }) { vod ->
                    val owner = when (tab) {
                        LiveTab.ALL -> current?.second
                        LiveTab.FAVORITES -> siteOf(favorites.firstOrNull { it.vodId == vod.vodId }?.sourceId.orEmpty())
                        LiveTab.RECENT -> siteOf(recent.firstOrNull { it.vodId == vod.vodId }?.sourceId.orEmpty())
                    }
                    ChannelCard(vod, owner?.let { library.isFavorite(it.id, vod.vodId) } == true,
                        onPlay = { owner?.let { onPlay(it, vod) } },
                        onToggleFavorite = {
                            owner?.let { site ->
                                if (library.isFavorite(site.id, vod.vodId)) library.removeFavorite(site.id, vod.vodId)
                                else library.addFavorite(LibraryStore.FavoriteEntry(site.id, vod.vodId,
                                    vod.vodName, vod.vodPic, typeName = vod.typeName,
                                    createdAt = System.currentTimeMillis()))
                                favTick++
                            }
                        })
                }
                if (tab == LiveTab.ALL && group != null && page < pageCount) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        OutlinedButton(onClick = {
                            current?.second?.let { load(it, group, page + 1, true) }
                        }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                            Text(if (loading) "加载中…" else "加载更多频道（$page/$pageCount）")
                        }
                    }
                }
            }
        }
    }
    if (adding) AddLiveSourceDialog(onDismiss = { adding = false }, onDone = { adding = false })
}

@Composable
private fun ChannelCard(vod: Vod, favorite: Boolean, onPlay: () -> Unit, onToggleFavorite: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = onPlay, shape = RoundedCornerShape(16.dp),
        color = pageAppearanceColor(true, c.surface), contentColor = c.onSurface,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, c.outlineVariant.copy(alpha = .55f)),
        shadowElevation = 2.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(c.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    Text(vod.vodName.take(1).ifBlank { "视" }, color = c.onPrimaryContainer,
                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.clip(RoundedCornerShape(50)).background(c.error.copy(alpha = .12f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(c.error))
                        Text("LIVE", style = MaterialTheme.typography.labelSmall, color = c.error,
                            fontWeight = FontWeight.Bold)
                    }
                }
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
                    Icon(appGlyph(if (favorite) "favorite-filled" else "favorite"),
                        if (favorite) "取消收藏" else "收藏频道", Modifier.size(20.dp),
                        tint = if (favorite) c.primary else c.onSurfaceVariant)
                }
            }
            Text(vod.vodName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(appGlyph("play-circle"), null, Modifier.size(16.dp), tint = c.primary)
                Text(vod.typeName.ifBlank { "直播频道" }, style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun AddLiveSourceDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("添加直播源") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("填 M3U/TXT 直播地址，或含直播站的接口地址。导入后自动出现在直播源切换条。",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(name, { if (it.length <= 80) name = it }, label = { Text("名称") },
                    placeholder = { Text("例如：我的直播") }, singleLine = true, enabled = !busy)
                OutlinedTextField(url, { url = it }, label = { Text("直播源地址") },
                    placeholder = { Text("https://…/live.m3u") }, singleLine = true, enabled = !busy)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && name.isNotBlank() && url.isNotBlank(), onClick = {
                busy = true; error = ""
                scope.launch {
                    try {
                        AppGraph.content.subscriptions.edit("", name.trim(), url.trim())
                        onDone()
                    } catch (e: Exception) {
                        error = e.message ?: "导入失败，请检查地址"
                    } finally { busy = false }
                }
            }) { Text(if (busy) "导入中…" else "导入") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } })
}
