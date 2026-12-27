package dev.yingzhou.app.player

import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import dev.yingzhou.app.player.kernel.KernelRegistry
import dev.yingzhou.app.player.kernel.KernelOptions
import dev.yingzhou.app.player.kernel.KernelOptionsStore
import dev.yingzhou.app.player.kernel.KernelProfileRules
import dev.yingzhou.app.player.advanced.*
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.*
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.MainActivity
import dev.yingzhou.app.data.IncognitoMode
import dev.yingzhou.app.data.LibraryStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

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
        try { block() } catch (e: Throwable) {
            // 带异常类型与消息（ClassCast 的源/目标类型在消息里），
            // 混淆栈下也能定位是哪处强转，不只剩一句阶段名。
            runCatching { dev.yingzhou.app.diagnostics.AppLog.record(
                "播放", stage, "WARN", detail = "${e.javaClass.name}: ${e.message.orEmpty()}") }
        }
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
    // per-show 音轨/字幕记忆：已应用的「集身份+轨道集」签名，防重复应用打架手动选择。
    private var trackMemorySignature: String? = null
    // 章节感知跳过：当前集的章节标记（ChapterSkipRules 产物）与用户拖回抑制集。
    private var chapterMarks: List<SegmentPlaybackPolicy.Mark> = emptyList()
    private var chapterIdentity: PlaybackIdentity? = null
    private val chapterSuppressedStarts = mutableSetOf<Long>()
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
    // 定时关闭模式：分钟与「播完本集」互斥（后设覆盖先设，学 MyDouyin/音乐版）。
    // END_OF_EPISODE 绑定设置时正在播的那一集身份，手动切到别的集在 accept 取消。
    var sleepMode: SleepTimerMode = SleepTimerMode.OFF
        private set
    // 所选定时分钟（面板快捷档选中判定用）：倒计时文案反推不出档位，
    // 服务保存原值；非分钟模式恒 0。
    var sleepMinutes: Int = 0
        private set
    private var sleepEpisodeIdentity: PlaybackIdentity? = null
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
        sleepMode = if (sleepDeadline > 0L) SleepTimerMode.MINUTES else SleepTimerMode.OFF
        sleepMinutes = if (sleepDeadline > 0L) minutes else 0
        sleepEpisodeIdentity = null
        publish()
    }

    /**
     * 播完本集后暂停（不自动下一集）：绑定当前集身份。
     * 若片尾跳过已触发、下一集正在解析，当场取消待播，免得它在设置后落地；
     * 之后 advanceAtEnd 统一拦截（真播完/片尾点/章节片尾三路）。
     * 无当前集（还没开始播）不设置，避免绑到之后随便打开的一集。
     */
    fun setSleepTimerEndOfEpisode() {
        val item = current ?: return
        sleepExpired = false
        sleepDeadline = 0L
        sleepMinutes = 0
        sleepMode = SleepTimerMode.END_OF_EPISODE
        sleepEpisodeIdentity = item.identity
        cancelNext()
        publish()
    }

    fun cancelSleepTimer() {
        sleepDeadline = 0L
        sleepMinutes = 0
        sleepMode = SleepTimerMode.OFF
        sleepEpisodeIdentity = null
        sleepExpired = false
        publish()
    }

    /**
     * 定时暂停触发（分钟到期 / 播完绑定集共用）：直接暂停、取消待播下一集、
     * 存进度；sleepExpired 闩锁保证迟到的解析结果/自动恢复不会自己出声，
     * 直到用户明确按播放或手动选集。
     */
    private fun triggerSleepPause() {
        sleepDeadline = 0L
        sleepMinutes = 0
        sleepMode = SleepTimerMode.OFF
        sleepEpisodeIdentity = null
        sleepExpired = true
        transportRevision++
        cancelNext()
        guarded("定时暂停失败") { kernel.pause() }
        saveProgress()
        trace("定时暂停")
        publish()
    }

    fun updateSkip(value: SkipSegments) {
        val item = current ?: return
        skipCache = value.normalized()
        guarded("保存跳过设置失败") { PlaybackBehaviorPreferences(this).saveSkip(item.sourceId, item.vodId, value) }
        introApplied = null; outroApplied = null
    }
    private fun skipFor(item: PlaybackItem): SkipSegments = skipCache ?:
        PlaybackBehaviorPreferences(this).skip(item.sourceId, item.vodId).also { skipCache = it }

    /**
     * 章节元数据入口：上层（容器/服务端标记解析）拿到当前集 chapters 后喂入，
     * 规则与判定复用 ChapterSkipRules + SegmentPlaybackPolicy，不另造跳过逻辑。
     * 换集时 accept() 会清空，迟到的上一集章节不会串台（身份绑定）。
     */
    fun updateChapters(chapters: List<MediaChapter>) {
        val item = current ?: return
        chapterIdentity = item.identity
        chapterMarks = ChapterSkipRules.marks(chapters, kernel.durationMs)
        chapterSuppressedStarts.clear()
    }

    /**
     * per-show 音轨/字幕恢复（Stremio/Plex/Jellyfin 口径）：轨道集变化时按剧记忆
     * 重新选轨；无记忆/失效轨回退自动，同时清掉上一部剧残留的固定轨。
     * IJK/MPV 适配层不暴露轨道命令，直接跳过（不假装生效）。
     * 签名含集身份+音/字幕描述符集：同集手动改选后签名不变，不会被恢复覆盖；
     * 新轨道迟到出现时签名变化，按已更新的记忆再应用一次。
     */
    private fun applyPerShowTracks(tracks: Tracks) {
        val item = current ?: return
        val player = kernel.exoPlayer()
        if (!player.isCommandAvailable(Player.COMMAND_GET_TRACKS) ||
            !player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return
        val choicesByType = listOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)
            .associateWith { PlaybackTrackSelection.choices(tracks, it) }
        if (choicesByType.values.all { it.isEmpty() }) return
        val signature = buildString {
            append(item.identity)
            choicesByType.forEach { (type, choices) ->
                append('|').append(type)
                choices.forEach { append('|').append(it.descriptor).append(it.supported) }
            }
        }
        if (signature == trackMemorySignature) return
        trackMemorySignature = signature
        val prefs = PlaybackBehaviorPreferences(this)
        val subtitlesShown = PlaybackDisplayPreferences(this).read().showSubtitles
        var params = player.trackSelectionParameters
        for ((type, choices) in choicesByType) {
            val saved = prefs.trackChoice(item.sourceId, item.vodId, type == C.TRACK_TYPE_TEXT)
            val savedDescriptor = saved?.descriptor
            params = when {
                type == C.TRACK_TYPE_TEXT && !subtitlesShown ->
                    PlaybackTrackSelection.subtitlesOff(params)
                saved == null || saved.mode == TrackMemoryMode.AUTO ->
                    PlaybackTrackSelection.automatic(params, type)
                saved.mode == TrackMemoryMode.OFF && type == C.TRACK_TYPE_TEXT ->
                    PlaybackTrackSelection.subtitlesOff(params)
                saved.mode == TrackMemoryMode.PINNED && savedDescriptor != null -> {
                    val index = PerShowTrackMemory.match(savedDescriptor,
                        choices.map { PerShowTrackMemory.Candidate(it.descriptor, it.supported) })
                    val choice = index?.let { choices.getOrNull(it) }
                    // 失效轨（语言/标签都对不上）回退自动，不硬套旧 override、不崩。
                    choice?.let {
                        PlaybackTrackSelection.select(params, tracks, type, it.group, it.index)
                    } ?: PlaybackTrackSelection.automatic(params, type)
                }
                else -> PlaybackTrackSelection.automatic(params, type)
            }
        }
        if (params != player.trackSelectionParameters) player.trackSelectionParameters = params
    }

    private fun expireSleep() {
        if (sleepMode != SleepTimerMode.MINUTES || sleepDeadline <= 0L ||
            SystemClock.elapsedRealtime() < sleepDeadline) return
        triggerSleepPause()
    }

    private var manualSelection = false
    fun beginManualSelection() {
        sleepExpired = false
        // 手动选集解除定时暂停闩锁；「播完本集」是否取消由 accept 按新集
        // 身份判定（同集重载保留、切到别的集取消），选集失败旧集还在播
        // 时定时不被误杀。
        manualSelection = true
        // 手动重选（含同集重试）给内核回退链一次新机会，不被旧闩锁永久挡住。
        fallbackIdentity = null; fallbackTried.clear(); viaFallback = false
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
    // 提示、超自愈门槛（点播 15s/直播 10s）自动换线或同线重备
    // （StallHealRules，有界 2 次、保进度、尊重自动换线开关与手动选择）。
    private var bufferingSinceMs = 0L
    private var stallJob: Job? = null
    private var stallHint: String? = null
    private var stallHealAttempts = 0
    private val stallTriedGroups = mutableSetOf<Int>()
    private var stallHealAccepting = false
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
    private fun stallStillActive(generation: Long, targetKernel: VideoKernel): Boolean =
        !destroyed && generation == playGeneration && kernel === targetKernel &&
            bufferingSinceMs > 0L &&
            kernel.exoPlayer().playbackState == Player.STATE_BUFFERING

    /**
     * 中途卡自愈（真接线）：有备选线且用户开自动换线时，按线路健康
     * 择优换到未试过的线路、保当前进度续播；无备选则同线重备一次
     * 重建连接。阅读/PUSH/TG/HTML token 与线路绑定，不换线。
     * 成败回写 LineHealthStore，与起播择优同一本账。
     */
    private suspend fun healStall(generation: Long) {
        val item = current ?: return
        val live = LiveDolbyRules.isLiveSourceKind(item.sourceKind)
        val playable = item.groups.indices.filter {
            it != item.groupIndex && it !in stallTriedGroups &&
                item.groups[it].episodes.getOrNull(item.episodeIndex)?.url?.isNotBlank() == true
        }
        val nonPan = playable.filter {
            PlaybackChainRules.lineRank(item.groups[it].name,
                item.groups[it].episodes[item.episodeIndex].url) < 60
        }
        val pool = nonPan.ifEmpty { playable }
        val boundKind = item.sourceKind in setOf("LEGADO", "LOCAL", "PUSH", "TG", "HTML")
        val action = StallHealRules.decide(
            stallMs = SystemClock.elapsedRealtime() - bufferingSinceMs,
            live = live,
            playWhenReady = kernel.exoPlayer().playWhenReady,
            healAttempts = stallHealAttempts,
            hasAlternate = pool.isNotEmpty() && !boundKind,
            autoSwitch = dev.yingzhou.app.player.advanced.PlaybackUpgradeFlags.autoSwitchSource,
            manualSelection = manualSelection,
            transitioning = transitioning,
        )
        when (action) {
            StallHealRules.Action.WAIT, StallHealRules.Action.HINT -> Unit
            StallHealRules.Action.GIVE_UP -> {
                stallHint = "缓冲较久，可尝试换线或降低清晰度"
                publish()
            }
            StallHealRules.Action.REPREPARE_SAME -> {
                stallHealAttempts++
                stallTriedGroups += item.groupIndex
                val position = kernel.positionMs.coerceAtLeast(0L)
                stallHint = "缓冲较久，正在重新连接…"
                publish()
                trace("卡顿自愈同线重备", text = "第 ${item.episodeIndex + 1} 集")
                guarded("卡顿自愈重备失败") {
                    kernel.prepare(item.data, item.identity.toString(),
                        item.title, item.episodeName, position)
                    kernel.play()
                }
                // 重备后重新计时：还卡则下一轮看门狗再判（封顶在规则里）。
                bufferingSinceMs = SystemClock.elapsedRealtime()
                restartStallWatch(generation)
            }
            StallHealRules.Action.SWITCH_LINE -> {
                stallHealAttempts++
                stallTriedGroups += item.groupIndex
                val health = runCatching {
                    dev.yingzhou.app.data.LineHealthStore(this)
                        .healthFor(item.sourceId, item.groups)
                }.getOrDefault(emptyMap())
                val target = dev.yingzhou.app.data.identity.IdentityWiring
                    .rankedGroupOrder(item.groups, item.episodeIndex, health,
                        System.currentTimeMillis())
                    .firstOrNull { it in pool } ?: pool.first()
                val group = item.groups[target]
                val episode = group.episodes[item.episodeIndex]
                val position = kernel.positionMs.coerceAtLeast(0L)
                stallHint = "缓冲较久，正在自动换线…"
                publish()
                trace("卡顿自愈换线", text = group.name)
                var key = ""
                try {
                    if (item.pythonPath.isNotBlank() || item.sourceKind == "JAR")
                        key = PlaybackSource.newKey(item.sourceKind)
                    val data = withTimeoutOrNull(30_000L) {
                        PlaybackSource.resolve(item.sourceId, item.sourceExtend,
                            group.name, episode.url, key, item.pythonPath,
                            item.subscriptionSite, item.sourceKind, item.vodId)
                    } ?: error("换线解析超时")
                    if (destroyed || generation != playGeneration || current !== item ||
                        manualSelection) {
                        releaseSource(key)
                        return
                    }
                    stallHealAccepting = true
                    try {
                        accept(item.copy(data = data, groupIndex = target,
                            episodeName = episode.name, episodeToken = episode.url,
                            resumeMs = position, sourceKey = key), force = true)
                        key = "" // 服务接管新槽位，旧槽位由 accept 释放。
                    } finally { stallHealAccepting = false }
                    runCatching {
                        dev.yingzhou.app.data.LineHealthStore(this)
                            .recordSuccess(item.sourceId, group.name)
                    }
                    stallHint = "已自动换线继续播放"
                    publish()
                } catch (e: CancellationException) {
                    releaseSource(key)
                    throw e
                } catch (_: Throwable) {
                    releaseSource(key)
                    runCatching {
                        dev.yingzhou.app.data.LineHealthStore(this)
                            .recordFailure(item.sourceId, group.name)
                    }
                    stallHint = "自动换线失败，可手动换线或降低清晰度"
                    publish()
                    // 换线失败仍卡：重新计时，下一轮可再试另一条（封顶 2 次）。
                    if (!destroyed && generation == playGeneration && current === item &&
                        kernel.exoPlayer().playbackState == Player.STATE_BUFFERING) {
                        bufferingSinceMs = SystemClock.elapsedRealtime()
                        restartStallWatch(generation)
                    }
                }
            }
        }
    }

    /** 自愈动作后仍在缓冲时重启分级看门狗（与 BUFFERING 分支同口径）。 */
    private suspend fun restartStallWatch(generation: Long) {
        // 从看门狗自身调用时不能 cancel 自己（下一轮 delay 会被取消）。
        if (stallJob !== currentCoroutineContext()[Job]) stallJob?.cancel()
        val targetKernel = kernel
        stallJob = scope.launch {
            delay(StallHealRules.HINT_MS)
            if (!stallStillActive(generation, targetKernel)) return@launch
            val live = LiveDolbyRules.isLiveSourceKind(current?.sourceKind.orEmpty())
            delay((StallHealRules.healMs(live) - StallHealRules.HINT_MS).coerceAtLeast(0L))
            if (!stallStillActive(generation, targetKernel)) return@launch
            healStall(generation)
        }
    }

    private data class Rollback(val old: VideoKernel, val item: PlaybackItem, val position: Long,
        val speed: Float, val playing: Boolean, val appliedOptions: KernelOptions? = null)
    private var rollback: Rollback? = null
    // 当前内核实例构造时用的参数快照：设置页改了首选/专属项后，
    // accept 前与落盘值对齐（换核或同核重建），不让旧实例吞掉新设置。
    private var appliedKernelOptions: KernelOptions? = null
    // 当前内核实例构造时的直播档（缓冲参数构造期定型）：条目直播性与之
    // 不一致时 accept 重建同 id 内核；创建失败记键防每集重试刷屏。
    private var kernelLiveProfile = false
    private var liveProfileFailedKey: String? = null
    // 杜比自动切 IJK 只切一次：按条目身份闩锁，IJK 失败回滚回 Exo 后
    // 不再来回循环；用户手动切回 Exo 同集也不再自动切（尊重手动选择）。
    private var dolbySwitchedIdentity: PlaybackIdentity? = null
    // 当前 IJK 是杜比自动切的（非用户手动）：下一集先回首选内核再判定，
    // 不让一集杜比把整季粘在 IJK 上丢 Exo 起播优势。手动换核清此标。
    private var dolbyAutoSwitched = false
    // 内核自动回退链（优化23）：本集已试内核集合防来回循环；当前内核由
    // 自动回退到达时下一集回首选（同杜比口径），手动选集清链重新判定。
    private var fallbackIdentity: PlaybackIdentity? = null
    private val fallbackTried = mutableSetOf<String>()
    private var viaFallback = false
    private var fallbackAutoSwitched = false
    // 断网恢复自动重试（优化23）：一次性网络回调 + 有界等待，武装按集闩锁。
    private var regainCallback: ConnectivityManager.NetworkCallback? = null
    private var regainTimeoutJob: Job? = null
    private var regainArmedIdentity: PlaybackIdentity? = null

    inner class LocalBinder : Binder() { val service: PlaybackService get() = this@PlaybackService }

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        order = PlaybackBehaviorPreferences(this).order
        val options = KernelOptionsStore(this).read()
        // 优化40：首选经内核插件注册表解析（停用/不可用自动落到
        // 下一个启用可用核，Exo 兜底），不直接信落盘首选。
        val initialKernel = dev.yingzhou.app.plugin.KernelPlugins.resolvePreferred(
            options.preferredKernel,
            KernelOptionsStore(this).disabledKernels(),
            KernelRegistry.usableIds(this))
        kernel = runCatching { KernelRegistry.create(this, initialKernel, options) }
            .getOrElse { switchError = "默认内核不可用，已使用 Exo"; ExoKernel(this, options) }
        appliedKernelOptions = options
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
        disarmNetworkRegain(); regainArmedIdentity = null
        endStallWatch(recordRecovery = false)
        if (!stallHealAccepting) {
            stallHealAttempts = 0
            stallTriedGroups.clear()
        }
        finishSwitch()
        if (nextJob != null) cancelNext()
        saveProgress()
        // 直播/点播缓冲档在内核构造期定型：直播性变了先重建内核
        // （直播约 500ms 起播/15s 上限/边缘起播，点播回用户预设 QUICK 等）；
        // 上一集杜比自动切的 IJK 也在这里回首选内核。
        ensureKernelProfile(item)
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
        // 「播完本集」绑定的是设置时那一集：手动切到别的集（含换线路同集
        // 不同 token）即取消，免得新集播完被旧定时停掉；同集重载身份不变保留。
        // 自动下一集在 advanceAtEnd 已被拦截，正常不会走到这里带走定时。
        if (sleepMode == SleepTimerMode.END_OF_EPISODE &&
            sleepEpisodeIdentity != item.identity) {
            sleepMode = SleepTimerMode.OFF
            sleepMinutes = 0
            sleepEpisodeIdentity = null
        }
        introApplied = null; outroApplied = null
        trackMemorySignature = null
        chapterMarks = emptyList(); chapterIdentity = null; chapterSuppressedStarts.clear()
        savedPosition = -1L; savedDuration = -1L
        releaseSource(old?.sourceKey.orEmpty())
        trace("播放交接完成", text = "第 ${item.episodeIndex + 1} 集")
        // Only promote the initial binding. Auto-next is already running in this service.
        if (old == null) guarded("系统限制启动播放服务") {
            startService(Intent(this, PlaybackService::class.java))
        }
        try { if (sleepExpired) kernel.pause() else kernel.play() }
        catch (_: Throwable) { switchError = "播放器启动失败，请重新加载" }
        // 历史写入（全量序列化+落盘排队）移到 play() 之后：
        // 旧版压在 prepare 与 play 之间，主线程同步做完才开播。
        // positionMs 读数不受 play 调用影响（仍为续播位）。
        guarded("写入播放历史失败") { commitHistory(item) }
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
                    if (player.playWhenReady) {
                        // 明确按播放（含通知栏/耳机）解除定时暂停闩锁。
                        sleepExpired = false
                    } else if (nextJob != null) cancelNext()
                }
                publish()
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) || events.contains(Player.EVENT_POSITION_DISCONTINUITY)) {
                    if (!player.playWhenReady || SystemClock.elapsedRealtime() - lastSaveMs >= 1000L) saveProgress()
                }
            }
            override fun onTracksChanged(tracks: Tracks) {
                if (kernel !== target || destroyed || transitioning) return
                guarded("恢复按剧轨道记忆失败") { applyPerShowTracks(tracks) }
                // 按剧记忆先选轨（可能选到受支持备选音轨），再判杜比无声切核。
                maybeSwitchForDolby(target, tracks)
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (kernel !== target || destroyed || transitioning || manualSelection || reason != Player.DISCONTINUITY_REASON_SEEK) return
                val item = current ?: return
                // 用户手动拖回章节跳过段内：抑制自动跳，离开该段后由 ticker 清除。
                if (chapterIdentity == item.identity) chapterMarks
                    .filter { newPosition.positionMs >= it.startMs && newPosition.positionMs < it.endMs }
                    .forEach { chapterSuppressedStarts += it.startMs }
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
                val item = current
                if (item != null && rollback == null) {
                    // 网络类错误：在线瞬时故障即时重试一次；确证离线武装
                    // 一次性恢复监听（错误照常发布，诊断/手动重试不被挡）。
                    val offline = NetworkEnv.read(this@PlaybackService).network ==
                        PreloadPolicy.Network.OFFLINE
                    when (NetworkRecoveryRules.next(error.errorCodeName, offline,
                        networkRetriedIdentity == item.identity)) {
                        NetworkRecoveryRules.Next.IMMEDIATE_RETRY -> {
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
                        NetworkRecoveryRules.Next.ARM_REGAIN -> armNetworkRegain(item)
                        NetworkRecoveryRules.Next.NONE -> {
                            // 解码/格式类错误：自动换内核再试（有界链，见
                            // KernelFallbackRules）；成功则不发布错误打断用户。
                            if (tryKernelFallback(error, item)) return
                        }
                    }
                }
                // 回退链第三跳：自动回退到达的内核在 READY 前再失败，
                // 不直接恢复原核，先释放原核快照继续有界链（如 Exo→IJK→MPV）。
                if (rollback != null && viaFallback && item != null) {
                    val saved = rollback; rollback = null
                    switchTimeout?.cancel(); switchTimeout = null
                    runCatching { saved?.old?.release() }
                    if (tryKernelFallback(error, item)) return
                    rollback = saved
                }
                endStallWatch(recordRecovery = false)
                trace("播放内核错误", text = error.javaClass.simpleName, level = "ERROR")
                if (rollback != null) restoreSwitch("新内核打开失败，已恢复原内核") else publish()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (kernel !== target || destroyed || transitioning) return
                if (state == Player.STATE_READY) {
                    finishSwitch(); trace("播放器就绪")
                    disarmNetworkRegain() // 已播起来（含手动重试成功），恢复监听退场。
                    dev.yingzhou.app.diagnostics.PerfTrace.end(
                        "playback-start", perfPlayToken, "播放器就绪",
                        "第 ${(current?.episodeIndex ?: 0) + 1} 集")
                    endStallWatch(recordRecovery = true)
                    // 片头跳过在 READY 当场判定：旧版等 500ms ticker，
                    // 首帧先闪一段片头再跳；introApplied 防重复。
                    guarded("应用跳过设置失败") { applySkipSegments() }
                }
                if (state == Player.STATE_BUFFERING && bufferingSinceMs == 0L) {
                    bufferingSinceMs = SystemClock.elapsedRealtime()
                    stallJob?.cancel()
                    val generation = playGeneration
                    val targetKernel = kernel
                    stallJob = scope.launch {
                        // 分级：8s 先提示；到自愈门槛仍卡才真换线/重备。
                        delay(StallHealRules.HINT_MS)
                        if (!stallStillActive(generation, targetKernel)) return@launch
                        dev.yingzhou.app.diagnostics.PerfTrace.record(
                            "播放卡顿超8秒", SystemClock.elapsedRealtime() - bufferingSinceMs)
                        stallHint = "缓冲较久，正在观察网络…"
                        publish()
                        val live = LiveDolbyRules.isLiveSourceKind(current?.sourceKind.orEmpty())
                        delay((StallHealRules.healMs(live) - StallHealRules.HINT_MS)
                            .coerceAtLeast(0L))
                        if (!stallStillActive(generation, targetKernel)) return@launch
                        healStall(generation)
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
        // 新内核播放器轨道参数是默认值，按剧记忆须重新应用。
        trackMemorySignature = null
        rendererRevision++
        session.setPlayer(target.exoPlayer())
        bindListener(target)
    }

    /**
     * 内核档对齐：直播性变了按新档重建；上一集杜比自动切的 IJK 在新集
     * 回首选内核（旧核直接释放，不走 switchKernel 的回滚准备——新条目
     * 马上由 accept 在新核上 prepare，重备旧条目纯浪费）。
     * 创建失败保留旧核继续播（档不对只是缓冲不最优，不该让播放失败），
     * 同键失败只试一次，下次换核/换档再试。
     */
    private fun ensureKernelProfile(item: PlaybackItem) {
        if (rollback != null || destroyed) return
        val live = LiveDolbyRules.isLiveSourceKind(item.sourceKind)
        val stored = KernelOptionsStore(this).read()
        // 回首选也过注册表解析：首选已被停用时回 Exo，不拉起停用核。
        val preferred = dev.yingzhou.app.plugin.KernelPlugins.resolvePreferred(
            stored.preferredKernel,
            KernelOptionsStore(this).disabledKernels(),
            KernelRegistry.usableIds(this))
        // 自动档按片源选核（直播/老格式 IJK、MKV/ASS MPV、其余 Media3）；
        // 本集已自动回退过则不抢回，尊重回退结果到换集为止。
        val selection = stored.preferredKernel
        val autoTarget = if (dev.yingzhou.app.player.kernel.KernelSelectionRules
                .isAuto(selection) && fallbackIdentity != item.identity)
            dev.yingzhou.app.player.kernel.KernelSelectionRules.autoPick(
                item.data.url, item.data.format, item.data.subtitle,
                live, KernelRegistry.usableIds(this))
        else null
        // 设置页改首选/专属项真生效：手动首选就是下次播放的目标核，
        // 专属项变了同核也重建；仅本集杜比/回退自动切的核同集不抢回。
        val autoSwitchedSameIdentity = (dolbyAutoSwitched &&
            dolbySwitchedIdentity == item.identity) ||
            (fallbackAutoSwitched && fallbackIdentity == item.identity)
        val targetId = KernelProfileRules.targetId(selection, preferred,
            kernel.id, autoTarget, autoSwitchedSameIdentity)
        val option = stored.copy(live = live)
        if (live == kernelLiveProfile && targetId == kernel.id &&
            !KernelProfileRules.optionsChanged(appliedKernelOptions, option)) return
        val key = "$targetId:$live:${option.hashCode()}"
        if (liveProfileFailedKey == key) return
        val old = kernel
        transitioning = true
        try {
            val next = KernelRegistry.create(this, targetId, option)
            old.pause(); old.stop()
            rebind(next)
            old.release()
            kernelLiveProfile = live
            appliedKernelOptions = option
            liveProfileFailedKey = null
            if (!autoSwitchedSameIdentity) {
                dolbyAutoSwitched = false; fallbackAutoSwitched = false; viaFallback = false
            }
            trace(if (live) "直播缓冲档" else "点播缓冲档", text = targetId)
        } catch (_: Throwable) {
            if (kernel !== old) rebind(old)
            liveProfileFailedKey = key
            warn("内核档重建失败，沿用原内核")
        } finally { transitioning = false }
    }

    /**
     * Exo 杜比无声自动切 IJK（GoodBoy 学习）：音轨全是 AC3/EAC3 且本机
     * 无解码出声时切一次。闩锁按条目身份，IJK 失败经 switchKernel 回滚
     * 回 Exo 后不再重试，防来回循环。提示走 Toast+日志，不进
     * PlaybackState.error（那条线会触发播放页自动重试/换线误判）。
     */
    private fun maybeSwitchForDolby(target: VideoKernel, tracks: androidx.media3.common.Tracks) {
        if (kernel !== target || destroyed || transitioning || rollback != null) return
        if (target.id != "exo") return
        val item = current ?: return
        if (dolbySwitchedIdentity == item.identity) return
        val audio = tracks.groups
            .filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
            .flatMap { group ->
                (0 until group.length).map { index ->
                    val format = group.getTrackFormat(index)
                    LiveDolbyRules.AudioTrackInfo(
                        format.sampleMimeType, format.codecs,
                        group.isTrackSupported(index), group.isTrackSelected(index))
                }
            }
        val audioDisabled = androidx.media3.common.C.TRACK_TYPE_AUDIO in
            target.exoPlayer().trackSelectionParameters.disabledTrackTypes
        if (!LiveDolbyRules.shouldSwitchToIjkForDolby(audio, audioDisabled)) return
        // 先闩锁再切：onTracksChanged 连发/回滚后重发都不再触发第二次。
        dolbySwitchedIdentity = item.identity
        // 杜比自动切也尊重内核插件启停：IJK 停用就不切，明示无声风险。
        val ijkAvailable = KernelRegistry.capabilities(this)
            .firstOrNull { it.id == "ijk" }?.usable == true
        if (!ijkAvailable) {
            trace("杜比音轨无解码且 IJK 不可用", text = item.episodeName, level = "WARN")
            guarded("杜比提示失败") {
                android.widget.Toast.makeText(this,
                    "杜比音轨（AC3/EAC3）本机无解码，IJK 内核不可用，可能无声",
                    android.widget.Toast.LENGTH_LONG).show()
            }
            return
        }
        trace("杜比音轨自动切 IJK", text = item.episodeName)
        switchKernel("ijk", fromDolbyAuto = true).onSuccess {
            dolbyAutoSwitched = true
            guarded("杜比提示失败") {
                android.widget.Toast.makeText(this,
                    "检测到杜比音轨（AC3/EAC3）无声，已自动切换 IJK 内核",
                    android.widget.Toast.LENGTH_LONG).show()
            }
        }.onFailure {
            // switchKernel 失败已自恢复原核；闩锁保留，不循环重试。
            trace("杜比自动切 IJK 失败", text = it.javaClass.simpleName, level = "WARN")
        }
    }

    private fun toast(message: String) {
        guarded("播放提示失败") {
            android.widget.Toast.makeText(this, message,
                android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 内核自动回退（优化23）：解码/格式类错误按 KernelFallbackRules 有界链
     * 换内核同集同位再试；提示走 Toast+日志不进 PlaybackState.error
     * （同杜比口径，避免播放页恢复误判）。新内核再失败经 rollback 恢复
     * 原内核并发布错误，播放页重试/换线照常接手。返回是否已接管错误。
     */
    private fun tryKernelFallback(error: PlaybackException, item: PlaybackItem): Boolean {
        if (destroyed || transitioning || sleepExpired) return false
        if (fallbackIdentity != item.identity) {
            fallbackIdentity = item.identity; fallbackTried.clear(); viaFallback = false
        }
        val preferred = KernelOptionsStore(this).read().preferredKernel
        // 回退链候选=可用且启用（停用的内核插件不进链）。
        val available = KernelRegistry.usableIds(this)
        // 下一核创建/准备同步失败（如 native 库加载失败）不等于链
        // 尽头：switchKernel 已恢复原核，这里把失败核记入 tried
        // 继续试链上再下一核，不等原核重新报错绕一圈才轮到它。
        while (true) {
            val next = KernelFallbackRules.decide(error.errorCodeName, kernel.id,
                preferred, viaFallback, fallbackTried, available) ?: return false
            fallbackTried += kernel.id; fallbackTried += next
            trace("内核自动回退", text = "${kernel.id}->$next ${error.errorCodeName}", level = "WARN")
            val result = switchKernel(next, fromFallback = true)
            if (result.isSuccess) {
                viaFallback = true; fallbackAutoSwitched = true
                toast("当前内核解不了这个编码，已自动切换 " +
                    "${KernelFallbackRules.displayName(next)} 内核")
                return true
            }
            trace("内核自动回退失败", text = result.exceptionOrNull()?.javaClass?.simpleName.orEmpty(),
                level = "WARN")
            // 原核恢复失败/服务状态已变时不再继续折腾，发布原错误。
            if (destroyed || transitioning || current !== item) return false
        }
    }

    /**
     * 断网恢复自动重试武装（优化23）：一次性默认网络回调，网络回来同集
     * 同位重试一次；等待有界（ARM_TIMEOUT_MS），切集/停止/播起来即注销。
     * 每集只武装一次，恢复后仍失败走原错误诊断与手动重试，不循环。
     */
    private fun armNetworkRegain(item: PlaybackItem) {
        if (regainArmedIdentity == item.identity || regainCallback != null) return
        val cm = runCatching {
            getSystemService(ConnectivityManager::class.java)
        }.getOrNull() ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    delay(NetworkRecoveryRules.REGAIN_DELAY_MS)
                    val fire = rollback == null && NetworkRecoveryRules.shouldFire(
                        sameEpisode = current === item,
                        playWhenReady = kernel.exoPlayer().playWhenReady,
                        hasError = kernel.exoPlayer().playerError != null,
                        destroyed = destroyed, transitioning = transitioning,
                        sleepExpired = sleepExpired)
                    disarmNetworkRegain()
                    if (!fire) return@launch
                    trace("网络恢复自动重试")
                    guarded("网络恢复重试失败") {
                        kernel.prepare(item.data, item.identity.toString(),
                            item.title, item.episodeName, kernel.positionMs)
                        kernel.play()
                    }
                    toast("网络已恢复，已自动重试播放")
                    publish()
                }
            }
        }
        regainCallback = callback
        val registered = runCatching { cm.registerDefaultNetworkCallback(callback) }.isSuccess
        if (!registered) { regainCallback = null; return }
        regainArmedIdentity = item.identity
        trace("断网等待恢复自动重试", level = "WARN")
        toast("网络已断开，恢复后将自动重试播放")
        regainTimeoutJob?.cancel()
        regainTimeoutJob = scope.launch {
            delay(NetworkRecoveryRules.ARM_TIMEOUT_MS)
            disarmNetworkRegain()
        }
    }

    private fun disarmNetworkRegain() {
        regainTimeoutJob?.cancel(); regainTimeoutJob = null
        val callback = regainCallback ?: return
        regainCallback = null
        runCatching {
            getSystemService(ConnectivityManager::class.java)
                ?.unregisterNetworkCallback(callback)
        }
    }

    /**
     * 解码/缓冲设置应用：按新选项重建**当前**内核（保留集/进度/速度），
     * 不按首选拽核——手动切的 MPV/IJK 或自动选核结果不因调缓冲被
     * 换回 Media3。当前核重建失败才回退 Exo，不改用户首选。
     */
    fun applyPlaybackOptions(): Result<Unit> =
        switchKernel(kernel.id, true)
            .recoverCatching { failure ->
                if (kernel.id == "exo") throw failure
                switchKernel("exo", true).getOrThrow()
            }

    /**
     * 面板选核（自动/Media3/MPV/IJK）：选择落盘为首选并当场切换
     * （switchKernel 保留集/进度/速度/播放状态，失败自恢复原核）；
     * 自动档按当前片源特征选核（无当前集先 Media3，下集再按特征选）。
     * 切换失败回滚首选，不留悬空选择让下一集被拽到坏核。
     */
    fun selectKernelSelection(selection: String): Result<Unit> {
        val normalized = dev.yingzhou.app.player.kernel.KernelSelectionRules
            .normalizeSelection(selection)
        val store = KernelOptionsStore(this)
        val previous = store.read().preferredKernel
        val target = if (dev.yingzhou.app.player.kernel.KernelSelectionRules
                .isAuto(normalized)) {
            val item = current
            if (item == null) "exo" else dev.yingzhou.app.player.kernel
                .KernelSelectionRules.autoPick(item.data.url, item.data.format,
                    item.data.subtitle,
                    LiveDolbyRules.isLiveSourceKind(item.sourceKind),
                    KernelRegistry.usableIds(this))
        } else normalized
        store.write(store.read().copy(preferredKernel = normalized))
        if (target == kernel.id) {
            // 同核重选也要把设置页改过的专属项真应用，不只打勾。
            val desired = store.read().copy(live = kernelLiveProfile)
            if (!KernelProfileRules.optionsChanged(appliedKernelOptions, desired)) {
                publish(); return Result.success(Unit)
            }
            return switchKernel(target, recreate = true).onFailure {
                store.write(store.read().copy(preferredKernel = previous))
            }
        }
        return switchKernel(target).onFailure {
            store.write(store.read().copy(preferredKernel = previous))
        }
    }

    fun switchKernel(id: String, recreate: Boolean = false,
        fromDolbyAuto: Boolean = false, fromFallback: Boolean = false): Result<Unit> = runCatching {
        check(!destroyed) { "播放服务已停止" }
        check(android.os.Looper.myLooper() == mainLooper) { "请在主线程切换内核" }
        val targetId = if (id == "exo-media3") "exo" else id
        // 手动/设置换核清自动标：之后不自动回首选，尊重用户当下选择。
        if (!fromDolbyAuto && !fromFallback) {
            dolbyAutoSwitched = false; fallbackAutoSwitched = false; viaFallback = false
        }
        if (kernel.id == targetId && !recreate) return@runCatching
        check(rollback == null) { "内核正在准备，请稍后重试" }
        // 换核不丢直播档：直播中手动/自动切 IJK/MPV 仍走直播小缓冲。
        val option = KernelOptionsStore(this).read().copy(live = kernelLiveProfile)
        val capability = KernelRegistry.capabilities(this).firstOrNull { it.id == targetId }
        require(capability?.usable == true) {
            if (capability != null && !capability.enabled)
                "${KernelFallbackRules.displayName(targetId)} 内核插件已停用，先在插件中心启用"
            else "内核库未就绪或无法加载"
        }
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
        val previousApplied = appliedKernelOptions
        try {
            // The old view keeps its Surface reference while idle. If creation
            // fails before rebind, preparing the same renderer restores its image.
            old.pause(); old.stop()
            next = KernelRegistry.create(this, targetId, option)
            if (item != null) rollback = Rollback(old, item, position, speed, playing,
                appliedKernelOptions)
            rebind(next)
            appliedKernelOptions = option
            next.exoPlayer().setPlaybackSpeed(speed)
            if (item != null) {
                next.prepare(item.data, item.identity.toString(), item.title, item.episodeName, position)
                if (playing) next.play() else next.pause()
                switchTimeout = scope.launch { delay(25000); if (rollback != null) restoreSwitch("新内核准备超时，已恢复原内核") }
            } else old.release()
            switchError = null
        } catch (e: Throwable) {
            if (kernel !== old) rebind(old)
            appliedKernelOptions = previousApplied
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
            appliedKernelOptions = saved.appliedOptions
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
        // 无痕模式：不记历史与进度（含下方 lastPlayLine 上次线路）。
        if (IncognitoMode.isEnabled) return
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
        if (destroyed || transitioning || IncognitoMode.isEnabled) return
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
            return
        }
        applyChapterSkip(item, duration)
    }

    /**
     * 章节感知跳过判定：复用 SegmentPlaybackPolicy.decide。
     * 章节标记是显式元数据且已经过位置把关，片头/回顾/片尾自动跳；
     * 预告保持 MANUAL（服务层无提示 UI，不自动跳）。手动片头/片尾已在上层先行。
     */
    private fun applyChapterSkip(item: PlaybackItem, duration: Long) {
        if (chapterMarks.isEmpty() || chapterIdentity != item.identity || duration <= 0L) return
        val position = kernel.positionMs
        chapterSuppressedStarts.retainAll { start ->
            chapterMarks.any { it.startMs == start && position >= it.startMs && position < it.endMs }
        }
        val modes = SegmentPlaybackPolicy.defaultModes +
            (SegmentPlaybackPolicy.Category.RECAP to SegmentPlaybackPolicy.Mode.AUTO)
        val action = SegmentPlaybackPolicy.decide(
            chapterMarks, position, modes, suppressedStarts = chapterSuppressedStarts)
        if (action !is SegmentPlaybackPolicy.Action.Seek) return
        if (action.category == SegmentPlaybackPolicy.Category.OUTRO &&
            action.toMs >= duration - 500L) {
            if (kernel.isPlaying && outroApplied != item.identity) {
                outroApplied = item.identity; advanceAtEnd()
            }
        } else kernel.seekTo(action.toMs)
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
            // 自动下一集统一拦截点：真播完（STATE_ENDED）、片尾跳过点、
            // 章节片尾三路都汇到这里。设了「播完本集」且正是绑定集时
            // 定时暂停，顺序下一集与单集循环都不放行（规则纯函数判定）。
            when (PlaybackBehaviorRules.episodeEndAction(
                order, sleepMode, sleepEpisodeIdentity == item.identity)) {
                EpisodeEndAction.SLEEP_PAUSE -> triggerSleepPause()
                EpisodeEndAction.PAUSE -> kernel.pause()
                EpisodeEndAction.REPEAT_ONE -> {
                    val skip = skipFor(item)
                    val start = if (PlaybackBehaviorRules.canApplySkip(kernel.durationMs, skip)) skip.introSeconds * 1000L else 0L
                    outroApplied = null; kernel.seekTo(start); kernel.play()
                }
                EpisodeEndAction.NEXT_EPISODE -> playNext()
            }
        } finally { handlingEnd = false }
    }

    fun retryNext() {
        // 设了「播完本集」时连手动重试下一集也挡：先关定时或手动选集再播。
        if (sleepMode == SleepTimerMode.END_OF_EPISODE) return
        if (failedNext != null && failedNext === current && order == PlaybackOrder.SEQUENTIAL) playNext(retry = true)
    }

    /** A resolved next episode may land after a user seek; position is rechecked at commit. */
    private fun canCommitNext(item: PlaybackItem, index: Int): Boolean {
        if (!eligibleFor(item) || index <= item.episodeIndex) return false
        val duration = kernel.durationMs
        val atOutro = duration > 0L && PlaybackBehaviorRules.outroReached(kernel.positionMs, duration, skipFor(item))
        return atOutro || kernel.exoPlayer().playbackState == Player.STATE_ENDED
    }

    // 「播完本集」双保险：即使有迟到的下一集解析在跑，提交资格也直接否掉。
    private fun eligibleFor(item: PlaybackItem) = !destroyed && !manualSelection && !transitioning &&
        !sleepExpired && sleepMode != SleepTimerMode.END_OF_EPISODE &&
        order == PlaybackOrder.SEQUENTIAL && current === item

    private fun playNext(retry: Boolean = false) {
        expireSleep()
        val item = current ?: return
        val gen = generation
        fun eligible() = !destroyed && !manualSelection && !transitioning && !sleepExpired &&
            sleepMode != SleepTimerMode.END_OF_EPISODE &&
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
                nextJob != null, sleepMode, sleepMinutes)
        }
    }

    /** Explicit UI/notification STOP: save before clearing, then release player and source slots. */
    fun stopPlayback() {
        if (destroyed) return
        sleepDeadline = 0L; sleepMinutes = 0; sleepMode = SleepTimerMode.OFF
        sleepEpisodeIdentity = null
        playGeneration++
        networkRetryJob?.cancel(); networkRetryJob = null
        disarmNetworkRegain(); regainArmedIdentity = null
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
        disarmNetworkRegain()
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
        val sleepDeadline: Long = 0L, val nextError: String? = null, val resolvingNext: Boolean = false,
        val sleepMode: SleepTimerMode = SleepTimerMode.OFF,
        val sleepMinutes: Int = 0)

    companion object {
        const val ACTION_BIND_LOCAL = "dev.yingzhou.app.player.BIND_LOCAL"
        const val ACTION_STOP = "dev.yingzhou.app.player.STOP"
        const val ACTION_TOGGLE = "dev.yingzhou.app.player.TOGGLE"
        const val ACTION_OPEN = "dev.yingzhou.app.player.OPEN"
        private val _state = MutableStateFlow(PlaybackState())
        val state: StateFlow<PlaybackState> = _state.asStateFlow()

        /**
         * UI 订阅流（优化23）：抹掉每 500ms 变的 position/duration 并去重。
         * 不读进度的页面（播放页/迷你条）订这个，不再被进度节拍整页重组；
         * 读进度的（短剧进度条）仍订 [state]。初值用 [state] 的当前值
         * 经 [PlaybackStateRules.withoutProgress] 抹过后传入 collectAsState。
         */
        val uiState: Flow<PlaybackState> = _state
            .map { PlaybackStateRules.withoutProgress(it) }
            .distinctUntilChanged()
    }
}
