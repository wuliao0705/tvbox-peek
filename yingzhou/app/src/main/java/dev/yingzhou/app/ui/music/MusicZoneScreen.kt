package dev.yingzhou.app.ui.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.music.MusicPlayer
import dev.yingzhou.app.music.MusicPlaylist
import dev.yingzhou.app.music.MusicRecommend
import dev.yingzhou.app.music.MusicRepository
import dev.yingzhou.app.music.MusicSong
import dev.yingzhou.app.music.MusicTopGroup
import dev.yingzhou.app.music.UserPlaylist
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.launch
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.YzChip
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val QUALITIES = listOf("128k", "192k", "320k", "flac", "flac24bit", "hires")

// 作者：无聊
// 音乐专区：像阅读/短剧一样的独立专区界面——有自己的顶栏（返回主界面），
// 进入后不显示主底栏。发现（推荐+榜单+推荐歌单）/ 搜索 / 歌单 / 音源。
// 点歌曲进歌曲详情全屏页（MusicSongDetail.kt：封面大图/歌词页/控制）。
// 只有洛雪取链源时榜单走内置酷我兜底，不再只报错。

private enum class MusicTab(val label: String) {
    DISCOVER("发现"), SEARCH("搜索"), LIBRARY("歌单"), SOURCES("音源")
}

@Composable
fun MusicZoneScreen(
    repository: MusicRepository,
    player: MusicPlayer,
    onExit: () -> Unit = {},
) {
    var tab by remember { mutableStateOf(MusicTab.DISCOVER) }
    var message by remember { mutableStateOf("") }
    var openSheet by remember { mutableStateOf<MusicPlaylist?>(null) }
    var openUserPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var showFavorites by remember { mutableStateOf(false) }
    var showSongDetail by remember { mutableStateOf(false) }
    val playerState by player.state.collectAsStateWithLifecycle()
    val inSubPage = openSheet != null || showFavorites || openUserPlaylist != null
    // 专区内返回：子页 -> 专区首页签 -> 返回主界面（与阅读/短剧同口径）。
    BackHandler(enabled = !showSongDetail) {
        when {
            openSheet != null -> openSheet = null
            showFavorites -> showFavorites = false
            openUserPlaylist != null -> openUserPlaylist = null
            tab != MusicTab.DISCOVER -> tab = MusicTab.DISCOVER
            else -> onExit()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            MusicZoneTopBar(
                onExit = onExit,
                onSearch = {
                    openSheet = null; showFavorites = false
                    openUserPlaylist = null; tab = MusicTab.SEARCH
                },
                onSources = {
                    openSheet = null; showFavorites = false
                    openUserPlaylist = null; tab = MusicTab.SOURCES
                },
            )
            if (!inSubPage) {
                dev.yingzhou.app.ui.YzTextTabs(
                    MusicTab.entries.map { it.label }, tab.ordinal,
                    onSelect = { tab = MusicTab.entries[it] },
                )
            }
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
                        onMessage = { message = it },
                        onOpenSong = { showSongDetail = true })
                    showFavorites -> SongListPage(
                        title = "我的收藏",
                        songs = repository.library.favorites(),
                        repository = repository, player = player,
                        onBack = { showFavorites = false },
                        onMessage = { message = it },
                        onOpenSong = { showSongDetail = true })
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
                    tab == MusicTab.DISCOVER -> DiscoverTab(
                        repository, player,
                        onOpenSheet = { openSheet = it },
                        onMessage = { message = it },
                        onGoSources = { tab = MusicTab.SOURCES },
                        onOpenSong = { showSongDetail = true },
                        onOpenFavorites = { showFavorites = true })
                    tab == MusicTab.SEARCH -> SearchTab(
                        repository, player, onMessage = { message = it },
                        onGoSources = { tab = MusicTab.SOURCES },
                        onOpenSong = { showSongDetail = true })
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
            if (playerState.current != null && !showSongDetail) {
                MusicMiniBar(player, onOpen = { showSongDetail = true },
                    modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.navigationBarsPadding().height(2.dp))
        }
        if (showSongDetail) {
            MusicSongDetailScreen(repository, player,
                onClose = { showSongDetail = false },
                onMessage = { message = it })
        }
    }
}

/** 专区自己的顶栏：返回主界面 + 音乐专区 + 搜索/音源快捷入口。 */
@Composable
private fun MusicZoneTopBar(
    onExit: () -> Unit,
    onSearch: () -> Unit,
    onSources: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding()
            .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onExit) {
            SvgIcon("arrow", "返回主界面", Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text("音乐", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold)
            Text("榜单 · 推荐 · 歌词 · 收藏",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onSearch) {
            SvgIcon("search", "搜索歌曲", Modifier.size(22.dp))
        }
        IconButton(onClick = onSources) {
            SvgIcon("source", "音源管理", Modifier.size(22.dp))
        }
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
    onOpenSong: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
) {
    var groups by remember { mutableStateOf<List<MusicTopGroup>>(emptyList()) }
    var sheets by remember { mutableStateOf<List<MusicPlaylist>>(emptyList()) }
    var chartSongs by remember { mutableStateOf<List<MusicSong>>(emptyList()) }
    var chartTitle by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    val favorites = repository.library.favorites()
    val history = repository.library.history()
    val playlists = repository.library.playlists()
    val localRecommend = remember(favorites, history, playlists) {
        MusicRecommend.merge(favorites, history, playlists.flatMap { it.songs })
    }
    LaunchedEffect(reload) {
        loading = true; note = ""
        val (topGroups, topNote) = repository.topLists()
        groups = topGroups
        note = topNote
        val (recommend, _) = repository.recommendSheets()
        sheets = recommend
        // 本地没数据时用第一张榜的歌做推荐区（内置酷我榜单同样适用），
        // 发现页永远有歌可点，不再是一张报错卡。
        if (localRecommend.isEmpty()) {
            val firstSheet = topGroups.firstOrNull()?.items?.firstOrNull()
            if (firstSheet != null) {
                chartTitle = firstSheet.title
                chartSongs = runCatching { repository.sheetSongs(firstSheet) }
                    .getOrDefault(emptyList()).take(18)
            }
        }
        loading = false
    }
    val recommendSongs = localRecommend.ifEmpty { chartSongs }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(key = "hero") {
            DiscoverHero(
                favorites = favorites, history = history,
                playlistCount = playlists.size,
                onPlay = { songs ->
                    player.playQueue(songs, 0); onOpenSong()
                },
                onGoSources = onGoSources,
                hasSource = repository.enabledPlugins().isNotEmpty(),
            )
        }
        if (note.isNotBlank()) item(key = "note") {
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SvgIcon("music-note", null, Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Text(note, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    if (repository.enabledPlugins().isEmpty()) {
                        TextButton(onClick = onGoSources) { Text("去导入音源") }
                    }
                    TextButton(onClick = { reload++ }) { Text("刷新") }
                }
            }
        }
        if (loading) item(key = "loading") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("正在加载榜单与推荐…", style = MaterialTheme.typography.bodyMedium)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(4) {
                        Box(Modifier.width(118.dp).aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow))
                    }
                }
            }
        }
        if (recommendSongs.isNotEmpty()) {
            item(key = "recommend-title") {
                MusicSectionTitle(
                    "为你推荐",
                    MusicRecommend.subtitle(localRecommend.isNotEmpty(), chartTitle),
                )
            }
            item(key = "recommend-row") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(recommendSongs, key = { _, s -> s.key }) { index, song ->
                        RecommendSongCard(song) {
                            player.playQueue(recommendSongs, index); onOpenSong()
                        }
                    }
                }
            }
        }
        groups.forEach { group ->
            item(key = "group:${group.title}") {
                MusicSectionTitle(group.title, "点开看完整榜单")
            }
            item(key = "group-row:${group.title}") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(group.items, key = { _, s -> s.pluginId + s.id }) { index, sheet ->
                        PlaylistCard(sheet, accent = index) { onOpenSheet(sheet) }
                    }
                }
            }
        }
        if (sheets.isNotEmpty()) {
            item(key = "sheets-title") {
                MusicSectionTitle("推荐歌单", "来自已导入音源")
            }
            items(sheets.chunked(3), key = { row -> row.joinToString { it.id } }) { row ->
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
        if (!loading && groups.isEmpty() && recommendSongs.isEmpty()) item(key = "empty") {
            InlineEmptyState(
                "榜单暂时没拿到",
                "网络恢复后点刷新；也可以先导入音源再搜歌播放。",
                icon = dev.yingzhou.app.ui.appGlyph("music-note"),
                actionLabel = "去导入音源", onAction = onGoSources,
            )
            TextButton(onClick = { reload++ },
                modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
        }
        if (favorites.isNotEmpty()) {
            item(key = "fav-title") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        MusicSectionTitle("我的收藏", "${favorites.size} 首")
                    }
                    TextButton(onClick = onOpenFavorites) { Text("全部") }
                }
            }
            item(key = "fav-list") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    favorites.take(5).forEachIndexed { index, song ->
                        SongRow(song, repository, player,
                            isCurrent = player.state.value.current?.key == song.key,
                            onPlay = { player.playQueue(favorites, index) },
                            onMessage = onMessage, onOpenDetail = onOpenSong)
                    }
                }
            }
        }
        if (history.isNotEmpty()) {
            item(key = "history-title") {
                MusicSectionTitle("最近播放", "接着上次听")
            }
            item(key = "history-list") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    history.take(10).forEachIndexed { index, song ->
                        SongRow(song, repository, player,
                            isCurrent = player.state.value.current?.key == song.key,
                            onPlay = { player.playQueue(history, index) },
                            onMessage = onMessage, onOpenDetail = onOpenSong)
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicSectionTitle(title: String, subtitle: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold)
        if (subtitle.isNotBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 发现页头卡：封面拼贴 + 一键播放收藏/最近；没数据时引导导入/看榜。 */
@Composable
private fun DiscoverHero(
    favorites: List<MusicSong>,
    history: List<MusicSong>,
    playlistCount: Int,
    onPlay: (List<MusicSong>) -> Unit,
    onGoSources: () -> Unit,
    hasSource: Boolean,
) {
    val covers = (favorites + history).map {
            it.cover.ifBlank {
                dev.yingzhou.app.music.MusicCover.fromRaw(it.raw)
            }
        }.filter { it.isNotBlank() }.distinct().take(4)
    val playSongs = favorites.ifEmpty { history }
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.secondaryContainer,
                MaterialTheme.colorScheme.tertiaryContainer,
            )))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("今日听点什么",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(
                    when {
                        favorites.isNotEmpty() ->
                            "收藏 ${favorites.size} 首 · 最近 ${history.size} 首 · 歌单 $playlistCount 个"
                        history.isNotEmpty() ->
                            "最近听了 ${history.size} 首，收藏后推荐更准"
                        hasSource -> "榜单和推荐都在下面，点一首就进歌曲详情"
                        else -> "先看内置榜单，导入音源后即可播放"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.height(2.dp))
                if (playSongs.isNotEmpty()) {
                    Button(onClick = { onPlay(playSongs) }) {
                        SvgIcon("play", null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (favorites.isNotEmpty()) "播放收藏" else "播放最近")
                    }
                } else if (!hasSource) {
                    Button(onClick = onGoSources) { Text("导入音源") }
                }
            }
            if (covers.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    covers.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { cover ->
                                MusicCoverImage(listOf(cover), null,
                                    Modifier.size(52.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                    placeholderSize = 22.dp)
                            }
                        }
                    }
                }
            } else {
                Box(Modifier.size(88.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center) {
                    SvgIcon("headphones", null, Modifier.size(44.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
}

@Composable
private fun RecommendSongCard(song: MusicSong, onClick: () -> Unit) {
    Column(Modifier.width(118.dp).clickable { onClick() },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.tertiaryContainer,
            ))),
            contentAlignment = Alignment.Center) {
            MusicCoverImage(
                listOf(song.cover,
                    dev.yingzhou.app.music.MusicCover.fromRaw(song.raw)),
                song.title, Modifier.fillMaxSize(), placeholderSize = 36.dp)
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)
                .size(30.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center) {
                SvgIcon("play", "播放", Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Text(song.title, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text(song.artist.ifBlank { song.album },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlaylistCard(
    sheet: MusicPlaylist, fill: Boolean = false, accent: Int = 0,
    onClick: () -> Unit,
) {
    val gradient = when (accent % 3) {
        0 -> listOf(MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.secondaryContainer)
        1 -> listOf(MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.tertiaryContainer)
        else -> listOf(MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.primaryContainer)
    }
    Column(Modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier.width(132.dp))
        .clickable { onClick() },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(gradient)),
            contentAlignment = Alignment.Center) {
            if (sheet.cover.isNotBlank()) {
                MusicCoverImage(listOf(sheet.cover), sheet.title,
                    Modifier.fillMaxSize(), placeholderSize = 30.dp)
                Box(Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(
                        Color.Transparent,
                        MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f),
                    ))))
            } else {
                // 内置榜单无封面：榜名大字占位，不再是一块灰。
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(12.dp)) {
                    SvgIcon("music-note", null, Modifier.size(30.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(sheet.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)
                .size(30.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center) {
                SvgIcon("play", "打开${sheet.title}", Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Text(sheet.title, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        val meta = listOf(
            sheet.source,
            if (sheet.songCount > 0) "${sheet.songCount} 首" else "",
        ).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(meta, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SearchTab(
    repository: MusicRepository, player: MusicPlayer,
    onMessage: (String) -> Unit, onGoSources: () -> Unit,
    onOpenSong: () -> Unit = {},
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
                    onMessage = onMessage, onOpenDetail = onOpenSong)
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
                        MusicCoverImage(listOf(cover), null,
                            Modifier.fillMaxSize(), placeholderSize = 24.dp)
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
    onOpenSong: () -> Unit = {},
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
                    onMessage = onMessage, onOpenDetail = onOpenSong)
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
                    onMessage = onMessage, onOpenDetail = onOpenSong,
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
    /** 点歌曲进歌曲详情（队列内点歌不传，只切歌不重复打开）。 */
    onOpenDetail: (() -> Unit)? = null,
) {
    var favorite by remember(song.key) {
        mutableStateOf(repository.library.isFavorite(song))
    }
    var showMenu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(if (isCurrent) MaterialTheme.colorScheme.surfaceContainerHigh
                    else Color.Transparent)
        .clickable { onPlay(); onOpenDetail?.invoke() }
        .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center) {
            MusicCoverImage(
                if (isCurrent) player.state.value.coverCandidates
                    .ifEmpty { listOf(song.cover) }
                else listOf(song.cover,
                    dev.yingzhou.app.music.MusicCover.fromRaw(song.raw)),
                song.title, Modifier.fillMaxSize(), placeholderSize = 24.dp,
                onCandidateFailed = if (isCurrent) player::onCoverFailed
                    else null)
            if (isCurrent) {
                Box(Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center) {
                    SvgIcon(if (player.state.value.wantPlay) "pause" else "play",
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
                if (onOpenDetail != null) {
                    DropdownMenuItem(text = { Text("歌曲详情 / 歌词") }, onClick = {
                        showMenu = false; onPlay(); onOpenDetail()
                    })
                }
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

/** 专区内迷你播放条：点开进歌曲详情，上一首/暂停/下一首齐全。 */
@Composable
fun MusicMiniBar(player: MusicPlayer, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val state by player.state.collectAsStateWithLifecycle()
    val song = state.current ?: return
    Card(modifier.fillMaxWidth().clickable { onOpen() },
        shape = RoundedCornerShape(16.dp),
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
                    MusicCoverImage(
                        state.coverCandidates
                            .ifEmpty { listOf(song.cover, state.coverUrl) },
                        song.title, Modifier.fillMaxSize(),
                        placeholderIcon = "headphones", placeholderSize = 22.dp,
                        onCandidateFailed = player::onCoverFailed)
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
                if (state.isLoading && state.wantPlay) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                }
                IconButton(onClick = { player.previous() }) {
                    SvgIcon("previous", "上一首", Modifier.size(26.dp))
                }
                IconButton(onClick = { player.togglePlay() }) {
                    SvgIcon(if (state.wantPlay) "pause" else "play",
                        if (state.wantPlay) "暂停" else "播放", Modifier.size(28.dp))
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

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
