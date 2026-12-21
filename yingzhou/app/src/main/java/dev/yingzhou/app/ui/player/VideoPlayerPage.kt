package dev.yingzhou.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.*
import androidx.media3.ui.AspectRatioFrameLayout
import dev.yingzhou.app.data.*
import dev.yingzhou.app.diagnostics.AppLog
import dev.yingzhou.app.player.*
import dev.yingzhou.app.player.advanced.*
import dev.yingzhou.app.player.kernel.KernelVideoSurface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The single visible video page. Advanced controls live in the function panel, not duplicate rows. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoPlayerPage(initial: PlaybackItem, playback: PlaybackService, vm: PlayerViewModel, onBack: () -> Unit, inline: Boolean = false, onFullscreenChange: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val session by PlaybackService.state.collectAsStateWithLifecycle()
    // 17 小窗：进 PiP 只留画面（隐藏信息区/控制 dock/详情列表），回前台原样恢复。
    val inPip by PictureInPictureSupport.inPip.collectAsStateWithLifecycle()
    val recommendations by vm.recommendations.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val favorite by vm.isFavorite.collectAsStateWithLifecycle()
    val opening by vm.recommendationOpening.collectAsStateWithLifecycle()
    val loadStage by vm.loadStage.collectAsStateWithLifecycle()
    val targetGroup by vm.groupIndex.collectAsStateWithLifecycle()
    val targetEpisode by vm.episodeIndex.collectAsStateWithLifecycle()
    val item = session.item ?: initial
    val player = playback.kernel.exoPlayer()
    val prefs = remember { PlaybackUiPreferences(context) }
    val displayStore = remember { PlaybackDisplayPreferences(context) }
    var display by remember { mutableStateOf(displayStore.read()) }
    // 弹幕聚合偏好（设置-弹幕设置）：速度/透明度/字号倍率叠加到播放页弹幕配置。
    val danmakuAggregate = remember { DanmakuPrefsStore(context).read() }
    val advancedStore = remember { PlaybackAdvancedPreferences(context) }
    val behaviorStore = remember { PlaybackBehaviorPreferences(context) }
    var advanced by remember { mutableStateOf(advancedStore.read()) }
    var skip by remember(item.sourceId, item.vodId) { mutableStateOf(behaviorStore.skip(item.sourceId, item.vodId)) }
    var showTimer by remember { mutableStateOf(false) }
    var showOrder by remember { mutableStateOf(false) }
    var showSkip by remember { mutableStateOf(false) }
    var showSubtitleStyle by remember { mutableStateOf(false) }
    var showInformation by remember { mutableStateOf(false) }
    var trackType by remember { mutableStateOf<Int?>(null) }
    var danmakuReload by remember { mutableIntStateOf(0) }
    // 按剧倍速（MisaTV）：同剧恢复上次倍速，无记忆用全局默认。
    var speed by remember(item.sourceId, item.vodId) {
        mutableFloatStateOf(behaviorStore.showSpeed(item.sourceId, item.vodId) ?: prefs.normalSpeed)
    }
    var showBookmarks by remember { mutableStateOf(false) }
    var bookmarks by remember(item.sourceId, item.vodId) {
        mutableStateOf(behaviorStore.bookmarks(item.sourceId, item.vodId))
    }
    var pendingBookmarkSeek by remember { mutableStateOf<Long?>(null) }
    var hold by remember { mutableFloatStateOf(prefs.holdSpeed) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val pipFullscreen = fullscreen || inPip
    var showFunctions by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showHold by remember { mutableStateOf(false) }
    var showDecoder by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var autoNext by remember { mutableStateOf(playback.autoNext) }
    var manual by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var comments by remember { mutableStateOf(emptyList<DanmakuComment>()) }
    var danmakuStatus by remember { mutableStateOf("弹幕未加载") }
    var hasSubtitles by remember { mutableStateOf(false) }
    var renderedFrame by remember(player, item.identity) { mutableStateOf(false) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
    var audioOnly by remember(player, item.identity) { mutableStateOf(false) }
    val activity = remember(context) { context.videoActivity() }
    val updateDisplay: (PlaybackDisplayOptions) -> Unit = { display = it; displayStore.write(it) }
    val updateAdvanced: (PlaybackAdvancedOptions) -> Unit = { advanced = it.normalized(); advancedStore.write(advanced) }
    LaunchedEffect(player, advanced.audioMode) {
        player.trackSelectionParameters = PlaybackTrackSelection.audioMode(player.trackSelectionParameters, advanced.audioMode)
    }
    DisposableEffect(activity) {
        val window = activity?.window
        val original = activity?.requestedOrientation
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val behavior = controller?.systemBarsBehavior
        val insets = window?.decorView?.let(ViewCompat::getRootWindowInsets)
        val keep = window?.attributes?.flags?.and(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (activity != null && window != null && controller != null) {
                activity.requestedOrientation = original ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                behavior?.let { controller.systemBarsBehavior = it }
                listOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars()).forEach { type ->
                    if (insets?.isVisible(type) == false) controller.hide(type) else controller.show(type)
                }
                if (!keep) window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
    // 内联形态靠此回调隐藏详情列表：小窗时同样隐藏，只留画面。
    LaunchedEffect(pipFullscreen) { onFullscreenChange(pipFullscreen) }
    LaunchedEffect(fullscreen, activity, inPip) {
        // 小窗期间不强改方向/系统栏，避免与 PiP 窗口打架；退出后按 fullscreen 恢复。
        if (inPip) return@LaunchedEffect
        activity?.let {
            it.requestedOrientation = if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val bars = WindowCompat.getInsetsController(it.window, it.window.decorView)
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (fullscreen) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    BackHandler(enabled = !inPip) { if (showFunctions) showFunctions = false else if (showEpisodes) showEpisodes = false else if (fullscreen) fullscreen = false else onBack() }
    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(lifecycle, playback) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                playback.saveProgress()
                // 17 评审 P1-2：小窗可见时 Activity 是 STARTED 不会 ON_STOP；
                // ON_STOP 即真正不可见（关小窗/切后台），不依赖 PiP 退出回调
                // 顺序，后台播放关时一律暂停，防关小窗后继续出声。
                if (!dev.yingzhou.app.player.advanced.PlaybackUpgradeFlags.backgroundPlay) {
                    runCatching { player.pause() }
                }
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose {
            lifecycle.lifecycle.removeObserver(observer); playback.endManualSelection()
            // 离开播放页关 autoEnter，防主页切后台误进小窗。
            activity?.let { PictureInPictureSupport.syncAutoEnter(it, 0, 0, false) }
        }
    }
    DisposableEffect(player, item.identity) {
        fun updateTracks() {
            val groups = player.currentTracks.groups
            hasSubtitles = groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
            audioOnly = groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } &&
                groups.none { it.type == C.TRACK_TYPE_VIDEO }
        }
        updateTracks()
        playbackState = player.playbackState
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) { updateTracks() }
            override fun onPlaybackStateChanged(state: Int) { playbackState = state }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                renderedFrame = false; audioOnly = false
            }
            override fun onRenderedFirstFrame() { renderedFrame = true }
            override fun onPlayerError(error: PlaybackException) {
                failure = PlaybackErrorText.describe(error)
                AppLog.record("播放", "Exo 播放错误", "ERROR", detail = error.errorCodeName)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(item.sourceId, item.vodId, player) { player.setPlaybackSpeed(speed) }
    // 书签跨集跳转：切集完成（identity 变）后定位到书签秒。
    LaunchedEffect(item.identity) {
        pendingBookmarkSeek?.let { target ->
            pendingBookmarkSeek = null
            playback.kernel.seekTo(target)
        }
    }
    LaunchedEffect(item.identity, item.data.danmaku, player, danmakuReload) {
        failure = null; player.setPlaybackSpeed(speed)
        comments = emptyList()
        danmakuStatus = "弹幕加载中…"
        // 首帧让路：旧版进页当场拉弹幕（整集弹幕包+解析），与首
        // 分片抢带宽。等首帧/READY 再拉，最多等 3 秒（播放失败
        // 也不无限拖）；重进已播集 READY 即时命中不延后。手动
        // 重载弹幕（danmakuReload>0）是用户当下意图，不等。
        if (danmakuReload == 0) {
            var waitedMs = 0L
            while (!renderedFrame && player.playbackState != Player.STATE_READY && waitedMs < 3_000L) {
                kotlinx.coroutines.delay(100L)
                waitedMs += 100L
            }
        }
        // 自动加载重试链（GoodBoy 思路）：首轮失败后 3s/8s/20s 再试三轮，
        // 每轮预算 AUTO_BUDGET_MS（18s，不抢首帧——首轮已等首帧让路）。
        // 手动重载（danmakuReload>0）是用户当下意图：单轮全预算、不重试。
        // 作废靠 effect 键取消：换集（identity 变）/页面销毁（effect 取消）/
        // 新搜索（danmakuReload 递增）都会取消本协程，delay 与在途请求
        // （fetchText 取消即 call.cancel）一并作废，旧链不会迟到串台。
        val auto = danmakuReload == 0
        var loaded = emptyList<DanmakuComment>()
        var origin = ""
        var statusText = ""
        var retryIndex = 0
        while (true) {
            // 先用来源自带弹幕；没有/为空/失败时，用「工具与插件」里配置的弹幕 API 按片名+集名自动匹配。
            loaded = emptyList(); origin = ""
            if (item.data.danmaku.isNotBlank()) try {
                loaded = DanmakuRepository.load(
                    item.data.danmaku, item.data.header,
                    if (auto) DanmakuStabilityRules.AUTO_BUDGET_MS
                    else DanmakuStabilityRules.SOURCE_BUDGET_MS,
                )
                if (loaded.isNotEmpty()) origin = "来源弹幕"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { AppLog.record("弹幕", "来源弹幕加载失败", "ERROR", detail = "${e.javaClass.simpleName}: ${e.message.orEmpty()}") }
            // 弹幕静默口径：未匹配/未配置/失败只写功能面板状态，
            // 永不弹窗、不进反馈条、不挡播放（DanmakuStabilityRules）。
            val aggregate = DanmakuPrefsStore(context).read()
            val base = if (aggregate.enabled) DanmakuConfigStore(context).activeBase() else ""
            if (loaded.isEmpty() && base.isNotBlank()) try {
                loaded = DanmakuRepository.loadFromService(
                    base, item.title, item.episodeName,
                    if (auto) DanmakuStabilityRules.AUTO_BUDGET_MS
                    else DanmakuStabilityRules.SERVICE_BUDGET_MS,
                )
                if (loaded.isNotEmpty()) origin = "弹幕服务匹配"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { AppLog.record("弹幕", "弹幕服务匹配失败", "ERROR", detail = "${e.javaClass.simpleName}: ${e.message.orEmpty()}") }
            // 成败看过滤前 loaded：用户过滤/偏移把结果滤空不算加载失败，
            // 不触发重试反复重搜（apply 另有滤空退回完整结果兜底）。
            val retryDelay = if (auto && DanmakuStabilityRules.shouldAutoRetry(
                    retryIndex, loaded.isEmpty(),
                    item.data.danmaku.isNotBlank(), aggregate.enabled, base.isNotBlank(),
                )) DanmakuStabilityRules.autoRetryDelayMs(retryIndex) else null
            statusText = when {
                loaded.isNotEmpty() -> "$origin · ${loaded.size} 条"
                retryDelay != null ->
                    "弹幕未匹配到，${retryDelay / 1000} 秒后自动重试（${retryIndex + 1}/${DanmakuStabilityRules.AUTO_RETRY_DELAYS_MS.size}）"
                !aggregate.enabled -> "暂无弹幕 · 弹幕聚合已关闭，可在「设置-弹幕设置」开启"
                base.isBlank() -> "暂无弹幕 · 可在「工具与插件」配置弹幕 API 自动匹配"
                else -> "弹幕服务未匹配到本集弹幕"
            }
            // 防串台：解析是 CPU 段无挂起点，切集取消可能发生在解析期间；
            // 发布前验活，迟到的上一集弹幕/状态不许盖到新一集。
            currentCoroutineContext().ensureActive()
            danmakuStatus = statusText
            if (retryDelay == null) break
            retryIndex++
            // delay 可取消：等待期间换集/销毁/新搜索即整链作废。
            kotlinx.coroutines.delay(retryDelay)
            currentCoroutineContext().ensureActive()
            danmakuStatus = "弹幕加载中…（自动重试 $retryIndex/${DanmakuStabilityRules.AUTO_RETRY_DELAYS_MS.size}）"
        }
        // 聚合偏好的密度抽稀/关键词过滤/时间偏移对服务匹配结果生效。
        comments = if (origin == "弹幕服务匹配") DanmakuPrefsStore(context).read().apply(loaded)
            else loaded
        if (loaded.isNotEmpty() && comments.isEmpty()) {
            danmakuStatus = "$statusText · 已被过滤规则全部过滤"
        }
        AppLog.record("弹幕", "弹幕加载完成", detail = danmakuStatus)
    }
    LaunchedEffect(display.showSubtitles, player) { playback.kernel.setSubtitlesEnabled(display.showSubtitles) }
    val torrentStatus by dev.yingzhou.app.push.TorrentStatusBus.status.collectAsStateWithLifecycle()
    // 出画后视频尺寸才有效：renderedFrame 翻转时重同步 autoEnter 宽高比。
    LaunchedEffect(session.playing, activity, renderedFrame) {
        val size = player.videoSize
        activity?.let { PictureInPictureSupport.syncAutoEnter(it, size.width, size.height, session.playing) }
    }
    LaunchedEffect(session.item, manual) {
        val active = session.item
        val current = (vm.state.value as? LoadState.Success<PlayerViewModel.Resolved>)?.data?.item
        if (!manual && vm.canRestorePlayback() && active != null && current != null && active.identity != current.identity &&
            active.sourceId == current.sourceId && active.vodId == current.vodId) vm.restore(active)
    }
    LaunchedEffect(state, session.item, opening, search.opening, manual) {
        val result = (state as? LoadState.Success<PlayerViewModel.Resolved>)?.data
        // Success is still pending until PlayerScreen transfers it to the service.
        val settled = state is LoadState.Failure ||
            (result != null && vm.isPrepared(result) && session.item == result.item)
        if (manual && !opening && !search.opening && settled) {
            playback.endManualSelection(); manual = false
        }
    }
    val select: (Int, Int) -> Unit = { group, episode ->
        playback.saveProgress(); playback.beginManualSelection(); manual = true
        vm.switchEpisode(group, episode)
    }
    val openRecommendation: (Vod) -> Unit = {
        playback.beginManualSelection(); manual = true; vm.openRecommendation(it)
    }
    val openResult: (SourceSearchResult) -> Unit = {
        playback.beginManualSelection(); manual = true; vm.openSearchResult(it)
    }
    if (showFunctions) PlaybackFunctionPanel(display, updateDisplay, speed, hold, autoNext,
        onAutoNext = { autoNext = it; playback.autoNext = it },
        onSpeed = { showSpeed = true }, onHoldSpeed = { showHold = true },
        onDecoder = { showDecoder = true },
        subtitlesAvailable = hasSubtitles, onDismiss = { showFunctions = false },
        advanced = advanced, onAdvanced = updateAdvanced,
        orderLabel = session.order.label, timerLabel = PlaybackBehaviorRules.sleepTimerLabel(
            session.sleepMode, session.sleepDeadline, android.os.SystemClock.elapsedRealtime()),
        skipLabel = "片头 ${skip.introSeconds} 秒 / 片尾 ${skip.outroSeconds} 秒",
        onOrder = { showOrder = true }, onTimer = { showTimer = true }, onSkip = { showSkip = true },
        onReload = { playback.saveProgress(); playback.beginManualSelection(); manual = true; vm.retryEpisode(item.groupIndex, item.episodeIndex) },
        onReloadDanmaku = { danmakuReload++ }, danmakuStatus = danmakuStatus, onTrack = { trackType = it },
        onSubtitleStyle = { showSubtitleStyle = true }, onInformation = { showInformation = true },
        pipSupported = PictureInPictureSupport.isSupported(context),
        bookmarkLabel = if (bookmarks.isEmpty()) "未添加" else "${bookmarks.size} 个",
        onBookmarks = { showBookmarks = true },
        onPictureInPicture = {
            showFunctions = false
            val size = player.videoSize
            val entered = activity?.let {
                PictureInPictureSupport.enter(it, size.width, size.height)
            } ?: false
            if (!entered) failure = "画中画未能打开：系统未允许或当前状态不支持，可继续在应用内观看"
        })
    if (showTimer) AdvancedTimerDialog(session.sleepDeadline, session.sleepMode,
        playback::setSleepTimer, playback::setSleepTimerEndOfEpisode,
        playback::cancelSleepTimer) { showTimer = false }
    if (showOrder) PlaybackOrderDialog(session.order, { playback.setPlaybackOrder(it) }) { showOrder = false }
    if (showSkip) SkipSegmentsDialog(skip, { skip = it; playback.updateSkip(it) }) { showSkip = false }
    if (showBookmarks) VideoBookmarksDialog(
        bookmarks = bookmarks,
        currentLabel = VideoBookmarks.timeLabel(playback.kernel.positionMs),
        onAdd = {
            val updated = VideoBookmarks.add(bookmarks, VideoBookmark(
                episodeIndex = item.episodeIndex, episodeName = item.episodeName,
                positionMs = playback.kernel.positionMs, createdAtMs = System.currentTimeMillis()))
            bookmarks = updated; behaviorStore.saveBookmarks(item.sourceId, item.vodId, updated)
        },
        onJump = { bookmark ->
            showBookmarks = false; showFunctions = false
            if (bookmark.episodeIndex == item.episodeIndex) playback.kernel.seekTo(bookmark.positionMs)
            else { pendingBookmarkSeek = bookmark.positionMs; select(item.groupIndex, bookmark.episodeIndex) }
        },
        onRemove = { bookmark ->
            val updated = VideoBookmarks.remove(bookmarks, bookmark)
            bookmarks = updated; behaviorStore.saveBookmarks(item.sourceId, item.vodId, updated)
        },
        onDismiss = { showBookmarks = false })
    if (showSubtitleStyle) SubtitleStyleDialog(advanced, updateAdvanced) { showSubtitleStyle = false }
    if (showInformation) PlaybackInformationDialog(item, player) { showInformation = false }
    trackType?.let { type -> PlaybackTrackDialog(player, type, onChoiceSaved = { saved ->
        // per-show 记忆：音轨/字幕按剧落盘，视频轨不记（清晰度由自适应决定）。
        if (type == C.TRACK_TYPE_AUDIO || type == C.TRACK_TYPE_TEXT)
            behaviorStore.saveTrackChoice(item.sourceId, item.vodId, type == C.TRACK_TYPE_TEXT, saved)
    }) { trackType = null } }
    if (showSpeed) PlaybackSpeedDialog(speed, false, onApply = {
        speed = it; prefs.normalSpeed = it; behaviorStore.saveShowSpeed(item.sourceId, item.vodId, it); player.setPlaybackSpeed(it); showSpeed = false
    }, onDismiss = { showSpeed = false })
    if (showHold) PlaybackSpeedDialog(hold, true, onApply = {
        hold = it; prefs.holdSpeed = it; showHold = false
    }, onDismiss = { showHold = false })
    if (showDecoder) ExoDecoderDialog(onApply = {
        playback.applyPlaybackOptions().onFailure { failure = "设置应用失败：${it.javaClass.simpleName}" }
        showDecoder = false
    }, onDismiss = { showDecoder = false })
    if (showEpisodes) androidx.compose.ui.window.Dialog(onDismissRequest = { showEpisodes = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(8.dp), contentAlignment = Alignment.CenterEnd) {
            Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth(if (fullscreen) .58f else .96f).heightIn(max = 760.dp).fillMaxHeight(.96f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface) {
                PlayerEpisodePanel(item.groups, item.groupIndex, item.episodeIndex,
                    onSelect = { group, episode -> select(group, episode); showEpisodes = false },
                    onClose = { showEpisodes = false }, modifier = Modifier.fillMaxSize())
            }
        }
    }
    val episodes = item.groups.getOrNull(item.groupIndex)?.episodes.orEmpty()
    val resolving = state is LoadState.Loading || opening || search.opening
    val problem = failure ?: session.error ?: (state as? LoadState.Failure)?.message
    // 自动恢复：Exo 失败先重新取址重试一次（签名过期/瞬时断网最常见），
    // 仍失败且开了自动换源就换同集其他线路；两次都失败才把诊断留给用户。
    var recoveryNotice by remember { mutableStateOf("") }
    val recoveryAttempts = remember { mutableMapOf<String, Int>() }
    val recoveryTriedLines = remember { mutableMapOf<String, MutableSet<Int>>() }
    val recoveryKey = "${item.sourceId}|${item.vodId}|${item.episodeIndex}"
    LaunchedEffect(renderedFrame, recoveryKey) {
        if (renderedFrame) {
            recoveryAttempts.remove(recoveryKey); recoveryTriedLines.remove(recoveryKey)
            recoveryNotice = ""
        }
    }
    val exoProblem = (failure ?: session.error)?.takeUnless {
        it.startsWith("画中画") || it.startsWith("设置应用失败") }
    // resolving 必须进 effect 键：取址重试失败后错误文本/集身份都不变，
    // 只靠这两键 effect 不重跑，提示会永久卡在「正在自动重试…」并压住
    // 诊断遮罩（无限重试假象）。resolving 翻转即重跑有界决策
    // （PlaybackRecoveryRules：同线重试 1 次 + 自动换线最多 3 条，必终止）。
    LaunchedEffect(exoProblem, item.identity, resolving) {
        val attempt = recoveryAttempts[recoveryKey] ?: 0
        val autoSwitch = dev.yingzhou.app.player.advanced.PlaybackUpgradeFlags.autoSwitchSource
        val alt = if (attempt in 1..PlaybackRecoveryRules.MAX_LINE_SWITCHES && autoSwitch) {
            // Exo 失败自动换线：直链优先、已试坏线不重复试。
            dev.yingzhou.app.player.LineFailureDiagnosis.autoSwitchOrder(
                item.groups.map { it.name to it.episodes.map { ep -> ep.url } },
                item.groupIndex, item.episodeIndex,
                recoveryTriedLines[recoveryKey].orEmpty(), maxAlternatives = 1
            ).firstOrNull()
        } else null
        val action = PlaybackRecoveryRules.decide(
            attempt = attempt, resolving = resolving,
            hasProblem = exoProblem != null,
            autoSwitchSource = autoSwitch, hasAlternativeLine = alt != null)
        when (action) {
            PlaybackRecoveryRules.Action.NO_ACTION,
            PlaybackRecoveryRules.Action.GIVE_UP ->
                // 清提示让诊断遮罩（重试/一键换线）浮出，不再假装还在重试。
                if (PlaybackRecoveryRules.shouldClearNotice(action)) recoveryNotice = ""
            PlaybackRecoveryRules.Action.WAIT -> Unit
            PlaybackRecoveryRules.Action.RETRY_SAME_LINE -> {
                recoveryAttempts[recoveryKey] = attempt + 1
                PlaybackRecoveryRules.trimEldest(recoveryAttempts)
                PlaybackRecoveryRules.trimEldest(recoveryTriedLines)
                recoveryNotice = "播放失败，正在自动重试重新取址…"
                kotlinx.coroutines.delay(PlaybackRecoveryRules.delayMs(action))
                currentCoroutineContext().ensureActive()
                failure = null
                playback.saveProgress(); playback.beginManualSelection(); manual = true
                vm.retryEpisode(item.groupIndex, item.episodeIndex)
            }
            PlaybackRecoveryRules.Action.SWITCH_LINE -> {
                val target = alt ?: run { recoveryNotice = ""; return@LaunchedEffect }
                recoveryTriedLines.getOrPut(recoveryKey) { mutableSetOf() } += item.groupIndex
                recoveryAttempts[recoveryKey] = attempt + 1
                PlaybackRecoveryRules.trimEldest(recoveryAttempts)
                PlaybackRecoveryRules.trimEldest(recoveryTriedLines)
                recoveryNotice = "重试仍失败，正在自动换到「${item.groups[target].name}」线路…"
                kotlinx.coroutines.delay(PlaybackRecoveryRules.delayMs(action))
                currentCoroutineContext().ensureActive()
                failure = null
                select(target, item.episodeIndex)
            }
        }
    }
    val feedback = when {
        session.nextError != null -> "下一集载入失败，可重试或手动选集"
        session.resolvingNext -> "正在准备下一集…"
        recoveryNotice.isNotBlank() -> recoveryNotice
        problem != null -> "播放未就绪，请重试或切换线路"
        resolving -> "正在解析播放地址…"
        playbackState == Player.STATE_ENDED -> "播放已结束"
        playbackState == Player.STATE_BUFFERING ->
            torrentStatus ?: if (audioOnly) "正在缓冲音频…" else "正在缓冲…"
        advanced.audioMode -> "听视频 · 画面已关闭"
        audioOnly -> "音频播放 · 当前媒体没有视频画面"
        !renderedFrame -> "正在等待视频画面…"
        else -> null
    }
    val feedbackLoading = recoveryNotice.isNotBlank() || problem == null && (resolving || session.resolvingNext || playbackState == Player.STATE_BUFFERING ||
        (!renderedFrame && !audioOnly && !advanced.audioMode && playbackState != Player.STATE_ENDED))
    // 加载前/失败遮罩：切集取址、缓冲、出画前都盖海报+阶段文案；
    // 失败（自动恢复已放弃）给人话诊断+重试/一键换线，全屏也不再只有一行小字。
    val overlayStage = PlaybackLoadingRules.stage(
        resolving = resolving, vmStage = loadStage,
        buffering = playbackState == Player.STATE_BUFFERING,
        renderedFrame = renderedFrame, ended = playbackState == Player.STATE_ENDED,
        audioOnly = audioOnly || advanced.audioMode, playing = session.playing)
    val overlayProblem = problem?.takeUnless {
        resolving || recoveryNotice.isNotBlank() ||
            it.startsWith("画中画") || it.startsWith("设置应用失败") }
    val showOverlay = overlayProblem != null || overlayStage != null
    val overlayGroup = if (resolving) targetGroup else item.groupIndex
    val overlayEpisode = if (resolving) targetEpisode else item.episodeIndex
    val altLine = PlaybackLoadingRules.alternativeLines(item.groups, overlayGroup, overlayEpisode).firstOrNull()
    val retryCurrent: () -> Unit = {
        failure = null; recoveryAttempts.remove(recoveryKey); recoveryNotice = ""
        playback.saveProgress(); playback.beginManualSelection(); manual = true
        vm.retryEpisode(overlayGroup, overlayEpisode)
    }
    val resize = when (display.resizeMode) { 1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT }
    Column((if (inline && !pipFullscreen) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
        .background(Color.Transparent)
        .then(if (pipFullscreen || inline) Modifier else Modifier.navigationBarsPadding())) {
        Box(Modifier.fillMaxWidth().then(if (pipFullscreen) Modifier.weight(1f) else Modifier.aspectRatio(16f / 9f)).background(Color.Black)) {
            KernelVideoSurface(playback.kernel, Modifier.fillMaxSize(), resize, advanced)
            if ((!renderedFrame || audioOnly || advanced.audioMode) && !showOverlay) PlayerMediaPlaceholder(item.vod,
                dimmed = controlsVisible, modifier = Modifier.fillMaxSize())
            AndroidView(factory = { ctx -> DanmakuView(ctx).apply { bind(player) } },
                update = { it.bind(player); it.submit(comments)
                    it.configure(display.copy(
                        danmakuSpeed = (display.danmakuSpeed * danmakuAggregate.speed).coerceIn(.5f, 2.5f),
                        danmakuOpacity = (display.danmakuOpacity * danmakuAggregate.opacity).coerceIn(.1f, 1f),
                        danmakuTextSp = (display.danmakuTextSp * danmakuAggregate.fontScale).coerceIn(10f, 36f),
                    ), controlsVisible) },
                onRelease = { it.unbind() }, modifier = Modifier.fillMaxSize())
            val episodeUrls = episodes.map { it.url }
            val previousIndex = PlaybackChainRules.stepPlayable(episodeUrls, item.episodeIndex, -1)
            val nextIndex = PlaybackChainRules.stepPlayable(episodeUrls, item.episodeIndex, 1)
            if (!inPip) PlayerVideoControls(player, item, fullscreen, previousIndex != null,
                nextIndex != null, hold, display,
                onBack = { if (fullscreen) fullscreen = false else onBack() },
                onPrevious = { previousIndex?.let { select(item.groupIndex, it) } },
                onNext = { nextIndex?.let { select(item.groupIndex, it) } },
                onFullscreen = { fullscreen = !fullscreen }, onOptions = { showFunctions = true },
                onDanmaku = { updateDisplay(display.copy(showDanmaku = !display.showDanmaku)) },
                onEpisodes = { showEpisodes = true }, onVisibleChanged = { controlsVisible = it },
                feedback = if (showOverlay) null else feedback, feedbackLoading = feedbackLoading,
                loading = showOverlay,
                centerOverlay = {
                if (showOverlay) PlaybackLoadingOverlay(
                    title = item.title,
                    episodeName = item.groups.getOrNull(overlayGroup)?.episodes
                        ?.getOrNull(overlayEpisode)?.name ?: item.episodeName,
                    lineName = item.groups.getOrNull(overlayGroup)?.name.orEmpty(),
                    posterUrl = item.vod.vodPic,
                    episodeInfo = EpisodeInfoRules.card(
                        episodeName = item.groups.getOrNull(overlayGroup)?.episodes
                            ?.getOrNull(overlayEpisode)?.name ?: item.episodeName,
                        episodeIndex = overlayEpisode,
                        vodOverview = item.vod.vodContent,
                        vodDuration = item.vod.vodDuration,
                        stillFallback = item.vod.vodBackdrop.ifBlank { item.vod.vodPic }),
                    stage = overlayStage,
                    stageOverride = (recoveryNotice.ifBlank { torrentStatus.orEmpty() }).takeIf { it.isNotBlank() && overlayProblem == null },
                    problem = overlayProblem,
                    alternativeLineName = altLine?.let { item.groups[it].name },
                    // 失败态也必须有返回出口（resolving=false 时旧版返回键不可达）
                    onCancel = {
                        if (resolving) { vm.cancelResolve(); playback.endManualSelection(); manual = false; recoveryNotice = "" }
                        else onBack()
                    },
                    onSwitchLine = altLine?.let { alt -> {
                        failure = null; recoveryAttempts.remove(recoveryKey); recoveryNotice = ""
                        select(alt, overlayEpisode)
                    } },
                    onRetry = if (overlayProblem != null) retryCurrent else null,
                    onEpisodes = if (overlayProblem != null) ({ showEpisodes = true }) else null,
                    modifier = Modifier.fillMaxSize())
                },
                onLines = { showEpisodes = true },
                onSubtitle = { updateDisplay(display.copy(showSubtitles = !display.showSubtitles)) },
                subtitlesOn = display.showSubtitles && hasSubtitles,
                progressAlwaysVisible = advanced.progressAlwaysVisible,
                onTimer = { showTimer = true }, onReload = { playback.saveProgress(); playback.beginManualSelection(); manual = true; vm.retryEpisode(item.groupIndex, item.episodeIndex) },
                onSpeed = { showSpeed = true }, onRatio = { updateDisplay(display.copy(resizeMode = (display.resizeMode + 1) % 3)) })
            // 晚安淡出遮罩：最后 15 秒随 goodnightFade 渐渐压黑（不拦截触摸，
            // 还能拖进度/取消定时）；触发后全黑显示晚安，点遮罩关闭提示。
            // 非全屏只盖视频区，信息区不淡；全屏即整屏。
            val goodnightAlpha by animateFloatAsState(
                targetValue = if (session.goodnight) .94f else session.goodnightFade * .85f,
                animationSpec = tween(600), label = "goodnightFade")
            if (goodnightAlpha > .01f) Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = goodnightAlpha))
                    .then(if (session.goodnight)
                        Modifier.clickable { playback.dismissGoodnight() } else Modifier),
                contentAlignment = Alignment.Center) {
                if (session.goodnight) Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("晚安", color = Color.White,
                        style = MaterialTheme.typography.headlineMedium)
                    Text("已为你暂停 · 点任意处关闭提示，按播放继续",
                        color = Color.White.copy(alpha = .75f),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!pipFullscreen && !inline) {
            torrentStatus?.let { status ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .7f)) {
                    Text(status, Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            if (session.nextError != null) Surface(color = MaterialTheme.colorScheme.tertiaryContainer) {
                Row(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page), verticalAlignment = Alignment.CenterVertically) {
                    Text("下一集：${session.nextError}", Modifier.weight(1f), maxLines = 3, style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { playback.retryNext() }) { Text("重试下一集") }
                }
            }
            // 播放失败诊断已在视频遮罩（重试/一键换线）；这里只留画中画/设置类提示。
            if (problem != null && overlayProblem == null) Surface(color = MaterialTheme.colorScheme.errorContainer) {
                Row(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page), verticalAlignment = Alignment.CenterVertically) {
                    Text(problem, Modifier.weight(1f), maxLines = 3, style = MaterialTheme.typography.labelMedium)
                    // 画中画/设置类提示与取址无关：给「关闭」而不是误导的「重试本集」，
                    // 底部条不许无出口地常驻挡信息区。
                    if (problem.startsWith("画中画") || problem.startsWith("设置应用失败")) {
                        TextButton(onClick = { failure = null }) { Text("关闭") }
                    } else {
                        TextButton(onClick = {
                            failure = null; recoveryAttempts.remove(recoveryKey); recoveryNotice = ""
                            playback.saveProgress(); playback.beginManualSelection(); manual = true
                            vm.retryEpisode(item.groupIndex, item.episodeIndex)
                        }) { Text("重试") }
                    }
                }
            }
            PlayerInfoPane(item, item.groupIndex, item.episodeIndex, select, openRecommendation,
                recommendations, vm::retryRecommendations, favorite, { vm.toggleFavorite(item) },
                modifier = Modifier.weight(1f).fillMaxWidth(), recommendationOpening = opening,
                onLoadMoreRecommendations = vm::loadMoreRecommendations, search = search,
                onSearch = { word, scope, selected, quick -> vm.searchSources(word, scope, selected, quick) },
                onSearchMore = vm::searchMore,
                onSearchSourceMore = vm::searchSourceMore, onCancelSearch = vm::cancelSearch,
                onOpenSearchResult = openResult, onRefreshSearchSources = vm::refreshSearchSources,
                showDanmaku = display.showDanmaku,
                onToggleDanmaku = { updateDisplay(display.copy(showDanmaku = !display.showDanmaku)) })
        }
    }
}
private fun Context.videoActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.videoActivity()
    else -> null
}
