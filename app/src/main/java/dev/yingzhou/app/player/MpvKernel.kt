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
import dev.jdtech.mpv.MPVLib
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.diagnostics.AppLog
import dev.yingzhou.app.player.kernel.KernelOptions
import dev.yingzhou.app.player.kernel.KernelPlayerAdapter

/**
 * MPV 内核（libmpv + FFmpeg + libplacebo，硬解 mediacodec-copy）。
 * 格式/编码兼容最强（MKV/ASS/DTS 等），包体代价最大（见 record）。
 * 需 Android 8.0+（API 26）；低版本 Registry 直接判不可用回退 Exo。
 * 失败经适配层 playerError 上抛，PlaybackService 换核回滚兜底。
 *
 * 渲染走 gpu-next（libplacebo，AVBox 同款经验）：杜比视界（尤其
 * Profile 5 的 IPTPQc2 色彩）与 HDR10 的 reshaping / 色调映射只有
 * libplacebo 做，旧 vo=gpu 直出会偏色（发绿/发紫）。vo 写回退链
 * "gpu-next,gpu"：设备 GL ES 不够或 libplacebo 初始化失败时 mpv
 * 自动退回 gpu，不至于整个 MPV 内核黑屏。帧必须过 VO 处理才有
 * 上述色彩管线，故硬解用 mediacodec-copy（帧拷回 GPU）；直出
 * Surface 的 mediacodec 会绕过 libplacebo，且与 gpu/gpu-next 本就
 * 不兼容（只配 vo=mediacodec_embed），此前实际是静默退软解。
 *
 * 稳定性（与 IJK 同口径，此前 MPV 三样全缺）：
 * 1. 原生崩溃隔离（MpvCrashGuard）：loadfile 前同步落标记，硬解
 *    崩过强制软解、软解崩过整核隔离，不反复闪退同一集。
 * 2. 看门狗（KernelWatchdogRules）：loadfile 无 FILE_LOADED、loaded
 *    后黑屏无首帧、播放中缓冲停滞且无错误事件时，超时转内核类
 *    错误上抛进回退链，不再永远转圈/黑屏（Service 卡顿自愈只认
 *    BUFFERING 且只换线/重备同核，READY 黑屏它接不住）。
 * 3. 硬解失败软解重试一档：VO/AO/解码类错误或看门狗超时先关
 *    hwdec 同集同位重载，仍失败才上抛换核；容器类不做软解重试。
 */
class MpvKernel(context: Context, private val options: KernelOptions) : VideoKernel {
    override val id: String = "mpv"
    private val appContext = context.applicationContext
    @Volatile private var released = false
    @Volatile private var resumeMs = 0L
    private var surface: Surface? = null
    /** 已真正喂给 mpv 的 Surface；同面重复 attach 会让 vo 重建窗口
     *  （prepare 每集重绑一次是旧版黑闪/崩溃面），只在真变化时调。 */
    private var boundSurface: Surface? = null
    @Volatile private var posMs = 0L
    @Volatile private var durMs = 0L
    @Volatile private var playing = false

    /** 原生崩溃隔离：硬解崩过强制软解，软解崩过整核隔离。 */
    private val crashGuard = MpvCrashGuard(appContext)
    @Volatile private var crashAttemptId: String? = null

    // ---- 看门狗/重试状态（observer 在 mpv 事件线程、prepare 在主线程，
    // 共享字段 volatile，软重试/失败发布用 lock 串行防双发） ----
    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0L
    @Volatile private var failedGeneration = -1L
    @Volatile private var fileLoaded = false
    @Volatile private var softRetried = false
    @Volatile private var softAttempt = false
    @Volatile private var prepareRequestedAtMs = 0L
    @Volatile private var loadedAtMs = 0L
    @Volatile private var bufferingSinceMs = 0L
    @Volatile private var lastPositionMs = 0L
    @Volatile private var lastPositionAdvanceAtMs = 0L
    @Volatile private var lastTickAtMs = 0L
    @Volatile private var watchdogArmed = false
    /** 自己发 loadfile/stop 引发的旧文件 END_FILE(STOP) 不是失败，
     *  旧版把它写成 STATE_IDLE，新集 BUFFERING 被迟到事件打回空闲。 */
    @Volatile private var ignoreNextStopEndFile = false
    /** FILE_LOADED 后才挂的外挂字幕：loadfile 前 sub-add 会被新文件清掉。 */
    @Volatile private var pendingSubtitle: String = ""
    @Volatile private var currentData: PlayerData? = null
    /** 是否有视频轨（vid 属性）；纯音频无首帧不是黑屏，看门狗不判。 */
    @Volatile private var hasVideoTrack: Boolean? = null

    private val hardwareDecoding: Boolean
        get() = options.decoderMode != dev.yingzhou.app.player.kernel.DecoderMode.SOFTWARE &&
            !softAttempt && crashGuard.allowsHardware()

    private val adapter = KernelPlayerAdapter(
        onPlayWhenReady = { if (it) play() else pause() },
        onSeek = { seekTo(it) },
        onStop = { stop() },
        onRelease = { release() },
        onSpeed = { runCatching { mpv.setPropertyDouble("speed", it.toDouble()) } },
        onSurface = { attachSurface(it) },
        positionSupplier = { posMs },
    )

    // 构造期崩溃标记（与 IJK 同口径）：MPVLib.create/init 即加载
    // libmpv 并建 native 实例，此前标记只在 loadfile 前落，
    // 构造期 SIGSEGV 无证据、隔离永不触发。整核隔离直接抛；
    // 同进程已有活跃尝试时不覆盖。init 成功末尾清掉。
    private val constructionAttemptId: String? = run {
        check(!crashGuard.kernelQuarantined()) {
            "MPV 上次原生崩溃已隔离，已回退其他内核"
        }
        crashGuard.beginAttemptIfIdle(hardwareDecoding)
    }

    private val mpv: MPVLib = try {
        MPVLib.create(appContext)
            ?: throw IllegalStateException("MPV 内核初始化失败")
    } catch (t: Throwable) {
        crashGuard.clearAttempt(constructionAttemptId)
        throw t
    }

    private fun log(title: String, level: String = "INFO", detail: String = "") {
        // 只记阶段与错误码原文，不记 URL/请求头值（脱敏口径与全仓一致）。
        runCatching { AppLog.record("播放", title, level, detail) }
    }

    private val observer = object : MPVLib.EventObserver {
        override fun event(eventId: Int) {
            // stop/release 后迟到的 loaded/restart 不许把 IDLE 打回 READY。
            if (released || currentData == null) return
            when (eventId) {
                MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                    val now = SystemClock.elapsedRealtime()
                    fileLoaded = true
                    loadedAtMs = now
                    lastPositionMs = resumeMs
                    lastPositionAdvanceAtMs = now
                    adapter.kernelPlaybackState = Player.STATE_READY
                    // 字幕在文件真加载后挂，loadfile 前挂会被新文件清掉。
                    if (pendingSubtitle.isNotBlank()) {
                        runCatching { mpv.command(arrayOf("sub-add", pendingSubtitle)) }
                        pendingSubtitle = ""
                    }
                    if (resumeMs > 0) seekTo(resumeMs)
                    if (!adapter.kernelPlayWhenReady) pause()
                    log("MPV已loaded", detail =
                        "prepareMs=${if (prepareRequestedAtMs > 0) now - prepareRequestedAtMs else -1} " +
                            "hw=$hardwareDecoding softAttempt=$softAttempt")
                }
                MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                    adapter.kernelPlaybackState = Player.STATE_READY
                    bufferingSinceMs = 0L
                    if (!adapter.firstFrame) {
                        adapter.firstFrame = true
                        StartupTimer.markFirstFrameAndLog()
                        log("MPV首帧", detail =
                            "sincePrepareMs=${if (prepareRequestedAtMs > 0) SystemClock.elapsedRealtime() - prepareRequestedAtMs else -1} " +
                                "hw=$hardwareDecoding softAttempt=$softAttempt")
                    }
                }
                MPVLib.MpvEvent.MPV_EVENT_SEEK ->
                    adapter.kernelPlaybackState = Player.STATE_BUFFERING
            }
            adapter.refresh()
        }

        override fun eventEndFile(reason: Int, error: Int) {
            if (released) return
            // stop 后迟到的 EOF/ERROR 不是新失败（stop 已清 currentData）。
            if (currentData == null) return
            when (reason) {
                MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF -> {
                    // 新集 loadfile 后迟到的旧集 EOF：fileLoaded 已被
                    // prepare 复位，此时 EOF 不是新集播完，不许清新集
                    // 崩溃标记、不许把 BUFFERING 打回 ENDED。
                    if (!fileLoaded) return
                    disarmWatchdog()
                    crashGuard.clearAttempt(crashAttemptId); crashAttemptId = null
                    adapter.kernelPlaybackState = Player.STATE_ENDED
                }
                MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR -> {
                    val mapped = MpvErrorRules.map(error)
                    log("MPV播放错误", "ERROR",
                        "error=$error mapped=${mapped.errorCodeName} " +
                            "hw=$hardwareDecoding softAttempt=$softAttempt " +
                            "loaded=$fileLoaded firstFrame=${adapter.firstFrame}")
                    if (MpvErrorRules.shouldSoftRetry(mapped, hardwareDecoding, softRetried) &&
                        startSoftRetry("endFile error=$error")) {
                        return
                    }
                    failWith(PlaybackException(
                        "MPV 播放失败（$error · ${mapped.errorCodeName}）", null,
                        errorCodeFor(mapped.errorCodeName)))
                    return
                }
                else -> {
                    // 自己 loadfile 换集/stop 引发的旧文件结束：消费掉，
                    // 不许把新集的 BUFFERING 打回 IDLE。
                    if (ignoreNextStopEndFile) {
                        ignoreNextStopEndFile = false
                        return
                    }
                    if (adapter.kernelPlaybackState != Player.STATE_ENDED)
                        adapter.kernelPlaybackState = Player.STATE_IDLE
                }
            }
            playing = false
            adapter.refresh()
        }

        override fun eventProperty(property: String) {}
        override fun eventProperty(property: String, value: Long) {
            if (property == "vid") hasVideoTrack = value > 0
        }
        override fun eventProperty(property: String, value: Double) {
            when (property) {
                "time-pos" -> {
                    posMs = (value * 1000).toLong().coerceAtLeast(0)
                    if (posMs > lastPositionMs + 250 ||
                        kotlin.math.abs(posMs - lastPositionMs) > 2_000) {
                        lastPositionMs = posMs
                        lastPositionAdvanceAtMs = SystemClock.elapsedRealtime()
                    }
                }
                "duration" -> {
                    durMs = (value * 1000).toLong().coerceAtLeast(0)
                    adapter.durationMs = durMs
                    adapter.refresh()
                }
                "demuxer-cache-time" ->
                    adapter.bufferedMs = (value * 1000).toLong().coerceAtLeast(0)
            }
        }
        override fun eventProperty(property: String, value: Boolean) {
            when (property) {
                "pause" -> {
                    playing = !value && adapter.kernelPlaybackState == Player.STATE_READY
                    adapter.refresh()
                }
                "paused-for-cache" -> {
                    adapter.kernelPlaybackState =
                        if (value) Player.STATE_BUFFERING else Player.STATE_READY
                    bufferingSinceMs =
                        if (value) SystemClock.elapsedRealtime() else 0L
                    adapter.refresh()
                }
            }
        }
        override fun eventProperty(property: String, value: String) {}
    }

    init {
        val hw = hardwareDecoding
        mpv.setOptionString("config", "no")
        mpv.setOptionString("gpu-context", "android")
        mpv.setOptionString("vo", VO_CHAIN)
        // copy 优先让帧过 libplacebo 色彩管线；该机型 copy 不可用时
        // 依次退 mediacodec / 软解，mpv 按列表逐个试，不整核失败。
        // 硬解崩溃隔离时 hw=false，直接软解不碰 mediacodec。
        mpv.setOptionString("hwdec", if (hw) "mediacodec-copy,mediacodec,no" else "no")
        mpv.setOptionString("ao", if (options.mpvOpenSles) "opensles,audiotrack" else "audiotrack")
        // mpv-android 同款细化：hwdec-codecs 限定硬解编码范围、
        // vd-lavc-fast 快速解码（降画质换流畅）、运动插帧
        // video-sync=display-resample + interpolation + tscale。
        if (hw) mpv.setOptionString("hwdec-codecs", options.mpvHwCodecs.value)
        mpv.setOptionString("vd-lavc-fast", if (options.mpvFastDecode) "yes" else "no")
        if (options.mpvInterpolation) {
            mpv.setOptionString("video-sync", "display-resample")
            mpv.setOptionString("interpolation", "yes")
            mpv.setOptionString("tscale", "oversample")
            runCatching {
                val dm = appContext.getSystemService(android.hardware.display.DisplayManager::class.java)
                val fps = dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.refreshRate ?: 0f
                if (fps > 0f) mpv.setOptionString("display-fps-override", fps.toString())
            }
        } else {
            mpv.setOptionString("video-sync", "audio")
            mpv.setOptionString("interpolation", "no")
        }
        // MPV 专属画质档（官方 scale/deband）：构造期定型，下次播放生效。
        when(options.mpvPicture){
          dev.yingzhou.app.player.kernel.MpvPicture.FAST->{mpv.setOptionString("scale","bilinear");mpv.setOptionString("deband","no")}
          dev.yingzhou.app.player.kernel.MpvPicture.BALANCED->{mpv.setOptionString("scale","spline36");mpv.setOptionString("deband","yes");mpv.setOptionString("deband-iterations","2")}
          dev.yingzhou.app.player.kernel.MpvPicture.QUALITY->{mpv.setOptionString("scale","ewa_lanczossharp");mpv.setOptionString("cscale","ewa_lanczossharp");mpv.setOptionString("dscale","mitchell");mpv.setOptionString("correct-downscaling","yes");mpv.setOptionString("deband","yes");mpv.setOptionString("deband-iterations","4")}
        }
        // 边下边播：缓存开、起播不攒大缓冲；弱网档多攒。
        // 直播固定最大约 15s 缓存追边缘（对齐 Exo 直播档），不随点播预设放大。
        mpv.setOptionString("cache", "yes")
        mpv.setOptionString(
            "cache-secs",
            if (options.live) "15" else when (options.buffer) {
                dev.yingzhou.app.player.kernel.BufferPreset.QUICK -> "10"
                dev.yingzhou.app.player.kernel.BufferPreset.BALANCED -> "30"
                dev.yingzhou.app.player.kernel.BufferPreset.STABLE -> "60"
            }
        )
        // 优化56-路D 字节封顶：此前只设 cache-secs，demuxer-max-bytes /
        // max-back-bytes 走 mpv 默认 150MiB+50MiB，native 内存无界感
        // 拉满。按预设封顶到与 Exo 同量级，低内存机减半；预读秒数
        // 与预设对齐（QUICK 不再预读 10s 抢首帧带宽）。
        val lowRam = PlaybackDiskCache.isLowRamDevice(appContext)
        mpv.setOptionString("demuxer-max-bytes",
            BufferMemoryRules.mpvDemuxerMaxBytes(options.buffer, options.live, lowRam).toString())
        mpv.setOptionString("demuxer-max-back-bytes",
            BufferMemoryRules.mpvDemuxerMaxBackBytes(options.buffer, options.live, lowRam).toString())
        mpv.setOptionString("demuxer-readahead-secs",
            BufferMemoryRules.mpvReadaheadSecs(options.buffer, options.live).toString())
        // 网络超时与 IJK 对齐 10s（mpv 默认 60s，死源要转一分钟才
        // 报错进回退/换线）；超时后 end-file error 上抛，不无限等。
        mpv.setOptionString("network-timeout", "10")
        // mpv 0.42 起 http 走 libcurl 且 tls-verify 默认开、无自带 CA：
        // 关校验与 Exo 侧源站兼容口径一致，避免 https 源全挂。
        mpv.setOptionString("tls-verify", "no")
        mpv.setOptionString("user-agent", ExoKernel.USER_AGENT)
        mpv.setOptionString("idle", "yes")
        mpv.init()
        mpv.addObserver(observer)
        mpv.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("demuxer-cache-time", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("vid", MPVLib.MpvFormat.MPV_FORMAT_INT64)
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
        synchronized(lock) {
            generation++
            softRetried = false
            softAttempt = false
            failedGeneration = -1L
        }
        currentData = data
        hasVideoTrack = null
        pendingSubtitle = data.subtitle
        // 直播从边缘起播，不套历史续播位（与 Exo 直播档同口径）。
        this.resumeMs = if (options.live) 0 else resumeMs.coerceAtLeast(0)
        posMs = this.resumeMs
        durMs = 0
        fileLoaded = false
        adapter.error = null
        adapter.firstFrame = false
        adapter.durationMs = 0
        adapter.kernelPlaybackState = Player.STATE_BUFFERING
        adapter.metadata = MediaMetadata.Builder().setTitle(title).setSubtitle(episode)
            .setDisplayTitle("$title · $episode").build()
        adapter.kernelMediaItem = MediaItem.Builder().setUri(data.url).setMediaId(mediaId)
            .setMediaMetadata(adapter.metadata).build()
        val headers = PlaybackChainRules.normalizeHeaders(data.url, data.header)
        // 崩溃标记必须在碰 native 之前同步落盘：旧版先 setProperty/
        // attachSurface 再落标记，首播在这几步崩溃无证据；整核隔离
        // 时也已先碰了 native。隔离时停掉上一集残留播放再发布错误。
        val previousAttemptId = crashAttemptId
        crashAttemptId = crashGuard.beginAttempt(hardwareDecoding)
        if (crashAttemptId == null) {
            crashGuard.clearAttempt(previousAttemptId)
            log("MPV整核隔离拒绝prepare", "ERROR", "上次软解原生崩溃，自动回退其他内核")
            failWith(PlaybackException(
                "MPV 上次原生崩溃已隔离，自动切换其他内核", null,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED), stopNative = true)
            return
        }
        if (!hardwareDecoding &&
            options.decoderMode != dev.yingzhou.app.player.kernel.DecoderMode.SOFTWARE &&
            !softAttempt) {
            log("MPV硬解隔离强制软解", "WARN", "上次硬解原生崩溃，本集关 mediacodec")
        }
        val now = SystemClock.elapsedRealtime()
        prepareRequestedAtMs = now
        loadedAtMs = 0L
        bufferingSinceMs = now
        lastPositionMs = this.resumeMs
        lastPositionAdvanceAtMs = now
        // 同步 native 异常转适配层错误进回退链（与 IJK 同口径），
        // 旧版 loadfile 抛错原样冒泡调用方、标记与看门狗全悬空。
        val started = runCatching {
            val ua = headers.entries.firstOrNull { it.key.equals("user-agent", true) }?.value
            mpv.setPropertyString("user-agent", ua?.takeIf { it.isNotBlank() } ?: ExoKernel.USER_AGENT)
            val rest = headers.filterKeys { it.isNotBlank() && !it.equals("user-agent", true) }
            mpv.setPropertyString(
                "http-header-fields",
                rest.entries.joinToString(",") { "${it.key}: ${it.value.replace(",", "%2C")}" }
            )
            // 硬解隔离强制软解时把运行期 hwdec 也关掉（构造期已关，
            // 这里防同实例软重试后又切集把 hwdec 带回来）。
            if (!hardwareDecoding) mpv.setPropertyString("hwdec", "no")
            PlaybackDiskCache.cancelPreloads()
            // 面没变不重绑：每集 prepare 重 attach 让 vo 重建窗口。
            surface?.takeIf { it.isValid && it !== boundSurface }?.let { attachSurface(it) }
            ignoreNextStopEndFile = true
            mpv.command(arrayOf("loadfile", data.url))
            mpv.setPropertyBoolean("pause", !adapter.kernelPlayWhenReady)
        }
        if (started.isFailure) {
            log("MPV准备同步失败", "ERROR",
                "error=${started.exceptionOrNull()?.javaClass?.simpleName} " +
                    "hw=$hardwareDecoding softAttempt=$softAttempt")
            failWith(PlaybackException(
                "MPV 准备失败（${started.exceptionOrNull()?.javaClass?.simpleName}）",
                started.exceptionOrNull(),
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
            return
        }
        StartupTimer.mark(StartupTimer.Stage.PREPARE)
        armWatchdog()
        adapter.refresh()
    }

    /**
     * 硬解失败软解重试一档：同集、同位、关 hwdec 重载。闩锁
     * softRetried 保证只重试一次，仍失败上抛回退链换核。
     */
    private fun startSoftRetry(reason: String): Boolean {
        val data = currentData ?: return false
        synchronized(lock) {
            if (released || softRetried || failedGeneration == generation) return false
            softRetried = true
            softAttempt = true
        }
        val position = if (options.live) 0L else if (fileLoaded) posMs else maxOf(posMs, resumeMs)
        resumeMs = position
        fileLoaded = false
        adapter.error = null
        adapter.firstFrame = false
        adapter.kernelPlaybackState = Player.STATE_BUFFERING
        val now = SystemClock.elapsedRealtime()
        prepareRequestedAtMs = now
        loadedAtMs = 0L
        bufferingSinceMs = now
        lastPositionMs = position
        lastPositionAdvanceAtMs = now
        log("MPV硬解失败切软解重试", "WARN", "reason=$reason positionMs=$position")
        runCatching { mpv.setPropertyString("hwdec", "no") }
        // 软解档的崩溃标记覆盖硬解档：软解再崩就是整核隔离。
        val previousAttemptId = crashAttemptId
        crashAttemptId = crashGuard.beginAttempt(false)
        if (crashAttemptId == null) {
            crashGuard.clearAttempt(previousAttemptId)
            failWith(PlaybackException(
                "MPV 上次原生崩溃已隔离，自动切换其他内核", null,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED), stopNative = false)
            return true
        }
        ignoreNextStopEndFile = true
        runCatching { mpv.command(arrayOf("loadfile", data.url)) }
        runCatching { mpv.setPropertyBoolean("pause", !adapter.kernelPlayWhenReady) }
        armWatchdog()
        adapter.refresh()
        return true
    }

    // ---- 看门狗：无错误事件的卡死超时处置（规则与 IJK 共用） ----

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
            // 暂停冻结全部基准：暂停期间不累计超时。
            if (prepareRequestedAtMs > 0) prepareRequestedAtMs += delta
            if (loadedAtMs > 0) loadedAtMs += delta
            if (bufferingSinceMs > 0) bufferingSinceMs += delta
            if (lastPositionAdvanceAtMs > 0) lastPositionAdvanceAtMs += delta
            mainHandler.postDelayed(watchdogRunnable, KernelWatchdogRules.TICK_MS)
            return
        }
        if (adapter.error != null ||
            adapter.kernelPlaybackState == Player.STATE_ENDED ||
            adapter.kernelPlaybackState == Player.STATE_IDLE) {
            disarmWatchdog()
            return
        }
        val verdict = KernelWatchdogRules.decide(
            live = options.live,
            playWhenReady = adapter.kernelPlayWhenReady,
            prepared = fileLoaded,
            firstFrame = adapter.firstFrame,
            buffering = adapter.kernelPlaybackState == Player.STATE_BUFFERING,
            hasSurface = surface?.isValid == true && hasVideoTrack != false,
            prepareElapsedMs = if (prepareRequestedAtMs > 0) now - prepareRequestedAtMs else 0,
            sincePreparedMs = if (loadedAtMs > 0) now - loadedAtMs else 0,
            bufferingElapsedMs = maxOf(
                if (bufferingSinceMs > 0) now - bufferingSinceMs else 0,
                if (adapter.firstFrame && lastPositionAdvanceAtMs > 0) {
                    now - lastPositionAdvanceAtMs
                } else 0,
            ),
            positionAdvancing = fileLoaded && now - lastPositionAdvanceAtMs < 3_000,
            hardwareDecoding = hardwareDecoding,
            softRetried = softRetried,
            softAttempt = softAttempt,
        )
        when (verdict.action) {
            KernelWatchdogRules.Action.NONE ->
                mainHandler.postDelayed(watchdogRunnable, KernelWatchdogRules.TICK_MS)
            KernelWatchdogRules.Action.SOFT_RETRY -> {
                log("MPV看门狗超时", "WARN",
                    "reason=${verdict.reason} hw=$hardwareDecoding softAttempt=$softAttempt " +
                        "loaded=$fileLoaded firstFrame=${adapter.firstFrame}")
                if (!startSoftRetry("watchdog ${verdict.reason}")) {
                    failWatchdog(verdict.reason)
                }
            }
            KernelWatchdogRules.Action.FAIL -> failWatchdog(verdict.reason)
        }
    }

    private fun failWatchdog(reason: KernelWatchdogRules.Reason) {
        log("MPV看门狗超时上抛", "ERROR",
            "reason=$reason hw=$hardwareDecoding softAttempt=$softAttempt " +
                "loaded=$fileLoaded firstFrame=${adapter.firstFrame}")
        val code = if (reason == KernelWatchdogRules.Reason.NO_FIRST_FRAME) {
            PlaybackException.ERROR_CODE_DECODING_FAILED
        } else {
            PlaybackException.ERROR_CODE_TIMEOUT
        }
        failWith(PlaybackException("MPV 播放超时（$reason，无错误事件）", null, code))
    }

    /** 发布错误（每代次只发一次）并停 native，防卡死 loadfile 继续占网。 */
    private fun failWith(error: PlaybackException, stopNative: Boolean = true) {
        synchronized(lock) {
            if (released || failedGeneration == generation) return
            failedGeneration = generation
        }
        disarmWatchdog()
        fileLoaded = false
        playing = false
        adapter.error = error
        adapter.kernelPlaybackState = Player.STATE_IDLE
        val stoppedOk = if (stopNative) {
            ignoreNextStopEndFile = true
            runCatching { mpv.command(arrayOf("stop")) }.isSuccess
        } else true
        // native 干净停下才清崩溃标记；stop 没干净返回时保留，
        // 之后真崩溃仍能归因（旧版无条件清，与注释不符）。
        if (stoppedOk) { crashGuard.clearAttempt(crashAttemptId); crashAttemptId = null }
        adapter.refresh()
    }

    private fun errorCodeFor(errorCodeName: String): Int = when (errorCodeName) {
        "ERROR_CODE_AUDIO_TRACK_INIT_FAILED" ->
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
        "ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED" ->
            PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED
        "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED" ->
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        "ERROR_CODE_IO_FILE_NOT_FOUND" ->
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
        else -> PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
    }

    override fun exoPlayer(): Player = adapter

    override fun attachSurface(surface: Surface?) {
        if (released) return
        // 无效 Surface 按解绑处理（与 IJK 同口径）：把已销毁窗口
        // 喂给 vo 是原生崩溃面。
        val valid = surface?.takeIf { it.isValid }
        this.surface = valid
        if (valid === boundSurface) return
        boundSurface = valid
        runCatching {
            if (valid == null) {
                mpv.setPropertyString("vo", "null")
                mpv.detachSurface()
            } else {
                mpv.attachSurface(valid)
                mpv.setOptionString("force-window", "yes")
                mpv.setPropertyString("vo", VO_CHAIN)
            }
        }
    }

    override fun setSubtitlesEnabled(enabled: Boolean): Boolean {
        if (released) return false
        runCatching { mpv.setPropertyString("sub-visibility", if (enabled) "yes" else "no") }
        return true
    }

    // release 后适配层迟到回调（play/pause/seek/stop）绝不许再碰
    // 已 destroy 的 native 实例（IJK 侧一直有 released 守卫，MPV 缺）。
    override fun play() {
        if (released) return
        adapter.kernelPlayWhenReady = true
        playing = true
        runCatching { mpv.setPropertyBoolean("pause", false) }
        adapter.refresh()
    }

    override fun pause() {
        if (released) return
        adapter.kernelPlayWhenReady = false
        playing = false
        runCatching { mpv.setPropertyBoolean("pause", true) }
        adapter.refresh()
    }

    override fun seekTo(positionMs: Long) {
        if (released) return
        val target = if (durMs > 0) positionMs.coerceIn(0, durMs) else positionMs.coerceAtLeast(0)
        // 未 loaded 的 seek 记为续播位（与 IJK 同口径）：旧版直接
        // 对 idle 发 seek，FILE_LOADED 后又被旧 resumeMs 覆盖。
        if (!fileLoaded) {
            resumeMs = target
            posMs = target
            adapter.refresh()
            return
        }
        posMs = target
        // seek 跳变重置看门狗推进基准，防回拖被误判停滞。
        lastPositionMs = target
        lastPositionAdvanceAtMs = SystemClock.elapsedRealtime()
        runCatching {
            mpv.command(arrayOf("seek", (target / 1000.0).toString(), "absolute"))
        }
        adapter.refresh()
    }

    override fun stop() {
        if (released) return
        synchronized(lock) { generation++ }
        disarmWatchdog()
        adapter.kernelPlayWhenReady = false
        playing = false
        fileLoaded = false
        adapter.kernelPlaybackState = Player.STATE_IDLE
        adapter.kernelMediaItem = null
        currentData = null
        pendingSubtitle = ""
        ignoreNextStopEndFile = true
        val stoppedOk = runCatching { mpv.command(arrayOf("stop")) }.isSuccess
        if (stoppedOk) { crashGuard.clearAttempt(crashAttemptId); crashAttemptId = null }
        adapter.refresh()
    }

    override fun release() {
        if (released) return
        released = true
        synchronized(lock) { generation++ }
        disarmWatchdog()
        listener = null
        runCatching { mpv.removeObserver(observer) }
        runCatching { mpv.detachSurface() }
        boundSurface = null
        surface = null
        val destroyedOk = runCatching { mpv.destroy() }.isSuccess
        if (destroyedOk) { crashGuard.clearAttempt(crashAttemptId); crashAttemptId = null }
    }

    override val positionMs: Long get() = posMs
    override val durationMs: Long get() = durMs
    override val isPlaying: Boolean get() = playing && adapter.kernelPlayWhenReady

    private companion object {
        /** gpu-next（libplacebo）优先修杜比视界/HDR 偏色，失败退 gpu。 */
        const val VO_CHAIN = "gpu-next,gpu"
    }
}
