package dev.yingzhou.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.yingzhou.app.data.PlayerData
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Media3 ExoPlayer 内核（首版唯一真实内核）。
 *
 * 关键点：
 *  - 用 OkHttpDataSource 以便把 playerContent 返回的 header 原样带上（UA/Referer）。
 *  - 构建时 DataSource.Factory 已绑定 header，因此每次 prepare 重建 MediaSource，
 *    保证不同线路的 header 不串。
 *  - 错误通过 Player.Listener.onPlayerError 抛给上层，不做静默重试。
 */
@OptIn(UnstableApi::class)
class ExoKernel(context: Context, private val options: dev.yingzhou.app.player.kernel.KernelOptions = dev.yingzhou.app.player.kernel.KernelOptionsStore(context).read()) : VideoKernel {

    override val id: String = "exo"

    private val appContext = context.applicationContext

    private val httpClient: OkHttpClient = dev.yingzhou.app.net.SharedHttp.builder()
        .addInterceptor(dev.yingzhou.app.diagnostics.RequestLogInterceptor("播放"))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        // 连接池复用：同 CDN 主机切集/换线免重复 TLS 握手。
        .connectionPool(okhttp3.ConnectionPool(8, 5, TimeUnit.MINUTES))
        .followRedirects(true)
        .build()

    // Only PlaybackService constructs this kernel. UI views never own/release it.
    private val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setRenderersFactory(androidx.media3.exoplayer.DefaultRenderersFactory(appContext)
            .setEnableDecoderFallback(true).setMediaCodecSelector { mime, secure, tunneling ->
                val codecs = androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT
                    .getDecoderInfos(mime, secure, tunneling)
                when (options.decoderMode) {
                    dev.yingzhou.app.player.kernel.DecoderMode.AUTO -> codecs
                    dev.yingzhou.app.player.kernel.DecoderMode.HARDWARE -> codecs.sortedBy { it.softwareOnly }
                    dev.yingzhou.app.player.kernel.DecoderMode.SOFTWARE -> codecs.sortedByDescending { it.softwareOnly }
                }
            })
        // 带宽估计持久化：上次测得的网速作本次 ABR 起点，
        // 不再每集从保守低估重新爬码率（首帧慢、开头糊的来源之一）。
        .setBandwidthMeter(androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(appContext).build())
        // seek 增量与双击手势 10 秒对齐：媒体键/通知栏/耳机线控快进快退同口径。
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(options.buffer.minMs, options.buffer.maxMs,
                options.buffer.startMs, options.buffer.rebufferMs)
            // 按时长而非字节数判缓冲：高码率源旧口径要攒满大字节才开播。
            .setPrioritizeTimeOverSizeThresholds(true)
            // 回退缓冲 10 秒（与双击/媒体键快退增量同值）：Media3 默认 0，
            // 快退一步就要重新取片等缓冲；保留已播 10 秒并从关键帧起留，
            // 快退落点直接命中内存缓冲（39 深研·播放器批，官方 setBackBuffer）。
            .setBackBuffer(10_000, true)
            .build())
        .build().apply {
        setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA)
            .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), options.audioFocus)
        setHandleAudioBecomingNoisy(true)
        setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
    }
    private var released = false

    init {
        // 起播计时首帧打点（内部监听，与上层 listener 并存不互斥）。
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                StartupTimer.markFirstFrameAndLog()
            }
        })
    }

    override var listener: Player.Listener? = null
        set(value) {
            field?.let { player.removeListener(it) }
            field = value
            value?.let { player.addListener(it) }
        }

    override fun isAvailable(): Boolean = true

    override fun prepare(data: PlayerData) = prepare(data, "", "", "", 0)

    override fun prepare(data: PlayerData, mediaId: String, title: String, episode: String, resumeMs: Long) {
        check(!released) { "播放器已停止，请重新打开播放页" }
        if (data.url.isBlank()) {
            throw IllegalArgumentException("播放地址为空")
        }
        // 源给的 UA 必须顶掉默认 UA 且只出现一次：双 UA 头会被部分 CDN 直接 400。
        val headers = PlaybackChainRules.normalizeHeaders(data.url, data.header)
        val sourceUa = headers.entries.firstOrNull { it.key.equals("user-agent", true) }?.value
        val okHttpFactory = OkHttpDataSource.Factory(httpClient)
            .setUserAgent(sourceUa?.takeIf { it.isNotBlank() } ?: USER_AGENT)
            .setDefaultRequestProperties(headers.filterKeys {
                it.isNotBlank() && !it.equals("user-agent", true) })
        // 分片走磁盘缓存（重进/回拖/切回命中），清单绕缓存防直播过期；
        // 本地中继地址同样适用：中继分片 URL 稳定时命中，不稳时只是未命中。
        val factory = DefaultDataSource.Factory(
            appContext,
            PlaybackDiskCache.routingFactory(appContext, okHttpFactory),
        )
        val mediaItem = MediaItem.Builder().setUri(data.url).setMediaId(mediaId)
            .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder()
                .setTitle(title).setSubtitle(episode).setArtist(episode).setDisplayTitle("$title · $episode").build())
        // 无扩展名 HLS 端点（/hls/…、?type=m3u8）靠推断定 mime，否则被当渐进文件必失败。
        when (PlaybackChainRules.inferFormat(data.url, data.format)) {
            "m3u8", "hls", "application/vnd.apple.mpegurl", "application/x-mpegurl" -> mediaItem.setMimeType("application/x-mpegURL")
            "mpd", "dash", "application/dash+xml" -> mediaItem.setMimeType("application/dash+xml")
            "mp4", "video/mp4" -> mediaItem.setMimeType("video/mp4")
        }
        // 本地外挂字幕（file/content，此前只放行 http 导致选了不加载）同样挂载。
        if (data.subtitle.isNotBlank() && (data.subtitle.startsWith("http", true) ||
                data.subtitle.startsWith("file:", true) || data.subtitle.startsWith("content:", true))) {
            val extension = data.subtitle.substringBefore('?').substringBefore('#')
                .substringAfterLast('.', "").lowercase()
            val mime = when (extension) {
                "vtt" -> "text/vtt"
                "ass", "ssa" -> "text/x-ssa"
                "ttml", "xml" -> "application/ttml+xml"
                else -> "application/x-subrip"
            }
            val subtitle = MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(data.subtitle))
                .setMimeType(mime).setLanguage("zh")
                .setSelectionFlags(androidx.media3.common.C.SELECTION_FLAG_DEFAULT).build()
            mediaItem.setSubtitleConfigurations(listOf(subtitle))
        }
        val mediaSource = DefaultMediaSourceFactory(factory).createMediaSource(mediaItem.build())
        // 首帧窗口让路：取消在飞的头部预载，带宽全给当前集。
        PlaybackDiskCache.cancelPreloads()
        player.setMediaSource(mediaSource, resumeMs.coerceAtLeast(0))
        player.prepare()
        StartupTimer.mark(StartupTimer.Stage.PREPARE)
    }

    override fun play() {
        player.playWhenReady = true
        player.play()
    }

    override fun pause() {
        player.pause()
    }

    override fun seekTo(positionMs: Long) {
        // 负数/超时长 seek 在部分直播源会触发错误恢复；钳制到合法范围。
        val dur = player.duration
        val target = if (dur > 0) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        player.seekTo(target)
    }

    override fun stop() {
        player.stop()
        player.clearMediaItems()
    }

    /** Service destruction only; detaching a PlayerView must not call this. */
    override fun release() {
        if (released) return
        released = true
        listener = null
        player.release()
        httpClient.dispatcher.cancelAll()
        httpClient.connectionPool.evictAll()
    }

    override val positionMs: Long get() = player.currentPosition.coerceAtLeast(0L)
    override val durationMs: Long get() = if (player.duration > 0) player.duration else 0L
    override val isPlaying: Boolean get() = player.isPlaying

    /** 供 Compose 的 PlayerView 绑定。 */
    override fun exoPlayer(): Player = player
    override fun setSubtitlesEnabled(enabled: Boolean): Boolean {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, !enabled).build()
        return true
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
