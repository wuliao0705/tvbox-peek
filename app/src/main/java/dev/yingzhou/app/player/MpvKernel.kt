package dev.yingzhou.app.player

import android.content.Context
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import dev.jdtech.mpv.MPVLib
import dev.yingzhou.app.data.PlayerData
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
 */
class MpvKernel(context: Context, private val options: KernelOptions) : VideoKernel {
    override val id: String = "mpv"
    private val appContext = context.applicationContext
    private var released = false
    private var resumeMs = 0L
    private var surface: Surface? = null
    @Volatile private var posMs = 0L
    @Volatile private var durMs = 0L
    @Volatile private var playing = false

    private val adapter = KernelPlayerAdapter(
        onPlayWhenReady = { if (it) play() else pause() },
        onSeek = { seekTo(it) },
        onStop = { stop() },
        onRelease = { release() },
        onSpeed = { runCatching { mpv.setPropertyDouble("speed", it.toDouble()) } },
        onSurface = { attachSurface(it) },
        positionSupplier = { posMs },
    )

    private val mpv: MPVLib = MPVLib.create(appContext)
        ?: throw IllegalStateException("MPV 内核初始化失败")

    private val observer = object : MPVLib.EventObserver {
        override fun event(eventId: Int) {
            when (eventId) {
                MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                    adapter.kernelPlaybackState = Player.STATE_READY
                    if (resumeMs > 0) seekTo(resumeMs)
                    if (!adapter.kernelPlayWhenReady) pause()
                }
                MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                    adapter.kernelPlaybackState = Player.STATE_READY
                    if (!adapter.firstFrame) {
                        adapter.firstFrame = true
                        StartupTimer.markFirstFrameAndLog()
                    }
                }
                MPVLib.MpvEvent.MPV_EVENT_SEEK ->
                    adapter.kernelPlaybackState = Player.STATE_BUFFERING
            }
            adapter.refresh()
        }

        override fun eventEndFile(reason: Int, error: Int) {
            when (reason) {
                MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF ->
                    adapter.kernelPlaybackState = Player.STATE_ENDED
                MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR -> {
                    adapter.error = PlaybackException(
                        "MPV 播放失败（$error）", null,
                        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                    )
                    adapter.kernelPlaybackState = Player.STATE_IDLE
                }
                else -> if (adapter.kernelPlaybackState != Player.STATE_ENDED)
                    adapter.kernelPlaybackState = Player.STATE_IDLE
            }
            playing = false
            adapter.refresh()
        }

        override fun eventProperty(property: String) {}
        override fun eventProperty(property: String, value: Long) {}
        override fun eventProperty(property: String, value: Double) {
            when (property) {
                "time-pos" -> posMs = (value * 1000).toLong().coerceAtLeast(0)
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
                    adapter.refresh()
                }
            }
        }
        override fun eventProperty(property: String, value: String) {}
    }

    init {
        val hw = options.decoderMode != dev.yingzhou.app.player.kernel.DecoderMode.SOFTWARE
        mpv.setOptionString("config", "no")
        mpv.setOptionString("gpu-context", "android")
        mpv.setOptionString("vo", VO_CHAIN)
        // copy 优先让帧过 libplacebo 色彩管线；该机型 copy 不可用时
        // 依次退 mediacodec / 软解，mpv 按列表逐个试，不整核失败。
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
        // 直播从边缘起播，不套历史续播位（与 Exo 直播档同口径）。
        this.resumeMs = if (options.live) 0 else resumeMs.coerceAtLeast(0)
        posMs = this.resumeMs
        durMs = 0
        adapter.error = null
        adapter.firstFrame = false
        adapter.durationMs = 0
        adapter.kernelPlaybackState = Player.STATE_BUFFERING
        adapter.metadata = MediaMetadata.Builder().setTitle(title).setSubtitle(episode)
            .setDisplayTitle("$title · $episode").build()
        adapter.kernelMediaItem = MediaItem.Builder().setUri(data.url).setMediaId(mediaId)
            .setMediaMetadata(adapter.metadata).build()
        val headers = PlaybackChainRules.normalizeHeaders(data.url, data.header)
        val ua = headers.entries.firstOrNull { it.key.equals("user-agent", true) }?.value
        mpv.setPropertyString("user-agent", ua?.takeIf { it.isNotBlank() } ?: ExoKernel.USER_AGENT)
        val rest = headers.filterKeys { it.isNotBlank() && !it.equals("user-agent", true) }
        mpv.setPropertyString(
            "http-header-fields",
            rest.entries.joinToString(",") { "${it.key}: ${it.value.replace(",", "%2C")}" }
        )
        PlaybackDiskCache.cancelPreloads()
        surface?.let { attachSurface(it) }
        mpv.command(arrayOf("loadfile", data.url))
        if (data.subtitle.isNotBlank()) {
            runCatching { mpv.command(arrayOf("sub-add", data.subtitle)) }
        }
        mpv.setPropertyBoolean("pause", !adapter.kernelPlayWhenReady)
        StartupTimer.mark(StartupTimer.Stage.PREPARE)
        adapter.refresh()
    }

    override fun exoPlayer(): Player = adapter

    override fun attachSurface(surface: Surface?) {
        this.surface = surface
        if (released) return
        runCatching {
            if (surface == null) {
                mpv.setPropertyString("vo", "null")
                mpv.detachSurface()
            } else {
                mpv.attachSurface(surface)
                mpv.setOptionString("force-window", "yes")
                mpv.setPropertyString("vo", VO_CHAIN)
            }
        }
    }

    override fun setSubtitlesEnabled(enabled: Boolean): Boolean {
        runCatching { mpv.setPropertyString("sub-visibility", if (enabled) "yes" else "no") }
        return true
    }

    override fun play() {
        adapter.kernelPlayWhenReady = true
        playing = true
        runCatching { mpv.setPropertyBoolean("pause", false) }
        adapter.refresh()
    }

    override fun pause() {
        adapter.kernelPlayWhenReady = false
        playing = false
        runCatching { mpv.setPropertyBoolean("pause", true) }
        adapter.refresh()
    }

    override fun seekTo(positionMs: Long) {
        val target = if (durMs > 0) positionMs.coerceIn(0, durMs) else positionMs.coerceAtLeast(0)
        posMs = target
        runCatching {
            mpv.command(arrayOf("seek", (target / 1000.0).toString(), "absolute"))
        }
        adapter.refresh()
    }

    override fun stop() {
        adapter.kernelPlayWhenReady = false
        playing = false
        adapter.kernelPlaybackState = Player.STATE_IDLE
        adapter.kernelMediaItem = null
        runCatching { mpv.command(arrayOf("stop")) }
        adapter.refresh()
    }

    override fun release() {
        if (released) return
        released = true
        listener = null
        runCatching { mpv.removeObserver(observer) }
        runCatching { mpv.detachSurface() }
        runCatching { mpv.destroy() }
    }

    override val positionMs: Long get() = posMs
    override val durationMs: Long get() = durMs
    override val isPlaying: Boolean get() = playing && adapter.kernelPlayWhenReady

    private companion object {
        /** gpu-next（libplacebo）优先修杜比视界/HDR 偏色，失败退 gpu。 */
        const val VO_CHAIN = "gpu-next,gpu"
    }
}
