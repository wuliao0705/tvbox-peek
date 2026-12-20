package dev.yingzhou.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.aspectRatio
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

/** A title opens once: resolve -> video or reader, with no intermediate detail/play button page. */
@Composable
fun PlayerScreen(vodId: String, groupIndex: Int, episodeIndex: Int, onBack: () -> Unit,
    vm: PlayerViewModel = viewModel(), inline: Boolean = false,
    onFullscreenChange: (Boolean) -> Unit = {}) {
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
    DisposableEffect(vm, connection) {
        onDispose {
            vm.closePage()
            if (acceptedVideo[0]) connection.stopAndClose() else connection.close()
            owner.close()
        }
    }
    LaunchedEffect(connection) { runCatching { connection.bind() } }
    LaunchedEffect(vodId, groupIndex, episodeIndex) {
        opened = false; error = null
        vm.open(vodId, groupIndex, episodeIndex)
        opened = true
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
                AppLog.record("播放", "打开媒体失败", "ERROR", detail = e.javaClass.simpleName)
            }
        }
    }
    val exit: () -> Unit = {
        vm.closePage()
        if (acceptedVideo[0]) connection.stopAndClose() else connection.close()
        owner.close(); onBack()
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
            onFullscreenChange = onFullscreenChange)
        return
    }
    BackHandler(onBack = exit)
    // 加载前界面：海报背景 + 片名集数 + 阶段文案 + 取消/换线，不白屏干等；
    // 失败态同遮罩给人话诊断 + 重试/一键换线。阅读类目录失败仍走上方分支。
    val failure = state as? LoadState.Failure
    val problem = error ?: failure?.message
    val altLine = PlaybackLoadingRules.alternativeLines(loadGroups, loadGroup, loadEpisode).firstOrNull()
    PlaybackLoadingOverlay(
        title = loadVod?.vodName.orEmpty(),
        episodeName = loadGroups.getOrNull(loadGroup)?.episodes?.getOrNull(loadEpisode)?.name.orEmpty(),
        lineName = loadGroups.getOrNull(loadGroup)?.name.orEmpty(),
        posterUrl = loadVod?.vodPic.orEmpty(),
        episodeInfo = EpisodeInfoRules.card(
            episodeName = loadGroups.getOrNull(loadGroup)?.episodes?.getOrNull(loadEpisode)?.name.orEmpty(),
            episodeIndex = loadEpisode,
            vodOverview = loadVod?.vodContent.orEmpty(),
            vodDuration = loadVod?.vodDuration.orEmpty(),
            stillFallback = loadVod?.let { it.vodBackdrop.ifBlank { it.vodPic } }.orEmpty()),
        stage = if (problem != null) null else loadStage ?: PlaybackLoadStage.DETAIL,
        problem = problem?.let { if (failure?.detail.isNullOrBlank()) it else "$it\n${failure!!.detail}" },
        alternativeLineName = altLine?.let { loadGroups[it].name },
        onCancel = exit,
        onSwitchLine = altLine?.let { alt -> { vm.switchEpisode(alt, loadEpisode) } },
        onRetry = if (problem != null) ({
            if (loadGroups.isNotEmpty()) vm.retryEpisode(loadGroup, loadEpisode)
            else vm.open(vodId, groupIndex, episodeIndex)
        }) else null,
        modifier = if (inline) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize(),
    )
}
