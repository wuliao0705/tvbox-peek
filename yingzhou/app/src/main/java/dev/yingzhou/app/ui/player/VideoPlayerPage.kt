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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import coil.compose.AsyncImage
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
internal fun VideoPlayerPage(initial: PlaybackItem, playback: PlaybackService, vm: PlayerViewModel, onBack: () -> Unit, inline: Boolean = false, onFullscreenChange: (Boolean) -> Unit = {}, onOpenDetail: (() -> Unit)? = null,
    // 优化58 路1：返回落应用内悬浮小窗续播（参数为真实视频比例，未出画 null）。
    // 传空表示宿主不提供小窗，返回链退回真退出（onBack 停播）。
    onMinimize: ((Float?) -> Unit)? = null) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    // 优化23：本页不读 session 进度，订抹进度去重流，不被 500ms 节拍整页重组。
    val session by PlaybackService.uiState.collectAsStateWithLifecycle(
        initialValue = dev.yingzhou.app.player.PlaybackStateRules
            .withoutProgress(PlaybackService.state.value))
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
    // 优化59 路C：详情补齐（豆瓣/TMDB）上提到播放页共用一份——
    // 竖屏下半区头部与横屏全屏徽章行同源，不再各 enrich 一遍；
    // 与播放并行加载，失败静默降级为站点数据，不挡起播/选集。
    val titleDetail = dev.yingzhou.app.ui.detail.rememberTitleDetail(
        item.vod, "${item.sourceId}\u0000${item.vodId}")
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
    // 内核小下拉选择态（自动/Media3/MPV/IJK）：落盘首选的镜像，
    // 选中当场切、失败回滚到切换前，不留悬空勾选。
    var kernelSelection by remember { mutableStateOf(
        dev.yingzhou.app.player.kernel.KernelOptionsStore(context)
            .read().preferredKernel) }
    val kernelCapabilities = remember(session.kernelId) {
        dev.yingzhou.app.player.kernel.KernelRegistry.capabilities(context) }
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
    // 优化58 路1 形态枚举替代 fullscreen 布尔：全屏解绑横屏，
    // 竖版视频进竖屏全屏满屏、横版进横屏全屏（PlayerFormRules）。
    var formName by rememberSaveable {
        mutableStateOf(PlayerFormRules.baseForm(inline).name) }
    val form = PlayerFormRules.PlayerForm.entries
        .firstOrNull { it.name == formName } ?: PlayerFormRules.baseForm(inline)
    val fullscreen = form.isFullscreen
    val pipFullscreen = fullscreen || inPip
    var showFunctions by remember { mutableStateOf(false) }
    // 优化23：session 改订抹进度流后不再 500ms 重组，功能面板开着时
    // 定时标签靠这个 15 秒低频节拍刷新（标签只到分钟精度）。
    var timerNowMs by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(showFunctions, session.sleepMode, session.sleepDeadline) {
        if (!showFunctions || session.sleepDeadline <= 0L) return@LaunchedEffect
        while (true) {
            timerNowMs = android.os.SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(15_000L)
        }
    }
    var showSpeed by remember { mutableStateOf(false) }
    var showHold by remember { mutableStateOf(false) }
    var showDecoder by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var autoNext by remember { mutableStateOf(playback.autoNext) }
    var manual by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val selectKernel: (String) -> Unit = { id ->
        val previous = kernelSelection
        kernelSelection = id
        playback.selectKernelSelection(id)
            .onFailure {
                kernelSelection = previous
                failure = "内核切换失败：${it.message ?: it.javaClass.simpleName}，已保持原内核"
            }
    }
    var comments by remember { mutableStateOf(emptyList<DanmakuComment>()) }
    var danmakuStatus by remember { mutableStateOf("弹幕未加载") }
    // 弹幕开关/手动重载的可见提示（反馈条短显）：旧版点弹幕键只有
    // 图标变色，加载失败原因只藏功能面板，用户只知「用不了」。
    var danmakuNotice by remember { mutableStateOf("") }
    val toggleDanmaku: () -> Unit = {
        val turningOn = !display.showDanmaku
        // updateDisplay 在下方声明，此处内联同一逻辑防捕获未初始化。
        display = display.copy(showDanmaku = turningOn); displayStore.write(display)
        danmakuNotice = when {
            !turningOn -> "弹幕已关闭"
            comments.isNotEmpty() -> "弹幕已开启 · ${comments.size} 条"
            else -> "弹幕加载中…"
        }
        // 开启时若还没弹幕（此前关着/加载失败），当场手动重载全预算，
        // 不等自动重试链；结果失败原因经 danmakuNotice 可见提示。
        if (turningOn && comments.isEmpty()) danmakuReload++
    }
    LaunchedEffect(danmakuNotice) {
        if (danmakuNotice.isNotBlank()) {
            kotlinx.coroutines.delay(4_000L)
            danmakuNotice = ""
        }
    }
    var hasSubtitles by remember { mutableStateOf(false) }
    // 轨道表/参数变化计数：功能面板轨道行当前值随真实轨道刷新，
    // 不靠打开面板时的一次性读数冒充当前状态。
    var trackRevision by remember(player) { mutableIntStateOf(0) }
    var renderedFrame by remember(player, item.identity) { mutableStateOf(false) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
    var audioOnly by remember(player, item.identity) { mutableStateOf(false) }
    val activity = remember(context) { context.videoActivity() }
    val updateDisplay: (PlaybackDisplayOptions) -> Unit = { display = it; displayStore.write(it) }
    val updateAdvanced: (PlaybackAdvancedOptions) -> Unit = { advanced = it.normalized(); advancedStore.write(advanced) }
    LaunchedEffect(player, advanced.audioMode) {
        // 适配层 Player 设置轨道参数可能强转失败，只降级不崩播放页。
        runCatching {
            player.trackSelectionParameters = PlaybackTrackSelection.audioMode(player.trackSelectionParameters, advanced.audioMode)
        }.onFailure { e -> AppLog.record("播放", "音频模式应用失败已降级", "WARN",
            detail = "${e.javaClass.name}: ${e.message.orEmpty()}") }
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
    LaunchedEffect(form, activity, inPip) {
        // PiP 期间不强改方向/系统栏，避免与系统小窗打架；退出后按形态恢复。
        // 竖屏全屏藏系统栏但锁竖屏（不跟传感器翻横），横屏全屏才转横。
        if (inPip) return@LaunchedEffect
        activity?.let {
            it.requestedOrientation = when (PlayerFormRules.orientation(form)) {
                PlayerFormRules.Orientation.SENSOR_LANDSCAPE ->
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                PlayerFormRules.Orientation.PORTRAIT ->
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                PlayerFormRules.Orientation.UNSPECIFIED ->
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            val bars = WindowCompat.getInsetsController(it.window, it.window.decorView)
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (PlayerFormRules.hideSystemBars(form)) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    // 返回链在下方 problem/ended 算出后统一挂 BackHandler（落小窗判定要用）。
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
            override fun onTracksChanged(tracks: Tracks) { updateTracks(); trackRevision++ }
            override fun onTrackSelectionParametersChanged(
                parameters: TrackSelectionParameters) { trackRevision++ }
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
    LaunchedEffect(item.sourceId, item.vodId, player) { runCatching { player.setPlaybackSpeed(speed) } }
    // 书签跨集跳转：切集完成（identity 变）后定位到书签秒。
    LaunchedEffect(item.identity) {
        pendingBookmarkSeek?.let { target ->
            pendingBookmarkSeek = null
            playback.kernel.seekTo(target)
        }
    }
    // 弹幕加载只认集身份/弹幕源/手动重载：调控件、拖进度、切倍速、
    // 切内核（player 实例变化）都不重拉弹幕、不清已加载弹幕。
    val currentPlayer by rememberUpdatedState(player)
    LaunchedEffect(item.identity, item.data.danmaku, danmakuReload) {
        failure = null; currentPlayer.setPlaybackSpeed(speed)
        comments = emptyList()
        danmakuStatus = "弹幕加载中…"
        // 首帧让路：旧版进页当场拉弹幕（整集弹幕包+解析），与首
        // 分片抢带宽。等首帧/READY 再拉，最多等 3 秒（播放失败
        // 也不无限拖）；重进已播集 READY 即时命中不延后。手动
        // 重载弹幕（danmakuReload>0）是用户当下意图，不等。
        if (danmakuReload == 0) {
            var waitedMs = 0L
            while (!renderedFrame && currentPlayer.playbackState != Player.STATE_READY && waitedMs < 3_000L) {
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
            // 偏好/配置读取在 try 外：类型损坏只降级无弹幕，不崩播放页。
            val aggregate = runCatching { DanmakuPrefsStore(context).read() }
                .getOrElse { e ->
                    AppLog.record("弹幕", "弹幕偏好读取失败已降级", "WARN",
                        detail = "${e.javaClass.name}: ${e.message.orEmpty()}")
                    DanmakuPrefs()
                }
            // 未配置地址时兜底本机 danmu-api-android 默认口：用户装了
            // 本机服务却没在设置里保存地址时旧版直接不查、静默无弹幕。
            // 已配置（含公网实例）一律用配置值，不覆盖。
            val base = if (aggregate.enabled)
                runCatching { DanmakuConfigStore(context).activeBase() }.getOrDefault("")
                    .ifBlank { DanmuApi.LOCAL_BASE } else ""
            var serviceFailure: String? = null
            if (loaded.isEmpty() && base.isNotBlank()) try {
                val result = DanmakuRepository.loadFromServiceResult(
                    base, item.title, item.episodeName,
                    if (auto) DanmakuStabilityRules.AUTO_BUDGET_MS
                    else DanmakuStabilityRules.SERVICE_BUDGET_MS,
                )
                loaded = result.comments
                serviceFailure = result.failure
                if (loaded.isNotEmpty()) origin = "弹幕服务匹配"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                serviceFailure = DanmuApi.describeFailure(e, base)
                AppLog.record("弹幕", "弹幕服务匹配失败", "ERROR", detail = "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            }
            // 成败看过滤前 loaded：用户过滤/偏移把结果滤空不算加载失败，
            // 不触发重试反复重搜（apply 另有滤空退回完整结果兜底）。
            val retryDelay = if (auto && DanmakuStabilityRules.shouldAutoRetry(
                    retryIndex, loaded.isEmpty(),
                    item.data.danmaku.isNotBlank(), aggregate.enabled, base.isNotBlank(),
                )) DanmakuStabilityRules.autoRetryDelayMs(retryIndex) else null
            statusText = when {
                loaded.isNotEmpty() -> "$origin · ${loaded.size} 条"
                retryDelay != null ->
                    "弹幕加载未成功（${serviceFailure ?: "未匹配到"}），${retryDelay / 1000} 秒后自动重试（${retryIndex + 1}/${DanmakuStabilityRules.AUTO_RETRY_DELAYS_MS.size}）"
                !aggregate.enabled -> "暂无弹幕 · 弹幕聚合已关闭，可在「设置-弹幕设置」开启"
                // 失败原因具体化：连不上/被拒/超时/未匹配分开报，
                // 不再一律「未匹配到」误导排查方向。
                serviceFailure != null -> "暂无弹幕 · $serviceFailure"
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
        // 屏蔽词/类型/重复合并过滤对来源弹幕与服务匹配弹幕都生效
        // （旧版来源弹幕绕过过滤，面板改屏蔽词对它毫无作用）；
        // 密度抽稀/时间偏移/聚合开关只管服务匹配结果，来源弹幕
        // 不因聚合关闭被误杀。
        comments = runCatching {
            if (origin == "弹幕服务匹配") DanmakuPrefsStore(context).read().apply(loaded)
            else DanmakuFilterRules.apply(loaded, DanmakuPrefsStore(context).read().filter)
        }.getOrElse { e ->
            AppLog.record("弹幕", "弹幕过滤失败已降级", "WARN",
                detail = "${e.javaClass.name}: ${e.message.orEmpty()}")
            loaded
        }
        if (loaded.isNotEmpty() && comments.isEmpty()) {
            danmakuStatus = "$statusText · 已被过滤规则全部过滤"
        }
        // 手动重载/点开弹幕键是用户当下意图：失败原因直接可见提示，
        // 不只藏功能面板；自动加载失败仍静默（只进面板+日志）。
        if (!auto && loaded.isEmpty()) danmakuNotice = danmakuStatus
        if (!auto && loaded.isNotEmpty()) danmakuNotice = "弹幕已加载 · ${comments.size} 条"
        // 诊断留痕带片名/集名/服务主机（不记 TOKEN 路径），方便回传定位。
        AppLog.record("弹幕", "弹幕加载完成",
            detail = "$danmakuStatus · ${item.title} ${item.episodeName}" +
                " · 服务 ${DanmakuConfigs.hostOf(DanmakuConfigStore(context).activeBase().ifBlank { DanmuApi.LOCAL_BASE })}")
    }
    LaunchedEffect(display.showSubtitles, player) { runCatching { playback.kernel.setSubtitlesEnabled(display.showSubtitles) } }
    val torrentStatus by dev.yingzhou.app.push.TorrentStatusBus.status.collectAsStateWithLifecycle()
    // 出画后视频尺寸才有效：renderedFrame 翻转时重同步 autoEnter 宽高比。
    LaunchedEffect(session.playing, activity, renderedFrame) {
        runCatching {
            val size = player.videoSize
            activity?.let { PictureInPictureSupport.syncAutoEnter(it, size.width, size.height, session.playing) }
        }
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
    // 面板轨道行当前值：真实轨道表+参数（trackRevision 驱动刷新）。
    val panelTracks = remember(player, trackRevision, session.kernelId) {
        runCatching { player.currentTracks }.getOrDefault(Tracks.EMPTY) }
    val panelTrackParams = remember(player, trackRevision) {
        runCatching { player.trackSelectionParameters }.getOrNull() }
    fun panelTrackLabel(type: Int, automaticLabel: String = "自动"): String {
        val groups = panelTracks.groups.filter { it.type == type }
        val count = groups.sumOf { it.length }
        val selected = groups.firstNotNullOfOrNull { group ->
            (0 until group.length).firstOrNull { group.isTrackSelected(it) }
                ?.let { group.getTrackFormat(it) } }
        val selectedLabel = selected?.let { format ->
            if (type == C.TRACK_TYPE_VIDEO && format.height > 0)
                "${format.height}P · ${format.width}×${format.height}"
            else PlaybackTrackSelection.formatLabel(format) }.orEmpty()
        return FunctionPanelRules.trackStateLabel(session.kernelId, count,
            selectedLabel,
            pinned = panelTrackParams?.overrides?.values?.any { it.type == type } == true,
            disabled = panelTrackParams?.disabledTrackTypes?.contains(type) == true,
            automaticLabel = automaticLabel)
    }
    if (showFunctions) PlaybackFunctionPanel(display, updateDisplay, speed, hold, autoNext,
        onAutoNext = { autoNext = it; playback.autoNext = it },
        onSpeed = { showSpeed = true }, onHoldSpeed = { showHold = true },
        onDecoder = { showDecoder = true },
        subtitlesAvailable = hasSubtitles, onDismiss = { showFunctions = false },
        advanced = advanced, onAdvanced = updateAdvanced,
        orderLabel = session.order.label, timerLabel = PlaybackBehaviorRules.sleepTimerLabel(
            session.sleepMode, session.sleepDeadline, timerNowMs),
        skipLabel = FunctionPanelRules.skipValueLabel(skip.introSeconds, skip.outroSeconds),
        onOrder = { showOrder = true }, onTimer = { showTimer = true }, onSkip = { showSkip = true },
        onReload = { showFunctions = false; failure = null; playback.saveProgress(); playback.beginManualSelection(); manual = true; vm.retryEpisode(item.groupIndex, item.episodeIndex) },
        onReloadDanmaku = { danmakuReload++ }, danmakuStatus = danmakuStatus, onTrack = { trackType = it },
        onSubtitleStyle = { showSubtitleStyle = true }, onInformation = { showInformation = true },
        pipSupported = PictureInPictureSupport.isSupported(context),
        bookmarkLabel = if (bookmarks.isEmpty()) "未添加" else "${bookmarks.size} 个",
        onBookmarks = { showBookmarks = true },
        // 优化07 快捷档：与完整对话框同一生效路径（落盘+内核/服务），一点即生效。
        onSpeedValue = { value ->
            speed = value; prefs.normalSpeed = value
            behaviorStore.saveShowSpeed(item.sourceId, item.vodId, value)
            player.setPlaybackSpeed(value)
        },
        onTimerMinutes = { playback.setSleepTimer(it) },
        onTimerEndOfEpisode = { playback.setSleepTimerEndOfEpisode() },
        onToggleDanmaku = toggleDanmaku,
        timerMinutes = session.sleepMinutes,
        kernelId = session.kernelId, kernelSelection = kernelSelection,
        kernelCapabilities = kernelCapabilities, onSelectKernel = selectKernel,
        subtitleTrackLabel = panelTrackLabel(C.TRACK_TYPE_TEXT),
        audioTrackLabel = panelTrackLabel(C.TRACK_TYPE_AUDIO),
        videoTrackLabel = panelTrackLabel(C.TRACK_TYPE_VIDEO, "自适应"),
        pluginTitle = item.title, pluginEpisode = item.episodeName,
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
        playback::cancelSleepTimer, onDismiss = { showTimer = false },
        currentMinutes = session.sleepMinutes)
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
    if (showInformation) PlaybackInformationDialog(item, player,
        { showInformation = false }, kernelId = session.kernelId,
        bandwidthBps = { playback.kernel.estimatedBandwidthBps() })
    trackType?.let { type -> PlaybackTrackDialog(player, type,
        onDismiss = { trackType = null }, kernelId = session.kernelId,
        onChoiceSaved = { saved ->
            // per-show 记忆：音轨/字幕按剧落盘，视频轨不记（清晰度由自适应决定）。
            if (type == C.TRACK_TYPE_AUDIO || type == C.TRACK_TYPE_TEXT)
                behaviorStore.saveTrackChoice(item.sourceId, item.vodId, type == C.TRACK_TYPE_TEXT, saved)
            // 字幕轨对话框与面板「显示字幕」开关同步：关轨即关开关、
            // 选轨/自动即开开关，不出现开关与实际字幕各说各话。
            if (type == C.TRACK_TYPE_TEXT) updateDisplay(display.copy(
                showSubtitles = saved.mode != TrackMemoryMode.OFF))
        }) }
    if (showSpeed) PlaybackSpeedDialog(speed, false, onApply = {
        speed = it; prefs.normalSpeed = it; behaviorStore.saveShowSpeed(item.sourceId, item.vodId, it); player.setPlaybackSpeed(it); showSpeed = false
    }, onDismiss = { showSpeed = false })
    if (showHold) PlaybackSpeedDialog(hold, true, onApply = {
        hold = it; prefs.holdSpeed = it; showHold = false
    }, onDismiss = { showHold = false })
    if (showDecoder) ExoDecoderDialog(kernelId = session.kernelId, onApply = {
        playback.applyPlaybackOptions().onFailure { failure = "解码与缓冲应用失败：${it.message ?: it.javaClass.simpleName}，已保持原内核继续播放" }
        showDecoder = false
    }, onDismiss = { showDecoder = false })
    val tmdbEpisodeInfos = dev.yingzhou.app.ui.detail
        .rememberTmdbEpisodeInfos(titleDetail, item.vod.vodName)
    if (showEpisodes) EpisodeSheetHost(onDismiss = { showEpisodes = false }) {
        // 优化58 路3：与详情全部选集同一宿主+同一面板（剧照卡网格/
        // 紧凑密度/分段/倒序）；竖屏底部弹层可拖拽，横屏右抽屉。
        PlayerEpisodePanel(item.groups, item.groupIndex, item.episodeIndex,
            onSelect = { group, episode -> select(group, episode); showEpisodes = false },
            onClose = { showEpisodes = false }, modifier = Modifier.fillMaxSize(),
            // 空线路恢复键真接线：关弹层并重新取当前集链。
            onReload = { showEpisodes = false; failure = null
                playback.saveProgress(); playback.beginManualSelection(); manual = true
                vm.retryEpisode(item.groupIndex, item.episodeIndex) },
            title = item.vod.vodName,
            posterUrl = item.vod.vodBackdrop.ifBlank { item.vod.vodPic },
            episodeInfos = tmdbEpisodeInfos.infos,
            episodeInfoNote = tmdbEpisodeInfos.note,
            form = dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring.formFor(
                item.vod.typeName, item.vod.vodClass, item.vod.contentType,
                item.vod.vodRemarks, item.sourceKind))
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
                recoveryNotice = "播放失败，正在自动重试…"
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
        danmakuNotice.isNotBlank() -> danmakuNotice
        problem != null -> "播放未就绪，请重试或切换线路"
        resolving -> "正在加载…"
        playbackState == Player.STATE_ENDED -> "播放已结束"
        playbackState == Player.STATE_BUFFERING ->
            torrentStatus ?: "正在加载…"
        advanced.audioMode -> "听视频 · 画面已关闭"
        audioOnly -> "音频播放 · 当前媒体没有视频画面"
        !renderedFrame -> "正在加载…"
        else -> null
    }
    val feedbackLoading = recoveryNotice.isNotBlank() || problem == null && (resolving || session.resolvingNext || playbackState == Player.STATE_BUFFERING ||
        (!renderedFrame && !audioOnly && !advanced.audioMode && playbackState != Player.STATE_ENDED))
    // 加载前/失败遮罩：起播未出画前盖简洁加载（不展示流程阶段）；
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
    // 优化10：竖屏短剧容器适配——旧固定 16:9 让 9:16 视频左右大黑边。
    // 按真实视频比例定容器：横屏剧保持 16:9 不变；竖屏收到 4:5 上限
    // （全宽 9:16 会把详情顶出屏外），剩余边区由模糊氛围层溶接；
    // 比例切换带动画，出画前先 16:9 不跳版。控件高度只增不减不挤爆。
    val rawVideoSize = player.videoSize
    val videoAspect = if (renderedFrame && rawVideoSize.width > 0 && rawVideoSize.height > 0)
        rawVideoSize.width.toFloat() / rawVideoSize.height.toFloat() else null
    // 优化58 路1：4:5 封顶只在内联/分屏档生效；全屏档容器满屏，
    // 竖版视频不再被压扁留边（containerAspect 纯规则）。
    val targetAspect = PlayerFormRules.containerAspect(form, videoAspect)
    // 优化17：比例动画值只在测量阶段读。此前 `by` 在组合阶段读，420ms
    // 动画逐帧重组整个播放页（含弹幕 AndroidView update 重跑）。
    val containerAspect = animateFloatAsState(
        targetValue = targetAspect, animationSpec = tween(420),
        label = "videoContainerAspect")
    // 优化58 路1 返回链：关面板 > 退全屏 > 落悬浮小窗续播 > 真退出停播。
    // 失败/播完不落小窗（canMinimize），顶栏返回键与系统返回同一条链。
    val canMini = onMinimize != null && PlayerFormRules.canMinimize(
        form = form,
        hasItem = session.item != null,
        ended = playbackState == Player.STATE_ENDED,
        hasProblem = overlayProblem != null)
    val handleBack: () -> Unit = {
        when (PlayerFormRules.backAction(
            form, panelOpen = showFunctions || showEpisodes, canMini = canMini)) {
            PlayerFormRules.BackAction.CLOSE_PANEL ->
                if (showFunctions) showFunctions = false else showEpisodes = false
            PlayerFormRules.BackAction.EXIT_FULLSCREEN ->
                formName = PlayerFormRules.baseForm(inline).name
            PlayerFormRules.BackAction.TO_MINI -> onMinimize?.invoke(videoAspect)
            PlayerFormRules.BackAction.EXIT -> onBack()
        }
    }
    BackHandler(enabled = !inPip) { handleBack() }
    val toggleFullscreen: () -> Unit = {
        formName = PlayerFormRules.toggleFullscreen(form, inline, videoAspect).name
    }
    // 优化59 路C 横屏全屏沉浸徽章行：豆瓣/TMDB 评分 + 画质 +
    // 编码 + 当前线路，只在横屏全屏摆（竖屏下半区头部已有徽章）。
    // 外部评分门与 PlayerOverview 同口径（形态可信才露外部来源分）。
    val immersiveBadges = if (PlayerImmersiveBadgeRules.visibleIn(form)) {
        val skeletonForm = dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring.formFor(
            item.vod.typeName, item.vod.vodClass, item.vod.contentType,
            item.vod.vodRemarks, item.sourceKind,
            metadataTrusted = titleDetail.tmdbId > 0 &&
                !dev.yingzhou.app.recommendation.TitleDetailRules.shouldSkipTmdbMatch(
                    item.vod.typeName, item.vod.vodClass,
                    item.vod.contentType, item.vod.vodRemarks))
        PlayerImmersiveBadgeRules.build(
            ratings = titleDetail.ratings,
            showExternal = dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring
                .showsExternalMetadata(skeletonForm),
            qualitySources = listOf(
                item.vod.vodRemarks, item.vod.typeName, item.vod.vodName,
                item.vod.vodLang, item.vod.vodClass,
                item.groups.getOrNull(item.groupIndex)?.name.orEmpty(),
                episodes.getOrNull(item.episodeIndex)?.name.orEmpty()),
            area = titleDetail.area.ifBlank { item.vod.vodArea },
            videoWidth = if (renderedFrame) rawVideoSize.width else 0,
            videoHeight = if (renderedFrame) rawVideoSize.height else 0,
            lineName = item.groups.getOrNull(item.groupIndex)?.name.orEmpty(),
        )
    } else emptyList()
    Column((if (inline && !pipFullscreen) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
        .background(Color.Transparent)
        .then(if (pipFullscreen || inline) Modifier else Modifier.navigationBarsPadding())) {
        Box(Modifier.fillMaxWidth().then(if (pipFullscreen) Modifier.weight(1f) else Modifier.layout { measurable, constraints ->
            val width = constraints.maxWidth
            val height = (width / containerAspect.value.coerceAtLeast(.1f)).roundToInt()
                .coerceIn(constraints.minHeight, constraints.maxHeight)
            val placeable = measurable.measure(Constraints.fixed(width, height))
            layout(width, height) { placeable.place(0, 0) }
        }).background(Color.Black)) {
            // 优化05：竖屏容器固定 16:9（控件需要这个高度），宽银幕
            // （如 1920×800）FIT 上下黑边曾被看成播放区与详情之间的
            // 黑色空隙。黑边区垫模糊背景图+渐变溶接下方详情头图，
            // 视频面遮罩同步透明；全屏/PiP 保持纯黑影院黑边。
            if (!inPip && form != PlayerFormRules.PlayerForm.LANDSCAPE_FULLSCREEN) {
                val ambient = item.vod.vodBackdrop.ifBlank { item.vod.vodPic }
                // 优化17：模糊氛围底只解码 160px 小图（同轮播口径）。此前
                // 裸 AsyncImage 按播放区全尺寸解码再 blur(28.dp)，解码与
                // 模糊都按大图算，起播期与视频解码抢资源。
                val ambientContext = LocalContext.current
                val ambientModel = remember(ambientContext, ambient) {
                    if (ambient.isBlank()) null else dev.yingzhou.app.ui.imaging.CoverUrl.request(
                        ambientContext, ambient, targetPx = 160)
                }
                if (ambientModel != null) AsyncImage(
                    ambientModel, contentDescription = null,
                    contentScale = ContentScale.Crop, alpha = .72f,
                    modifier = Modifier.fillMaxSize().blur(28.dp))
                else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f),
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .8f)))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = .30f),
                    .5f to Color.Black.copy(alpha = .42f),
                    1f to Color.Black.copy(alpha = .72f))))
            }
            KernelVideoSurface(playback.kernel, Modifier.fillMaxSize(), resize, advanced,
                transparentShutter = !inPip && form != PlayerFormRules.PlayerForm.LANDSCAPE_FULLSCREEN)
            // 直达播放：加载/切线期间海报垫在视频区，小指示浮在上面，
            // 不再被整块黑遮罩盖住（失败面板半透明同样垫海报）。
            if (!renderedFrame || audioOnly || advanced.audioMode) PlayerMediaPlaceholder(item.vod,
                dimmed = controlsVisible, modifier = Modifier.fillMaxSize())
            AndroidView(factory = { ctx -> DanmakuView(ctx).apply { bind(player) } },
                update = { it.bind(player); it.submit(comments)
                    it.configure(display.copy(
                        danmakuSpeed = (display.danmakuSpeed * danmakuAggregate.speed).coerceIn(.5f, 2.5f),
                        danmakuOpacity = (display.danmakuOpacity * danmakuAggregate.opacity).coerceIn(.1f, 1f),
                        danmakuTextSp = (display.danmakuTextSp * danmakuAggregate.fontScale).coerceIn(10f, 36f),
                    )) },
                onRelease = { it.unbind() }, modifier = Modifier.fillMaxSize())
            // 长剧数百集：url 表只在选集表变时重建，不随每次重组全量 map。
            val episodeUrls = remember(episodes) { episodes.map { it.url } }
            val previousIndex = PlaybackChainRules.stepPlayable(episodeUrls, item.episodeIndex, -1)
            val nextIndex = PlaybackChainRules.stepPlayable(episodeUrls, item.episodeIndex, 1)
            if (!inPip) PlayerVideoControls(player, item, fullscreen, previousIndex != null,
                nextIndex != null, hold, display,
                onBack = handleBack,
                onPrevious = { previousIndex?.let { select(item.groupIndex, it) } },
                onNext = { nextIndex?.let { select(item.groupIndex, it) } },
                onFullscreen = toggleFullscreen, onOptions = { showFunctions = true },
                kernelId = session.kernelId, kernelSelection = kernelSelection,
        kernelCapabilities = kernelCapabilities, onSelectKernel = selectKernel,
                onInfo = { showInformation = true },
                immersiveBadges = immersiveBadges,
                onEpisodes = { showEpisodes = true }, onVisibleChanged = { controlsVisible = it },
                feedback = if (showOverlay) null else feedback, feedbackLoading = feedbackLoading,
                loading = showOverlay,
                centerOverlay = {
                if (showOverlay) PlaybackLoadingOverlay(
                    title = item.title,
                    episodeName = item.groups.getOrNull(overlayGroup)?.episodes
                        ?.getOrNull(overlayEpisode)?.name ?: item.episodeName,
                    lineName = item.groups.getOrNull(overlayGroup)?.name.orEmpty(),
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
                onSubtitle = { updateDisplay(display.copy(showSubtitles = !display.showSubtitles)) },
                onAudioTrack = { trackType = C.TRACK_TYPE_AUDIO },
                subtitlesOn = display.showSubtitles && hasSubtitles,
                subtitlesAvailable = hasSubtitles,
                progressAlwaysVisible = advanced.progressAlwaysVisible,
                onSpeed = { showSpeed = true }, currentSpeed = speed,
                onTimer = { showTimer = true },
                timerLabel = PlaybackBehaviorRules.sleepTimerLabel(
                    session.sleepMode, session.sleepDeadline, timerNowMs),
                onRatio = { updateDisplay(display.copy(
                    resizeMode = (display.resizeMode + 1) % 3)) },
                ratioLabel = FunctionPanelRules.ratioLabel(display.resizeMode),
                onDanmaku = toggleDanmaku, danmakuOn = display.showDanmaku,
                fullscreenDescription = when {
                    form == PlayerFormRules.PlayerForm.PORTRAIT_FULLSCREEN -> "退出竖屏全屏"
                    form == PlayerFormRules.PlayerForm.LANDSCAPE_FULLSCREEN -> "退出横屏全屏"
                    PlayerFormRules.isPortraitVideo(videoAspect) -> "竖屏全屏"
                    else -> "横屏全屏"
                })
        }
        if (PlayerFormRules.showInfoPane(form) && !inPip) {
            // 下半区提示条（优化41）：内嵌圆角条与下方内容同边距，
            // 不再全宽色带横切页面；提示与详情层级分开。
            val noticeShape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
            val noticeModifier = Modifier.fillMaxWidth()
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)
                .padding(top = 8.dp)
            torrentStatus?.let { status ->
                Surface(noticeModifier, shape = noticeShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .7f)) {
                    Text(status, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            if (session.nextError != null) Surface(noticeModifier, shape = noticeShape,
                color = MaterialTheme.colorScheme.tertiaryContainer) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("下一集：${session.nextError}", Modifier.weight(1f), maxLines = 3, style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { playback.retryNext() }) { Text("重试下一集") }
                }
            }
            // 播放失败诊断已在视频遮罩（重试/一键换线）；这里只留画中画/设置类提示。
            if (problem != null && overlayProblem == null) Surface(noticeModifier, shape = noticeShape,
                color = MaterialTheme.colorScheme.errorContainer) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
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
            PlayerInfoPane(item, titleDetail, item.groupIndex, item.episodeIndex, select, openRecommendation,
                recommendations, vm::retryRecommendations, favorite, { vm.toggleFavorite(item) },
                modifier = Modifier.weight(1f).fillMaxWidth(), recommendationOpening = opening,
                onLoadMoreRecommendations = vm::loadMoreRecommendations, search = search,
                onSearch = { word, scope, selected, quick -> vm.searchSources(word, scope, selected, quick) },
                onSearchMore = vm::searchMore,
                onSearchSourceMore = vm::searchSourcesMore, onCancelSearch = vm::cancelSearch,
                onOpenSearchResult = openResult, onRefreshSearchSources = vm::refreshSearchSources,
                onOpenDetail = onOpenDetail, episodeInfos = tmdbEpisodeInfos)
        }
    }
}
private fun Context.videoActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.videoActivity()
    else -> null
}
