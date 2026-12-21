package dev.yingzhou.app.player

import android.content.Context
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.player.kernel.KernelOptions
import dev.yingzhou.app.player.kernel.KernelPlayerAdapter
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/**
 * IJKPlayer 内核（FFmpeg 软解 + MediaCodec 硬解可选）。
 * 失败经适配层 playerError 上抛，PlaybackService 换核回滚逻辑兜底回 Exo。
 * 注意：官方 0.8.8 的 .so 较旧（FFmpeg 3.4），个别新编码/16KB 页设备可能加载失败，
 * 加载失败在构造期抛出，由 Registry/Service 回退 Exo，不崩 App。
 */
class IjkKernel(context: Context, private val options: KernelOptions) : VideoKernel {
    override val id: String = "ijk"
    private val appContext = context.applicationContext
    private var released = false
    private var resumeMs = 0L
    private var surface: Surface? = null

    private val adapter = KernelPlayerAdapter(
        onPlayWhenReady = { if (it) play() else pause() },
        onSeek = { seekTo(it) },
        onStop = { stop() },
        onRelease = { release() },
        onSpeed = { runCatching { player.setSpeed(it) } },
        onSurface = { attachSurface(it) },
        positionSupplier = { positionMs },
    )

    private val player: IjkMediaPlayer = IjkMediaPlayer().apply {
        // 硬解开关跟随解码策略；软解优先时关 MediaCodec。
        val hw = options.decoderMode != dev.yingzhou.app.player.kernel.DecoderMode.SOFTWARE
        setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", if (hw) 1 else 0)
        setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-auto-rotate", 1)
        setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0)
        setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "overlay-format", IjkMediaPlayer.SDL_FCC_RV32.toLong())
        setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 1)
        setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 0)
        // 弱网/直播：探测与缓冲收紧，边下边播不整集下载。
        setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "probesize", 1024 * 1024)
        setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", 1_000_000)
        // 直播关 packet-buffering 等待：有数据就出画追边缘（对齐 Exo 直播档
        // 约 500ms 起播）；点播保留 1 防起播即卡。max-buffer-size 15MB 已是上限档。
        setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", if (options.live) 0 else 1)
        setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "max-buffer-size", 15 * 1024 * 1024)
        setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "min-frames", 2)
        setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1)
        setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "timeout", 10_000_000)
        setWakeMode(appContext, android.os.PowerManager.PARTIAL_WAKE_LOCK)
    }

    init {
        player.setOnPreparedListener {
            adapter.durationMs = player.duration.coerceAtLeast(0)
            adapter.kernelPlaybackState = Player.STATE_READY
            if (resumeMs > 0) player.seekTo(resumeMs)
            if (adapter.kernelPlayWhenReady) player.start()
            adapter.refresh()
        }
        player.setOnInfoListener { _, what, _ ->
            when (what) {
                IMediaPlayer.MEDIA_INFO_BUFFERING_START ->
                    adapter.kernelPlaybackState = Player.STATE_BUFFERING
                IMediaPlayer.MEDIA_INFO_BUFFERING_END,
                IMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> {
                    adapter.kernelPlaybackState = Player.STATE_READY
                    if (what == IMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        adapter.firstFrame = true
                        StartupTimer.markFirstFrameAndLog()
                    }
                }
            }
            adapter.refresh()
            true
        }
        player.setOnBufferingUpdateListener { _, percent ->
            val dur = adapter.durationMs
            if (dur > 0) adapter.bufferedMs = dur * percent / 100
        }
        player.setOnVideoSizeChangedListener { _, w, h, _, _ ->
            if (w > 0 && h > 0) adapter.kernelVideoSize = VideoSize(w, h)
            adapter.refresh()
        }
        player.setOnCompletionListener {
            adapter.kernelPlaybackState = Player.STATE_ENDED
            adapter.refresh()
        }
        player.setOnErrorListener { _, what, extra ->
            adapter.error = PlaybackException(
                "IJK 播放失败（$what/$extra）", null, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
            )
            adapter.kernelPlaybackState = Player.STATE_IDLE
            adapter.refresh()
            true
        }
        player.setOnSeekCompleteListener { adapter.refresh() }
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
        adapter.error = null
        adapter.firstFrame = false
        adapter.kernelPlaybackState = Player.STATE_BUFFERING
        adapter.durationMs = 0
        adapter.metadata = MediaMetadata.Builder().setTitle(title).setSubtitle(episode)
            .setDisplayTitle("$title · $episode").build()
        adapter.kernelMediaItem = MediaItem.Builder().setUri(data.url).setMediaId(mediaId)
            .setMediaMetadata(adapter.metadata).build()
        val headers = PlaybackChainRules.normalizeHeaders(data.url, data.header)
        PlaybackDiskCache.cancelPreloads()
        runCatching { player.stop() }
        player.reset()
        surface?.let { player.setSurface(it) }
        // IJK 用 headers map 带 UA/Referer；无 UA 时补默认 UA 防 CDN 403。
        val withUa = if (headers.keys.any { it.equals("user-agent", true) }) headers
            else headers + ("User-Agent" to ExoKernel.USER_AGENT)
        player.setDataSource(appContext, android.net.Uri.parse(data.url), withUa)
        player.prepareAsync()
        StartupTimer.mark(StartupTimer.Stage.PREPARE)
        adapter.refresh()
    }

    override fun exoPlayer(): Player = adapter

    override fun attachSurface(surface: Surface?) {
        this.surface = surface
        runCatching { player.setSurface(surface) }
    }

    override fun setSubtitlesEnabled(enabled: Boolean): Boolean = false

    override fun play() {
        adapter.kernelPlayWhenReady = true
        runCatching { if (!player.isPlaying) player.start() }
        adapter.refresh()
    }

    override fun pause() {
        adapter.kernelPlayWhenReady = false
        runCatching { if (player.isPlaying) player.pause() }
        adapter.refresh()
    }

    override fun seekTo(positionMs: Long) {
        val dur = durationMs
        val target = if (dur > 0) positionMs.coerceIn(0, dur) else positionMs.coerceAtLeast(0)
        runCatching { player.seekTo(target) }
        adapter.refresh()
    }

    override fun stop() {
        adapter.kernelPlayWhenReady = false
        adapter.kernelPlaybackState = Player.STATE_IDLE
        adapter.kernelMediaItem = null
        runCatching { player.stop() }
        adapter.refresh()
    }

    override fun release() {
        if (released) return
        released = true
        listener = null
        runCatching { player.stop() }
        runCatching { player.release() }
    }

    override val positionMs: Long
        get() = if (released) 0 else runCatching { player.currentPosition.coerceAtLeast(0) }.getOrDefault(0)
    override val durationMs: Long
        get() = if (released) 0 else runCatching { player.duration.coerceAtLeast(0) }.getOrDefault(0)
    override val isPlaying: Boolean
        get() = !released && runCatching { player.isPlaying }.getOrDefault(false)

    companion object {
        /** native 库能否加载（构造探测在 Registry 侧做类存在检查，这里供真机诊断）。 */
        fun nativeLoadable(): Boolean = runCatching {
            IjkMediaPlayer.loadLibrariesOnce(null)
            true
        }.getOrDefault(false)
    }
}
