package dev.yingzhou.app.ui.music

import androidx.activity.compose.BackHandler

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.music.MusicPlayer
import dev.yingzhou.app.music.MusicRepository
import dev.yingzhou.app.music.MusicSong
import dev.yingzhou.app.music.NasAlbum
import dev.yingzhou.app.music.NasKind
import dev.yingzhou.app.music.NasRules
import dev.yingzhou.app.music.NasServer
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.appearance.ZoneLoadingRow
import kotlinx.coroutines.launch

// 作者：无聊
// 「我的」页个人 NAS 曲库：添加 Navidrome/OpenSubsonic 或 Emby
// 服务器（地址/账号，密码加密存本机、不回显），点开浏览专辑/歌曲
// 并走现有音乐播放器。飞牛 fnOS 无公开音乐 API，明示不做。

@Composable
fun NasMusicSection(
    repository: MusicRepository,
    onMessage: (String) -> Unit,
    onOpenNas: (NasServer) -> Unit,
) {
    var servers by remember { mutableStateOf(repository.nasStore.servers()) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var kind by remember { mutableStateOf(NasKind.SUBSONIC) }
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // 表单折叠（优化24）：已有服务器时默认收起添加表单，
    // 「我的」页不再被一整套 NAS 输入框占满；无服务器时直接展开。
    var showForm by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<NasServer?>(null) }
    val scope = rememberCoroutineScope()

    confirmDelete?.let { target ->
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "删除这个 NAS 服务器？",
            body = "将移除「${target.name}」及本机存的密码，收藏/历史里的 NAS 歌曲将无法播放。",
            confirmLabel = "删除", destructive = true,
            onConfirm = {
                repository.nasStore.remove(target.id)
                servers = repository.nasStore.servers()
                confirmDelete = null
                onMessage("已删除 NAS 服务器 ${target.name}")
            },
            onDismiss = { confirmDelete = null })
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MusicBlockTitle("个人 NAS 曲库",
            if (servers.isEmpty()) "未添加" else "${servers.size} 台")
        Text("直连自己 NAS 上的 Navidrome（OpenSubsonic）或 Emby 音乐库，" +
            "浏览专辑、搜歌并播放。密码只加密存在本机、不回显。" +
            "飞牛 fnOS 暂无公开音乐 API，未接入；飞牛上装了 " +
            "Navidrome/Emby 的可用下面两种方式连。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (servers.isEmpty()) {
            InlineEmptyState(
                "还没有 NAS 服务器",
                "填下面的地址与账号，测试连通后即可浏览曲库。",
                icon = dev.yingzhou.app.ui.appGlyph("music-note"),
            )
        }
        servers.forEach { server ->
            Column(
                Modifier.fillMaxWidth().musicGlassCard()
                    .clickable(
                        role = androidx.compose.ui.semantics.Role.Button,
                        onClickLabel = "打开${server.name}曲库") {
                        onOpenNas(server) }
                    .padding(horizontal = YzSpace.page, vertical = 13.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(42.dp).clip(MusicBowControl)
                        .background(MaterialTheme.colorScheme.primary
                            .copy(alpha = .10f))
                        .border(1.dp, MaterialTheme.colorScheme.primary
                            .copy(alpha = .40f), MusicBowControl),
                        contentAlignment = Alignment.Center) {
                        SvgIcon("headphones", null, Modifier.size(21.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(server.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(
                            (if (server.kind == NasKind.SUBSONIC)
                                "Navidrome / Subsonic" else "Emby") +
                                " · ${server.baseUrl} · ${server.username}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    SvgIcon("chevron", null, Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    MusicChip("打开曲库", selected = true,
                        onClick = { onOpenNas(server) })
                    MusicChip("编辑",
                        selected = editingId == server.id, onClick = {
                            editingId = server.id; kind = server.kind
                            name = server.name; address = server.baseUrl
                            username = server.username; password = ""
                            showForm = true
                            onMessage("正在编辑 ${server.name}，密码留空表示不改")
                        })
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { confirmDelete = server },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme
                                .error)) {
                        Text("删除")
                    }
                }
            }
        }
        if (servers.isNotEmpty() && editingId == null && !showForm) {
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center) {
                MusicChip("添加服务器", selected = false,
                    onClick = { showForm = true })
            }
        }
        if (servers.isEmpty() || showForm || editingId != null) {
        Column(
            Modifier.fillMaxWidth().musicGlassCard()
                .padding(horizontal = YzSpace.page, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        Text(if (editingId == null) "添加服务器" else "编辑服务器",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MusicChip("Navidrome / Subsonic",
                selected = kind == NasKind.SUBSONIC,
                onClick = { kind = NasKind.SUBSONIC })
            MusicChip("Emby", selected = kind == NasKind.EMBY,
                onClick = { kind = NasKind.EMBY })
        }
        OutlinedTextField(name, { name = it },
            label = { Text("名称（如 家里 NAS）") }, singleLine = true, shape = MusicBowControl,
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(address, { address = it },
            label = { Text(
                if (kind == NasKind.SUBSONIC)
                    "服务器地址（如 192.168.1.10:4533）"
                else "服务器地址（如 192.168.1.10:8096）") },
            singleLine = true, shape = MusicBowControl,
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(username, { username = it },
            label = { Text("账号") }, singleLine = true, shape = MusicBowControl,
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(password, { password = it },
            label = { Text(if (editingId == null) "密码" else "密码（留空不改）") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            shape = MusicBowControl,
            modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.yingzhou.app.ui.YzPrimaryButton(
                if (busy) "连接中…" else "测试并保存", onClick = {
                val baseUrl = NasRules.normalizeBaseUrl(address)
                if (baseUrl == null) {
                    onMessage("服务器地址不对，填如 192.168.1.10:4533")
                    return@YzPrimaryButton
                }
                if (username.isBlank()) {
                    onMessage("请填账号"); return@YzPrimaryButton
                }
                val id = editingId ?: "s${System.currentTimeMillis()}"
                val effectivePassword = password.ifBlank {
                    repository.nasStore.password(id) }
                if (effectivePassword.isBlank()) {
                    onMessage("请填密码"); return@YzPrimaryButton
                }
                val server = NasServer(
                    id = id,
                    name = name.ifBlank { baseUrl },
                    kind = kind, baseUrl = baseUrl,
                    username = username.trim())
                busy = true
                scope.launch {
                    runCatching {
                        repository.nasClient.test(server, effectivePassword)
                    }.onSuccess { note ->
                        repository.nasStore.save(server, effectivePassword)
                        servers = repository.nasStore.servers()
                        editingId = null; password = ""; showForm = false
                        onMessage("$note，已保存 ${server.name}")
                    }.onFailure { e ->
                        onMessage(e.message ?: "连接失败")
                    }
                    busy = false
                }
            }, enabled = !busy, modifier = Modifier.weight(1.4f))
            if (editingId != null || servers.isNotEmpty()) {
                dev.yingzhou.app.ui.YzTonalButton(
                    if (editingId != null) "取消编辑" else "收起",
                    onClick = {
                        editingId = null; name = ""; address = ""
                        username = ""; password = ""; showForm = false
                    }, modifier = Modifier.weight(1f))
            }
        }
        }
        }
    }
}

/** NAS 曲库浏览页：专辑列表 -> 专辑歌曲；顶部搜歌。播放走现有播放器。 */
@Composable
fun NasBrowsePage(
    repository: MusicRepository,
    player: MusicPlayer,
    server: NasServer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenSong: () -> Unit = {},
) {
    var albums by remember(server.id) { mutableStateOf<List<NasAlbum>>(emptyList()) }
    var songs by remember(server.id) { mutableStateOf<List<MusicSong>?>(null) }
    var songsTitle by remember(server.id) { mutableStateOf("") }
    var loading by remember(server.id) { mutableStateOf(true) }
    var error by remember(server.id) { mutableStateOf("") }
    var query by remember(server.id) { mutableStateOf("") }
    var reload by remember(server.id) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    // 22轮33：记住最近一次歌曲加载（专辑/搜索），错误重试重跑它，
    // 不再错重试专辑列表；代际防慢请求覆盖新结果。
    var lastSongLoad by remember(server.id) {
        mutableStateOf<Pair<String, suspend () -> List<MusicSong>>?>(null)
    }
    var errorFromSongs by remember(server.id) { mutableStateOf(false) }
    var songGen by remember(server.id) { mutableIntStateOf(0) }

    LaunchedEffect(server.id, reload) {
        loading = true; error = ""; errorFromSongs = false
        try {
            albums = repository.nasClient.albums(server)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "加载专辑失败" }
        finally { loading = false }
    }

    fun openSongs(title: String, load: suspend () -> List<MusicSong>) {
        lastSongLoad = title to load
        val gen = ++songGen
        loading = true; error = ""; errorFromSongs = false
        scope.launch {
            try {
                val loaded = load()
                if (gen == songGen) { songs = loaded; songsTitle = title }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                if (gen == songGen) {
                    error = e.message ?: "加载歌曲失败"; errorFromSongs = true
                }
            } finally { if (gen == songGen) loading = false }
        }
    }
    // 22轮38：歌曲子页系统返回先回专辑列表，与屏上返回同口径。
    BackHandler(enabled = songs != null) { songs = null; songsTitle = "" }

    val currentKey = rememberMusicCurrentKey(player)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth()
            .padding(start = YzSpace.page - 12.dp, end = YzSpace.page, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.yingzhou.app.ui.YzIconButton("arrow", "返回", onClick = {
                if (songs != null) { songs = null; songsTitle = "" }
                else onBack()
            })
            Column(Modifier.weight(1f)) {
                Text(songsTitle.ifBlank { server.name },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(
                    (if (server.kind == NasKind.SUBSONIC)
                        "Navidrome / Subsonic" else "Emby") +
                        " · ${server.baseUrl}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (songs != null && songs!!.isNotEmpty()) {
                MusicChip("播放全部", selected = true, onClick = {
                    player.playQueue(songs!!, 0); onOpenSong()
                })
            }
        }
        Row(Modifier.fillMaxWidth()
            .padding(horizontal = YzSpace.page, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it },
                placeholder = { Text("在 NAS 曲库搜歌") },
                leadingIcon = {
                    SvgIcon("search", null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                },
                singleLine = true, shape = MusicBowControl,
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (query.isNotBlank() && !loading) {
                        openSongs("搜索：$query") {
                            repository.nasClient.search(server, query)
                        }
                    }
                }),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme
                        .surfaceContainerLow,
                    focusedContainerColor = MaterialTheme.colorScheme
                        .surfaceContainerLow,
                    unfocusedBorderColor = MaterialTheme.colorScheme
                        .outlineVariant.copy(alpha = YzAlpha.hairline),
                    focusedBorderColor = MaterialTheme.colorScheme.primary),
                trailingIcon = if (query.isNotBlank()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            SvgIcon("close", "清空搜索词",
                                Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme
                                    .onSurfaceVariant)
                        }
                    }
                } else null,
                modifier = Modifier.weight(1f))
            MusicChip("搜索", selected = query.isNotBlank(),
                enabled = query.isNotBlank() && !loading, onClick = {
                    openSongs("搜索：$query") {
                        repository.nasClient.search(server, query)
                    }
                })
        }
        if (loading) {
            Box(Modifier.padding(horizontal = YzSpace.page)) {
                ZoneLoadingRow(
                    if (songs != null) "正在加载歌曲…" else "正在加载专辑…")
            }
        }
        if (error.isNotBlank()) {
            MusicNoticeCard(
                text = error, icon = "source", isError = true,
                actionLabel = "重试",
                onAction = {
                    val retryLoad = lastSongLoad
                    if (errorFromSongs && retryLoad != null)
                        openSongs(retryLoad.first, retryLoad.second)
                    else reload++
                },
                modifier = Modifier.padding(
                    horizontal = YzSpace.page, vertical = 8.dp))
        }
        val currentSongs = songs
        if (currentSongs != null) {
            if (!loading && currentSongs.isEmpty()) {
                InlineEmptyState("这里没有歌", "换个专辑或换个搜索词试试。",
                    icon = dev.yingzhou.app.ui.appGlyph("music-note"),
                    actionLabel = if (songsTitle.startsWith("搜索：")) "清空搜索"
                        else "返回专辑",
                    onAction = {
                        if (songsTitle.startsWith("搜索：")) query = ""
                        songs = null; songsTitle = ""
                    },
                    modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp))
            }
            // 优化55：NAS 歌曲与歌单详情同口径，竖屏单列、横屏双列。
            LazyVerticalGrid(
                GridCells.Fixed(musicListColumns(
                    androidx.compose.ui.platform.LocalConfiguration
                        .current.screenWidthDp)),
                Modifier.weight(1f).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 16.dp)) {
                gridItemsIndexed(currentSongs, key = { _, s -> s.key },
                    contentType = { _, _ -> "song" }) { index, song ->
                    SongRow(song, repository, player,
                        isCurrent = currentKey == song.key,
                        onPlay = { player.playQueue(currentSongs, index) },
                        onMessage = onMessage, onOpenDetail = onOpenSong)
                }
            }
        } else {
            if (!loading && error.isBlank() && albums.isEmpty()) {
                InlineEmptyState("曲库里还没有专辑",
                    "先在 Navidrome/Emby 里扫描音乐库，再回来刷新。",
                    icon = dev.yingzhou.app.ui.appGlyph("music-note"),
                    actionLabel = "刷新", onAction = { reload++ },
                    modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp))
            }
            // 专辑双列封面网格（替旧单列行，与歌单页同骨架语言）。
            LazyVerticalGrid(GridCells.Fixed(musicAlbumColumns(
                androidx.compose.ui.platform.LocalConfiguration
                    .current.screenWidthDp)),
                Modifier.weight(1f),
                contentPadding = PaddingValues(
                    start = YzSpace.page, end = YzSpace.page,
                    top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                gridItems(albums, key = { it.id },
                    contentType = { "nas-album" }) { album ->
                    Column(Modifier.clip(MusicBowSmall)
                        .clickable(
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClickLabel = "打开专辑${album.title}") {
                            openSongs(album.title) {
                                repository.nasClient.albumSongs(server, album.id)
                            }
                        },
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(MusicBowSmall)
                            .background(MaterialTheme.colorScheme
                                .surfaceContainerHigh)
                            .musicGradientBorder(MusicBowSmall)) {
                            MusicCoverImage(listOf(album.cover), album.title,
                                Modifier.fillMaxSize(),
                                placeholderSize = 34.dp, targetPx = 384)
                        }
                        Text(album.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(listOf(album.artist,
                            if (album.songCount > 0) "${album.songCount} 首" else "",
                            if (album.year > 0) "${album.year}" else "")
                            .filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
