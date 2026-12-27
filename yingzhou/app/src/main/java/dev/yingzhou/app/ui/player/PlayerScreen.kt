package dev.yingzhou.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.*
import dev.yingzhou.app.diagnostics.AppLog
import dev.yingzhou.app.player.*
import dev.yingzhou.app.reader.ReaderProtocol
import dev.yingzhou.app.reader.ReaderLeaseOwner
import dev.yingzhou.app.ui.reader.SourceReaderScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** 内联播放真实状态（22轮1/3）：详情页高亮/播放键据此标载入中/播放中/已暂停/失败。 */
enum class InlinePlaybackStatus { LOADING, PLAYING, PAUSED, FAILED }

/** A title opens once: resolve -> video or reader, with no intermediate detail/play button page. */
@Composable
fun PlayerScreen(vodId: String, groupIndex: Int, episodeIndex: Int, onBack: () -> Unit,
    // 本页条目所属源：回传正在播放集时与 vodId 一起核对，
    // 同 vodId 不同源（或自动换源后）的服务 item 不串台回本页。
    // 空表示调用方未提供（独立播放页无回传），此时只核 vodId。
    sourceId: String = "",
    vm: PlayerViewModel = viewModel(), inline: Boolean = false,
    onFullscreenChange: (Boolean) -> Unit = {},
    // 优化04：内联播放时把正在播放的线路/集回传详情页，
    // 选集高亮/续播行/播放键跟随当前集，不再停在历史续播集。
    onPlayingEpisodeChange: (groupIndex: Int, episodeIndex: Int, status: InlinePlaybackStatus) -> Unit = { _, _, _ -> },
    // 详情预览保留入口：独立播放页下半区「详情预览」钮；内联（已在详情）传空隐藏。
    onOpenDetail: (() -> Unit)? = null) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val favorite by vm.isFavorite.collectAsStateWithLifecycle()
    val loadVod by vm.vod.collectAsStateWithLifecycle()
    val loadGroups by vm.groups.collectAsStateWithLifecycle()
    val loadGroup by vm.groupIndex.collectAsStateWithLifecycle()
    val loadEpisode by vm.episodeIndex.collectAsStateWithLifecycle()
    val loadStage by vm.loadStage.collectAsStateWithLifecycle()
    val connection = remember(context) { PlaybackConnection(context) }
    val playback by connection.service.collectAsStateWithLifecycle()
    var opened by remember(vodId, groupIndex, episodeIndex) { mutableStateOf(false) }
    var presented by remember(vodId) { mutableStateOf<PlaybackItem?>(null) }
    var documentOpen by remember(vodId, groupIndex, episodeIndex) { mutableStateOf(groupIndex >= 0 && episodeIndex >= 0) }
    var directoryPresented by remember(vodId) { mutableStateOf(false) }
    val owner = remember { ReaderLeaseOwner() }
    var error by remember { mutableStateOf<String?>(null) }
    // 起播串行等待修复：旧版取链完成才 bind，服务 onCreate 建
    // ExoPlayer/MediaSession 全串行压在 prepare 前。进页即绑定，
    // 创建与详情/取链网络等待重叠。所有权口径不变：本页真正
    // accept 过视频才 stopAndClose；未 accept 就退出/转阅读只
    // 解绑，不停后台正在播的上一集（与旧版未绑定时一致）。
    val acceptedVideo = remember { booleanArrayOf(false) }
    // 优化58 路1：落悬浮小窗标记。置位后 dispose 只解绑不停播，
    // 播放服务与解码器保活，小窗宿主换渲染面续播；关闭小窗才真停。
    val minimized = remember { booleanArrayOf(false) }
    DisposableEffect(vm, connection) {
        onDispose {
            vm.closePage()
            if (acceptedVideo[0] && !minimized[0]) connection.stopAndClose()
            else connection.close()
            owner.close()
        }
    }
    LaunchedEffect(connection) { runCatching { connection.bind() } }
    LaunchedEffect(vodId, groupIndex, episodeIndex) {
        opened = false; error = null
        vm.open(vodId, groupIndex, episodeIndex)
        opened = true
    }
    // 优化04：正在播放集的权威来源是播放服务当前 item（自动下一集/
    // 片尾跳集在服务内换集，不走 vm）；手动切集/换线先更新 vm 选择，
    // 服务 accept 前也先报 vm 的目标集，高亮即时跟随不等取链。
    // 优化23：这里只读 item/playing/error，订抹进度去重流，
    // 不被服务 500ms 进度节拍拖着整页重组+回传 effect 重跑。
    val serviceState by PlaybackService.uiState.collectAsStateWithLifecycle(
        initialValue = dev.yingzhou.app.player.PlaybackStateRules
            .withoutProgress(PlaybackService.state.value))
    val playingItem = serviceState.item?.takeIf {
        it.vodId == vodId && (sourceId.isBlank() || it.sourceId == sourceId)
    }
    // 吸收 F2 直播健康分回写：直播出画记成功、报错记失败（每页会话
    // 每条线路每种结果只记一次，暂停/恢复不重复计数）。直播页选线时
    // 据此避开已知坏线；不做自动切台（候选线路未随播放项下发）。
    val liveHealthRecorded = remember { mutableSetOf<String>() }
    LaunchedEffect(playingItem?.identity, serviceState.playing, serviceState.error) {
        val item = playingItem ?: return@LaunchedEffect
        if (!dev.yingzhou.app.player.LiveDolbyRules.isLiveSourceKind(item.sourceKind))
            return@LaunchedEffect
        val store = dev.yingzhou.app.data.LiveHealthStore(context)
        when {
            serviceState.error != null -> {
                val key = "fail|" + item.sourceId + "|" + item.vodId
                if (liveHealthRecorded.add(key))
                    store.recordFailure(item.sourceId, item.vodId)
            }
            serviceState.playing -> {
                // playing 是 playWhenReady，accept 即 true 不等于出画：
                // 等 4 秒且进度真推进、无错误，才记成功；中途报错
                // effect 键变化自动取消，不会先记成功再记失败。
                kotlinx.coroutines.delay(4_000L)
                val now = PlaybackService.state.value
                val key = "ok|" + item.sourceId + "|" + item.vodId
                if (now.item?.identity == item.identity && now.error == null &&
                    now.positionMs > 1_500L && liveHealthRecorded.add(key))
                    store.recordSuccess(item.sourceId, item.vodId)
            }
        }
    }
    // 22轮1/3：回传带真实状态——取址失败（vm Failure/accept 异常）标
    // FAILED 不再冒充播放中；服务 item 已 accept 且 playWhenReady=false
    // 标 PAUSED；目标集还没被服务 accept 只标 LOADING。阅读类无服务
    // item，取址成功即 PLAYING（详情侧只作高亮语义）。
    val resolvedForStatus = (state as? LoadState.Success<PlayerViewModel.Resolved>)?.data
    val readerKind = resolvedForStatus?.item?.let(ReaderProtocol::kind)
    LaunchedEffect(playingItem?.groupIndex, playingItem?.episodeIndex,
        serviceState.playing, serviceState.error, loadGroup, loadEpisode,
        opened, state, error, readerKind) {
        val item = playingItem
        when {
            state is LoadState.Failure || error != null ->
                onPlayingEpisodeChange(loadGroup, loadEpisode,
                    InlinePlaybackStatus.FAILED)
            item != null && serviceState.error != null ->
                onPlayingEpisodeChange(item.groupIndex, item.episodeIndex,
                    InlinePlaybackStatus.FAILED)
            item != null && item.groupIndex == loadGroup &&
                item.episodeIndex == loadEpisode ->
                onPlayingEpisodeChange(item.groupIndex, item.episodeIndex,
                    if (serviceState.playing) InlinePlaybackStatus.PLAYING
                    else InlinePlaybackStatus.PAUSED)
            item != null && state !is LoadState.Loading ->
                // 服务内自动下一集/片尾跳集：vm 目标未更新，认服务 item。
                onPlayingEpisodeChange(item.groupIndex, item.episodeIndex,
                    if (serviceState.playing) InlinePlaybackStatus.PLAYING
                    else InlinePlaybackStatus.PAUSED)
            readerKind != null && readerKind != ContentKind.VIDEO &&
                resolvedForStatus != null ->
                onPlayingEpisodeChange(loadGroup, loadEpisode,
                    InlinePlaybackStatus.PLAYING)
            opened && loadGroups.isNotEmpty() ->
                onPlayingEpisodeChange(loadGroup, loadEpisode,
                    InlinePlaybackStatus.LOADING)
        }
    }
    // Read the collected Compose State before the video branch's early return.
    val resolved = if (opened) (state as? LoadState.Success<PlayerViewModel.Resolved>)?.data else null
    val kind = resolved?.item?.let(ReaderProtocol::kind)
    LaunchedEffect(resolved, playback) {
        val result = resolved ?: return@LaunchedEffect
        if (!vm.isCurrent(result)) return@LaunchedEffect
        val item = result.item
        if (result.directoryOnly) {
            directoryPresented = true
            presented = item
            return@LaunchedEffect
        }
        directoryPresented = false
        if (ReaderProtocol.kind(item) != ContentKind.VIDEO) {
            if (acceptedVideo[0]) connection.stopAndClose() else connection.close()
            vm.markPrepared(result)
            owner.accept(item.sourceKey)
            presented = item
            AppLog.record("阅读", "打开章节", detail = "${item.title} · ${item.episodeName}")
        } else {
            owner.close()
            if (playback == null || playback?.isStopped == true) {
                connection.close(); connection.bind()
                return@LaunchedEffect
            }
            try {
                playback!!.accept(item, force = result.force && !vm.isPrepared(result))
                acceptedVideo[0] = true
                vm.markPrepared(result)
                presented = playback!!.activeItem() ?: item
                error = null
            } catch (e: Exception) {
                error = "开始播放失败：${e.javaClass.simpleName}"
                AppLog.record("播放", "打开媒体失败", "ERROR",
                    detail = "${e.javaClass.name}: ${e.message.orEmpty()}")
            }
        }
    }
    val exit: () -> Unit = {
        vm.closePage()
        if (acceptedVideo[0]) connection.stopAndClose() else connection.close()
        owner.close(); onBack()
    }
    // 优化58 路1 返回落小窗：登记小窗会话（身份+比例）后按宿主
    // onBack 退页（独立页 pop、内联清 inlinePlay），但不停播——
    // minimized 闩锁让 dispose 只解绑。无服务条目时退回真退出，
    // 不登记空窗。放大回播放页走 PlaybackNavigation.restore 通道。
    val minimize: (Float?) -> Unit = { aspect ->
        val active = PlaybackService.state.value.item
        if (acceptedVideo[0] && active != null) {
            minimized[0] = true
            MiniPlayerSession.show(active, aspect)
            playback?.saveProgress()
            owner.close(); onBack()
        } else exit()
    }
    // 本页已 accept 视频（放大回页/内联起播/换片起播）即接管渲染面：
    // 旧小窗会话作废，防小窗与播放页双面抢同一 Player。
    LaunchedEffect(presented, playback) {
        if (acceptedVideo[0] && presented != null &&
            ReaderProtocol.kind(presented!!) == ContentKind.VIDEO) {
            MiniPlayerSession.clear()
        }
    }
    val visibleItem = presented
    if (visibleItem != null && ReaderProtocol.kind(visibleItem) != ContentKind.VIDEO) {
        if (!documentOpen || directoryPresented) {
            dev.yingzhou.app.ui.reader.ReaderEntryScreen(visibleItem, onSelect = { group, episode ->
                documentOpen = true
                vm.switchEpisode(group, episode)
            }, onBack = exit, onFavorite = { vm.toggleFavorite(visibleItem) }, favorite = favorite)
            if (state is LoadState.Loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            val directoryFailure = state as? LoadState.Failure
            var directoryErrorDismissed by remember(state) { mutableStateOf(false) }
            if (directoryFailure != null && !directoryErrorDismissed) AlertDialog(onDismissRequest = { directoryErrorDismissed = true; documentOpen = false },
                title = { Text("章节加载失败") }, text = { Text(directoryFailure.message) },
                confirmButton = { TextButton(onClick = { directoryErrorDismissed = true; vm.retryEpisode(vm.groupIndex.value, vm.episodeIndex.value) }) { Text("重试本章") } },
                dismissButton = { TextButton(onClick = { directoryErrorDismissed = true; documentOpen = false }) { Text("留在目录") } })
            return
        }
        SourceReaderScreen(visibleItem, onSelect = vm::switchEpisode, onBack = { if (groupIndex >= 0 && episodeIndex >= 0) exit() else documentOpen = false },
            onFavorite = { vm.toggleFavorite(visibleItem) }, isFavorite = favorite)
        if (state is LoadState.Loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp))
        }
        val failure = state as? LoadState.Failure
        var dismissed by remember(state) { mutableStateOf(false) }
        if (failure != null && !dismissed) AlertDialog(onDismissRequest = { dismissed = true },
            title = { Text("章节未打开") }, text = { Text(failure.message) },
            confirmButton = { TextButton(onClick = {
                dismissed = true
                vm.retryEpisode(vm.groupIndex.value, vm.episodeIndex.value)
            }) { Text("重试本章") } },
            dismissButton = { TextButton(onClick = { dismissed = true }) { Text("留在当前章节") } })
        return
    }
    val liveService = playback?.takeUnless { it.isStopped }
    if (visibleItem != null && liveService != null) {
        VideoPlayerPage(visibleItem, liveService, vm, onBack = exit, inline = inline,
            onFullscreenChange = onFullscreenChange, onOpenDetail = onOpenDetail,
            onMinimize = minimize)
        return
    }
    BackHandler(onBack = exit)
    // 直达播放骨架（哥哥定：不要中间加载过程）：点视频立刻是播放
    // 界面——视频区在顶垫海报+小指示，下方标题/简介/选集照常在，
    // 取址解析在背后跑；失败才在视频区内出问题面板。
    val failure = state as? LoadState.Failure
    val problem = error ?: failure?.message
    val altLine = PlaybackLoadingRules.alternativeLines(loadGroups, loadGroup, loadEpisode).firstOrNull()
    DirectPlaySkeleton(
        vod = loadVod, groups = loadGroups, groupIndex = loadGroup,
        episodeIndex = loadEpisode, inline = inline,
        problem = problem?.let { if (failure?.detail.isNullOrBlank()) it else "$it\n${failure!!.detail}" },
        stage = if (problem != null) null else loadStage ?: PlaybackLoadStage.DETAIL,
        alternativeLineName = altLine?.let { loadGroups[it].name },
        onBack = exit,
        onSelectEpisode = { episode -> vm.switchEpisode(loadGroup, episode) },
        onSwitchLine = altLine?.let { alt -> { vm.switchEpisode(alt, loadEpisode) } },
        onRetry = if (problem != null) ({
            if (loadGroups.isNotEmpty()) vm.retryEpisode(loadGroup, loadEpisode)
            else vm.open(vodId, groupIndex, episodeIndex)
        }) else null,
    )
}

/** 取址/解析未完成时的播放页骨架：与正式播放页同布局，不整页转圈。 */
@Composable
private fun DirectPlaySkeleton(
    vod: Vod?, groups: List<PlayGroup>, groupIndex: Int, episodeIndex: Int,
    inline: Boolean, problem: String?, stage: PlaybackLoadStage?,
    alternativeLineName: String?, onBack: () -> Unit,
    onSelectEpisode: (Int) -> Unit, onSwitchLine: (() -> Unit)?,
    onRetry: (() -> Unit)?,
) {
    val videoArea: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.background(Color.Black)) {
            if (vod != null) PlayerMediaPlaceholder(vod, dimmed = false,
                modifier = Modifier.fillMaxSize())
            PlaybackLoadingOverlay(
                title = vod?.vodName.orEmpty(),
                episodeName = groups.getOrNull(groupIndex)?.episodes
                    ?.getOrNull(episodeIndex)?.name.orEmpty(),
                lineName = groups.getOrNull(groupIndex)?.name.orEmpty(),
                stage = stage, problem = problem,
                alternativeLineName = alternativeLineName,
                onCancel = onBack, onSwitchLine = onSwitchLine, onRetry = onRetry,
                modifier = Modifier.fillMaxSize())
            if (!inline && problem == null) TextButton(onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(4.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                Text("‹ 返回")
            }
        }
    }
    if (inline) {
        videoArea(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        return
    }
    Column(Modifier.fillMaxSize()) {
        videoArea(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap)) {
            if (vod == null) {
                // 详情还没回来：骨架条占位，布局先立住，不转圈整页。
                Box(Modifier.width(180.dp).height(24.dp).clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs))
                    .background(MaterialTheme.colorScheme.surfaceVariant))
                Box(Modifier.fillMaxWidth(.6f).height(14.dp).clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs))
                    .background(MaterialTheme.colorScheme.surfaceVariant))
                Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs))
                    .background(MaterialTheme.colorScheme.surfaceVariant))
                Box(Modifier.fillMaxWidth(.8f).height(14.dp).clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs))
                    .background(MaterialTheme.colorScheme.surfaceVariant))
            } else {
                Text(vod.vodName, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                val meta = listOf(vod.vodRemarks, vod.vodYear, vod.vodArea, vod.typeName)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) Text(meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (vod.vodContent.isNotBlank()) Text(vod.vodContent,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val episodes = groups.getOrNull(groupIndex)?.episodes.orEmpty()
            if (episodes.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("选集", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(groups[groupIndex].name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(episodes) { index, episode ->
                        val selected = index == episodeIndex
                        Box(Modifier.clip(dev.yingzhou.app.ui.YzShape.prowControl)
                            .background(if (selected)
                                MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onSelectEpisode(index) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(episode.name.ifBlank { "第${index + 1}集" },
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected)
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
