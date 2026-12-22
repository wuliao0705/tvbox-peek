package dev.yingzhou.app.ui.drama

import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.*
import dev.yingzhou.app.player.kernel.KernelVideoSurface
import dev.yingzhou.app.ui.selection.SelectionPanel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DramaStage(catalog: DramaCatalog, site: DramaSite, single: Vod?, clean: Boolean,
    onClean: (Boolean) -> Unit, onSeries: (Vod) -> Unit, onBack: () -> Unit,
    onSites: () -> Unit, onSearch: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connection = remember { PlaybackConnection(context) }
    val service by connection.service.collectAsState()
    val state by PlaybackService.state.collectAsState()
    val session = remember { DramaSession(site, scope) }
    val active = service?.takeUnless { it.isStopped }
    var bindFailed by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var showDanmakuSettings by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    var foreground by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    val resume = remember(owner, connection) { DramaResume() }
    val latest by rememberUpdatedState(active)
    DisposableEffect(owner, connection) {
        session.setForeground(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    foreground = false
                    val player = latest?.takeUnless { it.isStopped }
                    val item = player?.activeItem()
                    resume.record(player, item, player != null && session.owns(item) &&
                        player.kernel.exoPlayer().playWhenReady, player?.transportRevision ?: 0L)
                    session.setForeground(false)
                }
                Lifecycle.Event.ON_START -> {
                    session.setForeground(true)
                    foreground = true
                    val player = latest?.takeUnless { it.isStopped }
                    val item = player?.activeItem()
                    val available = player != null && session.owns(item) && player.mayResumeDrama()
                    if (resume.consume(player, item, player?.transportRevision ?: 0L, available)) player?.kernel?.play()
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer); session.close(); connection.stopAndClose()
        }
    }
    DramaWindow(clean || single != null, foreground && state.playing)
    LaunchedEffect(active, bindFailed) {
        if (active == null && !bindFailed) {
            connection.close()
            try { connection.bind(); delay(8000); if (connection.service.value == null) bindFailed = true }
            catch (e: CancellationException) { throw e } catch (_: Exception) { bindFailed = true }
        }
    }
    if (active == null) {
        val poster = single ?: session.card ?: catalog.feed.cards.getOrNull(catalog.feedIndex)
        Box(Modifier.fillMaxSize().background(Stage)) {
            if (!poster?.vodPic.isNullOrBlank()) {
                AsyncImage(poster?.vodPic, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                    Color.Black.copy(alpha = .42f), Color.Black.copy(alpha = .72f),
                    Color.Black.copy(alpha = .90f)))))
            }
            DramaBlank(!bindFailed, if (bindFailed) "播放器连接失败" else if (session.card != null) "正在重新连接" else "正在准备播放器",
                "重新连接后继续观看", "重新连接", { bindFailed = false }, secondary = onSites)
            DramaRecommendationTopBar(siteName = site.record.name, onRefresh = { catalog.refreshFeed() },
                onSites = onSites, onSearch = onSearch, onClean = onClean, clean = clean,
                singleTitle = single?.vodName, onBack = onBack)
        }
        return
    }
    LaunchedEffect(state.item, active) {
        if (active.activeItem() === state.item) session.sync(state.item)
    }
    val feed = catalog.feed.cards
    val feedPager = rememberPagerState(initialPage = catalog.feedIndex.coerceIn(0, (feed.size - 1).coerceAtLeast(0))) { feed.size }
    LaunchedEffect(feed.size) {
        val target = catalog.feedIndex.coerceIn(0, (feed.size - 1).coerceAtLeast(0))
        if (feedPager.currentPage != target) feedPager.scrollToPage(target)
    }
    val selected = single ?: feed.getOrNull(feedPager.settledPage)
    // 同名季数搜索防抖：快速竖滑逐卡 settled 不逐卡发搜索，停稳 800ms 才查。
    LaunchedEffect(selected?.vodId) { delay(800); catalog.loadRelated(selected) }
    // 预载下一条详情目录+海报（只一条、停稳后才预载，切条取消旧预载）（08）。
    val nextCard = if (single == null) feed.getOrNull(feedPager.settledPage + 1) else null
    LaunchedEffect(nextCard?.vodId, foreground) {
        if (!foreground || nextCard == null) return@LaunchedEffect
        delay(1500)
        session.prefetch(nextCard)
        // 预载限尺寸：无 size 的 enqueue 按原图全尺寸解码进内存缓存，
        // 一张大海报挤掉整屏封面；540×960 足够全屏占位图清晰，
        // 真上屏时 AsyncImage 按布局尺寸从磁盘缓存再解码。
        if (nextCard.vodPic.isNotBlank()) coil.Coil.imageLoader(context).enqueue(
            coil.request.ImageRequest.Builder(context).data(nextCard.vodPic)
                .size(540, 960).crossfade(false).build())
    }
    LaunchedEffect(active, selected?.vodId, foreground) {
        if (foreground && selected != null) session.show(active, selected)
    }
    LaunchedEffect(feedPager.settledPage, single, feed.size) {
        if (single == null) {
            catalog.feedIndex = feedPager.settledPage
            if (feedPager.settledPage >= feed.size - 3 && catalog.feed.error.isEmpty()) catalog.moreFeed()
        }
    }
    val directory = session.series?.takeIf { selected?.vodId == session.card?.vodId }
    val episodes = directory?.groups?.getOrNull(session.line)?.episodes.orEmpty()
    val item = state.item?.takeIf { session.owns(it) && it.vodId == selected?.vodId }
    var speed by remember { mutableFloatStateOf(1f) }
    val displayPreferences = remember(context) { dramaDisplayPreferences(context) }
    var prefs by remember(displayPreferences) { mutableStateOf(displayPreferences.read()) }
    val comments = prefs.showDanmaku
    LaunchedEffect(item?.sourceKey, speed) { if (item != null) active.kernel.exoPlayer().setPlaybackSpeed(speed) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (single == null) {
            VerticalPager(feedPager, key = { feed[it].vodId }, modifier = Modifier.fillMaxSize()) { p ->
                DramaFrame(feed[p], active, if (p == feedPager.settledPage) item else null, comments, prefs)
            }
        } else if (episodes.isNotEmpty()) key(single.vodId, session.line) {
            val pager = rememberPagerState(initialPage = session.episode.coerceIn(episodes.indices)) { episodes.size }
            // Separate user settlements from changes caused by a picker or service auto-advance.
            LaunchedEffect(session.episode) {
                if (session.episode in episodes.indices && session.episode != pager.settledPage) pager.scrollToPage(session.episode)
            }
            // Rebind the collector with the service; a retained pager must not swipe into a stopped instance.
            LaunchedEffect(pager, active) {
                snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
                    if (page != session.episode && page in episodes.indices) session.choose(active, session.line, page)
                }
            }
            VerticalPager(pager, modifier = Modifier.fillMaxSize()) { p ->
                DramaFrame(single, active, if (p == session.episode) item else null, comments, prefs)
            }
        } else DramaFrame(single, active, null, false, prefs)
        DramaOverlay(single != null, selected, item, session, state, active, clean, comments, speed,
            onBack, onSites, onSearch, onClean, { prefs = prefs.copy(showDanmaku = !comments); displayPreferences.write(prefs) }, { speed = it },
            { showPicker = true }, { selected?.let(onSeries) }, { showDanmakuSettings = true }, catalog::refreshFeed,
            siteName = site.record.name,
            related = catalog.related, onOpenRelated = { onSeries(it) })
        session.gallery?.let { gallery ->
            DramaGalleryViewer(gallery) { session.closeGallery() }
        }
        if (!clean && single == null && catalog.feed.error.isNotEmpty()) {
            TextButton(catalog::moreFeed, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp)) {
                Text("重试加载更多", color = Color.White)
            }
        }
    }
    if (showDanmakuSettings) ModalBottomSheet(onDismissRequest = { showDanmakuSettings = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Slate, shape = dev.yingzhou.app.ui.YzShape.prowSheet) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.88f).verticalScroll(rememberScrollState())
            .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text("弹幕样式", style = MaterialTheme.typography.titleLarge)
            Text(if (item?.data?.danmaku.isNullOrBlank()) "当前来源暂无弹幕，样式会保存并在有弹幕时生效。" else "短剧弹幕使用独立设置，不影响普通播放器。",
                color = Pearl, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
            dev.yingzhou.app.ui.player.DanmakuSettings(prefs, { value ->
                prefs = value
                displayPreferences.write(value)
            }, shortDrama = true)
        }
    }
    if (showPicker && directory != null) ModalBottomSheet(onDismissRequest = { showPicker = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Slate, shape = dev.yingzhou.app.ui.YzShape.prowSheet) {
        SelectionPanel(directory.groups, session.line, session.episode, { group, episode ->
            showPicker = false; session.choose(active, group, episode)
            if (single == null) selected?.let(onSeries)
        }, modifier = Modifier.fillMaxWidth().fillMaxHeight(.75f).navigationBarsPadding(),
            title = directory.vod.vodName, stateKey = directory.vod.vodId, onClose = { showPicker = false })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DramaFrame(vod: Vod, service: PlaybackService, item: PlaybackItem?, comments: Boolean,
    display: PlaybackDisplayOptions) {
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(enabled = item != null,
        onClickLabel = "播放或暂停") {
        if (service.isStopped || item == null || item !== service.activeItem()) return@clickable
        val player = service.kernel.exoPlayer()
        if (player.playbackState == Player.STATE_ENDED) { player.seekTo(0); player.play() }
        else if (player.playWhenReady) player.pause() else player.play()
    }) {
        if (item == null) {
            if (vod.vodPic.isBlank()) Box(Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xff2a2438), Color(0xff14101f), Color.Black))))
            else AsyncImage(model = vod.vodPic, contentDescription = vod.vodName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                Color.Black.copy(alpha = .18f), Color.Transparent,
                Color.Black.copy(alpha = .46f)))))
        } else {
            val player = service.kernel.exoPlayer()
            var buffering by remember(item.sourceKey) { mutableStateOf(player.playbackState == Player.STATE_BUFFERING) }
            DisposableEffect(player, item.sourceKey) {
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) { buffering = playbackState == Player.STATE_BUFFERING }
                }
                player.addListener(listener); onDispose { player.removeListener(listener) }
            }
            // 短剧同走 Exo：继承已保存的字幕字号档位等样式，不再用默认参数。
            val dramaContext = LocalContext.current
            val dramaAdvanced = remember(dramaContext) {
                dev.yingzhou.app.player.advanced.PlaybackAdvancedPreferences(dramaContext).read()
            }
            KernelVideoSurface(service.kernel, Modifier.fillMaxSize(), options = dramaAdvanced)
            if (buffering) Box(Modifier.align(Alignment.Center).size(76.dp)
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 10.dp,
                    bottomEnd = 26.dp, bottomStart = 10.dp))
                .background(Color.Black.copy(alpha = .36f))
                .border(1.dp, Color.White.copy(alpha = .20f),
                    RoundedCornerShape(topStart = 26.dp, topEnd = 10.dp,
                        bottomEnd = 26.dp, bottomStart = 10.dp)),
                contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(32.dp), color = Spark, strokeWidth = 2.dp)
            }
            if (dramaDanmakuVisible(comments, item.data.danmaku.isNotBlank())) key(item.identity) {
                val messages by produceState<List<DanmakuComment>>(emptyList(), item.sourceKey) {
                    try { value = DanmakuRepository.load(item.data.danmaku, item.data.header) }
                    catch (e: CancellationException) { throw e } catch (_: Exception) { value = emptyList() }
                }
                val density = androidx.compose.ui.platform.LocalDensity.current
                BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)) {
                    val layout = dramaDanmakuLayout(maxWidth.value, maxHeight.value, display, density.fontScale)
                    AndroidView(factory = { DanmakuView(it) },
                        modifier = Modifier.fillMaxSize().padding(top = layout.topInsetDp.dp), update = {
                            it.bind(player); it.submit(messages); it.configure(layout.display)
                        }, onRelease = { it.unbind() })
                }
            }
        }
    }
}

@Composable
private fun DramaWindow(full: Boolean, awake: Boolean) {
    val context = LocalContext.current
    val window = remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.window
    } ?: return
    DisposableEffect(window, full) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val old = bars.systemBarsBehavior
        val oldInk = bars.isAppearanceLightStatusBars
        val was = ViewCompat.getRootWindowInsets(window.decorView)
        bars.isAppearanceLightStatusBars = false
        if (full) {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            bars.isAppearanceLightStatusBars = oldInk; bars.systemBarsBehavior = old
            if (full) listOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars()).forEach {
                if (was?.isVisible(it) != false) bars.show(it) else bars.hide(it)
            }
        }
    }
    DisposableEffect(window, awake) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val already = window.attributes.flags and flag != 0
        if (awake) window.addFlags(flag)
        onDispose { if (awake && !already) window.clearFlags(flag) }
    }
}
