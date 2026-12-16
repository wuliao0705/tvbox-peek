package dev.yingzhou.app.ui.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.music.MusicPlayer
import dev.yingzhou.app.music.MusicPlaylist
import dev.yingzhou.app.music.MusicRepeatMode
import dev.yingzhou.app.music.MusicRepository
import dev.yingzhou.app.music.MusicSong
import dev.yingzhou.app.music.MusicTopGroup
import dev.yingzhou.app.music.UserPlaylist
import dev.yingzhou.app.ui.LocalBottomBarClearance
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.launch
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.YzChip
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val QUALITIES = listOf("128k", "192k", "320k", "flac", "flac24bit", "hires")

// 作者：无聊
// 音乐专区：独立布局页。发现（榜单+推荐歌单）/ 搜索 / 歌单（收藏+自建+最近）/ 音源。
// 底部迷你播放条 + 全屏播放页（封面、歌词同步、队列、音质、循环模式）。
// 入口在底栏「音乐」，可在外观设置里隐藏/显示（NavTabs HIDEABLE）。

private enum class MusicTab(val label: String) {
    DISCOVER("发现"), SEARCH("搜索"), LIBRARY("歌单"), SOURCES("音源")
}

@Composable
fun MusicZoneScreen(repository: MusicRepository, player: MusicPlayer) {
    var tab by remember { mutableStateOf(MusicTab.DISCOVER) }
    var message by remember { mutableStateOf("") }
    var openSheet by remember { mutableStateOf<MusicPlaylist?>(null) }
    var openUserPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var showFavorites by remember { mutableStateOf(false) }
    var showFullPlayer by remember { mutableStateOf(false) }
    val playerState by player.state.collectAsStateWithLifecycle()
    val clearance = LocalBottomBarClearance.current

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 页头不放与「音源」页签重复的图标钮；页签与全 App 统一文字下划线式。
            dev.yingzhou.app.ui.YzPageHeader(
                "音乐", "洛雪 / MusicFree 音源 · 榜单、歌单、歌词",
                Modifier.statusBarsPadding(),
            )
            dev.yingzhou.app.ui.YzTextTabs(
                MusicTab.entries.map { it.label }, tab.ordinal,
                onSelect = { tab = MusicTab.entries[it] },
            )
            if (message.isNotBlank()) {
                Text(message, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        .clickable { message = "" })
            }
            Box(Modifier.weight(1f)) {
                when {
                    openSheet != null -> SheetDetail(
                        repository, player, openSheet!!,
                        onBack = { openSheet = null },
                        onMessage = { message = it })
                    showFavorites -> SongListPage(
                        title = "我的收藏",
                        songs = repository.library.favorites(),
                        repository = repository, player = player,
                        onBack = { showFavorites = false },
                        onMessage = { message = it })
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
                            onRemove = { song ->
                                repository.library.removeFromPlaylist(current.id, song.key)
                                openUserPlaylist = repository.library.playlists()
                                    .firstOrNull { it.id == current.id }
                                message = "已移出歌单"
                            })
                    }
                    tab == MusicTab.DISCOVER -> DiscoverTab(
                        repository, player,
                        onOpenSheet = { openSheet = it },
                        onMessage = { message = it },
                        onGoSources = { tab = MusicTab.SOURCES })
                    tab == MusicTab.SEARCH -> SearchTab(
                        repository, player, onMessage = { message = it },
                        onGoSources = { tab = MusicTab.SOURCES })
                    tab == MusicTab.LIBRARY -> LibraryTab(
                        repository, player,
                        onOpenFavorites = { showFavorites = true },
                        onOpenPlaylist = { openUserPlaylist = it },
                        onMessage = { message = it })
                    tab == MusicTab.SOURCES -> LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        item { MusicSourceSection(repository) { message = it } }
                        item { QualitySection(repository) { message = it } }
                    }
                }
            }
            if (playerState.current != null) {
                MusicMiniBar(player, onOpen = { showFullPlayer = true },
                    modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(clearance))
        }
    }
    if (showFullPlayer) {
        MusicFullPlayer(repository, player, onClose = { showFullPlayer = false },
            onMessage = { message = it })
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
    onOpenSheet: (MusicPlaylist) -> Unit, onMessage: (String) -> Unit,
    onGoSources: () -> Unit,
) {
    var groups by remember { mutableStateOf<List<MusicTopGroup>>(emptyList()) }
    var sheets by remember { mutableStateOf<List<MusicPlaylist>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        loading = true; error = ""
        val (topGroups, topError) = repository.topLists()
        groups = topGroups
        val (recommend, _) = repository.recommendSheets()
        sheets = recommend
        error = topError
        loading = false
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (loading) item {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("正在加载榜单与推荐歌单…", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!loading && groups.isEmpty() && sheets.isEmpty()) item {
            InlineEmptyState(
                if (error.isBlank()) "还没有音源" else "榜单加载失败",
                error.ifBlank { repository.noSourceHint() },
                icon = dev.yingzhou.app.ui.appGlyph("music-note"),
                actionLabel = "去导入音源", onAction = onGoSources,
            )
            TextButton(onClick = { reload++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
        }
        groups.forEach { group ->
            item(key = "group:${group.title}") {
                Text(group.title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
            }
            item(key = "group-row:${group.title}") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(group.items, key = { it.pluginId + it.id }) { sheet ->
                        PlaylistCard(sheet) { onOpenSheet(sheet) }
                    }
                }
            }
        }
        if (sheets.isNotEmpty()) {
            item(key = "recommend-title") {
                Text("推荐歌单", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
            }
            items(sheets.chunked(3), key = { row -> row.joinToString { it.id } }) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { sheet ->
                        Box(Modifier.weight(1f)) { PlaylistCard(sheet, fill = true) {
                            onOpenSheet(sheet) } }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        item(key = "history") {
            val history = repository.library.history()
            if (history.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("最近播放", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    history.take(10).forEachIndexed { index, song ->
                        SongRow(song, repository, player,
                            isCurrent = player.state.value.current?.key == song.key,
                            onPlay = { player.playQueue(history, index) },
                            onMessage = onMessage)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistCard(sheet: MusicPlaylist, fill: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier.width(118.dp))
        .clickable { onClick() },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center) {
            if (sheet.cover.isNotBlank()) {
                AsyncImage(sheet.cover, sheet.title, Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop)
            } else {
                SvgIcon("music-note", null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(sheet.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        if (sheet.source.isNotBlank()) {
            Text(sheet.source, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun SearchTab(
    repository: MusicRepository, player: MusicPlayer,
    onMessage: (String) -> Unit, onGoSources: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MusicSong>>(emptyList()) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun doSearch(q: String) {
        val text = q.trim(); if (text.isBlank() || searching) return
        searching = true; searched = true
        scope.launch {
            repository.library.recordSearch(text)
            val (songs, errs) = repository.search(text)
            results = songs; errors = errs; searching = false
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(query, { query = it },
            label = { Text("搜歌曲 / 歌手") }, singleLine = true, shape = RoundedCornerShape(12.dp),
            trailingIcon = {
                IconButton(onClick = { doSearch(query) }, enabled = !searching) {
                    SvgIcon("search", "搜索", Modifier.size(22.dp))
                }
            },
            modifier = Modifier.fillMaxWidth())
        val history = repository.library.searchHistory()
        if (history.isNotEmpty() && results.isEmpty() && !searching) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(history, key = { it }) { word ->
                    YzChip(word, selected = false, onClick = { query = word; doSearch(word) })
                }
            }
        }
        if (searching) Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("正在跨音源搜索…", style = MaterialTheme.typography.bodyMedium)
        }
        errors.forEach { error ->
            Text(error, style = MaterialTheme.typography.bodySmall,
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
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(results, key = { _, song -> song.key }) { index, song ->
                SongRow(song, repository, player,
                    isCurrent = player.state.value.current?.key == song.key,
                    onPlay = { player.playQueue(results, index) },
                    onMessage = onMessage)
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
    var playlists by remember { mutableStateOf(repository.library.playlists()) }
    var showCreate by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    val favorites = repository.library.favorites()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth().clickable { onOpenFavorites() }, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SvgIcon("heart", null, Modifier.size(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text("我的收藏", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("${favorites.size} 首", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SvgIcon("chevron", null, Modifier.size(20.dp))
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
        items(playlists, key = { it.id }) { playlist ->
            Card(Modifier.fillMaxWidth().clickable { onOpenPlaylist(playlist) }, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val cover = playlist.songs.firstOrNull()?.cover.orEmpty()
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center) {
                        if (cover.isNotBlank()) AsyncImage(cover, null,
                            Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else SvgIcon("music-note", null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(playlist.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${playlist.songs.size} 首",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = {
                        repository.library.deletePlaylist(playlist.id)
                        playlists = repository.library.playlists()
                        onMessage("歌单已删除")
                    }) { Text("删除") }
                }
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

@Composable
private fun SheetDetail(
    repository: MusicRepository, player: MusicPlayer, sheet: MusicPlaylist,
    onBack: () -> Unit, onMessage: (String) -> Unit,
) {
    var songs by remember(sheet.id) { mutableStateOf<List<MusicSong>>(emptyList()) }
    var loading by remember(sheet.id) { mutableStateOf(true) }
    var error by remember(sheet.id) { mutableStateOf("") }
    LaunchedEffect(sheet.id) {
        loading = true; error = ""
        runCatching { repository.sheetSongs(sheet) }
            .onSuccess { songs = it }
            .onFailure { error = it.message ?: "歌单加载失败" }
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { SvgIcon("arrow", "返回", Modifier.size(22.dp)) }
            Column(Modifier.weight(1f)) {
                Text(sheet.title, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(listOf(sheet.source, sheet.description).filter { it.isNotBlank() }
                    .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (songs.isNotEmpty()) {
                Button(onClick = { player.playQueue(songs, 0) }) { Text("播放全部") }
            }
        }
        if (loading) Row(Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("正在加载歌曲…", style = MaterialTheme.typography.bodyMedium)
        }
        if (error.isNotBlank()) Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)) {
            Text(error, Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium)
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(songs, key = { _, song -> song.key }) { index, song ->
                SongRow(song, repository, player,
                    isCurrent = player.state.value.current?.key == song.key,
                    onPlay = { player.playQueue(songs, index) },
                    onMessage = onMessage)
            }
        }
    }
}

@Composable
private fun SongListPage(
    title: String, songs: List<MusicSong>,
    repository: MusicRepository, player: MusicPlayer,
    onBack: () -> Unit, onMessage: (String) -> Unit,
    onRemove: ((MusicSong) -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { SvgIcon("arrow", "返回", Modifier.size(22.dp)) }
            Text(title, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (songs.isNotEmpty()) {
                Button(onClick = { player.playQueue(songs, 0) }) { Text("播放全部") }
            }
        }
        if (songs.isEmpty()) {
            InlineEmptyState(
                "暂无歌曲", "去榜单或搜索里点一首，这里就会有歌了。",
                icon = dev.yingzhou.app.ui.appGlyph("headphones"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(songs, key = { _, song -> song.key }) { index, song ->
                SongRow(song, repository, player,
                    isCurrent = player.state.value.current?.key == song.key,
                    onPlay = { player.playQueue(songs, index) },
                    onMessage = onMessage,
                    onRemove = onRemove?.let { remove -> { remove(song) } })
            }
        }
    }
}

@Composable
fun SongRow(
    song: MusicSong, repository: MusicRepository, player: MusicPlayer,
    isCurrent: Boolean, onPlay: () -> Unit, onMessage: (String) -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    var favorite by remember(song.key) {
        mutableStateOf(repository.library.isFavorite(song))
    }
    var showMenu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(if (isCurrent) MaterialTheme.colorScheme.surfaceContainerHigh
                    else Color.Transparent)
        .clickable { onPlay() }.padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center) {
            if (song.cover.isNotBlank()) AsyncImage(song.cover, song.title,
                Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else SvgIcon("music-note", null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (isCurrent) {
                Box(Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center) {
                    SvgIcon(if (player.state.value.isPlaying) "pause" else "play",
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
            Text(listOf(song.artist, song.album, song.source)
                .filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (song.durationSec > 0) {
            Text(formatDuration(song.durationSec * 1000L),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = {
            favorite = repository.library.toggleFavorite(song)
            onMessage(if (favorite) "已收藏" else "已取消收藏")
        }) {
            SvgIcon(if (favorite) "heart-filled" else "heart",
                if (favorite) "取消收藏" else "收藏", Modifier.size(22.dp),
                tint = if (favorite) MaterialTheme.colorScheme.primary
                       else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = { showMenu = true }) {
                SvgIcon("more", "更多", Modifier.size(22.dp))
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(text = { Text("立即播放") }, onClick = {
                    showMenu = false; onPlay()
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
                    DropdownMenuItem(text = { Text("先在歌单页新建歌单") },
                        onClick = { showMenu = false })
                }
                if (onRemove != null) {
                    DropdownMenuItem(text = { Text("移出歌单") }, onClick = {
                        showMenu = false; onRemove()
                    })
                }
            }
        }
    }
}

/** 全局迷你播放条：专区内与根页面共用。 */
@Composable
fun MusicMiniBar(player: MusicPlayer, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val state by player.state.collectAsStateWithLifecycle()
    val song = state.current ?: return
    Card(modifier.fillMaxWidth().clickable { onOpen() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)) {
        Column {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center) {
                    val cover = song.cover.ifBlank { state.coverUrl }
                    if (cover.isNotBlank()) AsyncImage(cover, song.title,
                        Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else SvgIcon("headphones", null, Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(state.error.ifBlank { song.artist },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.error.isNotBlank())
                            MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (state.isLoading) CircularProgressIndicator(Modifier.size(24.dp))
                IconButton(onClick = { player.togglePlay() }) {
                    SvgIcon(if (state.isPlaying) "pause" else "play",
                        if (state.isPlaying) "暂停" else "播放", Modifier.size(28.dp))
                }
                IconButton(onClick = { player.next() }) {
                    SvgIcon("next", "下一首", Modifier.size(26.dp))
                }
            }
            if (state.durationMs > 0) {
                LinearProgressIndicator(
                    progress = { (state.positionMs.toFloat() / state.durationMs)
                        .coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicFullPlayer(
    repository: MusicRepository, player: MusicPlayer,
    onClose: () -> Unit, onMessage: (String) -> Unit,
) {
    val state by player.state.collectAsStateWithLifecycle()
    val song = state.current
    var favorite by remember(song?.key) {
        mutableStateOf(song?.let { repository.library.isFavorite(it) } ?: false)
    }
    var showQueue by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onClose) {
        if (song == null) {
            InlineEmptyState(
                "暂无播放", "先在榜单、歌单或搜索里点一首歌。",
                icon = dev.yingzhou.app.ui.appGlyph("headphones"),
                modifier = Modifier.padding(24.dp),
            )
            return@ModalBottomSheet
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)
            .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(220.dp).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center) {
                val cover = song.cover.ifBlank { state.coverUrl }
                if (cover.isNotBlank()) AsyncImage(cover, song.title,
                    Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else SvgIcon("headphones", null, Modifier.size(72.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(song.title, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(listOf(song.artist, song.album, song.source,
                    state.quality).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (state.error.isNotBlank()) {
                Text(state.error, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            // 歌词同步滚动
            if (state.lyricLines.isNotEmpty()) {
                val listState = rememberLazyListState()
                LaunchedEffect(state.lyricIndex) {
                    if (state.lyricIndex >= 0) {
                        listState.animateScrollToItem(
                            (state.lyricIndex - 2).coerceAtLeast(0))
                    }
                }
                LazyColumn(state = listState, modifier = Modifier.height(132.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(state.lyricLines, key = { index, line -> index.toString() + "|" + line.timeMs }) { index, line ->
                        val active = index == state.lyricIndex
                        if (line.text.isBlank()) {
                            SvgIcon("music-note", "间奏", Modifier.size(18.dp)
                                .clickable { player.seekTo(line.timeMs) },
                                tint = if (active) MaterialTheme.colorScheme.primary
                                       else MaterialTheme.colorScheme.onSurfaceVariant)
                        } else Text(line.text,
                            style = if (active) MaterialTheme.typography.bodyLarge
                                    else MaterialTheme.typography.bodyMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable { player.seekTo(line.timeMs) })
                    }
                }
            } else {
                Text(if (state.isLoading) "取链中…" else "暂无歌词",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            var sliderValue by remember(song.key) { mutableFloatStateOf(0f) }
            var scrubbing by remember { mutableStateOf(false) }
            LaunchedEffect(state.positionMs, state.durationMs, scrubbing) {
                if (!scrubbing && state.durationMs > 0) {
                    sliderValue = (state.positionMs.toFloat() / state.durationMs)
                        .coerceIn(0f, 1f)
                }
            }
            Slider(value = sliderValue,
                onValueChange = { scrubbing = true; sliderValue = it },
                onValueChangeFinished = {
                    player.seekTo((sliderValue * state.durationMs).toLong())
                    scrubbing = false
                },
                modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDuration(state.positionMs),
                    style = MaterialTheme.typography.bodySmall)
                Text(formatDuration(state.durationMs),
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = { player.cycleRepeatMode() }) {
                    SvgIcon(when (state.repeatMode) {
                        MusicRepeatMode.SHUFFLE -> "sort"
                        MusicRepeatMode.ONE -> "repeat"
                        MusicRepeatMode.SEQUENCE -> "repeat"
                    }, "循环模式", Modifier.size(24.dp),
                        tint = if (state.repeatMode == MusicRepeatMode.SEQUENCE)
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = { player.previous() }) {
                    SvgIcon("previous", "上一首", Modifier.size(32.dp))
                }
                FilledIconButton(onClick = { player.togglePlay() },
                    modifier = Modifier.size(64.dp), shape = CircleShape) {
                    if (state.isLoading) CircularProgressIndicator(
                        Modifier.size(28.dp), color = MaterialTheme.colorScheme.onPrimary)
                    else SvgIcon(if (state.isPlaying) "pause" else "play",
                        if (state.isPlaying) "暂停" else "播放", Modifier.size(32.dp))
                }
                IconButton(onClick = { player.next() }) {
                    SvgIcon("next", "下一首", Modifier.size(32.dp))
                }
                IconButton(onClick = {
                    favorite = repository.library.toggleFavorite(song)
                    onMessage(if (favorite) "已收藏" else "已取消收藏")
                }) {
                    SvgIcon(if (favorite) "heart-filled" else "heart", "收藏",
                        Modifier.size(24.dp),
                        tint = if (favorite) MaterialTheme.colorScheme.primary
                               else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(when (state.repeatMode) {
                MusicRepeatMode.SEQUENCE -> "顺序播放"
                MusicRepeatMode.SHUFFLE -> "随机播放"
                MusicRepeatMode.ONE -> "单曲循环"
            }, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { showQueue = !showQueue }) {
                Text("播放队列（${state.queue.size}）")
            }
            if (showQueue) {
                LazyColumn(Modifier.height(220.dp)) {
                    itemsIndexed(state.queue, key = { _, s -> s.key }) { index, item ->
                        SongRow(item, repository, player,
                            isCurrent = index == state.index,
                            onPlay = { player.playAt(index) },
                            onMessage = onMessage)
                    }
                }
            }
        }
    }
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
