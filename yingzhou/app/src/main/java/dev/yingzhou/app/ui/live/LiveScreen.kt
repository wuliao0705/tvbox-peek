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
import androidx.compose.foundation.verticalScroll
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

private enum class LiveTab(val label: String) { ALL("频道"), FAVORITES("收藏"), RECENT("最近"), SOURCES("源管理") }

/**
 * 直播专区：独立布局（专区头卡+源切换+分组+频道网格），源管理/EPG节目单/收藏/最近/全源搜索。
 * 播放走快照交接，不切换首页当前源。入口显隐见设置「专区显示」。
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
                .map { Triple(config.label, config.id, it) }
        }
    }
    var sourceId by remember { mutableStateOf<String?>(null) }
    val current = sources.firstOrNull { it.third.id == sourceId } ?: sources.firstOrNull()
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
    var epg by remember { mutableStateOf<dev.yingzhou.app.subscription.EpgGuide?>(null) }
    var programmeOf by remember { mutableStateOf<Vod?>(null) }
    var searchResults by remember { mutableStateOf<List<Vod>?>(null) }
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

    LaunchedEffect(current?.third?.id) {
        val site = current?.third ?: return@LaunchedEffect
        group = null; epg = null; load(site, null, 1, false)
        epg = runCatching { repo.epg(site) }.getOrNull()
    }
    // 全源搜索：查整个播放列表，不只当前分组已加载页。
    LaunchedEffect(query, current?.third?.id, tab) {
        val site = current?.third
        if (tab != LiveTab.ALL || query.isBlank() || site == null) { searchResults = null; return@LaunchedEffect }
        kotlinx.coroutines.delay(250)
        searchResults = runCatching { repo.search(site, query.trim(), 1).list }.getOrNull()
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
    val shown = when (tab) {
        LiveTab.ALL -> searchResults ?: channels.filter { query.isBlank() || it.vodName.contains(query, true) }
        LiveTab.FAVORITES -> favorites.map { Vod(it.vodId, it.vodName, it.vodPic, typeName = it.typeName) }
            .filter { query.isBlank() || it.vodName.contains(query, true) }
        LiveTab.RECENT -> recent.map { Vod(it.vodId, it.vodName, it.vodPic, typeName = it.typeName) }
            .filter { query.isBlank() || it.vodName.contains(query, true) }
        LiveTab.SOURCES -> emptyList()
    }

    Scaffold(containerColor = Color.Transparent, topBar = {
        MediaTopBar("直播专区", onBack, count = if (tab == LiveTab.ALL) channels.size else shown.size) {
            MediaAction(appGlyph("add"), "添加直播源") { adding = true }
            MediaAction(appGlyph("interfaces"), "管理接口", onClick = onManageInterfaces)
            MediaAction(appGlyph("refresh"), "刷新直播源", enabled = current != null && !loading) {
                current?.third?.let { load(it, group, 1, false) }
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
            // 专区头卡：当前源与规模一览
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error))
                        Text("LIVE 直播专区", fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium)
                    }
                    Text("${current?.third?.name.orEmpty()} · ${sources.size} 个源 · " +
                        "${shownGroups.size} 个分组" +
                        if (epg != null) " · 节目单 ${epg!!.channelCount} 频道" else " · 该源未声明节目单",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            // 源切换条
            LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sources, key = { it.third.id }) { (label, _, site) ->
                    val selected = site.id == current?.third?.id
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
                            LiveTab.SOURCES -> item.label
                        }) })
                }
            }
            MediaQuery(query, { query = it }, "搜索频道", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (tab == LiveTab.ALL && shownGroups.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = group == null, onClick = {
                        group = null; current?.third?.let { load(it, null, 1, false) }
                    }, label = { Text("推荐") })
                    shownGroups.forEach { name ->
                        FilterChip(selected = group == name, onClick = {
                            group = name; current?.third?.let { load(it, name, 1, false) }
                        }, label = { Text(name, maxLines = 1) })
                    }
                }
            }
            if (tab == LiveTab.SOURCES) {
                LiveSourceManager(sources, current?.third?.id, repo,
                    onSwitch = { sourceId = it; tab = LiveTab.ALL },
                    onAdd = { adding = true }, onManageInterfaces = onManageInterfaces)
            } else if (loading && channels.isEmpty()) LoadingBlock("正在加载频道…")
            else if (error.isNotBlank() && shown.isEmpty()) ErrorBlock(error, onRetry = {
                current?.third?.let { load(it, group, 1, false) }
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
                        LiveTab.ALL -> current?.third
                        LiveTab.FAVORITES -> siteOf(favorites.firstOrNull { it.vodId == vod.vodId }?.sourceId.orEmpty())
                        LiveTab.RECENT -> siteOf(recent.firstOrNull { it.vodId == vod.vodId }?.sourceId.orEmpty())
                        LiveTab.SOURCES -> current?.third
                    }
                    ChannelCard(vod, owner?.let { library.isFavorite(it.id, vod.vodId) } == true,
                        nowNext = epg?.nowNext(vod.tvgId, vod.vodName, System.currentTimeMillis()),
                        onProgramme = { programmeOf = vod },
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
                            current?.third?.let { load(it, group, page + 1, true) }
                        }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                            Text(if (loading) "加载中…" else "加载更多频道（$page/$pageCount）")
                        }
                    }
                }
            }
        }
    }
    if (adding) AddLiveSourceDialog(onDismiss = { adding = false }, onDone = { adding = false })
    programmeOf?.let { vod ->
        val list = epg?.programmesFor(vod.tvgId, vod.vodName).orEmpty()
        val now = System.currentTimeMillis()
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
        AlertDialog(onDismissRequest = { programmeOf = null },
            title = { Text("${vod.vodName} · 节目单") },
            text = {
                if (list.isEmpty()) Text("该源节目单里没有这个频道（tvg-id/频道名未对齐）。")
                else Column(Modifier.heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.filter { it.stopMillis > now - 3600_000L }.take(30).forEach { item ->
                        val live = now in item.startMillis until item.stopMillis
                        Text("${fmt.format(java.util.Date(item.startMillis))}–" +
                            "${fmt.format(java.util.Date(item.stopMillis))}  ${item.title}" +
                            if (live) "  · 正在播" else "",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (live) FontWeight.Bold else FontWeight.Normal,
                            color = if (live) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { programmeOf = null }) { Text("关闭") } })
    }
}

@Composable
private fun ChannelCard(vod: Vod, favorite: Boolean,
    nowNext: Pair<dev.yingzhou.app.subscription.EpgProgramme?,
        dev.yingzhou.app.subscription.EpgProgramme?>? = null,
    onProgramme: () -> Unit = {}, onPlay: () -> Unit, onToggleFavorite: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = onPlay, shape = RoundedCornerShape(16.dp),
        color = pageAppearanceColor(true, c.surface), contentColor = c.onSurface,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, c.outlineVariant.copy(alpha = .55f)),
        shadowElevation = 2.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(c.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    if (vod.vodPic.isNotBlank()) coil.compose.AsyncImage(vod.vodPic, vod.vodName,
                        Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    else Text(vod.vodName.take(1).ifBlank { "视" }, color = c.onPrimaryContainer,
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
                    color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                IconButton(onClick = onProgramme, modifier = Modifier.size(32.dp)) {
                    Icon(appGlyph("list"), "节目单", Modifier.size(18.dp), tint = c.onSurfaceVariant)
                }
            }
            nowNext?.first?.let { current ->
                val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
                Text("正在播 ${fmt.format(java.util.Date(current.startMillis))} ${current.title}",
                    style = MaterialTheme.typography.bodySmall, color = c.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                nowNext.second?.let { next ->
                    Text("接下来 ${fmt.format(java.util.Date(next.startMillis))} ${next.title}",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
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


@Composable
private fun LiveSourceManager(
    sources: List<Triple<String, String, SubscriptionSite>>,
    currentId: String?,
    repo: LiveSourceRepository,
    onSwitch: (String) -> Unit,
    onAdd: () -> Unit,
    onManageInterfaces: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var testing by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Triple<String, String, SubscriptionSite>?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onAdd) { Text("添加直播源") }
            OutlinedButton(onClick = onManageInterfaces) { Text("接口管理") }
        }
        sources.forEach { entry ->
            val (label, _, site) = entry
            Surface(shape = RoundedCornerShape(16.dp),
                color = pageAppearanceColor(true, MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(0.5.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (label == site.name) site.name else "$label · ${site.name}",
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (site.id == currentId) Text("使用中",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(stats[site.id] ?: "未测试 · 点测速看频道数与节目单",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onSwitch(site.id) },
                            enabled = site.id != currentId) { Text("切换") }
                        OutlinedButton(enabled = testing == null, onClick = {
                            testing = site.id
                            scope.launch {
                                stats = stats + (site.id to try {
                                    val info = repo.stats(site)
                                    "${info.channels} 频道 · ${info.groups} 分组 · " +
                                        if (info.epgUrl.isNotBlank()) "有节目单" else "无节目单声明"
                                } catch (e: Exception) { "加载失败：${e.message ?: "未知错误"}" })
                                testing = null
                            }
                        }) { Text(if (testing == site.id) "测试中…" else "测速") }
                        TextButton(onClick = { deleting = entry },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error)) { Text("删除") }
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
                    scope.launch { runCatching { AppGraph.content.subscriptions.remove(configId) } }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}
