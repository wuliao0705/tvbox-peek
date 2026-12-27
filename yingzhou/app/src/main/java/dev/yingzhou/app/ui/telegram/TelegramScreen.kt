package dev.yingzhou.app.ui.telegram

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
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
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzGhostButton
import dev.yingzhou.app.ui.YzGlassCard
import dev.yingzhou.app.ui.YzHairline
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.YzIndexBadge
import dev.yingzhou.app.ui.YzPrimaryButton
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzTonalButton
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.yzQuietBrush
import dev.yingzhou.app.ui.yzSelectedBrush
import dev.yingzhou.app.ui.yzLiquidGlassBackdrop
import dev.yingzhou.app.ui.yzSelectedEdgeBrush
import dev.yingzhou.app.ui.yzSheenBrush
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
    // 22轮32：添加频道提交后忙碌可见且防重复提交（旧版弹窗一关
    // 就无反馈，可连点重复添加同一频道）。
    var addingBusy by remember { mutableStateOf("") }

    val channel = current
    // 详情页系统返回先回频道列表，不直接退出 TG 区块（顶栏返回同口径）。
    BackHandler(enabled = channel != null) { current = null }
    if (channel == null) {
        Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
            MediaTopBar("TG 频道", onBack, count = channels.size) {
                // 删冗余入口：私有频道授权收进下方说明条，顶栏只留添加。
                MediaAction(appGlyph("add"), "添加频道",
                    enabled = addingBusy.isBlank()) { adding = true }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)
                .yzLiquidGlassBackdrop(MaterialTheme.colorScheme)) {
                // 说明条（大升级骨架）：一行说明+私有授权直达，不再整卡占首屏；
                // 频道多时下方本地搜索真过滤（不发请求）。
                Row(Modifier.fillMaxWidth()
                    .padding(horizontal = YzSpace.page, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("公开频道免登录，粘贴 t.me/频道名 直接刷视频",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f), maxLines = 2)
                    YzTonalButton("私有频道", onClick = { showAuth = true },
                        icon = "lock")
                }
                var channelQuery by androidx.compose.runtime.saveable.rememberSaveable {
                    mutableStateOf("") }
                if (channels.size > 4) MediaQuery(channelQuery,
                    { channelQuery = it.take(60) }, "搜索已添加频道",
                    Modifier.padding(horizontal = YzSpace.page, vertical = 4.dp))
                val shownChannels = filterTgChannels(channels, channelQuery,
                    { it.displayTitle }, { it.username })
                if (notice.isNotBlank()) {
                    val colors = MaterialTheme.colorScheme
                    Row(Modifier.fillMaxWidth()
                        .padding(horizontal = YzSpace.page, vertical = 4.dp)
                        .clip(YzShape.prowControl)
                        .background(Brush.linearGradient(listOf(
                            colors.errorContainer.copy(alpha = .85f),
                            colors.errorContainer.copy(alpha = .55f))))
                        .border(1.dp, colors.error.copy(alpha = .35f), YzShape.prowControl)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(appGlyph("alert"), null, Modifier.size(17.dp),
                            tint = colors.error)
                        Text(notice, color = colors.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f))
                    }
                }
                if (addingBusy.isNotBlank()) {
                    Row(Modifier.fillMaxWidth()
                        .padding(horizontal = YzSpace.page, vertical = 4.dp)
                        .clip(YzShape.prowControl)
                        .background(MaterialTheme.colorScheme.primaryContainer
                            .copy(alpha = .55f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("正在添加 @$addingBusy…",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f))
                    }
                }
                if (channels.isEmpty()) {
                    // 按钮收进空态内部：旧写法 EmptyBlock 占满屏把按钮挤到屏外。
                    EmptyBlock(
                        "还没有 TG 频道", "粘贴频道链接添加，例如 t.me/telegram，公开频道免登录直接看。",
                        modifier = Modifier.weight(1f),
                        actionLabel = "添加频道",
                        onAction = { if (addingBusy.isBlank()) adding = true },
                    )
                } else if (shownChannels.isEmpty()) {
                    EmptyBlock("没有匹配的频道", "换个关键词，或清空搜索看全部频道。",
                        modifier = Modifier.weight(1f),
                        actionLabel = "清空搜索", onAction = { channelQuery = "" })
                } else LazyVerticalGrid(GridCells.Fixed(2),
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = YzSpace.page, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(YzSpace.cardGap),
                    verticalArrangement = Arrangement.spacedBy(YzSpace.cardGap)) {
                    items(shownChannels, key = { it.username }) { item ->
                        ChannelTile(item,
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
            val username = when (link) {
                is TgLink.Channel -> link.username
                is TgLink.Post -> link.username
                else -> ""
            }
            when {
                username.isNotBlank() -> {
                    if (addingBusy.isBlank()) {
                        addingBusy = username
                        notice = ""
                        scope.launch {
                            try {
                                val page = repo.page(username)
                                val resolved = page.channel ?: TgChannel(username)
                                store.upsert(resolved); channels = store.list()
                                notice = ""; current = resolved
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                notice = tgErrorText(e, "添加失败")
                            } finally {
                                if (addingBusy == username) addingBusy = ""
                            }
                        }
                    } else {
                        notice = "正在添加 @$addingBusy，等它完成再添加下一个。"
                    }
                }
                link is TgLink.Invite -> { inviteSeed = link.raw; showAuth = true }
                link is TgLink.PrivatePost -> notice =
                    "这是私有频道消息链接（t.me/c/${link.chatId}/${link.postId}），网页读不了正文；" +
                    "点右上角锁用机器人转发新帖，或在 Telegram 里打开原消息。"
                link is TgLink.Invalid -> notice = link.reason
                else -> Unit
            }
        })
    if (showAuth) TgAuthDialog(inviteSeed, onDismiss = { showAuth = false; inviteSeed = "" },
        onNotice = { notice = it })
}

@Composable
private fun ChannelTile(channel: TgChannel, onOpen: () -> Unit, onRemove: () -> Unit) {
    val c = MaterialTheme.colorScheme
    // 频道墙瓷砖（大升级骨架）：头像置顶+标题+订阅数双列墙，移除收右上角小座。
    Box {
        YzGlassCard(Modifier.fillMaxWidth(), onClick = onOpen, contentPadding = 14.dp) {
            Column(Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Avatar(channel, 52.dp)
                Text(channel.displayTitle, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.heightIn(min = 48.dp))
                Text("@" + channel.username +
                    if (channel.subscribers.isNotBlank()) " · ${channel.subscribers} 订阅" else "",
                    style = MaterialTheme.typography.bodySmall, color = c.primary,
                    fontWeight = FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (channel.description.isNotBlank()) Text(channel.description,
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        YzIconButton("delete", "移除频道", onRemove,
            Modifier.align(Alignment.TopEnd).padding(4.dp))
    }
}

@Composable
private fun Avatar(channel: TgChannel, size: androidx.compose.ui.unit.Dp) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    Box(Modifier.size(size)
        .shadow(YzElevation.card, YzShape.prowControl, clip = false,
            ambientColor = c.primary.copy(alpha = .22f),
            spotColor = c.primary.copy(alpha = .16f))
        .clip(YzShape.prowControl)
        .background(Brush.linearGradient(listOf(
            c.primaryContainer.copy(alpha = .95f),
            c.primaryContainer.copy(alpha = .55f))))
        .border(1.dp, yzSelectedEdgeBrush(c.primary), YzShape.prowControl),
        contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().background(yzSheenBrush(LocalThemeDark.current)))
        Text(channel.displayTitle.removePrefix("@").take(1).ifBlank { "T" },
            color = c.onPrimaryContainer, fontWeight = FontWeight.ExtraBold,
            style = MaterialTheme.typography.titleMedium)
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

    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
        MediaTopBar(channel.displayTitle, onBack, count = shown.size) {
            MediaAction(appGlyph("refresh"), "刷新", enabled = !loading) { load(null, false) }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)
                .yzLiquidGlassBackdrop(MaterialTheme.colorScheme)) {
            YzGlassCard(Modifier.fillMaxWidth()
                .padding(horizontal = YzSpace.page, vertical = 6.dp),
                contentPadding = 12.dp) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(channel, 46.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("@${channel.username}" +
                            if (channel.subscribers.isNotBlank()) " · ${channel.subscribers} 订阅" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (channel.description.isNotBlank()) Text(channel.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    YzWakeMark(height = 30.dp)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
                TgFilter.entries.forEach { item ->
                    dev.yingzhou.app.ui.YzChip(item.label, selected = filter == item,
                        onClick = { filter = item })
                }
                if (query.isNotBlank()) dev.yingzhou.app.ui.YzChip("服务端搜索", selected = true,
                    onClick = { load(null, false, query) })
            }
            MediaQuery(query, { query = it }, "搜索本频道消息",
                Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp),
                onSubmit = { load(null, false, query) })
            if (error.isNotBlank() && shown.isNotEmpty()) Surface(
                Modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 4.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = YzShape.prowCard,
                border = androidx.compose.foundation.BorderStroke(1.dp,
                    MaterialTheme.colorScheme.error.copy(alpha = .35f))) {
                Row(Modifier.padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(appGlyph("alert"), null, Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.error)
                    Text(error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f), maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    YzGhostButton("重试", onClick = { load(cursor, cursor != null && messages.isNotEmpty()) })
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
                    contentPadding = PaddingValues(horizontal = YzSpace.page, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(YzSpace.cardGap),
                    verticalArrangement = Arrangement.spacedBy(YzSpace.cardGap)) {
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
                        YzTonalButton(if (loading) "加载中…" else "加载更早消息",
                            onClick = { load(cursor, true) }, enabled = !loading,
                            modifier = Modifier.fillMaxWidth(), icon = "down")
                    }
                }
            }
            if (shown.isEmpty() && cursor != null && !loading) {
                YzTonalButton("加载更早消息", onClick = { load(cursor, true) },
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = YzSpace.page, vertical = 8.dp), icon = "down")
            }
        }
    }
}

@Composable
private fun MessageCard(msg: TgMessage, playing: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val source = remember { MutableInteractionSource() }
    // 消息卡：船头玻璃面 + 按压回弹 + 图上光泽/底渐变，播放键船头玻璃座
    // 居中（拇指落点），角标 prow 形与海报角标同源。
    Column(Modifier.fillMaxWidth()
        .yzPressScale(source, .975f)
        .shadow(YzElevation.raised, YzShape.prowCard, clip = false,
            ambientColor = c.primary.copy(alpha = .20f),
            spotColor = c.primary.copy(alpha = .14f))
        .clip(YzShape.prowCard)
        .background(yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
        .border(1.dp, yzEdgeBrush(LocalThemeDark.current, c.primary, c.outlineVariant),
            YzShape.prowCard)
        .clickable(interactionSource = source,
            indication = androidx.compose.material3.ripple(), onClick = onClick)) {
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
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                Color.White.copy(alpha = .10f), Color.Transparent,
                Color.Black.copy(alpha = .38f)))))
            if (msg.playable) Box(Modifier.size(48.dp)
                .shadow(YzElevation.selected, YzShape.prowControl, clip = false,
                    ambientColor = Color.Black.copy(alpha = .45f),
                    spotColor = Color.Black.copy(alpha = .35f))
                .clip(YzShape.prowControl)
                .background(Brush.linearGradient(listOf(
                    Color.Black.copy(alpha = .55f), Color.Black.copy(alpha = .38f))))
                .border(1.dp, Color.White.copy(alpha = .35f), YzShape.prowControl),
                contentAlignment = Alignment.Center) {
                if (playing) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White)
                else Icon(appGlyph("play"), "播放", Modifier.size(22.dp), tint = Color.White)
            }
            Row(Modifier.align(Alignment.BottomStart).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (msg.duration.isNotBlank()) Badge(msg.duration)
                if (msg.mediaCount > 1) Badge("${msg.mediaCount} 个媒体")
                if (!msg.playable) Badge(msg.kind.label)
            }
            if (msg.playable) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)
                .clip(YzShape.prowBadge)
                .background(yzSelectedBrush(c.primary))
                .padding(horizontal = 7.dp, vertical = 3.dp)) {
                Text("可播", style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold, color = c.onPrimary, maxLines = 1)
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(msg.title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOf(msg.dateIso.take(10), msg.views.takeIf { it.isNotBlank() }?.let { "$it 次观看" })
                .filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
                color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Badge(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = Color.White,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.background(Color.Black.copy(alpha = dev.yingzhou.app.ui.YzAlpha.scrim), YzShape.prowBadge)
            .border(1.dp, Color.White.copy(alpha = .22f), YzShape.prowBadge)
            .padding(horizontal = 7.dp, vertical = 3.dp), maxLines = 1)
}

@Composable
private fun AddChannelDialog(onDismiss: () -> Unit, onAdd: (TgLink) -> Unit) {
    var input by remember { mutableStateOf("") }
    var pasteHint by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    dev.yingzhou.app.ui.YzConfirmDialog(
        title = "添加 TG 频道", body = "",
        confirmLabel = "添加", confirmEnabled = input.isNotBlank(),
        onConfirm = { onAdd(TgLinkParser.parse(input)) },
        onDismiss = onDismiss,
        extraContent = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("粘贴公开频道链接或用户名，免登录直接看视频。单条消息链接也能添加其频道。",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(input, { input = it }, label = { Text("频道链接 / @用户名") },
                    placeholder = { Text("t.me/telegram") }, singleLine = false,
                    shape = YzShape.prowControl,
                    modifier = Modifier.fillMaxWidth())
                YzTonalButton("粘贴剪贴板",
                    onClick = {
                        val text = clipboard.getText()?.text.orEmpty()
                        if (text.isBlank()) pasteHint = "剪贴板里没有文本，请直接输入频道链接或用户名。"
                        else { input = text; pasteHint = "" }
                    },
                    modifier = Modifier.fillMaxWidth(), icon = "paste")
                if (pasteHint.isNotBlank()) Text(pasteHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        })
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

    dev.yingzhou.app.ui.YzConfirmDialog(
        title = "私有频道（免申请）", body = "",
        confirmLabel = "关闭", cancelLabel = "",
        onConfirm = onDismiss, onDismiss = onDismiss,
        extraContent = {
            Column(Modifier.heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("公开频道免登录已可用。私有频道不用申请 api_id，下面两条路任选：",
                    style = MaterialTheme.typography.bodySmall)

                TgAuthSection(1, "邀请链接预览")
                Text("粘贴 t.me/+xxxx，免登录看频道名/简介/成员数，再跳 Telegram 加入观看。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(invite, { invite = it },
                    label = { Text("私有频道邀请链接") }, singleLine = true,
                    shape = YzShape.prowControl,
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap)) {
                    YzTonalButton("解析预览", modifier = Modifier.weight(1f),
                        enabled = invite.isNotBlank() && !busy, icon = "eye", onClick = {
                        busy = true; message = ""
                        scope.launch {
                            runCatching { repo.invitePreview(invite.trim()) }
                                .onSuccess { preview = it }
                                .onFailure { message = tgErrorText(it, "预览失败") }
                            busy = false
                        }
                    })
                    YzTonalButton("在 Telegram 打开", modifier = Modifier.weight(1.2f),
                        enabled = invite.isNotBlank(), icon = "external",
                        onClick = { openExternal(invite.trim()) })
                }
                preview?.let { pv ->
                    YzGlassCard(Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(pv.title.ifBlank { "私有频道" } +
                                if (pv.members.isNotBlank()) " · ${pv.members} 成员/订阅" else "",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodyMedium)
                            if (pv.description.isNotBlank()) Text(pv.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                TgAuthSection(2, "自备机器人转发（推荐）")
                Text("在 Telegram 找 @BotFather 发 /newbot 建机器人（免 api_id）→ " +
                    "把机器人加为私有频道管理员 → 把 token 填这里。之后频道新帖能在映舟里刷和播" +
                    "（历史帖 Bot API 拿不到，20MB 以上媒体跳 Telegram 看）。token 加密存本机、不回显。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TgStatusLine(botSaved, if (botSaved) "机器人 token 已保存" else "未保存机器人")
                OutlinedTextField(botToken, { botToken = it.trim() },
                    label = { Text("机器人 token") }, singleLine = true,
                    shape = YzShape.prowControl,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap)) {
                    YzTonalButton("保存并校验", modifier = Modifier.weight(1f),
                        enabled = botToken.isNotBlank() && !busy, icon = "shield", onClick = {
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
                    })
                    YzPrimaryButton("拉取频道新帖",
                        modifier = Modifier.weight(1.2f),
                        enabled = botSaved && !busy, icon = "refresh", onClick = {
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
                    })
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
                    }, shape = YzShape.prowControl,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = androidx.compose.foundation.BorderStroke(1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))) {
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
                if (botSaved) YzGhostButton("清除机器人 token", onClick = {
                    store.put(mapOf("bot_token" to "")); botSaved = false; posts = emptyList()
                    message = "已清除机器人 token"
                })

                Spacer(Modifier.height(2.dp))
                YzGhostButton(
                    if (showApi) "③ api_id 账号授权（可选兜底）▲"
                    else "③ api_id 账号授权（可选兜底）▼",
                    onClick = { showApi = !showApi })
                if (showApi) {
                    Text("已有 my.telegram.org 的 api_id/api_hash 才填这里，加密存本机、不回显；" +
                        "没有就用上面两条路，不用申请。映舟不收集手机号、密码和验证码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TgStatusLine(configured,
                        if (configured) "已保存授权凭据（不回显）" else "未保存授权凭据")
                    OutlinedTextField(apiId, { apiId = it.filter { ch -> ch.isDigit() } },
                        label = { Text("api_id") }, singleLine = true,
                        shape = YzShape.prowControl,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(apiHash, { apiHash = it.trim() },
                        label = { Text("api_hash") }, singleLine = true,
                        shape = YzShape.prowControl,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap)) {
                        YzTonalButton("加密保存", modifier = Modifier.weight(1f),
                            enabled = apiId.isNotBlank() && apiHash.length >= 16,
                            icon = "lock", onClick = {
                                runCatching { store.put(mapOf("api_id" to apiId, "api_hash" to apiHash)) }
                                    .onSuccess {
                                        configured = true; apiId = ""; apiHash = ""
                                        message = "已加密保存（可选兜底）"
                                    }
                                    .onFailure { message = dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "保存失败") }
                            })
                        if (configured) YzGhostButton("清除凭据", onClick = {
                            store.put(mapOf("api_id" to "", "api_hash" to ""))
                            configured = false; message = "已清除授权凭据"
                        })
                    }
                }
                if (message.isNotBlank()) {
                    val colors = MaterialTheme.colorScheme
                    Row(Modifier.fillMaxWidth().clip(YzShape.prowBadge)
                        .background(colors.primaryContainer.copy(alpha = .65f))
                        .border(1.dp, yzSelectedEdgeBrush(colors.primary), YzShape.prowBadge)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Icon(appGlyph("info"), null, Modifier.size(16.dp), tint = colors.primary)
                        Text(message, style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium, color = colors.onPrimaryContainer,
                            modifier = Modifier.weight(1f))
                    }
                }
            }
        })
}

/** 私有频道三条路的编号节头：编号徽标 + 标题 + 水痕引线，与外观分组同形。 */
@Composable
private fun TgAuthSection(index: Int, title: String) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        YzIndexBadge(index)
        Text(title, fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Box(Modifier.weight(1f)) { YzHairline() }
    }
}

/** 凭据状态行：已保存走主色勾座、未保存弱化，状态不靠读完整句。 */
@Composable
private fun TgStatusLine(saved: Boolean, text: String) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(24.dp).clip(YzShape.prowBadge)
            .background(if (saved) yzSelectedBrush(c.primary)
                else androidx.compose.ui.graphics.SolidColor(c.surfaceVariant.copy(alpha = .7f))),
            contentAlignment = Alignment.Center) {
            Icon(appGlyph(if (saved) "check" else "lock"), null,
                Modifier.size(13.dp),
                tint = if (saved) c.onPrimary else c.onSurfaceVariant)
        }
        Text("状态：$text", style = MaterialTheme.typography.bodySmall,
            fontWeight = if (saved) FontWeight.SemiBold else FontWeight.Normal,
            color = if (saved) c.primary else c.onSurfaceVariant)
    }
}

/** 错误文案带诊断详情（如需开代理），不只给一句失败。 */
private fun tgErrorText(e: Throwable, fallback: String): String {
    val msg = e.message?.takeIf { it.isNotBlank() } ?: fallback
    val detail = (e as? dev.yingzhou.app.data.YingzhouException)?.detail.orEmpty()
    return if (detail.isBlank()) msg else "$msg\n$detail"
}
