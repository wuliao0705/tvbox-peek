package dev.yingzhou.app.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import dev.yingzhou.app.player.kernel.KernelRegistry
import dev.yingzhou.app.player.kernel.KernelOptionsStore
import dev.yingzhou.app.player.advanced.*
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.*
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.MainActivity
import dev.yingzhou.app.data.LibraryStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The only active renderer owner. Activity/view destruction never stops this service. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    lateinit var kernel: VideoKernel
        private set
    private lateinit var session: MediaSession
    // A SupervisorJob isolates siblings but does not consume failures of root launches.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate +
        CoroutineExceptionHandler { _, _ -> warn("播放任务异常") })

    private fun warn(stage: String) {
        runCatching { dev.yingzhou.app.diagnostics.AppLog.record("播放", stage, "WARN") }
    }

    // For independent, non-suspending side effects only. Never log provider exception text.
    private inline fun guarded(stage: String, block: () -> Unit) {
        try { block() } catch (_: Throwable) { warn(stage) }
    }
    private val localBinder = LocalBinder()
    private var current: PlaybackItem? = null
    private var nextJob: Job? = null
    private var activeTrace = 0L
    private var pendingTrace = 0L
    private fun trace(stage: String, id: Long = activeTrace, text: String = "", level: String = "INFO") {
        runCatching { dev.yingzhou.app.diagnostics.SessionDiagnostics.stage(stage, id, text, level) }
    }
    private var generation = 0L
    // The exact accepted instance binds the failure to this episode AND lease.
    private var failedNext: PlaybackItem? = null
    private var handlingEnd = false
    private var skipCache: SkipSegments? = null
    private var savedPosition = -1L
    private var savedDuration = -1L

    private fun cancelNext() {
        generation++
        failedNext = null
        val pending = nextJob
        if (pending != null && pendingTrace > 0L) trace("取消待播请求", pendingTrace)
        pendingTrace = 0
        nextJob = null
        pending?.cancel()
    }

    private fun releaseSource(key: String) {
        if (key.isNotBlank() && key != current?.sourceKey)
            guarded("释放播放源失败") { PlaybackSource.release(key) }
    }
    private var rendererRevision = 0L
    var order: PlaybackOrder = PlaybackOrder.SEQUENTIAL
        private set
    var autoNext: Boolean
        get() = order == PlaybackOrder.SEQUENTIAL
        set(value) { setPlaybackOrder(if (value) PlaybackOrder.SEQUENTIAL else PlaybackOrder.PAUSE_AT_END) }
    var sleepDeadline: Long = 0L
        private set
    private var introApplied: PlaybackIdentity? = null
    private var outroApplied: PlaybackIdentity? = null
    // A result arriving after timer expiry must stay paused until an explicit play/selection.
    private var sleepExpired = false
    // External transport intent must supersede a lifecycle pause even if already paused.
    internal var transportRevision = 0L
        private set
    internal fun mayResumeDrama(): Boolean {
        if (destroyed) return false
        expireSleep()
        val player = kernel.exoPlayer()
        return !sleepExpired && !player.playWhenReady && player.playerError == null &&
            player.playbackState in setOf(Player.STATE_READY, Player.STATE_BUFFERING)
    }
    fun setPlaybackOrder(value: PlaybackOrder) {
        if (value == order || destroyed) return
        order = value
        cancelNext()
        guarded("保存播放顺序失败") { PlaybackBehaviorPreferences(this).order = value }
        publish()
    }
    fun setSleepTimer(minutes: Int) {
        sleepExpired = false
        sleepDeadline = PlaybackBehaviorRules.timerDeadlineMs(SystemClock.elapsedRealtime(), minutes) ?: 0L
        publish()
    }
    fun cancelSleepTimer() { sleepDeadline = 0L; sleepExpired = false; publish() }
    fun updateSkip(value: SkipSegments) {
        val item = current ?: return
        skipCache = value.normalized()
        guarded("保存跳过设置失败") { PlaybackBehaviorPreferences(this).saveSkip(item.sourceId, item.vodId, value) }
        introApplied = null; outroApplied = null
    }
    private fun skipFor(item: PlaybackItem): SkipSegments = skipCache ?:
        PlaybackBehaviorPreferences(this).skip(item.sourceId, item.vodId).also { skipCache = it }

    private fun expireSleep() {
        if (sleepDeadline <= 0L || SystemClock.elapsedRealtime() < sleepDeadline) return
        sleepDeadline = 0L
        sleepExpired = true
        transportRevision++
        cancelNext()
        guarded("定时暂停失败") { kernel.pause() }
        saveProgress()
        publish()
    }

    private var manualSelection = false
    fun beginManualSelection() {
        sleepExpired = false
        manualSelection = true
        cancelNext()
        publish()
    }
    fun endManualSelection() { manualSelection = false }
    private var transitioning = false
    private var destroyed = false
    val isStopped: Boolean get() = destroyed
    private var serviceListener: Player.Listener? = null
    private var switchTimeout: Job? = null
    private var switchError: String? = null
    // 15 播放打点/卡顿监测：accept→READY 记起播耗时；BUFFERING 超 8s
    // 记性能日志并提示换线（不自动换线打断用户判断）；网络错误自动重试一次。
    private var bufferingSinceMs = 0L
    private var stallJob: Job? = null
    private var stallHint: String? = null
    private var networkRetryJob: Job? = null
    private var networkRetriedIdentity: Any? = null
    private var playGeneration = 0L
    private var perfPlayToken = 0L

    /** 结束一轮缓冲监测（READY/错误/切集/停止共用，防跨集误报）。 */
    private fun endStallWatch(recordRecovery: Boolean) {
        if (recordRecovery && bufferingSinceMs > 0L) {
            val stalled = SystemClock.elapsedRealtime() - bufferingSinceMs
            if (stalled >= 2_000L) dev.yingzhou.app.diagnostics.PerfTrace.record(
                "播放卡顿恢复", stalled, "第 ${(current?.episodeIndex ?: 0) + 1} 集")
        }
        bufferingSinceMs = 0L
        stallJob?.cancel(); stallJob = null
        if (stallHint != null) { stallHint = null; publish() }
    }
    private data class Rollback(val old: VideoKernel, val item: PlaybackItem, val position: Long,
        val speed: Float, val playing: Boolean)
    private var rollback: Rollback? = null

    inner class LocalBinder : Binder() { val service: PlaybackService get() = this@PlaybackService }

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        order = PlaybackBehaviorPreferences(this).order
        val options = KernelOptionsStore(this).read()
        kernel = runCatching { KernelRegistry.create(this, options.preferredKernel, options) }
            .getOrElse { switchError = "默认内核不可用，已使用 Exo"; ExoKernel(this, options) }
        val activity = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .setAction(ACTION_OPEN), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = CommandButton.Builder(CommandButton.ICON_STOP)
            .setDisplayName("停止播放").setSessionCommand(SessionCommand(ACTION_STOP, Bundle.EMPTY)).build()
        session = MediaSession.Builder(this, kernel.exoPlayer()).setSessionActivity(activity)
            .setMediaButtonPreferences(listOf(stop))
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    // The service is private. Only our process and trusted system media controls may connect.
                    if (controller.packageName != packageName && !controller.isTrusted)
                        return MediaSession.ConnectionResult.reject()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                            .add(SessionCommand(ACTION_STOP, Bundle.EMPTY)).build()).build()
                }
                override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo,
                    command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                    if (command.customAction != ACTION_STOP) return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
                    stopPlayback()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                @Suppress("DEPRECATION")
                override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, command: Int): Int {
                    if (command == Player.COMMAND_PLAY_PAUSE) transportRevision++
                    if (command == Player.COMMAND_STOP) {
                        stopPlayback()
                        return SessionResult.RESULT_INFO_SKIPPED
                    }
                    return SessionResult.RESULT_SUCCESS
                }
            }).build()
        addSession(session)
        bindListener(kernel)
        publish()
        scope.launch {
            var ticks = 0
            while (isActive) {
                delay(500)
                guarded("检查定时器失败") { expireSleep() }
                guarded("应用跳过设置失败") { applySkipSegments() }
                if (++ticks % 10 == 0) saveProgress()
                publish()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == ACTION_BIND_LOCAL) localBinder else super.onBind(intent)

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (destroyed) return START_NOT_STICKY
        val key = intent?.getParcelableExtra<android.view.KeyEvent>(Intent.EXTRA_KEY_EVENT)
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON && key?.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_STOP) {
            stopPlayback()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> stopPlayback()
            ACTION_TOGGLE -> if (current != null) {
                transportRevision++
                if (kernel.exoPlayer().playWhenReady) kernel.pause() else kernel.play()
            }
            else -> super.onStartCommand(intent, flags, startId)
        }
        // No surprise restart after OS/user termination, no boot/media-button resurrection.
        return START_NOT_STICKY
    }

    /** Reattach keeps the existing decoder, resolved URL, position, speed and pause state. */
    fun accept(item: PlaybackItem, force: Boolean = false): Boolean {
        check(!destroyed) { "播放服务已停止，请重新打开内容页" }
        // A UI reattach during native preparation is not confirmation that the
        // new renderer is READY; keep its rollback renderer until that event.
        if (!force && current?.identity == item.identity && current?.data == item.data &&
            current?.sourceKey == item.sourceKey && kernel.exoPlayer().playbackState != Player.STATE_IDLE &&
            kernel.exoPlayer().playerError == null) {
            manualSelection = false
            return false
        }
        expireSleep()
        playGeneration++
        networkRetryJob?.cancel(); networkRetryJob = null
        networkRetriedIdentity = null
        endStallWatch(recordRecovery = false)
        finishSwitch()
        if (nextJob != null) cancelNext()
        saveProgress()
        val old = current
        val request = pendingTrace.takeIf { it > 0 } ?: dev.yingzhou.app.diagnostics.SessionDiagnostics.request()
        trace("准备播放器", request, "第 ${item.episodeIndex + 1} 集 · ${item.sourceKind}")
        perfPlayToken = dev.yingzhou.app.diagnostics.PerfTrace.begin("playback-start")
        // Until prepare succeeds the caller owns the candidate, not the service.
        transitioning = true
        try { kernel.prepare(item.data, item.identity.toString(), item.title, item.episodeName, item.resumeMs) }
        catch (e: Throwable) { trace("播放器准备失败", request, e.javaClass.simpleName, "ERROR"); throw e }
        finally { transitioning = false }
        activeTrace = request
        current = item
        // No side effect below may turn a completed handoff into a caller-side release.
        cancelNext()
        switchError = null
        manualSelection = false
        if (old?.sourceId != item.sourceId || old.vodId != item.vodId) skipCache = null
        introApplied = null; outroApplied = null
        savedPosition = -1L; savedDuration = -1L
        releaseSource(old?.sourceKey.orEmpty())
        trace("播放交接完成", text = "第 ${item.episodeIndex + 1} 集")
        guarded("写入播放历史失败") { commitHistory(item) }
        // Only promote the initial binding. Auto-next is already running in this service.
        if (old == null) guarded("系统限制启动播放服务") {
            startService(Intent(this, PlaybackService::class.java))
        }
        try { if (sleepExpired) kernel.pause() else kernel.play() }
        catch (_: Throwable) { switchError = "播放器启动失败，请重新加载" }
        publish()
        return true
    }

    private fun bindListener(target: VideoKernel) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (kernel === target && !destroyed && !transitioning &&
                    (playWhenReady || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)) transportRevision++
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (kernel !== target || destroyed || transitioning) return
                if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                    if (player.playWhenReady) sleepExpired = false
                    else if (nextJob != null) cancelNext()
                }
                publish()
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) || events.contains(Player.EVENT_POSITION_DISCONTINUITY)) {
                    if (!player.playWhenReady || SystemClock.elapsedRealtime() - lastSaveMs >= 1000L) saveProgress()
                }
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (kernel !== target || destroyed || transitioning || manualSelection || reason != Player.DISCONTINUITY_REASON_SEEK) return
                val item = current ?: return
                if (nextJob == null && failedNext == null && outroApplied != item.identity) return
                val duration = kernel.durationMs
                if (duration > 0L && !PlaybackBehaviorRules.outroReached(newPosition.positionMs, duration, skipFor(item))) {
                    trace("用户回拖 · 取消待播", pendingTrace, "位置 ${newPosition.positionMs / 1000}s")
                    outroApplied = null
                    cancelNext()
                    publish()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (kernel !== target || destroyed) return
                cancelNext()
                // 15 断线重连：网络类错误自动重试一次（同集同位置），
                // 第二次失败走原错误提示，不无限重试。
                val item = current
                val networkError = error.errorCode in setOf(
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                )
                if (networkError && item != null && rollback == null &&
                    networkRetriedIdentity != item.identity) {
                    networkRetriedIdentity = item.identity
                    val generation = playGeneration
                    val targetKernel = kernel
                    trace("网络错误自动重试", text = error.javaClass.simpleName)
                    networkRetryJob?.cancel()
                    networkRetryJob = scope.launch {
                        delay(1_000)
                        if (!destroyed && generation == playGeneration &&
                            current === item && kernel === targetKernel && rollback == null &&
                            kernel.exoPlayer().playWhenReady) {
                            guarded("自动重试失败") {
                                kernel.prepare(item.data, item.identity.toString(),
                                    item.title, item.episodeName, kernel.positionMs)
                                kernel.play()
                            }
                            publish()
                        }
                    }
                    return
                }
                endStallWatch(recordRecovery = false)
                trace("播放内核错误", text = error.javaClass.simpleName, level = "ERROR")
                if (rollback != null) restoreSwitch("新内核打开失败，已恢复原内核") else publish()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (kernel !== target || destroyed || transitioning) return
                if (state == Player.STATE_READY) {
                    finishSwitch(); trace("播放器就绪")
                    dev.yingzhou.app.diagnostics.PerfTrace.end(
                        "playback-start", perfPlayToken, "播放器就绪",
                        "第 ${(current?.episodeIndex ?: 0) + 1} 集")
                    endStallWatch(recordRecovery = true)
                }
                if (state == Player.STATE_BUFFERING && bufferingSinceMs == 0L) {
                    bufferingSinceMs = SystemClock.elapsedRealtime()
                    stallJob?.cancel()
                    val generation = playGeneration
                    val targetKernel = kernel
                    stallJob = scope.launch {
                        delay(8_000)
                        if (!destroyed && generation == playGeneration &&
                            kernel === targetKernel && bufferingSinceMs > 0L &&
                            kernel.exoPlayer().playbackState == Player.STATE_BUFFERING) {
                            dev.yingzhou.app.diagnostics.PerfTrace.record(
                                "播放卡顿超8秒", SystemClock.elapsedRealtime() - bufferingSinceMs)
                            stallHint = "缓冲较久，可尝试换线或降低清晰度"
                            publish()
                        }
                    }
                }
                if (state == Player.STATE_ENDED) guarded("处理播放结束失败") {
                    if (target.exoPlayer().playbackState == Player.STATE_ENDED) advanceAtEnd()
                }
            }
        }
        serviceListener = listener
        target.exoPlayer().addListener(listener)
    }

    private fun rebind(target: VideoKernel) {
        serviceListener?.let { kernel.exoPlayer().removeListener(it) }
        kernel = target
        rendererRevision++
        session.setPlayer(target.exoPlayer())
        bindListener(target)
    }

    /** Starts prepare synchronously. Async failure/timeout restores the exact original item. */
    fun applyPlaybackOptions(): Result<Unit> = switchKernel("exo", true)

    fun switchKernel(id: String, recreate: Boolean = false): Result<Unit> = runCatching {
        check(!destroyed) { "播放服务已停止" }
        check(android.os.Looper.myLooper() == mainLooper) { "请在主线程切换内核" }
        val targetId = if (id == "exo-media3") "exo" else id
        if (kernel.id == targetId && !recreate) return@runCatching
        check(rollback == null) { "内核正在准备，请稍后重试" }
        val option = KernelOptionsStore(this).read()
        val capability = KernelRegistry.capabilities(this).firstOrNull { it.id == targetId }
        require(capability?.available == true) { "内核库未就绪或无法加载" }
        cancelNext()
        val old = kernel
        val item = current
        val position = old.positionMs.coerceAtLeast(0)
        val speed = old.exoPlayer().playbackParameters.speed
        val playing = old.exoPlayer().playWhenReady
        saveProgress()
        // Stop the old decoder before creating the new one; retained object is idle rollback only.
        transitioning = true
        var next: VideoKernel? = null
        try {
            // The old view keeps its Surface reference while idle. If creation
            // fails before rebind, preparing the same renderer restores its image.
            old.pause(); old.stop()
            next = KernelRegistry.create(this, targetId, option)
            if (item != null) rollback = Rollback(old, item, position, speed, playing)
            rebind(next)
            next.exoPlayer().setPlaybackSpeed(speed)
            if (item != null) {
                next.prepare(item.data, item.identity.toString(), item.title, item.episodeName, position)
                if (playing) next.play() else next.pause()
                switchTimeout = scope.launch { delay(25000); if (rollback != null) restoreSwitch("新内核准备超时，已恢复原内核") }
            } else old.release()
            switchError = null
        } catch (e: Throwable) {
            if (kernel !== old) rebind(old)
            next?.let { runCatching { it.release() } }
            rollback = null
            if (item != null) {
                old.exoPlayer().setPlaybackSpeed(speed)
                old.prepare(item.data, item.identity.toString(), item.title, item.episodeName, position)
                if (playing) old.play() else old.pause()
            }
            throw e
        } finally { transitioning = false; publish() }
    }

    private fun finishSwitch() {
        switchTimeout?.cancel(); switchTimeout = null
        val saved = rollback ?: return
        rollback = null
        runCatching { saved.old.release() }
    }

    private fun restoreSwitch(message: String) {
        val saved = rollback ?: return
        rollback = null
        switchTimeout?.cancel(); switchTimeout = null
        transitioning = true
        val failed = kernel
        try {
            failed.pause(); failed.stop(); failed.attachSurface(null)
            rebind(saved.old)
            failed.release()
            current = saved.item
            kernel.exoPlayer().setPlaybackSpeed(saved.speed)
            kernel.prepare(saved.item.data, saved.item.identity.toString(), saved.item.title, saved.item.episodeName, saved.position)
            if (saved.playing && !sleepExpired) kernel.play() else kernel.pause()
            switchError = message
        } catch (_: Throwable) { switchError = "$message；恢复失败，请重新打开播放" }
        finally { transitioning = false; publish() }
    }

    fun activeItem(): PlaybackItem? = current

    private fun commitHistory(item: PlaybackItem) {
        val library = AppGraph.library
        synchronized(library) {
            val old = library.findHistory(item.sourceId, item.vodId)
            library.upsertHistory(LibraryStore.HistoryEntry(sourceId = item.sourceId, vodId = item.vodId,
                vodName = item.title, vodPic = item.vod.vodPic, vodRemarks = item.vod.vodRemarks,
                typeName = item.vod.typeName, groupIndex = item.groupIndex, episodeIndex = item.episodeIndex,
                episodeName = item.episodeName, episodeUrl = item.episodeToken, positionMs = kernel.positionMs,
                durationMs = if (old?.episodeUrl == item.episodeToken) old.durationMs else 0))
        }
        AppGraph.settings.lastPlayLine = item.groups.getOrNull(item.groupIndex)?.name.orEmpty()
    }

    private var lastSaveMs = -1000L
    fun saveProgress() {
        if (destroyed || transitioning) return
        val item = current ?: return
        guarded("保存播放进度失败") {
            val pos = kernel.positionMs.coerceAtLeast(0)
            val duration = kernel.durationMs
            if (pos == savedPosition && duration == savedDuration) return
            val library = AppGraph.library
            synchronized(library) {
                val old = library.findHistory(item.sourceId, item.vodId) ?: return
                if (old.episodeUrl != item.episodeToken || old.groupIndex != item.groupIndex || old.episodeIndex != item.episodeIndex) return
                library.updateProgress(item.sourceId, item.vodId, pos, duration.takeIf { it > 0 } ?: old.durationMs, item.groupIndex, item.episodeIndex)
                savedPosition = pos; savedDuration = duration
                lastSaveMs = SystemClock.elapsedRealtime()
            }
        }
    }

    private fun applySkipSegments() {
        if (manualSelection || transitioning || destroyed || sleepExpired || kernel.exoPlayer().playbackState != Player.STATE_READY) return
        val item = current ?: return
        val skip = skipFor(item)
        val duration = kernel.durationMs
        if (introApplied != item.identity && duration > 0L) {
            introApplied = item.identity
            if (PlaybackBehaviorRules.shouldSkipIntro(kernel.positionMs, duration, skip)) kernel.seekTo(skip.introSeconds * 1000L)
        }
        if (kernel.isPlaying && outroApplied != item.identity && PlaybackBehaviorRules.outroReached(kernel.positionMs, duration, skip)) {
            outroApplied = item.identity; advanceAtEnd()
        }
    }
    private fun advanceAtEnd() {
        expireSleep()
        if (handlingEnd || destroyed || manualSelection || transitioning || sleepExpired ||
            nextJob != null || failedNext != null || !kernel.exoPlayer().playWhenReady) return
        val item = current ?: return
        trace("本集结束", text = "第 ${item.episodeIndex + 1} 集 · ${order.name}")
        handlingEnd = true
        try {
            saveProgress()
            when (order) {
                PlaybackOrder.PAUSE_AT_END -> kernel.pause()
                PlaybackOrder.REPEAT_ONE -> {
                    val skip = skipFor(item)
                    val start = if (PlaybackBehaviorRules.canApplySkip(kernel.durationMs, skip)) skip.introSeconds * 1000L else 0L
                    outroApplied = null; kernel.seekTo(start); kernel.play()
                }
                PlaybackOrder.SEQUENTIAL -> playNext()
            }
        } finally { handlingEnd = false }
    }

    fun retryNext() {
        if (failedNext != null && failedNext === current && order == PlaybackOrder.SEQUENTIAL) playNext(retry = true)
    }

    /** A resolved next episode may land after a user seek; position is rechecked at commit. */
    private fun canCommitNext(item: PlaybackItem, index: Int): Boolean {
        if (!eligibleFor(item) || index <= item.episodeIndex) return false
        val duration = kernel.durationMs
        val atOutro = duration > 0L && PlaybackBehaviorRules.outroReached(kernel.positionMs, duration, skipFor(item))
        return atOutro || kernel.exoPlayer().playbackState == Player.STATE_ENDED
    }

    private fun eligibleFor(item: PlaybackItem) = !destroyed && !manualSelection && !transitioning &&
        !sleepExpired && order == PlaybackOrder.SEQUENTIAL && current === item

    private fun playNext(retry: Boolean = false) {
        expireSleep()
        val item = current ?: return
        val gen = generation
        fun eligible() = !destroyed && !manualSelection && !transitioning && !sleepExpired &&
            order == PlaybackOrder.SEQUENTIAL && generation == gen && current === item &&
            (retry || kernel.exoPlayer().playWhenReady)
        if (!eligible() || nextJob != null || retry != (failedNext === item)) return
        val group = item.groups.getOrNull(item.groupIndex)
        val index = PlaybackBehaviorRules.nextPlayableIndex(
            order, item.episodeIndex, group?.episodes?.map { it.url }.orEmpty())
        if (group == null || index == null) { kernel.pause(); return }
        val episode = group.episodes[index]
        val traceId = dev.yingzhou.app.diagnostics.SessionDiagnostics.request()
        pendingTrace = traceId
        trace(if (retry) "手动重试下一集" else "自动换集", traceId, "第 ${index + 1} 集")
        failedNext = null
        // Install before starting: direct sources can resolve inline on Main.immediate.
        val pending = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext.job
            try {
                val attempts = if (retry) 1 else 2
                for (attempt in 1..attempts) {
                    if (attempt > 1) delay(800L)
                    expireSleep()
                    ensureActive()
                    if (!eligible()) return@launch
                    trace("下一集开始解析", traceId, "第 ${index + 1} 集 · 尝试 $attempt")
                    var key = ""
                    try {
                        if (item.pythonPath.isNotBlank() || item.sourceKind == "JAR") key = PlaybackSource.newKey(item.sourceKind)
                        val data = withTimeoutOrNull(45_000L) {
                            PlaybackSource.resolve(item.sourceId, item.sourceExtend, group.name, episode.url, key,
                                item.pythonPath, item.subscriptionSite, item.sourceKind, item.vodId)
                        } ?: error("下一集解析超时")
                        expireSleep()
                        ensureActive()
                        if (!eligible()) return@launch
                        trace("下一集解析成功", traceId)
                        // Only resolution failures get another attempt. Do not cancel ourselves in accept.
                        // Commit only if the user has not seeked out of the outro meanwhile.
                        val committed = canCommitNext(item, index)
                        nextJob = null
                        if (committed) {
                            accept(item.copy(data = data, episodeIndex = index, episodeName = episode.name,
                                episodeToken = episode.url, resumeMs = 0, sourceKey = key))
                            key = "" // The service now owns this candidate; release only on rejection.
                        } else {
                            pendingTrace = 0
                            outroApplied = null
                            trace("迟到下一集已丢弃", traceId)
                            publish()
                        }
                        return@launch
                    } catch (e: CancellationException) {
                        if (e !is TimeoutCancellationException) throw e
                        ensureActive()
                    } catch (e: Throwable) {
                        ensureActive()
                        trace("下一集交接异常", traceId, e.javaClass.simpleName, "WARN")
                        if (nextJob !== owner) break
                    } finally { releaseSource(key) }
                }
                expireSleep()
                if (eligible()) {
                    nextJob = null
                    failedNext = item
                    pendingTrace = 0
                    trace("下一集解析失败", traceId, "第 ${index + 1} 集", "ERROR")
                    warn("下一集解析失败")
                    guarded("暂停失败") { kernel.pause() }
                    publish()
                }
            } finally {
                // Publish only while this job still owns the slot: a newer job's state
                // (nextError/resolvingNext) must not be erased by a late predecessor.
                if (nextJob === owner) { nextJob = null; pendingTrace = 0; publish() }
            }
        }
        nextJob = pending
        publish()
        pending.start()
    }

    private fun publish() {
        if (destroyed || transitioning) return
        guarded("更新播放状态失败") {
            val player = kernel.exoPlayer()
            _state.value = PlaybackState(current, player.playWhenReady, kernel.positionMs, kernel.durationMs,
                switchError ?: stallHint ?: player.playerError?.let(PlaybackErrorText::describe), kernel.id, rendererRevision, order,
                sleepDeadline, if (failedNext != null && failedNext === current) "下一集解析失败，请重试或手动选集" else null,
                nextJob != null)
        }
    }

    /** Explicit UI/notification STOP: save before clearing, then release player and source slots. */
    fun stopPlayback() {
        if (destroyed) return
        playGeneration++
        networkRetryJob?.cancel(); networkRetryJob = null
        endStallWatch(recordRecovery = false)
        cancelNext()
        saveProgress()
        val key = current?.sourceKey.orEmpty()
        current = null
        transitioning = true
        trace("停止播放")
        guarded("停止播放器失败") { kernel.stop() }
        releaseSource(key)
        _state.value = PlaybackState()
        guarded("移除播放通知失败") { stopForeground(STOP_FOREGROUND_REMOVE) }
        // Bound views are disconnected by PlaybackConnection before calling this; Media3 controllers
        // can remain bound, so release immediately instead of waiting for the last client to unbind.
        shutdown()
        stopSelf()
    }

    private fun shutdown() {
        if (destroyed) return
        destroyed = true
        scope.cancel()
        finishSwitch()
        serviceListener?.let { kernel.exoPlayer().removeListener(it) }
        guarded("释放媒体会话失败") { session.release() }
        guarded("释放播放器失败") { kernel.release() }
        _state.value = PlaybackState()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (destroyed) return
        saveProgress()
        // A removed app task is an explicit exit in the current playback policy.
        stopPlayback()
    }

    override fun onDestroy() {
        if (!destroyed) {
            saveProgress()
            cancelNext()
            val key = current?.sourceKey.orEmpty()
            current = null
            releaseSource(key)
            shutdown()
        }
        super.onDestroy()
    }

    data class PlaybackState(val item: PlaybackItem? = null, val playing: Boolean = false,
        val positionMs: Long = 0, val durationMs: Long = 0, val error: String? = null, val kernelId: String = "exo",
        val rendererRevision: Long = 0, val order: PlaybackOrder = PlaybackOrder.SEQUENTIAL,
        val sleepDeadline: Long = 0L, val nextError: String? = null, val resolvingNext: Boolean = false)

    companion object {
        const val ACTION_BIND_LOCAL = "dev.yingzhou.app.player.BIND_LOCAL"
        const val ACTION_STOP = "dev.yingzhou.app.player.STOP"
        const val ACTION_TOGGLE = "dev.yingzhou.app.player.TOGGLE"
        const val ACTION_OPEN = "dev.yingzhou.app.player.OPEN"
        private val _state = MutableStateFlow(PlaybackState())
        val state: StateFlow<PlaybackState> = _state.asStateFlow()
    }
}
