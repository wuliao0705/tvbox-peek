package dev.yingzhou.app.ui.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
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
import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.appearance.ZoneGlassCard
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
    var confirmDelete by remember { mutableStateOf<NasServer?>(null) }
    val scope = rememberCoroutineScope()

    confirmDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除这个 NAS 服务器？") },
            text = { Text("将移除「${target.name}」及本机存的密码，收藏/历史里的 NAS 歌曲将无法播放。") },
            confirmButton = { TextButton(onClick = {
                repository.nasStore.remove(target.id)
                servers = repository.nasStore.servers()
                confirmDelete = null
                onMessage("已删除 NAS 服务器 ${target.name}")
            }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) {
                Text("取消") } })
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("个人 NAS 曲库", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold)
        Text("直连自己 NAS 上的 Navidrome（OpenSubsonic）或 Emby 音乐库，" +
            "浏览专辑、搜歌并播放。密码只加密存在本机。" +
            "飞牛 fnOS 暂无公开音乐 API，未接入；飞牛上装了 Navidrome/Emby " +
            "的可用下面两种方式连。",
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
            ZoneGlassCard {
                Column(Modifier.padding(YzSpace.page),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(server.name, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(
                        (if (server.kind == NasKind.SUBSONIC)
                            "Navidrome / Subsonic" else "Emby") +
                            " · ${server.baseUrl} · ${server.username}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onOpenNas(server) }) {
                            Text("打开曲库") }
                        OutlinedButton(onClick = {
                            editingId = server.id; kind = server.kind
                            name = server.name; address = server.baseUrl
                            username = server.username; password = ""
                            onMessage("正在编辑 ${server.name}，密码留空表示不改")
                        }) { Text("编辑") }
                        OutlinedButton(onClick = { confirmDelete = server }) {
                            Text("删除") }
                    }
                }
            }
        }
        Text(if (editingId == null) "添加服务器" else "编辑服务器",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            YzChip("Navidrome / Subsonic", selected = kind == NasKind.SUBSONIC,
                onClick = { kind = NasKind.SUBSONIC })
            YzChip("Emby", selected = kind == NasKind.EMBY,
                onClick = { kind = NasKind.EMBY })
        }
        OutlinedTextField(name, { name = it },
            label = { Text("名称（如 家里 NAS）") }, singleLine = true,
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(address, { address = it },
            label = { Text(
                if (kind == NasKind.SUBSONIC)
                    "服务器地址（如 192.168.1.10:4533）"
                else "服务器地址（如 192.168.1.10:8096）") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(username, { username = it },
            label = { Text("账号") }, singleLine = true,
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(password, { password = it },
            label = { Text(if (editingId == null) "密码" else "密码（留空不改）") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val baseUrl = NasRules.normalizeBaseUrl(address)
                if (baseUrl == null) {
                    onMessage("服务器地址不对，填如 192.168.1.10:4533")
                    return@Button
                }
                if (username.isBlank()) {
                    onMessage("请填账号"); return@Button
                }
                val id = editingId ?: "s${System.currentTimeMillis()}"
                val effectivePassword = password.ifBlank {
                    repository.nasStore.password(id) }
                if (effectivePassword.isBlank()) {
                    onMessage("请填密码"); return@Button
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
                        editingId = null; password = ""
                        onMessage("$note，已保存 ${server.name}")
                    }.onFailure { e ->
                        onMessage(e.message ?: "连接失败")
                    }
                    busy = false
                }
            }, enabled = !busy, modifier = Modifier.weight(1f)) {
                Text(if (busy) "连接中…" else "测试并保存")
            }
            if (editingId != null) {
                OutlinedButton(onClick = {
                    editingId = null; name = ""; address = ""
                    username = ""; password = ""
                }) { Text("取消编辑") }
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

    LaunchedEffect(server.id, reload) {
        loading = true; error = ""
        try {
            albums = repository.nasClient.albums(server)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "加载专辑失败" }
        finally { loading = false }
    }

    fun openSongs(title: String, load: suspend () -> List<MusicSong>) {
        loading = true; error = ""
        scope.launch {
            try {
                songs = load(); songsTitle = title
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "加载歌曲失败" }
            finally { loading = false }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth()
            .padding(horizontal = YzSpace.page, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                if (songs != null) { songs = null; songsTitle = "" }
                else onBack()
            }) { Text("返回") }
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
                Button(onClick = {
                    player.playQueue(songs!!, 0); onOpenSong()
                }) { Text("播放全部") }
            }
        }
        Row(Modifier.fillMaxWidth()
            .padding(horizontal = YzSpace.page, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it },
                label = { Text("在 NAS 曲库搜歌") }, singleLine = true,
                modifier = Modifier.weight(1f))
            Button(onClick = {
                if (query.isNotBlank()) openSongs("搜索：$query") {
                    repository.nasClient.search(server, query)
                }
            }, enabled = query.isNotBlank() && !loading) { Text("搜索") }
        }
        if (loading) {
            Text("正在加载…", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp))
        }
        if (error.isNotBlank()) {
            Row(Modifier.fillMaxWidth()
                .padding(horizontal = YzSpace.page, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(error, Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { reload++ }) { Text("重试") }
            }
        }
        val currentSongs = songs
        if (currentSongs != null) {
            if (!loading && currentSongs.isEmpty()) {
                InlineEmptyState("这里没有歌", "换个专辑或换个搜索词试试。",
                    icon = dev.yingzhou.app.ui.appGlyph("music-note"),
                    modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp))
            }
            LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 16.dp)) {
                itemsIndexed(currentSongs, key = { _, s -> s.key }) { index, song ->
                    SongRow(song, repository, player,
                        isCurrent = player.state.value.current?.key == song.key,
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
            LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 16.dp)) {
                items(albums, key = { it.id }) { album ->
                    Row(Modifier.fillMaxWidth().clip(MusicBowSmall)
                        .clickable {
                            openSongs(album.title) {
                                repository.nasClient.albumSongs(server, album.id)
                            }
                        }
                        .heightIn(min = 72.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(56.dp).clip(MusicBowSmall)) {
                            MusicCoverImage(listOf(album.cover), album.title,
                                Modifier.fillMaxSize(), placeholderSize = 24.dp)
                        }
                        Column(Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(album.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium, maxLines = 1,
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
}
