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
        .connectTimeout(6, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .readTimeout(20, TimeUnit.SECONDS)
        // 优化23：不再自建连接池。用 SharedHttp 的共享池，详情/下一集
        // 头部预载（PlaybackDiskCache 同走共享池）握好的 TLS 连接，
        // 起播首分片直接复用；旧版自建 8 条池，预载与播放各握各的，
        // 首帧前白付一次同 CDN 主机的 TLS 握手。
        .followRedirects(true)
        .build()

    // 带宽估计器留引用：播放数据页读真实 bitrateEstimate 显网速，
    // 与 ABR 用的是同一份估计，不另测一套假网速。
    private val bandwidthMeter =
        androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(appContext).build()

    // Only PlaybackService constructs this kernel. UI views never own/release it.
    // Media3 细化（androidx/media DefaultTrackSelector）：隧道播放
    // setTunnelingEnabled（TV/盒子音视频隧道直通，手机默认关）、
    // 自适应上限 setMaxVideoSize。构造期定型，下次播放生效。
    private val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(appContext).apply {
        setParameters(buildUponParameters()
            .setTunnelingEnabled(options.exoTunneling)
            .setMaxVideoSize(options.exoMaxVideo.w, options.exoMaxVideo.h)
            .build())
    }
    private val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setTrackSelector(trackSelector)
        .setRenderersFactory(androidx.media3.exoplayer.DefaultRenderersFactory(appContext)
            .setEnableDecoderFallback(options.exoDecoderFallback).setMediaCodecSelector { mime, secure, tunneling ->
                val codecs = androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT
                    .getDecoderInfos(mime, secure, tunneling)
                when (options.decoderMode) {
                    dev.yingzhou.app.player.kernel.DecoderMode.AUTO -> codecs
                    dev.yingzhou.app.player.kernel.DecoderMode.HARDWARE -> codecs.sortedBy { it.softwareOnly }
                    dev.yingzhou.app.player.kernel.DecoderMode.SOFTWARE -> codecs.sortedByDescending { it.softwareOnly }
                }
            })
        // 带宽估计：Builder(context) 按当前网络类型给初始估计，
        // ABR 起点不从零爬；实测估计供播放数据页显真实网速。
        .setBandwidthMeter(bandwidthMeter)
        // seek 增量与双击手势 10 秒对齐：媒体键/通知栏/耳机线控快进快退同口径。
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .apply {
                if (options.live) {
                    // 直播档（GoodBoy 学习）：起播约 500ms、重缓冲约 1000ms、
                    // 最大缓冲约 15s。直播攒大缓冲只会离边缘越来越远；
                    // 点播不走这里，仍是用户预设（默认 QUICK）。
                    val live = LiveDolbyRules.LIVE_BUFFER
                    setBufferDurationsMs(live.minMs, live.maxMs, live.startMs, live.rebufferMs)
                } else {
                    setBufferDurationsMs(options.buffer.minMs, options.buffer.maxMs,
                        options.buffer.startMs, options.buffer.rebufferMs)
                }
            }
            // 优化56-路D 双上限：时长（预设 min/max）+ 字节谁先到谁停。
            // 旧版 prioritizeTime=true 把字节阈值完全绕过，弱网档 min 20s
            // 遇 25Mbps 源攒约 62MB 堆内分片，低堆机 GC 抖动/OOM。
            // 起播仍按 startMs 时长门槛（shouldStartPlayback 是时长/字节
            // 二选一），字节上限不拖慢首帧；低码率源字节上限对应时长
            // 远超 maxMs，弱网攒时长不受影响。低内存机字节上限减半。
            .setPrioritizeTimeOverSizeThresholds(false)
            .setTargetBufferBytes(BufferMemoryRules.exoTargetBufferBytes(
                options.buffer, options.live,
                PlaybackDiskCache.isLowRamDevice(appContext)))
            // 回退缓冲 10 秒（与双击/媒体键快退增量同值）：Media3 默认 0，
            // 快退一步就要重新取片等缓冲；保留已播 10 秒并从关键帧起留，
            // 快退落点直接命中内存缓冲（39 深研·播放器批，官方 setBackBuffer）。
            // 直播不留回退缓冲：已播分片对追边缘无用，只占内存。
            .setBackBuffer(if (options.live) 0 else options.exoBackBufferSec*1000, !options.live && options.exoBackBufferSec>0)
            .build())
        .build().apply {
        setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA)
            .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), options.audioFocus)
        setHandleAudioBecomingNoisy(true)
        setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
        // 音频卸载（AudioOffloadPreferences）：支持的设备把音频解码
        // 交 DSP 省电；不支持自动不卸载，不挡播放。默认关。
        runCatching {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                // 首帧码率封顶：多码率 HLS/DASH 首个分片先取低码率
                // 快速出画，ABR 随后按实测带宽爬升；不封顶时初始
                // 估计偏高会先拉大分片，首帧被单个分片下载拖住。
                // 单码率源不受影响（无更低档可选）。直播封得更低追边缘。
                .setMaxInitialBitrate(if (options.live) 1_500_000 else 2_500_000)
                .setAudioOffloadPreferences(
                    androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.DEFAULT
                        .buildUpon()
                        .setAudioOffloadMode(if (options.exoAudioOffload)
                            androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                        else androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                        .build())
                .build()
        }
    }
    private var released = false
    // 响度均衡（学 MyDouyin）：系统 LoudnessEnhancer 挂本播放器音频会话，
    // 只抬增益带限幅；设备不支持/会话无效时静默跳过，绝不因音效建不起来挡播放。
    private var loudnessEnhancer: android.media.audiofx.LoudnessEnhancer? = null

    init {
        // 起播计时首帧打点（内部监听，与上层 listener 并存不互斥）。
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                StartupTimer.markFirstFrameAndLog()
            }
        })
        // 磁盘缓存后台预开：SimpleCache 首次打开扫目录建索引，
        // 不让 prepare 在主线程同步等（与取链等待重叠完成）。
        PlaybackDiskCache.warm(appContext)
        if (options.loudness.gainMb > 0) {
            loudnessEnhancer = runCatching {
                android.media.audiofx.LoudnessEnhancer(player.audioSessionId).apply {
                    setTargetGain(options.loudness.gainMb)
                    enabled = true
                }
            }.getOrNull()
        }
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
        if (options.live) {
            // 直播边缘起播：目标偏移约 3s（1~10s 窗口内微调倍速追赶/等待），
            // 不套点播的续播位置（下方 TIME_UNSET 走默认位置=直播边缘附近）。
            val live = LiveDolbyRules.LIVE_BUFFER
            mediaItem.setLiveConfiguration(MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(live.targetOffsetMs)
                .setMinOffsetMs(live.minOffsetMs)
                .setMaxOffsetMs(live.maxOffsetMs)
                .setMinPlaybackSpeed(0.97f)
                .setMaxPlaybackSpeed(1.03f)
                .build())
        }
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
        val mediaSource = DefaultMediaSourceFactory(factory)
            // 清单重试收紧：死 CDN 的 m3u8 默认重试 3 次带退避，
            // 错误迟迟不上抛，换线/换核恢复被拖住；清单只重试 2 次
            // 快速失败。媒体分片保持默认 3 次，弱网抖动不误杀。
            .setLoadErrorHandlingPolicy(object :
                androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
                override fun getMinimumLoadableRetryCount(dataType: Int): Int =
                    if (dataType == androidx.media3.common.C.DATA_TYPE_MANIFEST) 2
                    else super.getMinimumLoadableRetryCount(dataType)
            })
            .createMediaSource(mediaItem.build())
        // 首帧窗口让路：取消在飞的头部预载，带宽全给当前集。
        PlaybackDiskCache.cancelPreloads()
        // 直播不套历史续播位：TIME_UNSET = 默认位置（直播边缘附近起播）。
        player.setMediaSource(mediaSource,
            if (options.live) androidx.media3.common.C.TIME_UNSET else resumeMs.coerceAtLeast(0))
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
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        player.release()
        // 优化23：httpClient 派生自 SharedHttp，dispatcher/连接池是全 App
        // 共享的。旧版 release 时 cancelAll+evictAll 会误杀图片/接口的
        // 在途异步请求并清空共享连接（切内核/停播后海报与接口全冷）。
        // 分片同步请求随 player.release 由加载线程自行收尾，不在此清共享池。
    }

    override val positionMs: Long get() = player.currentPosition.coerceAtLeast(0L)
    override val durationMs: Long get() = if (player.duration > 0) player.duration else 0L
    override val isPlaying: Boolean get() = player.isPlaying

    /** 供 Compose 的 PlayerView 绑定。 */
    override fun exoPlayer(): Player = player
    override fun estimatedBandwidthBps(): Long? =
        runCatching { bandwidthMeter.bitrateEstimate }.getOrNull()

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
