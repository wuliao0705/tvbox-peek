package dev.yingzhou.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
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
import dev.yingzhou.app.ui.ErrorBlock
import dev.yingzhou.app.ui.LoadingBlock
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.reader.SourceReaderScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** A title opens once: resolve -> video or reader, with no intermediate detail/play button page. */
@Composable
fun PlayerScreen(vodId: String, groupIndex: Int, episodeIndex: Int, onBack: () -> Unit,
    vm: PlayerViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val favorite by vm.isFavorite.collectAsStateWithLifecycle()
    val connection = remember(context) { PlaybackConnection(context) }
    val playback by connection.service.collectAsStateWithLifecycle()
    var opened by remember(vodId, groupIndex, episodeIndex) { mutableStateOf(false) }
    var presented by remember(vodId) { mutableStateOf<PlaybackItem?>(null) }
    var documentOpen by remember(vodId, groupIndex, episodeIndex) { mutableStateOf(groupIndex >= 0 && episodeIndex >= 0) }
    var directoryPresented by remember(vodId) { mutableStateOf(false) }
    val owner = remember { ReaderLeaseOwner() }
    var error by remember { mutableStateOf<String?>(null) }
    DisposableEffect(vm, connection) {
        onDispose {
            vm.closePage()
            connection.stopAndClose()
            owner.close()
        }
    }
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
            connection.stopAndClose()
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
        vm.closePage(); connection.stopAndClose(); owner.close(); onBack()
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
                confirmButton = { TextButton(onClick = { vm.retryEpisode(vm.groupIndex.value, vm.episodeIndex.value) }) { Text("重试本章") } },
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
                vm.retryEpisode(vm.groupIndex.value, vm.episodeIndex.value)
            }) { Text("重试本章") } },
            dismissButton = { TextButton(onClick = { dismissed = true }) { Text("留在当前章节") } })
        return
    }
    val liveService = playback?.takeUnless { it.isStopped }
    if (visibleItem != null && liveService != null) {
        VideoPlayerPage(visibleItem, liveService, vm, onBack = exit)
        return
    }
    BackHandler(onBack = exit)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(end = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = exit) { SvgIcon("arrow", "返回", Modifier.size(20.dp)) }
            Text(if (kind == ContentKind.TEXT) "加载章节" else if (kind == ContentKind.IMAGES) "加载图集" else "加载内容",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
        val failure = state as? LoadState.Failure
        if (failure != null || error != null) ErrorBlock(error ?: failure!!.message, failure?.detail.orEmpty(),
            { vm.open(vodId, groupIndex, episodeIndex) }, Modifier.weight(1f))
        else LoadingBlock("正在读取详情与内容…", Modifier.weight(1f))
    }
}

