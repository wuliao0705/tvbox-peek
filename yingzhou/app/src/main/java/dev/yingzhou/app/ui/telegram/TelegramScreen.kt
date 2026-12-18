package dev.yingzhou.app.ui.telegram

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.yingzhou.app.telegram.TgAuthStore
import dev.yingzhou.app.telegram.TgBotPost
import dev.yingzhou.app.telegram.TgBotRepository
import dev.yingzhou.app.telegram.TgInvitePreview
import dev.yingzhou.app.telegram.TgChannel
import dev.yingzhou.app.telegram.TgChannelStore
import dev.yingzhou.app.telegram.TgLink
import dev.yingzhou.app.telegram.TgLinkParser
import dev.yingzhou.app.telegram.TgMediaKind
import dev.yingzhou.app.telegram.TgMessage
import dev.yingzhou.app.telegram.TgPlayback
import dev.yingzhou.app.telegram.TgRepository
import dev.yingzhou.app.ui.EmptyBlock
import dev.yingzhou.app.ui.ErrorBlock
import dev.yingzhou.app.ui.LoadingBlock
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.ui.medialist.MediaAction
import dev.yingzhou.app.ui.medialist.MediaQuery
import dev.yingzhou.app.ui.medialist.MediaTopBar
import kotlinx.coroutines.launch

private enum class TgFilter(val label: String) { VIDEO("只看视频"), ALL("全部消息") }

/**
 * Telegram 频道区块：一期公开频道免登录。
 * 粘贴 t.me 链接/用户名添加频道（收藏持久化）→ 频道内视频网格（分页/搜索/过滤）→
 * 点开复用现有播放器（直链失效自动重取）。私有频道给授权入口设计（二期 MTProto）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelegramScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { TgChannelStore(context) }
    val repo = remember { TgRepository() }
    var channels by remember { mutableStateOf(store.list()) }
    var current by remember { mutableStateOf<TgChannel?>(null) }
    var adding by remember { mutableStateOf(false) }
    var showAuth by remember { mutableStateOf(false) }
    var inviteSeed by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    val channel = current
    if (channel == null) {
        Scaffold(containerColor = Color.Transparent, topBar = {
            MediaTopBar("TG 频道", onBack, count = channels.size) {
                MediaAction(appGlyph("lock"), "私有频道授权") { showAuth = true }
                MediaAction(appGlyph("add"), "添加频道") { adding = true }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Text("公开频道免登录：粘贴 t.me/频道名 直接刷视频。私有频道免申请 api_id：邀请链接预览或自备机器人转发，点右上角锁。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                if (channels.isEmpty()) {
                    // 按钮收进空态内部：旧写法 EmptyBlock 占满屏把按钮挤到屏外。
                    EmptyBlock(
                        "还没有 TG 频道", "粘贴频道链接添加，例如 t.me/telegram，公开频道免登录直接看。",
                        modifier = Modifier.weight(1f),
                        actionLabel = "添加频道", onAction = { adding = true },
                    )
                } else LazyColumn(Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(channels, key = { it.username }) { item ->
                        ChannelRow(item,
                            onOpen = { current = item },
                            onRemove = { store.remove(item.username); channels = store.list() })
                    }
                }
            }
        }
    } else {
        TgChannelDetail(channel, repo,
            onBack = { current = null },
            onChannelUpdated = { updated ->
                store.upsert(updated.copy(addedAt = channel.addedAt))
                channels = store.list(); current = updated.copy(addedAt = channel.addedAt)
            },
            onNotice = { notice = it })
    }

    if (adding) AddChannelDialog(
        onDismiss = { adding = false },
        onAdd = { link ->
            adding = false
            when (link) {
                is TgLink.Channel -> scope.launch {
                    runCatching { repo.page(link.username) }
                        .onSuccess { page ->
                            val resolved = page.channel ?: TgChannel(link.username)
                            store.upsert(resolved); channels = store.list()
                            notice = ""; current = resolved
                        }
                        .onFailure { notice = tgErrorText(it, "添加失败") }
                }
                is TgLink.Post -> scope.launch {
                    runCatching { repo.page(link.username) }
                        .onSuccess { page ->
                            val resolved = page.channel ?: TgChannel(link.username)
                            store.upsert(resolved); channels = store.list()
                            notice = ""; current = resolved
                        }
                        .onFailure { notice = tgErrorText(it, "添加失败") }
                }
                is TgLink.Invite -> { inviteSeed = link.raw; showAuth = true }
                is TgLink.PrivatePost -> notice =
                    "这是私有频道消息链接（t.me/c/${link.chatId}/${link.postId}），网页读不了正文；" +
                    "点右上角锁用机器人转发新帖，或在 Telegram 里打开原消息。"
                is TgLink.Invalid -> notice = link.reason
            }
        })
    if (showAuth) TgAuthDialog(inviteSeed, onDismiss = { showAuth = false; inviteSeed = "" },
        onNotice = { notice = it })
}

@Composable
private fun ChannelRow(channel: TgChannel, onOpen: () -> Unit, onRemove: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = onOpen, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.small),
        color = pageAppearanceColor(true, c.surfaceContainerLow), contentColor = c.onSurface) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(channel, 44.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(channel.displayTitle, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("@${channel.username}" +
                    if (channel.subscribers.isNotBlank()) " · ${channel.subscribers} 订阅" else "",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (channel.description.isNotBlank()) Text(channel.description,
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                Icon(appGlyph("delete"), "移除频道", Modifier.size(20.dp), tint = c.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Avatar(channel: TgChannel, size: androidx.compose.ui.unit.Dp) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    Box(Modifier.size(size).clip(CircleShape).background(c.primaryContainer),
        contentAlignment = Alignment.Center) {
        Text(channel.displayTitle.removePrefix("@").take(1).ifBlank { "T" },
            color = c.onPrimaryContainer, fontWeight = FontWeight.Bold)
        if (channel.avatar.isNotBlank()) AsyncImage(
            model = remember(context, channel.avatar) {
                ImageRequest.Builder(context).data(channel.avatar).crossfade(true).build() },
            contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TgChannelDetail(
    channel: TgChannel,
    repo: TgRepository,
    onBack: () -> Unit,
    onChannelUpdated: (TgChannel) -> Unit,
    onNotice: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var messages by remember(channel.username) { mutableStateOf<List<TgMessage>>(emptyList()) }
    var cursor by remember(channel.username) { mutableStateOf<Long?>(null) }
    var filter by remember(channel.username) { mutableStateOf(TgFilter.VIDEO) }
    var query by remember(channel.username) { mutableStateOf("") }
    var loading by remember(channel.username) { mutableStateOf(false) }
    var error by remember(channel.username) { mutableStateOf("") }
    var playingId by remember { mutableStateOf<Long?>(null) }

    fun load(before: Long?, append: Boolean, search: String = "") {
        scope.launch {
            loading = true; if (!append) error = ""
            runCatching { repo.page(channel.username, before, search) }
                .onSuccess { page ->
                    page.channel?.let { fresh ->
                        if (fresh.title != channel.title || fresh.avatar != channel.avatar ||
                            fresh.subscribers != channel.subscribers) onChannelUpdated(fresh)
                    }
                    messages = if (append) (messages + page.messages)
                        .distinctBy { it.postId }.sortedByDescending { it.postId }
                    else page.messages
                    // 图文频道没有视频时别停在空网格：自动切到全部消息。
                    if (!append && filter == TgFilter.VIDEO && messages.isNotEmpty() &&
                        messages.none { it.kind == TgMediaKind.VIDEO ||
                            it.kind == TgMediaKind.ROUND_VIDEO }) filter = TgFilter.ALL
                    cursor = page.beforeCursor
                }
                .onFailure {
                    error = tgErrorText(it, "加载失败")
                    if (!append) messages = emptyList()
                }
            loading = false
        }
    }
    LaunchedEffect(channel.username) { load(null, false) }

    val shown = messages.filter { msg ->
        (when (filter) {
            TgFilter.VIDEO -> msg.kind == TgMediaKind.VIDEO || msg.kind == TgMediaKind.ROUND_VIDEO
            // 全部消息含图文/文字，获取到什么展示什么，不藏内容。
            TgFilter.ALL -> true
        }) &&
            (query.isBlank() || msg.text.contains(query, true) || msg.title.contains(query, true))
    }
    val playable = shown.filter { it.playable }

    Scaffold(containerColor = Color.Transparent, topBar = {
        MediaTopBar(channel.displayTitle, onBack, count = shown.size) {
            MediaAction(appGlyph("refresh"), "刷新", enabled = !loading) { load(null, false) }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Avatar(channel, 40.dp)
                Column(Modifier.weight(1f)) {
                    Text("@${channel.username}" +
                        if (channel.subscribers.isNotBlank()) " · ${channel.subscribers} 订阅" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    if (channel.description.isNotBlank()) Text(channel.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TgFilter.entries.forEach { item ->
                    dev.yingzhou.app.ui.YzChip(item.label, selected = filter == item,
                        onClick = { filter = item })
                }
                if (query.isNotBlank()) dev.yingzhou.app.ui.YzChip("服务端搜索", selected = true,
                    onClick = { load(null, false, query) })
            }
            MediaQuery(query, { query = it }, "搜索本频道消息",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                onSubmit = { load(null, false, query) })
            if (error.isNotBlank() && shown.isNotEmpty()) Surface(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = { load(cursor, cursor != null && messages.isNotEmpty()) },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
                }
            }
            when {
                loading && messages.isEmpty() -> LoadingBlock("正在读取频道…")
                error.isNotBlank() && shown.isEmpty() ->
                    ErrorBlock(error, onRetry = { load(null, false) })
                shown.isEmpty() -> EmptyBlock(
                    if (query.isNotBlank()) "没有匹配的消息"
                    else if (messages.isEmpty()) "频道暂无消息"
                    else "这一页没有视频",
                    if (filter == TgFilter.VIDEO) "切到「全部消息」，或点下方加载更早消息。"
                    else "点下方加载更早消息，或刷新频道。")
                else -> LazyVerticalGrid(GridCells.Adaptive(160.dp), Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shown, key = { it.postId }) { msg ->
                        MessageCard(msg, playing = playingId == msg.postId, onClick = {
                            if (!msg.playable) { onNotice("这条是${msg.kind.label}，暂不支持在映舟打开"); return@MessageCard }
                            val idx = playable.indexOfFirst { it.postId == msg.postId }
                            if (idx < 0) return@MessageCard
                            playingId = msg.postId
                            scope.launch {
                                runCatching { TgPlayback.play(context, channel, playable, idx) }
                                    .onFailure { onNotice(tgErrorText(it, "播放失败")) }
                                playingId = null
                            }
                        })
                    }
                    if (cursor != null) item(span = { GridItemSpan(maxLineSpan) }) {
                        OutlinedButton(onClick = { load(cursor, true) }, enabled = !loading,
                            modifier = Modifier.fillMaxWidth()) {
                            Text(if (loading) "加载中…" else "加载更早消息")
                        }
                    }
                }
            }
            if (shown.isEmpty() && cursor != null && !loading) {
                OutlinedButton(onClick = { load(cursor, true) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Text("加载更早消息")
                }
            }
        }
    }
}

@Composable
private fun MessageCard(msg: TgMessage, playing: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    Surface(onClick = onClick, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.small),
        color = pageAppearanceColor(true, c.surfaceContainerLow), contentColor = c.onSurface) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).background(c.surfaceVariant),
                contentAlignment = Alignment.Center) {
                Icon(appGlyph(when (msg.kind) {
                    TgMediaKind.PHOTO -> "image"; TgMediaKind.AUDIO, TgMediaKind.VOICE -> "headphones"
                    TgMediaKind.DOCUMENT -> "list"; else -> "film"
                }), null, Modifier.size(32.dp), tint = c.onSurfaceVariant)
                if (msg.thumb.isNotBlank()) AsyncImage(
                    model = remember(context, msg.thumb) {
                        ImageRequest.Builder(context).data(msg.thumb).crossfade(true).build() },
                    contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize())
                if (msg.playable) Box(Modifier.size(44.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = .45f)), contentAlignment = Alignment.Center) {
                    if (playing) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White)
                    else Icon(appGlyph("play"), "播放", Modifier.size(22.dp), tint = Color.White)
                }
                Row(Modifier.align(Alignment.BottomStart).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (msg.duration.isNotBlank()) Badge(msg.duration)
                    if (msg.mediaCount > 1) Badge("${msg.mediaCount} 个媒体")
                    if (!msg.playable) Badge(msg.kind.label)
                }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(msg.title, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOf(msg.dateIso.take(10), msg.views.takeIf { it.isNotBlank() }?.let { "$it 次观看" })
                    .filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
                    color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = Color.White,
        modifier = Modifier.background(Color.Black.copy(alpha = dev.yingzhou.app.ui.YzAlpha.scrim), RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs))
            .padding(horizontal = 6.dp, vertical = 2.dp), maxLines = 1)
}

@Composable
private fun AddChannelDialog(onDismiss: () -> Unit, onAdd: (TgLink) -> Unit) {
    var input by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    AlertDialog(onDismissRequest = onDismiss, title = { Text("添加 TG 频道") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("粘贴公开频道链接或用户名，免登录直接看视频。单条消息链接也能添加其频道。",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(input, { input = it }, label = { Text("频道链接 / @用户名") },
                    placeholder = { Text("t.me/telegram") }, singleLine = false,
                    modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { clipboard.getText()?.text?.let { input = it } }) {
                    Text("粘贴剪贴板")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = input.isNotBlank(),
                onClick = { onAdd(TgLinkParser.parse(input)) }) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

/**
 * 私有频道免 api_id 入口（api_id 申请不好过，不再只甩申请表单）：
 * ① 邀请链接预览：免登录读频道名/简介/成员数，跳 Telegram 打开；
 * ② 自备机器人转发：BotFather 建机器人（免 api_id）加为频道管理员，
 *    拉 channel_post 新帖在映舟里播（20MB 内）；
 * ③ api_id/api_hash 账号授权只作可选兜底，折叠在最后。
 */
@Composable
private fun TgAuthDialog(inviteSeed: String, onDismiss: () -> Unit, onNotice: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { TgAuthStore(context) }
    val repo = remember { TgRepository() }
    val botRepo = remember { TgBotRepository() }
    var invite by remember(inviteSeed) { mutableStateOf(inviteSeed) }
    var preview by remember { mutableStateOf<TgInvitePreview?>(null) }
    var botToken by remember { mutableStateOf("") }
    var botSaved by remember { mutableStateOf(store.hasBotToken()) }
    var posts by remember { mutableStateOf<List<TgBotPost>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var showApi by remember { mutableStateOf(false) }
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(store.isConfigured()) }

    fun openExternal(url: String) {
        runCatching {
            context.startActivity(android.content.Intent(
                android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }.onFailure { message = "没找到能打开链接的应用，请装 Telegram 后重试" }
    }

    AlertDialog(onDismissRequest = onDismiss, title = { Text("私有频道（免申请）") },
        text = {
            Column(Modifier.heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("公开频道免登录已可用。私有频道不用申请 api_id，下面两条路任选：",
                    style = MaterialTheme.typography.bodySmall)

                Text("① 邀请链接预览", fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleSmall)
                Text("粘贴 t.me/+xxxx，免登录看频道名/简介/成员数，再跳 Telegram 加入观看。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(invite, { invite = it },
                    label = { Text("私有频道邀请链接") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = invite.isNotBlank() && !busy, onClick = {
                        busy = true; message = ""
                        scope.launch {
                            runCatching { repo.invitePreview(invite.trim()) }
                                .onSuccess { preview = it }
                                .onFailure { message = tgErrorText(it, "预览失败") }
                            busy = false
                        }
                    }) { Text("解析预览") }
                    OutlinedButton(enabled = invite.isNotBlank(),
                        onClick = { openExternal(invite.trim()) }) { Text("在 Telegram 打开") }
                }
                preview?.let { pv ->
                    Text(pv.title.ifBlank { "私有频道" } +
                        if (pv.members.isNotBlank()) " · ${pv.members} 成员/订阅" else "",
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium)
                    if (pv.description.isNotBlank()) Text(pv.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Spacer(Modifier.height(2.dp))
                Text("② 自备机器人转发（推荐）", fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleSmall)
                Text("在 Telegram 找 @BotFather 发 /newbot 建机器人（免 api_id）→ " +
                    "把机器人加为私有频道管理员 → 把 token 填这里。之后频道新帖能在映舟里刷和播" +
                    "（历史帖 Bot API 拿不到，20MB 以上媒体跳 Telegram 看）。token 加密存本机、不回显。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (botSaved) "状态：机器人 token 已保存" else "状态：未保存机器人",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(botToken, { botToken = it.trim() },
                    label = { Text("机器人 token") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = botToken.isNotBlank() && !busy, onClick = {
                        busy = true; message = ""
                        scope.launch {
                            runCatching {
                                val name = botRepo.verify(botToken)
                                store.put(mapOf("bot_token" to botToken)); name
                            }.onSuccess {
                                botSaved = true; botToken = ""
                                message = "机器人 @$it 已保存，把它加为频道管理员后点拉取新帖"
                            }.onFailure { message = tgErrorText(it, "机器人校验失败") }
                            busy = false
                        }
                    }) { Text("保存并校验") }
                    Button(enabled = botSaved && !busy, onClick = {
                        busy = true; message = ""
                        scope.launch {
                            runCatching { botRepo.channelPosts(store.secret("bot_token")) }
                                .onSuccess { (list, _) ->
                                    posts = list
                                    message = if (list.isEmpty())
                                        "还没收到新帖：确认机器人已是频道管理员，等频道发新帖后再拉"
                                    else "收到 ${list.size} 条频道新帖，点可播的直接播放"
                                }
                                .onFailure { message = tgErrorText(it, "拉取新帖失败") }
                            busy = false
                        }
                    }) { Text(if (busy) "处理中…" else "拉取频道新帖") }
                }
                posts.forEach { post ->
                    Surface(onClick = {
                        if (post.playable) scope.launch {
                            runCatching { TgPlayback.playDirect(context, post) }
                                .onFailure { onNotice(tgErrorText(it, "播放失败")) }
                        } else message = when {
                            post.overBotLimit -> "这条超过 Bot API 20MB 上限，请在 Telegram 里看"
                            else -> "这条是${post.kind.label}，暂不支持在映舟打开"
                        }
                    }, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.small),
                        color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(post.title, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${post.chatTitle} · ${post.kind.label}" +
                                if (post.overBotLimit) " · 超 20MB" else if (post.playable) " · 可播放" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (botSaved) TextButton(onClick = {
                    store.put(mapOf("bot_token" to "")); botSaved = false; posts = emptyList()
                    message = "已清除机器人 token"
                }) { Text("清除机器人 token") }

                Spacer(Modifier.height(2.dp))
                TextButton(onClick = { showApi = !showApi }) {
                    Text(if (showApi) "③ api_id 账号授权（可选兜底）▲"
                        else "③ api_id 账号授权（可选兜底）▼")
                }
                if (showApi) {
                    Text("已有 my.telegram.org 的 api_id/api_hash 才填这里，加密存本机、不回显；" +
                        "没有就用上面两条路，不用申请。映舟不收集手机号、密码和验证码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (configured) "状态：已保存授权凭据（不回显）" else "状态：未保存",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(apiId, { apiId = it.filter { ch -> ch.isDigit() } },
                        label = { Text("api_id") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(apiHash, { apiHash = it.trim() },
                        label = { Text("api_hash") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = apiId.isNotBlank() && apiHash.length >= 16,
                            onClick = {
                                runCatching { store.put(mapOf("api_id" to apiId, "api_hash" to apiHash)) }
                                    .onSuccess {
                                        configured = true; apiId = ""; apiHash = ""
                                        message = "已加密保存（可选兜底）"
                                    }
                                    .onFailure { message = it.message ?: "保存失败" }
                            }) { Text("加密保存") }
                        if (configured) TextButton(onClick = {
                            store.put(mapOf("api_id" to "", "api_hash" to ""))
                            configured = false; message = "已清除授权凭据"
                        }) { Text("清除凭据") }
                    }
                }
                if (message.isNotBlank()) Text(message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

/** 错误文案带诊断详情（如需开代理），不只给一句失败。 */
private fun tgErrorText(e: Throwable, fallback: String): String {
    val msg = e.message?.takeIf { it.isNotBlank() } ?: fallback
    val detail = (e as? dev.yingzhou.app.data.YingzhouException)?.detail.orEmpty()
    return if (detail.isBlank()) msg else "$msg\n$detail"
}
