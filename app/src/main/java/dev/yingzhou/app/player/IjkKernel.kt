package dev.yingzhou.app.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.diagnostics.AppLog
import dev.yingzhou.app.player.kernel.DecoderMode
import dev.yingzhou.app.player.kernel.KernelOptions
import dev.yingzhou.app.player.kernel.KernelPlayerAdapter
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/**
 * IJKPlayer 内核（FFmpeg 软解 + MediaCodec 硬解可选）。
 * 失败经适配层 playerError 上抛，PlaybackService 回退链兜底换核。
 * 注意：官方 0.8.8 的 .so 较旧（FFmpeg 3.4），个别新编码/16KB 页设备可能加载失败，
 * 加载失败在构造期抛出，由 Registry/Service 回退 Exo，不崩 App。
 *
 * 清单30 回退补齐（本文件内自救，不依赖上层新入口）：
 * 1. 无错误事件的卡死有看门狗：prepare 超时 / prepared 后黑屏无首帧 /
 *    播放中缓冲停滞，超时转内核类错误上抛进回退链（KernelWatchdogRules）。
 * 2. onError 按 what/extra 分映射（IjkErrorRules），原文写 AppLog trace。
 * 3. 硬解 prepare/首帧失败先关 mediacodec 软解同集同位重试一档，
 *    仍失败才上抛换核；网络/HTTP/容器类不做软解重试。
 * 4. 换核 Surface 顺序：新实例无面时 prepare 先等面（有界），
 *    setSurface 在 setDataSource/prepareAsync 之前完成，
 *    不再让 MediaCodec 在无面下初始化、面中途迟到。
 */
class IjkKernel(context: Context, private val options: KernelOptions) : VideoKernel {
    override val id: String = "ijk"
    private val appContext = context.applicationContext
    private var released = false
    // native 未 prepared 前禁止 start/seek/setSpeed：旧版 ijk 在未就绪状态
    // 调 start 会把 ffplayer 状态机打乱，表现为播放中途 SIGSEGV/SIGBUS。
    @Volatile private var prepared = false
    private var resumeMs = 0L
    private var surface: Surface? = null
    /** 已真正喂给 native 的 Surface；同面重复 setSurface 是旧 ijk
     *  渲染线程重建窗口的原生崩溃面之一，只在真变化时才调。 */
    private var boundSurface: Surface? = null
    /** reset/prepare/stop/release 进行中：期间禁止读 native 位置/时长，
     *  与 native 状态机并发读 currentPosition 是 SIGSEGV 经典路径。 */
    @Volatile private var nativeTransition = false
    @Volatile private var cachedPositionMs = 0L
    @Volatile private var cachedDurationMs = 0L
    @Volatile private var cachedPlaying = false
    /** 原生崩溃隔离：硬解崩过强制软解，软解崩过整核隔离（见 IjkCrashGuard）。 */
    private val crashGuard = IjkCrashGuard(appContext)
    private var crashAttemptId: String? = null
    private var surfaceRestartedGeneration = -1L
    private var surfaceRestartCount = 0

    // ---- 清单30 状态（全部主线程访问，native 回调亦在主线程投递） ----
    private val mainHandler = Handler(Looper.getMainLooper())
    /** 每次外部 prepare/stop/release 递增，旧代次的迟到回调与定时器作废。 */
    private var generation = 0L
    /** 已向适配层发布过错误的代次，防看门狗/onError 双发与迟到 prepared 翻案。 */
    private var failedGeneration = -1L
    private var currentRequest: PendingPrepare? = null
    /** 等 Surface 到达才真正 prepareAsync 的待发请求（换核面迟到路径）。 */
    private var pendingPrepare: PendingPrepare? = null
    private var softRetried = false
    /** 当前这一档正在跑软解重试（applyOptions 据此关 mediacodec）。 */
    private var softAttempt = false
    private var prepareRequestedAtMs = 0L
    private var prepareStartedAtMs = 0L
    private var preparedAtMs = 0L
    private var bufferingSinceMs = 0L
    private var lastPositionMs = 0L
    private var lastPositionAdvanceAtMs = 0L
    private var lastTickAtMs = 0L
    private var watchdogArmed = false
    private var surfaceBoundAtPrepare = false

    private data class PendingPrepare(
        val generation: Long,
        val data: PlayerData,
        val mediaId: String,
        val title: String,
        val episode: String,
        val resumeMs: Long,
        val requestedAtMs: Long,
    )

    private val hardwareDecoding: Boolean
        get() = options.decoderMode != DecoderMode.SOFTWARE && !softAttempt &&
            crashGuard.allowsHardware()

    private val adapter = KernelPlayerAdapter(
        onPlayWhenReady = { if (it) play() else pause() },
        onSeek = { seekTo(it) },
        onStop = { stop() },
        onRelease = { release() },
        onSpeed = { if (prepared && !released) runCatching { player.setSpeed(it) } },
        onSurface = { attachSurface(it) },
        positionSupplier = { positionMs },
    )

    // 构造期崩溃标记：IjkMediaPlayer 构造即 load .so + 建 native
    // 实例，此前标记只在 prepare 前落，构造期 SIGSEGV 无证据、
    // 隔离永不触发。整核隔离直接抛（不碰 native）；同进程已有
    // 活跃尝试时不覆盖其标记。构造成功在 init 末尾清掉，
    // prepare 时再按本集硬/软口径重新落标记。
    private val constructionAttemptId: String? = run {
        check(!crashGuard.kernelQuarantined()) {
            "IJK 上次原生崩溃已隔离，已回退其他内核"
        }
        crashGuard.beginAttemptIfIdle(hardwareDecoding)
    }

    private val player: IjkMediaPlayer = try {
        IjkMediaPlayer().also { applyOptions(it) }
    } catch (t: Throwable) {
        // Java 层构造失败（.so 加载抛错等）不是原生崩溃，清标记；
        // 真 SIGSEGV 走不到这里，标记保留供下次启动隔离。
        crashGuard.clearAttempt(constructionAttemptId)
        throw t
    }

    private fun log(title: String, level: String = "INFO", detail: String = "") {
        // 只记阶段与错误码原文，不记 URL/请求头值（脱敏口径与全仓一致）。
        runCatching { AppLog.record("播放", title, level, detail) }
    }

    /**
     * 构造期与每次 reset 后都要设：ijk 的 reset 会重建 native 播放器，
     * 旧 option 是否保留在 0.8.8 上不可靠，prepare 里 reset 后重设一遍，
     * 保证硬解/缓冲档与构造期一致，不静默退回默认档。
     */
    private fun applyOptions(player: IjkMediaPlayer) {
        // 硬解开关跟随解码策略；软解优先或软解重试档关 MediaCodec。
        val hw = hardwareDecoding
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", if (hw) "1" else "0")
        // 硬解范围（ijkplayer ff_ffplay_options）：全部视频 /
        // H.264+HEVC / 仅 H.264，范围外编码走 FFmpeg 软解。
        val scope = options.ijkHwScope
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos",
            if (hw && scope == dev.yingzhou.app.player.kernel.IjkHwScope.ALL) "1" else "0")
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-avc", if (hw) "1" else "0")
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-hevc",
            if (hw && scope != dev.yingzhou.app.player.kernel.IjkHwScope.AVC) "1" else "0")
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-auto-rotate", if (hw) "1" else "0")
        // 音频输出：OpenSL ES 低延迟 / AudioTrack 兼容（默认）。
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", if (options.ijkOpenSles) "1" else "0")
        // 环路过滤（codec skip_loop_filter）：48=关过滤软解更流畅画质略降，0=画质优先。
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter",
            if (options.ijkSkipLoopFilter) "48" else "0")
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "overlay-format", IjkMediaPlayer.SDL_FCC_RV32.toString())
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", options.ijkFrameDrop.value.toString())
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "enable-accurate-seek", if (options.ijkAccurateSeek) "1" else "0")
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", "0")
        // 弱网/直播：探测与缓冲收紧，边下边播不整集下载。
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "probesize", options.ijkProbe.bytes.toString())
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", options.ijkProbe.micros.toString())
        // 直播关 packet-buffering 等待：有数据就出画追边缘（对齐 Exo 直播档
        // 约 500ms 起播）；点播保留 1 防起播即卡。
        // 优化56-路D：max-buffer-size 按预设分档（旧版固定 15MB，弱网档
        // 攒不够、直播/低内存机又偏大），低内存机减半。
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", if (options.live) "0" else "1")
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "max-buffer-size",
            BufferMemoryRules.ijkMaxBufferBytes(options.buffer, options.live,
                PlaybackDiskCache.isLowRamDevice(appContext)).toString())
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "min-frames", "2")
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", "1")
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "timeout", "10000000")
        player.setWakeMode(appContext, android.os.PowerManager.PARTIAL_WAKE_LOCK)
        // 硬解分辨率变化（HLS 自适应切码率/切集分辨率不同）必须开：
        // 官方 demo 默认开启，缺失时 mediacodec 在分辨率变化点原生崩溃。
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER,
            "mediacodec-handle-resolution-change", if (hw) "1" else "0")
    }

    init {
        player.setOnPreparedListener {
            // 待发（等面）期间的 prepared 是上一集迟到回调，作废；
            // 本代次已发布错误后迟到 prepared 不许翻案。
            if (released || pendingPrepare != null || failedGeneration == generation) {
                return@setOnPreparedListener
            }
            prepared = true
            nativeTransition = false
            cachedDurationMs = runCatching { player.duration.coerceAtLeast(0) }.getOrDefault(0)
            cachedPositionMs = resumeMs
            val now = SystemClock.elapsedRealtime()
            preparedAtMs = now
            lastPositionMs = resumeMs
            lastPositionAdvanceAtMs = now
            adapter.durationMs = player.duration.coerceAtLeast(0)
            adapter.kernelPlaybackState = Player.STATE_READY
            if (adapter.speed != 1f) runCatching { player.setSpeed(adapter.speed) }
            // 先 start 再 seek：老 ijk 在 HLS 上未 start 先 seek 有卡死面；
            // seek 失败不抛，退回从头播并记日志。
            // 硬解无有效 Surface 时不 start：MediaCodec 对已销毁窗口
            // 出首帧是原生崩溃面；面到达后 attachSurface 再 start+seek。
            val canStart = !hardwareDecoding || surface?.isValid == true
            if (adapter.kernelPlayWhenReady && canStart) {
                runCatching { player.start() }
                cachedPlaying = true
            } else if (!canStart) {
                log("IJK prepared但无Surface暂缓start", "WARN", "hw=$hardwareDecoding")
            }
            if (resumeMs > 0 && canStart) {
                val target = resumeMs
                resumeMs = 0
                runCatching { player.seekTo(target) }.onFailure {
                    log("IJK续播seek失败", "WARN",
                        "resumeMs=$target error=${it.javaClass.simpleName}")
                }
            }
            log("IJK已prepared", detail =
                "prepareMs=${if (prepareStartedAtMs > 0) now - prepareStartedAtMs else -1} " +
                    "hw=$hardwareDecoding softAttempt=$softAttempt surfaceBound=$surfaceBoundAtPrepare")
            adapter.refresh()
        }
        player.setOnInfoListener { _, what, _ ->
            if (released || pendingPrepare != null || failedGeneration == generation) {
                return@setOnInfoListener true
            }
            val now = SystemClock.elapsedRealtime()
            when (what) {
                IMediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                    adapter.kernelPlaybackState = Player.STATE_BUFFERING
                    if (bufferingSinceMs == 0L) bufferingSinceMs = now
                }
                IMediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                    adapter.kernelPlaybackState = Player.STATE_READY
                    bufferingSinceMs = 0L
                }
                IMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> {
                    adapter.kernelPlaybackState = Player.STATE_READY
                    bufferingSinceMs = 0L
                    if (!adapter.firstFrame) {
                        adapter.firstFrame = true
                        StartupTimer.markFirstFrameAndLog()
                        log("IJK首帧", detail =
                            "sincePrepareMs=${if (prepareStartedAtMs > 0) now - prepareStartedAtMs else -1} " +
                                "hw=$hardwareDecoding softAttempt=$softAttempt")
                    }
                }
            }
            adapter.refresh()
            true
        }
        player.setOnBufferingUpdateListener { _, percent ->
            val dur = adapter.durationMs
            if (dur > 0) adapter.bufferedMs = dur * percent.coerceIn(0, 100) / 100
        }
        player.setOnVideoSizeChangedListener { _, w, h, _, _ ->
            if (w in 1..8192 && h in 1..8192) adapter.kernelVideoSize = VideoSize(w, h)
            adapter.refresh()
        }
        player.setOnCompletionListener {
            if (released || pendingPrepare != null) return@setOnCompletionListener
            cachedPlaying = false
            crashGuard.clearAttempt(crashAttemptId); crashAttemptId = null
            disarmWatchdog()
            adapter.kernelPlaybackState = Player.STATE_ENDED
            adapter.refresh()
        }
        player.setOnErrorListener { _, what, extra ->
            if (released || pendingPrepare != null) return@setOnErrorListener true
            if (failedGeneration == generation) return@setOnErrorListener true
            val mapped = IjkErrorRules.map(what, extra)
            val now = SystemClock.elapsedRealtime()
            // what/extra 原文进 trace：旧版诊断日志里查不到 native 错误码。
            log("IJK播放错误", "ERROR",
                "what=$what extra=$extra mapped=${mapped.errorCodeName} " +
                    "category=${mapped.category} hw=$hardwareDecoding " +
                    "softAttempt=$softAttempt prepared=$prepared " +
                    "firstFrame=${adapter.firstFrame} " +
                    "elapsedMs=${if (prepareStartedAtMs > 0) now - prepareStartedAtMs else -1}")
            if (IjkErrorRules.shouldSoftRetry(mapped, hardwareDecoding, softRetried) &&
                startSoftRetry("onError what=$what extra=$extra")) {
                return@setOnErrorListener true
            }
            prepared = false
            failWith(PlaybackException(
                "IJK 播放失败（$what/$extra · ${mapped.errorCodeName}）",
                null, errorCodeFor(mapped.errorCodeName)))
            true
        }
        player.setOnSeekCompleteListener { adapter.refresh() }
        crashGuard.clearAttempt(constructionAttemptId)
    }

    override var listener: Player.Listener? = null
        set(value) {
            field?.let { adapter.removeListener(it) }
            field = value
            value?.let { adapter.addListener(it) }
        }

    override fun isAvailable(): Boolean = !released

    override fun prepare(data: PlayerData) = prepare(data, "", "", "", 0)

    override fun prepare(data: PlayerData, mediaId: String, title: String, episode: String, resumeMs: Long) {
        check(!released) { "播放器已停止，请重新打开播放页" }
        require(data.url.isNotBlank()) { "播放地址为空" }
        generation++
        softRetried = false
        softAttempt = false
        failedGeneration = -1L
        // 直播从边缘起播，不套历史续播位（与 Exo 直播档同口径）。
        this.resumeMs = if (options.live) 0 else resumeMs.coerceAtLeast(0)
        adapter.error = null
        adapter.firstFrame = false
        adapter.kernelPlaybackState = Player.STATE_BUFFERING
        adapter.durationMs = 0
        adapter.metadata = MediaMetadata.Builder().setTitle(title).setSubtitle(episode)
            .setDisplayTitle("$title · $episode").build()
        adapter.kernelMediaItem = MediaItem.Builder().setUri(data.url).setMediaId(mediaId)
            .setMediaMetadata(adapter.metadata).build()
        PlaybackDiskCache.cancelPreloads()
        prepared = false
        val now = SystemClock.elapsedRealtime()
        val request = PendingPrepare(generation, data, mediaId, title, episode,
            this.resumeMs, now)
        currentRequest = request
        prepareRequestedAtMs = now
        prepareStartedAtMs = 0L
        preparedAtMs = 0L
        bufferingSinceMs = now
        lastPositionMs = this.resumeMs
        lastPositionAdvanceAtMs = now
        if (surface?.isValid == true) {
            startPrepare(request)
        } else {
            // 换核/重建后新实例无面：先停旧流，再等新 PlayerView 把面
            // 喂进来才 prepareAsync（看门狗 tick 兜底超时无面起播，
            // 后台/纯音频不等死）。旧版同步 prepare、面中途迟到，
            // MediaCodec 无面初始化是黑屏/报错经典路径。
            // 不先 stop 旧流：startPrepare 的 reset 自会取消旧 prepare，
            // stop+reset 连打是旧 ijk 状态机原生崩溃面。
            pendingPrepare = request
            log("IJK等待Surface再prepare", "WARN",
                "live=${options.live} waitMs=${KernelWatchdogRules.surfaceWaitMs(options.live)}")
            armWatchdog()
        }
        adapter.refresh()
    }

    /**
     * 真正启动 native prepare。顺序固定：stop→reset→重设 option→
     * 绑 Surface→setDataSource→prepareAsync，面必须在 prepareAsync 前。
     * 同步异常转适配层错误进回退链，不再从 accept 抛给 UI。
     */
    private fun startPrepare(request: PendingPrepare) {
        if (released || request.generation != generation) return
        pendingPrepare = null
        currentRequest = request
        resumeMs = request.resumeMs
        prepared = false
        adapter.error = null
        adapter.firstFrame = false
        adapter.kernelPlaybackState = Player.STATE_BUFFERING
        val now = SystemClock.elapsedRealtime()
        prepareStartedAtMs = now
        preparedAtMs = 0L
        bufferingSinceMs = now
        lastPositionMs = resumeMs
        lastPositionAdvanceAtMs = now
        surfaceBoundAtPrepare = surface?.isValid == true
        // 崩溃标记必须在碰 native 之前同步落盘；整核隔离时根本不进 native。
        crashAttemptId = crashGuard.beginAttempt(hardwareDecoding)
        if (crashAttemptId == null) {
            log("IJK整核隔离拒绝prepare", "ERROR", "上次软解原生崩溃，自动回退其他内核")
            // 整核隔离时连 reset 都不碰 native，直接发布内核类错误进回退链。
            failedGeneration = generation
            adapter.error = PlaybackException(
                "IJK 上次原生崩溃已隔离，自动切换其他内核", null,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)
            adapter.kernelPlaybackState = Player.STATE_IDLE
            adapter.refresh()
            return
        }
        if (!hardwareDecoding && options.decoderMode != DecoderMode.SOFTWARE && !softAttempt) {
            log("IJK硬解隔离强制软解", "WARN", "上次硬解原生崩溃，本集关 MediaCodec")
        }
        val headers = PlaybackChainRules.normalizeHeaders(request.data.url, request.data.header)
        // IJK 用 headers map 带 UA/Referer；无 UA 时补默认 UA 防 CDN 403。
        val withUa = if (headers.keys.any { it.equals("user-agent", true) }) headers
            else headers + ("User-Agent" to ExoKernel.USER_AGENT)
        nativeTransition = true
        cachedPlaying = false
        val result = runCatching {
            // 只 reset 不 stop：reset 自会取消旧 prepare/停旧流，
            // stop+reset+setSurface 同面连打是真机原生崩溃嫌疑路径。
            player.reset()
            applyOptions(player)
            // Surface 已销毁（isValid=false）绝不能再喂给 native，渲染线程会段错误；
            // 同面不重复喂，面真变化/解绑才调 setSurface。
            val targetSurface = surface?.takeIf { it.isValid }
            if (boundSurface !== targetSurface) {
                player.setSurface(targetSurface)
                boundSurface = targetSurface
            }
            player.setDataSource(appContext, android.net.Uri.parse(request.data.url), withUa)
            player.prepareAsync()
        }
        if (result.isFailure) {
            nativeTransition = false
            val error = result.exceptionOrNull()
            log("IJK准备同步失败", "ERROR",
                "error=${error?.javaClass?.simpleName} hw=$hardwareDecoding softAttempt=$softAttempt")
            if (IjkErrorRules.shouldSoftRetry(
                    IjkErrorRules.map(1, 0), hardwareDecoding, softRetried) &&
                startSoftRetry("prepare同步异常 ${error?.javaClass?.simpleName}")) {
                return
            }
            failWith(PlaybackException(
                "IJK 准备失败（${error?.javaClass?.simpleName}）", error,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
            return
        }
        // 头名清单+format 进 trace（不记值/URL），分片头传播问题可取证。
        log("IJK准备", detail =
            "live=${options.live} hw=$hardwareDecoding softAttempt=$softAttempt " +
                "surfaceBound=$surfaceBoundAtPrepare format=${request.data.format.take(32)} " +
                "headers=${withUa.keys.sorted().joinToString(",")}")
        StartupTimer.mark(StartupTimer.Stage.PREPARE)
        armWatchdog()
        adapter.refresh()
    }

    /**
     * 硬解失败软解重试一档：同集、同位（prepared 后取当前位置，
     * 未 prepared 取续播位）、关 mediacodec 重 prepare。闩锁
     * softRetried 保证只重试一次，仍失败上抛回退链换核。
     */
    private fun startSoftRetry(reason: String): Boolean {
        val request = currentRequest ?: return false
        if (released || softRetried) return false
        softRetried = true
        softAttempt = true
        val position = when {
            options.live -> 0L
            prepared -> positionMs.coerceAtLeast(0)
            else -> resumeMs.coerceAtLeast(0)
        }
        val now = SystemClock.elapsedRealtime()
        val retry = request.copy(resumeMs = position, requestedAtMs = now)
        currentRequest = retry
        prepareRequestedAtMs = now
        log("IJK硬解失败切软解重试", "WARN", "reason=$reason positionMs=$position")
        adapter.error = null
        adapter.firstFrame = false
        adapter.kernelPlaybackState = Player.STATE_BUFFERING
        if (surface?.isValid == true) {
            startPrepare(retry)
        } else {
            pendingPrepare = retry
            armWatchdog()
            adapter.refresh()
        }
        return true
    }

    // ---- 看门狗：缓冲/黑屏无错误事件时超时处置 ----

    private val watchdogRunnable = object : Runnable {
        override fun run() = tickWatchdog()
    }

    private fun armWatchdog() {
        disarmWatchdog()
        if (released) return
        watchdogArmed = true
        lastTickAtMs = SystemClock.elapsedRealtime()
        mainHandler.postDelayed(watchdogRunnable, KernelWatchdogRules.TICK_MS)
    }

    private fun disarmWatchdog() {
        watchdogArmed = false
        mainHandler.removeCallbacks(watchdogRunnable)
    }

    private fun tickWatchdog() {
        if (released || !watchdogArmed) return
        val now = SystemClock.elapsedRealtime()
        val delta = (now - lastTickAtMs).coerceAtLeast(0)
        lastTickAtMs = now
        if (!adapter.kernelPlayWhenReady) {
            // 暂停冻结全部基准：暂停期间不累计超时，用户暂停看缓冲
            // 不该被看门狗换核；恢复播放后从冻结处继续计。
            if (prepareRequestedAtMs > 0) prepareRequestedAtMs += delta
            if (prepareStartedAtMs > 0) prepareStartedAtMs += delta
            if (preparedAtMs > 0) preparedAtMs += delta
            if (bufferingSinceMs > 0) bufferingSinceMs += delta
            if (lastPositionAdvanceAtMs > 0) lastPositionAdvanceAtMs += delta
            pendingPrepare?.let {
                pendingPrepare = it.copy(requestedAtMs = it.requestedAtMs + delta)
            }
            mainHandler.postDelayed(watchdogRunnable, KernelWatchdogRules.TICK_MS)
            return
        }
        // 等面超时：后台/纯音频无面也起播，面迟到再中途绑定。
        pendingPrepare?.let { pending ->
            if (now - pending.requestedAtMs >=
                KernelWatchdogRules.surfaceWaitMs(options.live)) {
                log("IJK等Surface超时无面起播", "WARN",
                    "waitedMs=${now - pending.requestedAtMs} live=${options.live}")
                startPrepare(pending)
                return
            }
            mainHandler.postDelayed(watchdogRunnable, KernelWatchdogRules.TICK_MS)
            return
        }
        if (adapter.error != null ||
            adapter.kernelPlaybackState == Player.STATE_ENDED ||
            adapter.kernelPlaybackState == Player.STATE_IDLE) {
            disarmWatchdog()
            return
        }
        val position = if (prepared) positionMs else resumeMs
        if (kotlin.math.abs(position - lastPositionMs) > 2_000) {
            // seek 跳变（含回退）：重置推进基准，防回退后正常播放
            // 因位置低于旧基准被误判停滞。
            lastPositionMs = position
            lastPositionAdvanceAtMs = now
        } else if (position > lastPositionMs + 250) {
            lastPositionMs = position
            lastPositionAdvanceAtMs = now
        }
        val verdict = KernelWatchdogRules.decide(
            live = options.live,
            playWhenReady = adapter.kernelPlayWhenReady,
            prepared = prepared,
            firstFrame = adapter.firstFrame,
            buffering = adapter.kernelPlaybackState == Player.STATE_BUFFERING,
            hasSurface = surface?.isValid == true,
            prepareElapsedMs = if (prepareRequestedAtMs > 0) now - prepareRequestedAtMs else 0,
            sincePreparedMs = if (preparedAtMs > 0) now - preparedAtMs else 0,
            // 缓冲事件与位置停滞取较大者：BUFFERING_START 缺失时
            // 位置停滞兜底，防无事件卡死漏检。
            bufferingElapsedMs = maxOf(
                if (bufferingSinceMs > 0) now - bufferingSinceMs else 0,
                if (adapter.firstFrame && lastPositionAdvanceAtMs > 0) {
                    now - lastPositionAdvanceAtMs
                } else 0,
            ),
            positionAdvancing = prepared && now - lastPositionAdvanceAtMs < 3_000,
            hardwareDecoding = hardwareDecoding,
            softRetried = softRetried,
            softAttempt = softAttempt,
        )
        when (verdict.action) {
            KernelWatchdogRules.Action.NONE ->
                mainHandler.postDelayed(watchdogRunnable, KernelWatchdogRules.TICK_MS)
            KernelWatchdogRules.Action.SOFT_RETRY -> {
                log("IJK看门狗超时", "WARN",
                    "reason=${verdict.reason} hw=$hardwareDecoding softAttempt=$softAttempt " +
                        "prepared=$prepared firstFrame=${adapter.firstFrame}")
                if (!startSoftRetry("watchdog ${verdict.reason}")) {
                    failWatchdog(verdict.reason)
                }
            }
            KernelWatchdogRules.Action.FAIL -> failWatchdog(verdict.reason)
        }
    }

    private fun failWatchdog(reason: KernelWatchdogRules.Reason) {
        val now = SystemClock.elapsedRealtime()
        log("IJK看门狗超时上抛", "ERROR",
            "reason=$reason hw=$hardwareDecoding softAttempt=$softAttempt " +
                "prepared=$prepared firstFrame=${adapter.firstFrame} " +
                "surfaceBound=${surface?.isValid == true} " +
                "prepareElapsedMs=${if (prepareRequestedAtMs > 0) now - prepareRequestedAtMs else -1} " +
                "sincePreparedMs=${if (preparedAtMs > 0) now - preparedAtMs else -1} " +
                "bufferingElapsedMs=${if (bufferingSinceMs > 0) now - bufferingSinceMs else -1}")
        // 黑屏无首帧按解码类、prepare/缓冲停滞按超时类上抛，
        // 两者都在回退链的内核类错误集内，自动换核接手。
        val code = if (reason == KernelWatchdogRules.Reason.NO_FIRST_FRAME) {
            PlaybackException.ERROR_CODE_DECODING_FAILED
        } else {
            PlaybackException.ERROR_CODE_TIMEOUT
        }
        prepared = false
        failWith(PlaybackException("IJK 播放超时（$reason，无错误事件）", null, code))
    }

    /** 发布错误（每代次只发一次）并停 native，防卡死 prepare 继续占网。 */
    private fun failWith(error: PlaybackException) {
        if (released || failedGeneration == generation) return
        failedGeneration = generation
        disarmWatchdog()
        pendingPrepare = null
        prepared = false
        adapter.error = error
        adapter.kernelPlaybackState = Player.STATE_IDLE
        cachedPlaying = false
        // 用 reset 取消卡死的 prepare，不用 stop：onError 后/prepare
        // 中途 stop 是旧 ijk 原生崩溃面；reset 干净返回才清崩溃标记，
        // reset 中崩溃则标记保留，下次启动隔离降档。
        nativeTransition = true
        val resetOk = runCatching { player.reset() }.isSuccess
        nativeTransition = false
        boundSurface = null
        // reset 没干净返回时 native 可能还在跑：保留标记，
        // 之后真崩溃仍能归因隔离（旧版无条件清，与注释不符）。
        if (resetOk) { crashGuard.clearAttempt(crashAttemptId); crashAttemptId = null }
        adapter.refresh()
    }

    private fun errorCodeFor(errorCodeName: String): Int = when (errorCodeName) {
        "ERROR_CODE_TIMEOUT" -> PlaybackException.ERROR_CODE_TIMEOUT
        "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED" ->
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT" ->
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        "ERROR_CODE_IO_BAD_HTTP_STATUS" -> PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        "ERROR_CODE_IO_FILE_NOT_FOUND" -> PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
        "ERROR_CODE_IO_NO_PERMISSION" -> PlaybackException.ERROR_CODE_IO_NO_PERMISSION
        "ERROR_CODE_IO_UNSPECIFIED" -> PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED" ->
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED" ->
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
        "ERROR_CODE_DECODING_FAILED" -> PlaybackException.ERROR_CODE_DECODING_FAILED
        else -> PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
    }

    override fun exoPlayer(): Player = adapter

    override fun attachSurface(surface: Surface?) {
        if (released) return
        // 无效 Surface 按解绑处理，不把已销毁的 native window 交给 ijk。
        val valid = surface?.takeIf { it.isValid }
        this.surface = valid
        val pending = pendingPrepare
        if (valid != null && pending != null) {
            // 面到齐才真正 prepare：startPrepare 内 setSurface 在
            // setDataSource/prepareAsync 之前，顺序由此保证。
            log("IJK Surface到达开始prepare", detail =
                "waitedMs=${SystemClock.elapsedRealtime() - pending.requestedAtMs}")
            startPrepare(pending)
            return
        }
        if (valid == null && pending != null) {
            // 还在等面时收到解绑通知：继续等新面/看门狗超时，不碰 native。
            return
        }
        if (valid === boundSurface) {
            // 同面重复通知（重组/PlayerView 重绑）不碰 native。
            maybeStartAfterSurface()
            return
        }
        if (valid != null && prepareStartedAtMs > 0 && !prepared &&
            adapter.error == null && failedGeneration != generation &&
            currentRequest != null &&
            (surfaceRestartedGeneration != generation || surfaceRestartCount < 3)) {
            // prepare 中途换面：硬解下中途 setSurface 让 MediaCodec
            // 换窗口是原生崩溃面；同集同位带新面重 prepare
            // （每代次最多 3 次防面抖动循环；旧版只许一次，第二次
            // 换面就直落中途 setSurface，正是注释要避的崩溃面）。
            if (surfaceRestartedGeneration != generation) {
                surfaceRestartedGeneration = generation; surfaceRestartCount = 0
            }
            surfaceRestartCount++
            log("IJK Surface在prepare中途迟到带面重备", "WARN",
                "sincePrepareMs=${SystemClock.elapsedRealtime() - prepareStartedAtMs}")
            startPrepare(currentRequest!!)
            return
        }
        // 空闲期（stop 后/首播前）只记面不绑 native：绑了之后
        // startPrepare 的 reset 后同面跳过 setSurface，reset 若清掉
        // native 面就黑屏且 surfaceBoundAtPrepare 还报 true。
        if (currentRequest == null && !prepared) return
        runCatching { player.setSurface(valid) }
        boundSurface = valid
        maybeStartAfterSurface()
    }

    /** prepared 时因无面暂缓的 start，面到达后补 start+续播 seek。 */
    private fun maybeStartAfterSurface() {
        if (released || !prepared || surface?.isValid != true) return
        if (!adapter.kernelPlayWhenReady || cachedPlaying) return
        runCatching { player.start() }
        cachedPlaying = true
        if (resumeMs > 0) {
            val target = resumeMs
            resumeMs = 0
            runCatching { player.seekTo(target) }
        }
        adapter.refresh()
    }

    override fun setSubtitlesEnabled(enabled: Boolean): Boolean = false

    override fun play() {
        if (released) return
        adapter.kernelPlayWhenReady = true
        // 未 prepared 只记意图，onPrepared 里再 start（start-on-prepared=0）；
        // 硬解无有效面同样只记意图，面到再 start，不对销毁窗口出帧。
        if (prepared && (!hardwareDecoding || surface?.isValid == true)) {
            runCatching { if (!cachedPlaying) player.start() }
            cachedPlaying = true
        }
        adapter.refresh()
    }

    override fun pause() {
        if (released) return
        adapter.kernelPlayWhenReady = false
        if (prepared && cachedPlaying) runCatching { player.pause() }
        cachedPlaying = false
        adapter.refresh()
    }

    override fun seekTo(positionMs: Long) {
        val dur = durationMs
        val target = if (dur > 0) positionMs.coerceIn(0, dur) else positionMs.coerceAtLeast(0)
        if (released) return
        // 未 prepared 的 seek 记为续播位，prepared 后统一跳，不提前碰 native。
        if (!prepared) {
            resumeMs = target
            pendingPrepare = pendingPrepare?.copy(resumeMs = target)
            currentRequest = currentRequest?.copy(resumeMs = target)
            return
        }
        runCatching { player.seekTo(target) }
        cachedPositionMs = target
        // seek 后重置看门狗推进基准，缓冲计时从 seek 点重新累计。
        val now = SystemClock.elapsedRealtime()
        lastPositionMs = target
        lastPositionAdvanceAtMs = now
        if (bufferingSinceMs > 0) bufferingSinceMs = now
        adapter.refresh()
    }

    override fun stop() {
        if (released) return
        val wasPrepared = prepared
        generation++
        failedGeneration = -1L
        pendingPrepare = null
        currentRequest = null
        disarmWatchdog()
        prepared = false
        adapter.kernelPlayWhenReady = false
        adapter.kernelPlaybackState = Player.STATE_IDLE
        adapter.kernelMediaItem = null
        cachedPlaying = false
        nativeTransition = true
        // 已 prepared 才 stop；prepare 中途用 reset 取消，不 stop
        // 未就绪的 native 状态机。干净返回后才清崩溃标记。
        val stoppedOk = if (wasPrepared) runCatching { player.stop() }.isSuccess
            else runCatching { player.reset() }.isSuccess
        nativeTransition = false
        boundSurface = null
        if (stoppedOk) { crashGuard.clearAttempt(crashAttemptId); crashAttemptId = null }
        adapter.refresh()
    }

    override fun release() {
        if (released) return
        released = true
        generation++
        pendingPrepare = null
        currentRequest = null
        disarmWatchdog()
        prepared = false
        listener = null
        // 先解绑 Surface 再停/释放，避免渲染线程对已释放实例出帧；
        // 回调全部摘掉，release 后不再有监听器碰 native。
        if (boundSurface != null) runCatching { player.setSurface(null) }
        boundSurface = null
        surface = null
        cachedPlaying = false
        nativeTransition = true
        player.setOnPreparedListener(null)
        player.setOnInfoListener(null)
        player.setOnBufferingUpdateListener(null)
        player.setOnVideoSizeChangedListener(null)
        player.setOnCompletionListener(null)
        player.setOnErrorListener(null)
        player.setOnSeekCompleteListener(null)
        // 不 stop 再 release：release 自会停 native，连打是崩溃面。
        val releasedOk = runCatching { player.release() }.isSuccess
        nativeTransition = false
        if (releasedOk) { crashGuard.clearAttempt(crashAttemptId); crashAttemptId = null }
    }

    // 位置/时长/播放态只在主线程且 prepared 且不在 reset/prepare
    // 过渡期才读 native，其余一律回缓存：后台线程或状态机过渡期
    // 并发读 currentPosition 是旧 ijk 原生崩溃经典路径。
    override val positionMs: Long
        get() {
            if (released) return 0
            if (prepared && !nativeTransition &&
                Looper.myLooper() == Looper.getMainLooper()) {
                cachedPositionMs = runCatching {
                    player.currentPosition.coerceAtLeast(0)
                }.getOrDefault(cachedPositionMs)
            }
            return cachedPositionMs
        }
    override val durationMs: Long
        get() {
            if (released) return 0
            if (prepared && !nativeTransition &&
                Looper.myLooper() == Looper.getMainLooper()) {
                cachedDurationMs = runCatching {
                    player.duration.coerceAtLeast(0)
                }.getOrDefault(cachedDurationMs)
            }
            return cachedDurationMs
        }
    override val isPlaying: Boolean
        get() = !released && cachedPlaying

    companion object {
        /** native 库能否加载（KernelRegistry.capabilities 已接线并缓存结果）。 */
        fun nativeLoadable(): Boolean = runCatching {
            // 只走官方 loadLibrariesOnce 一条路：失败后手工按序
            // System.loadLibrary 重试会让半加载的 .so 状态更乱，
            // 且探测失败时 capabilities 仍保留手动尝试入口。
            IjkMediaPlayer.loadLibrariesOnce(null); true
        }.getOrDefault(false)
    }
}
