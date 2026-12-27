package dev.yingzhou.app.music

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

// 作者：无聊
// 音乐专区播放器：ExoPlayer 音频、队列、顺序/随机/单曲循环、歌词同步、
// 取链失败自动下一首（连续失败 3 首停并报原因）。离开专区不停止（迷你条继续）。

enum class MusicRepeatMode { SEQUENCE, SHUFFLE, ONE }

data class MusicPlayerState(
    val queue: List<MusicSong> = emptyList(),
    val index: Int = -1,
    /** ExoPlayer 实际出声中（缓冲/取链时为 false）。 */
    val isPlaying: Boolean = false,
    /**
     * 用户播放意图：点播放/切歌=true，点暂停=false。取链/缓冲期
     * isPlaying 还是 false，只看 isPlaying 判断暂停会把暂停吞掉
     * （取链完成照样自动播）——UI 图标与悬浮球一律看这个字段。
     */
    val wantPlay: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: MusicRepeatMode = MusicRepeatMode.SEQUENCE,
    val lyricLines: List<LyricLine> = emptyList(),
    val lyricIndex: Int = -1,
    /** 兜底封面（洛雪 pic / 酷我）：悬浮球等只认单图的老入口用这个。 */
    val coverUrl: String = "",
    /**
     * 封面候选链：自带/raw picUrl -> 洛雪 pic -> 酷我，UI 加载失败
     * 自动切下一条，全失败才占位。coverUrl 恒为链中第一条非自带候选
     * （无兜底时为自带封面本身）。
     */
    val coverCandidates: List<String> = emptyList(),
    val quality: String = "",
    val error: String = "",
    /** 睡眠定时（Spotify 式）：关 / 预设分钟 / 播完本曲。 */
    val sleepMode: MusicSleepMode = MusicSleepMode.OFF,
    /** MINUTES 模式选的预设分钟数（对话框回显选中档），其余为 0。 */
    val sleepMinutes: Int = 0,
    /** MINUTES 模式剩余毫秒（每秒刷新），其余为 0。 */
    val sleepRemainMs: Long = 0L,
    /** 均衡器预设名（EqualizerPresetPolicy 目录，持久化）。 */
    val equalizerPreset: String = EqualizerPresetPolicy.DEFAULT_NAME,
    /** 系统均衡器创建/下发失败（本机不支持）：已降级原声，UI 如实提示。 */
    val equalizerFailed: Boolean = false,
    /** 倍速（五档之一，持久化；变速不变调）。 */
    val playbackSpeed: Float = MusicSpeedRules.DEFAULT,
) {
    val current: MusicSong? get() = queue.getOrNull(index)
}

@OptIn(UnstableApi::class)
class MusicPlayer(
    context: Context,
    private val repository: MusicRepository,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(MusicPlayerState(
        equalizerPreset = repository.library.equalizerPreset,
        playbackSpeed = repository.library.playbackSpeed))
    val state: StateFlow<MusicPlayerState> = _state
    private var ticker: Job? = null
    private var resolveJob: Job? = null
    private var consecutiveFailures = 0
    private val failedKeysInRun = mutableSetOf<String>()
    // 直链播不出（403/过期/格式不支持）时同曲换源重试：排除已失败 URL
    // 重新取链，最多 2 次，仍失败才自动下一首。
    private var streamRetries = 0
    // 请求代次栅栏：同曲重播/快速切回同 key 时只认 key 会让旧取链/
    // 封面/歌词结果覆盖新一轮；每次 playAtInternal/stop 代次+1。
    private var playGeneration = 0
    private var lastMediaUrl = ""
    private val failedUrls = LinkedHashSet<String>()
    // 睡眠定时：截止走 elapsedRealtime（改系统时间不提前/延后暂停）；
    // job 只在 MINUTES 模式跑，END_OF_TRACK 靠 ticker 渐弱 + onEnded 停。
    private var sleepJob: Job? = null
    private var sleepDeadlineElapsedMs = 0L
    // 自动下一首走 playAt 时不取消「播完本曲」（手动切歌才取消）。
    private var autoAdvancing = false

    // MusicPlayer 活在根导航层、冷启动首帧就构造：ExoPlayer 与
    // OkHttpClient 此前随构造在主线程建成，不进音乐专区也付费。
    // 改为首播才建；暂停/停止/释放等入口只碰已建实例，
    // 不为「暂停一个不存在的播放器」反向把播放器建出来。
    private val httpClientDelegate = lazy {
        dev.yingzhou.app.net.SharedHttp.builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true).build()
    }
    private val httpClient by httpClientDelegate

    private var playerOrNull: ExoPlayer? = null

    // 均衡器（学 Auxio/Gramophone/OuterTune）：系统 Equalizer 挂本
    // 播放器 audioSessionId，预设增益经 EqualizerPresetPolicy 映射到
    // 设备实际频段下发；创建/下发失败 runCatching 降级原声，绝不挡
    // 播放（同视频侧 ExoKernel LoudnessEnhancer 挂法）。前级余量与
    // 睡眠渐弱在 applyVolume 里乘法合成，互不覆盖。
    private var equalizer: android.media.audiofx.Equalizer? = null
    private var equalizerSessionId: Int = 0
    // 上次下发失败的会话：同会话不每首歌重试建均衡器，会话变了才补挂。
    private var equalizerFailedSessionId: Int = 0
    private var preampDb: Double = 0.0
    private var sleepVolumeFactor: Float = 1f

    private fun ensurePlayer(): ExoPlayer = playerOrNull ?: buildPlayer().also {
        playerOrNull = it
        attachAudioFx(it)
    }

    /** 播放器建成后挂音效：倍速 + 当前预设 + 合成音量。 */
    private fun attachAudioFx(player: ExoPlayer) {
        runCatching { player.setPlaybackSpeed(_state.value.playbackSpeed) }
        applyEqualizerTo(player)
        applyVolume()
    }

    /** 合成音量唯一出口：前级余量 x 睡眠渐弱，任何一处不许直写 volume。 */
    private fun applyVolume() {
        playerOrNull?.volume = MusicAudioFxRules.composeVolume(
            preampDb, sleepVolumeFactor)
    }

    /**
     * 把当前预设下发到设备频段。平直预设直接禁用均衡器并撤前级；
     * 设备不支持/会话无效/频段异常时释放并标 equalizerFailed，
     * 前级归零（没有真增益就不衰减音量），播放照常。
     */
    private fun applyEqualizerTo(player: ExoPlayer) {
        val preset = EqualizerPresetPolicy.byName(_state.value.equalizerPreset)
            ?: EqualizerPresetPolicy.PRESETS.first()
        if (EqualizerPresetPolicy.isFlat(preset)) {
            runCatching { equalizer?.enabled = false }
            preampDb = 0.0
            if (_state.value.equalizerFailed) {
                _state.value = _state.value.copy(equalizerFailed = false)
            }
            applyVolume()
            return
        }
        var attemptedSessionId = 0
        val ok = runCatching {
            val sessionId = player.audioSessionId
            attemptedSessionId = sessionId
            check(sessionId != 0) { "audioSessionId 无效" }
            val eq = equalizer?.takeIf { equalizerSessionId == sessionId }
                ?: run {
                    runCatching { equalizer?.release() }
                    android.media.audiofx.Equalizer(0, sessionId).also {
                        equalizer = it; equalizerSessionId = sessionId
                    }
                }
            val bands = eq.numberOfBands.toInt()
            check(bands > 0) { "均衡器无频段" }
            val milliHz = (0 until bands).map {
                eq.getCenterFreq(it.toShort())
            }
            check(MusicAudioFxRules.freqsUsable(milliHz)) { "频段频率异常" }
            val applied = EqualizerPresetPolicy.apply(
                preset, MusicAudioFxRules.centerFreqsHz(milliHz))
            val range = eq.bandLevelRange
            applied.gainsDb.forEachIndexed { i, db ->
                eq.setBandLevel(i.toShort(), MusicAudioFxRules
                    .gainDbToMillibel(db, range[0].toInt(), range[1].toInt()))
            }
            eq.enabled = true
            preampDb = applied.preampDb
        }.isSuccess
        if (!ok) {
            runCatching { equalizer?.release() }
            equalizer = null; equalizerSessionId = 0; preampDb = 0.0
            equalizerFailedSessionId = attemptedSessionId
        } else {
            equalizerFailedSessionId = 0
        }
        if (_state.value.equalizerFailed == ok) {
            _state.value = _state.value.copy(equalizerFailed = !ok)
        }
        applyVolume()
    }

    /**
     * 选均衡器预设（详情/专区 chips 共用）：持久化 + 立即下发；
     * 播放器未建时只记状态，首播 attachAudioFx 时生效。
     * 未知预设名拒绝（返回 false 不动现状）。
     */
    fun setEqualizerPreset(name: String): Boolean {
        val preset = EqualizerPresetPolicy.byName(name) ?: return false
        repository.library.equalizerPreset = preset.name
        _state.value = _state.value.copy(equalizerPreset = preset.name)
        playerOrNull?.let { applyEqualizerTo(it) }
        return true
    }

    /**
     * 设倍速（学 AntennaPod 五档）：吸附档位、持久化、立即生效，
     * 变速不变调（ExoPlayer Sonic）。播放器未建时首播 attach 生效。
     */
    fun setPlaybackSpeed(speed: Float) {
        val normalized = MusicSpeedRules.normalize(speed)
        repository.library.playbackSpeed = normalized
        _state.value = _state.value.copy(playbackSpeed = normalized)
        playerOrNull?.let { runCatching { it.setPlaybackSpeed(normalized) } }
    }

    private fun buildPlayer(): ExoPlayer = ExoPlayer.Builder(appContext).build().apply {
        setAudioAttributes(AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        setHandleAudioBecomingNoisy(true)
        setWakeMode(C.WAKE_MODE_NETWORK)
        addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(isPlaying = isPlaying)
                // ticker 只在真出声时跑：暂停/结束不再每 250ms 醒来。
                if (isPlaying) startTicker() else ticker?.cancel()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // 耳机拔出/音频焦点丢失等外部暂停同步回意图，避免图标说
                // 播放中、点暂停却无声变化；用户自己的操作已在 pause/resume 里写。
                if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST &&
                    reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    _state.value = _state.value.copy(wantPlay = false)
                }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    // 只清连续失败计数：streamRetries/failedUrls 若在此清零，
                    // 直链反复 READY 后报错会无限换源重试（预算失效）。
                    // 二者只在用户显式点歌/切歌（playAt）时重置。
                    consecutiveFailures = 0
                    failedKeysInRun.clear()
                    // 建播放器时会话未就绪致均衡器失败的，READY 后补挂一次；
                    // 已挂好（equalizer 非空）不重复下发。
                    if (equalizer == null && _state.value.equalizerFailed &&
                        playerOrNull?.audioSessionId != equalizerFailedSessionId) {
                        playerOrNull?.let { applyEqualizerTo(it) }
                    }
                    _state.value = _state.value.copy(
                        isLoading = false,
                        durationMs = playerOrNull?.duration?.takeIf { it > 0 } ?: _state.value.durationMs)
                } else if (playbackState == Player.STATE_ENDED) {
                    onEnded()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                val state = _state.value
                // 新歌取链中收到的错误属于已被 stop 的旧直链，不能拿它
                // 给新歌计换源预算/自动切歌。
                if (state.isLoading && resolveJob?.isActive == true) return
                if (state.current != null && streamRetries < 2 &&
                    lastMediaUrl.isNotBlank()) {
                    streamRetries++
                    failedUrls += lastMediaUrl
                    _state.value = state.copy(
                        error = "直链播放失败，换源重试中（$streamRetries/2）")
                    playAtInternal(state.index)
                } else {
                    onFailure(MusicErrorHumanizer.humanize(error.errorCodeName))
                }
            }
        })
    }

    fun playQueue(songs: List<MusicSong>, startIndex: Int) {
        if (songs.isEmpty()) return
        // 队列按 key 去重：重复 key 会让详情队列 LazyColumn 崩。
        val startKey = songs.getOrNull(startIndex.coerceIn(songs.indices))?.key
        val queue = songs.distinctBy { it.key }
        consecutiveFailures = 0
        _state.value = _state.value.copy(queue = queue, error = "")
        playAt(queue.indexOfFirst { it.key == startKey }.coerceAtLeast(0))
    }

    fun playAt(index: Int) {
        // 手动点歌/切歌后「播完本曲」指的已不是原来那首，取消之；
        // 分钟定时是墙钟口径，手动切歌不取消（Spotify 同款）。
        if (!autoAdvancing &&
            _state.value.sleepMode == MusicSleepMode.END_OF_TRACK) clearSleepTimer()
        // 显式点歌/切歌即播放意图；同曲换源重试走 playAtInternal 保留暂停意图。
        _state.value = _state.value.copy(wantPlay = true)
        streamRetries = 0
        failedUrls.clear()
        playAtInternal(index)
    }

    /** 切换音质：设为优先音质并重取当前歌直链，续播原进度不跳歌。 */
    fun switchQuality(quality: String) {
        val state = _state.value
        if (state.current == null || quality.isBlank()) return
        repository.library.preferredQuality = quality
        failedUrls.clear()
        playAtInternal(state.index, resumePositionMs = state.positionMs)
    }

    private fun playAtInternal(index: Int, resumePositionMs: Long = 0L) {
        val song = _state.value.queue.getOrNull(index) ?: return
        val generation = ++playGeneration
        resolveJob?.cancel()
        ticker?.cancel() // 新歌取链期旧 ticker 不再写旧进度/时长
        playerOrNull?.stop()
        _state.value = _state.value.copy(
            index = index, isLoading = true, isPlaying = false, positionMs = resumePositionMs,
            durationMs = song.durationSec * 1000L, lyricLines = emptyList(),
            lyricIndex = -1, coverUrl = MusicCover.normalize(song.cover),
            coverCandidates = MusicCover.candidates(
                song.cover, MusicCover.fromRaw(song.raw)),
            quality = "",
            error = if (streamRetries > 0) _state.value.error else "")
        resolveJob = scope.launch {
            try {
                val media = repository.mediaSource(
                    song, repository.library.preferredQuality,
                    excludeUrls = failedUrls.toSet())
                if (generation != playGeneration ||
                    _state.value.current?.key != song.key) return@launch
                // D-M26：空链/非 http 链直接走失败降档，不硬播坏链卡死。
                if (!MusicDetailRules.isPlayableUrl(media.url)) {
                    throw IllegalStateException("音源返回了无效播放链接")
                }
                val okHttpFactory = OkHttpDataSource.Factory(httpClient)
                    .setUserAgent(USER_AGENT)
                    .setDefaultRequestProperties(media.headers.filterKeys { it.isNotBlank() })
                val factory = DefaultDataSource.Factory(appContext, okHttpFactory)
                val item = MediaItem.Builder().setUri(media.url).setMediaId(song.key)
                    .setMediaMetadata(MediaMetadata.Builder()
                        .setTitle(song.title).setArtist(song.artist)
                        .setAlbumTitle(song.album)
                        .apply {
                            MusicCover.normalize(song.cover)
                                .takeIf { it.startsWith("http") }
                                ?.let { setArtworkUri(android.net.Uri.parse(it)) }
                        }.build())
                    .build()
                val player = ensurePlayer()
                player.setMediaSource(
                    DefaultMediaSourceFactory(factory).createMediaSource(item))
                player.prepare()
                if (resumePositionMs > 0) player.seekTo(resumePositionMs)
                // 取链期间用户按了暂停（wantPlay=false）：备好但不自动播，
                // 这是「悬浮球暂停无效」的真因之一。
                player.playWhenReady = _state.value.wantPlay
                if (_state.value.wantPlay) player.play()
                lastMediaUrl = media.url
                _state.value = _state.value.copy(quality = media.quality,
                    error = repository.lastFallbackNotice)
                repository.library.recordPlayed(song)
                startTicker()
                // 封面候选链与歌词并行补齐，不挡播放；自带封面是死链时
                // UI 靠候选链切兜底图（洛雪 pic / 酷我），不再空白。
                launch {
                    val candidates = runCatching {
                        repository.coverCandidates(song)
                    }.getOrDefault(emptyList())
                    if (generation == playGeneration &&
                        _state.value.current?.key == song.key &&
                        candidates.isNotEmpty()) {
                        val merged = MusicCover.candidates(
                            candidates + _state.value.coverCandidates)
                        _state.value = _state.value.copy(
                            coverCandidates = merged,
                            coverUrl = merged.firstOrNull {
                                it != MusicCover.normalize(song.cover)
                            } ?: merged.first(),
                        )
                        // 自带封面为空时把兜底真图回写本地库，下次直接显示。
                        if (song.cover.isBlank()) {
                            repository.library.updateCover(
                                song.key, merged.first())
                        }
                    }
                }
                launch {
                    val lyric = runCatching { repository.lyric(song) }
                        .getOrDefault(MusicLyric())
                    if (generation == playGeneration &&
                        _state.value.current?.key == song.key && !lyric.isBlank) {
                        _state.value = _state.value.copy(
                            lyricLines = LrcParser.merge(
                                lyric.raw, lyric.translation))
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // 旧请求失败（仓库 runCatching 可能吞取消转普通异常）
                // 不能记到新歌头上触发自动切歌。
                if (generation != playGeneration) return@launch
                onFailure(MusicErrorHumanizer.humanize(e.message))
            }
        }
    }

    private fun onFailure(message: String) {
        consecutiveFailures++
        val state = _state.value
        state.current?.key?.let { failedKeysInRun += it }
        // 用户已暂停：失败不自动切歌，免得 playAt 把 wantPlay 复活出声。
        if (!state.wantPlay || consecutiveFailures >= 3 ||
            state.queue.size <= 1) {
            _state.value = state.copy(isLoading = false, isPlaying = false,
                wantPlay = false, error = message)
            return
        }
        _state.value = state.copy(error = "$message，已自动下一首")
        next(auto = true)
    }

    private fun onEnded() {
        // 播完本曲：曲终即停，不进下一首、单曲循环也不重播。
        if (_state.value.sleepMode == MusicSleepMode.END_OF_TRACK) {
            clearSleepTimer()
            pause()
            return
        }
        when (_state.value.repeatMode) {
            MusicRepeatMode.ONE -> {
                playerOrNull?.seekTo(0)
                if (_state.value.wantPlay) playerOrNull?.play()
            }
            else -> next(auto = true)
        }
    }

    /**
     * 暂停：只暂停不丢队列与位置。取链/缓冲期 player.isPlaying 还是
     * false，旧实现 `if (player.isPlaying) pause()` 直接吞掉暂停、
     * 取链完成照样播——现在先落意图 wantPlay=false，再停播放器。
     */
    fun pause() {
        _state.value = _state.value.copy(wantPlay = false, isPlaying = false)
        playerOrNull?.let { it.playWhenReady = false; it.pause() }
    }

    /** 继续播放：暂停处续播；已结束/空闲则重播当前首。 */
    fun resume() {
        if (_state.value.current == null) return
        _state.value = _state.value.copy(wantPlay = true)
        // 取链进行中恢复：等当前请求，备好后按 wantPlay 自动播，
        // 不取消重取链（旧实现 IDLE 分支会 playAt 重来一遍）。
        if (_state.value.isLoading && resolveJob?.isActive == true) return
        val player = playerOrNull
        if (player == null || player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED) {
            playAt(_state.value.index)
        } else if (!player.isPlaying) {
            player.playWhenReady = true
            player.play()
        }
    }

    /** 按用户意图切换（不是按 isPlaying，缓冲期也能暂停）。 */
    fun togglePlay() {
        if (_state.value.current == null) return
        if (_state.value.wantPlay) pause() else resume()
    }

    fun next(auto: Boolean = false) {
        val state = _state.value
        val excluded = if (auto) state.queue.indices
            .filterTo(mutableSetOf()) { state.queue[it].key in failedKeysInRun }
        else emptySet()
        val nextIndex = MusicQueueNav.nextIndex(
            state.queue.size, state.index, state.repeatMode, auto,
            { size -> Random.nextInt(size) }, excluded)
        if (nextIndex < 0) {
            // 顺序自动播完停在最后一首，意图一并落下。
            if (state.queue.isNotEmpty()) {
                _state.value = state.copy(
                    isPlaying = false, isLoading = false, wantPlay = false)
            }
            return
        }
        autoAdvancing = auto
        try { playAt(nextIndex) } finally { autoAdvancing = false }
    }

    fun previous() {
        val state = _state.value
        if (state.queue.isEmpty()) return
        playerOrNull?.let { if (it.currentPosition > 3000) { it.seekTo(0); return } }
        playAt(MusicQueueNav.previousIndex(state.queue.size, state.index))
    }

    fun seekTo(positionMs: Long) {
        val dur = _state.value.durationMs
        val target = positionMs.coerceAtLeast(0)
            .let { if (dur > 0) it.coerceAtMost(dur) else it }
        playerOrNull?.seekTo(target)
        _state.value = _state.value.copy(
            positionMs = target,
            lyricIndex = LrcParser.indexAt(_state.value.lyricLines,
                target + repository.library.lyricSettings.offsetMs))
    }

    /**
     * UI 报告某候选封面加载失败（死链/防盗链）：从候选链剔除，
     * 队列里当前歌的 cover 同步换成下一候选并回写本地库，
     * 悬浮球/迷你条/收藏下次打开都是真图而不是同一张死图。
     */
    fun onCoverFailed(url: String) {
        val state = _state.value
        val song = state.current ?: return
        val failed = MusicCover.normalize(url)
        // UI 试的可能是 https 升级版、链里存的是 http 原址：
        // 按 sameUrl 认同一张图，死链才真被剔除而不是反复重试。
        if (failed.isBlank() ||
            state.coverCandidates.none { MusicCover.sameUrl(it, failed) }) return
        val remaining = state.coverCandidates
            .filterNot { MusicCover.sameUrl(it, failed) }
        val next = remaining.firstOrNull().orEmpty()
        val queue = if (MusicCover.sameUrl(song.cover, failed)) {
            state.queue.mapIndexed { i, s ->
                if (i == state.index) s.copy(cover = next) else s
            }
        } else state.queue
        _state.value = state.copy(
            queue = queue, coverCandidates = remaining,
            coverUrl = next.ifBlank { state.coverUrl.takeIf { it != failed }
                .orEmpty() },
        )
        repository.forgetCoverCandidate(song.key, failed)
        if (next.isNotBlank()) repository.library.updateCover(song.key, next)
    }

    /** 下一首播放：插到当前歌之后（已在队列则移到该位置，不重复）。 */
    fun playNext(song: MusicSong) {
        val state = _state.value
        if (state.queue.isEmpty() || state.index < 0) {
            playQueue(listOf(song), 0); return
        }
        if (state.current?.key == song.key) return
        val queue = state.queue.filterNot { it.key == song.key }.toMutableList()
        val currentAt = queue.indexOfFirst { it.key == state.current?.key }
        queue.add((currentAt + 1).coerceIn(0, queue.size), song)
        _state.value = state.copy(queue = queue,
            index = queue.indexOfFirst { it.key == state.current?.key })
    }

    /** 加入队列末尾（已在队列不重复加）。返回是否真加入。 */
    fun addToQueue(song: MusicSong): Boolean {
        val state = _state.value
        if (state.queue.any { it.key == song.key }) return false
        if (state.queue.isEmpty()) { playQueue(listOf(song), 0); return true }
        _state.value = state.copy(queue = state.queue + song)
        return true
    }

    /** 从队列移除一首（当前歌不可移除，先切歌再删）。返回是否移除。 */
    fun removeFromQueue(index: Int): Boolean {
        val state = _state.value
        if (index !in state.queue.indices || index == state.index) return false
        val queue = state.queue.filterIndexed { i, _ -> i != index }
        _state.value = state.copy(queue = queue,
            index = if (index < state.index) state.index - 1 else state.index)
        return true
    }

    /** 清空队列只留当前歌。 */
    fun clearQueueExceptCurrent() {
        val state = _state.value
        val current = state.current ?: return
        _state.value = state.copy(queue = listOf(current), index = 0)
    }

    /** 悬浮圆框随机开关：开=随机播放，关=顺序播放。 */
    fun setShuffle(enabled: Boolean) {
        _state.value = _state.value.copy(repeatMode =
            if (enabled) MusicRepeatMode.SHUFFLE else MusicRepeatMode.SEQUENCE)
    }

    fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            MusicRepeatMode.SEQUENCE -> MusicRepeatMode.SHUFFLE
            MusicRepeatMode.SHUFFLE -> MusicRepeatMode.ONE
            MusicRepeatMode.ONE -> MusicRepeatMode.SEQUENCE
        }
        _state.value = _state.value.copy(repeatMode = next)
    }

    /**
     * 设睡眠定时（预设分钟，Spotify 式 5/10/15/30/45/60）。
     * 非预设档拒绝（返回 false 不动现状）；到期前 30 秒渐弱、到期暂停
     * 并恢复音量，队列与进度保留，手动点播放即可继续。
     */
    fun setSleepTimerMinutes(minutes: Int): Boolean {
        val now = SystemClock.elapsedRealtime()
        val deadline = MusicSleepTimerRules.deadlineMs(now, minutes) ?: return false
        sleepJob?.cancel()
        sleepDeadlineElapsedMs = deadline
        sleepVolumeFactor = 1f; applyVolume()
        _state.value = _state.value.copy(
            sleepMode = MusicSleepMode.MINUTES, sleepMinutes = minutes,
            sleepRemainMs = MusicSleepTimerRules.remainMs(deadline, now))
        sleepJob = scope.launch {
            var lastShownSec = -1L
            while (isActive) {
                val remain = MusicSleepTimerRules.remainMs(
                    sleepDeadlineElapsedMs, SystemClock.elapsedRealtime())
                sleepVolumeFactor = MusicDetailRules.sleepVolumeFactor(remain)
                applyVolume()
                if (remain <= 0L) {
                    clearSleepTimer()
                    pause()
                    break
                }
                // 状态只按秒刷新，免得 250ms 渐弱节拍拖着整页重组。
                val shownSec = (remain + 999L) / 1000L
                if (shownSec != lastShownSec) {
                    lastShownSec = shownSec
                    _state.value = _state.value.copy(sleepRemainMs = remain)
                }
                delay(250)
            }
        }
        return true
    }

    /** 播完本曲后暂停（曲终渐弱见 ticker，停播见 onEnded）。 */
    fun setSleepTimerEndOfTrack() {
        sleepJob?.cancel(); sleepJob = null
        sleepDeadlineElapsedMs = 0L
        sleepVolumeFactor = 1f; applyVolume()
        _state.value = _state.value.copy(
            sleepMode = MusicSleepMode.END_OF_TRACK,
            sleepMinutes = 0, sleepRemainMs = 0L)
    }

    /** 取消睡眠定时并恢复音量（渐弱中取消也立刻回满）。 */
    fun cancelSleepTimer() = clearSleepTimer()

    private fun clearSleepTimer() {
        sleepJob?.cancel(); sleepJob = null
        sleepDeadlineElapsedMs = 0L
        sleepVolumeFactor = 1f; applyVolume()
        val cur = _state.value
        if (cur.sleepMode != MusicSleepMode.OFF || cur.sleepRemainMs != 0L) {
            _state.value = cur.copy(
                sleepMode = MusicSleepMode.OFF,
                sleepMinutes = 0, sleepRemainMs = 0L)
        }
    }

    fun stop() {
        clearSleepTimer()
        playGeneration++
        resolveJob?.cancel(); ticker?.cancel()
        streamRetries = 0; failedUrls.clear(); lastMediaUrl = ""
        playerOrNull?.let { it.stop(); it.clearMediaItems() }
        // 均衡器/倍速是用户偏好不是队列状态，stop 不清（均衡器仍挂着，
        // 前级余量继续合成，音量不跳变）。
        _state.value = MusicPlayerState(
            repeatMode = _state.value.repeatMode,
            equalizerPreset = _state.value.equalizerPreset,
            equalizerFailed = _state.value.equalizerFailed,
            playbackSpeed = _state.value.playbackSpeed)
    }

    private fun startTicker() {
        ticker?.cancel()
        // ticker 只在播放器已建后启动（首播备好/出声回调），
        // 未建时直接返回，不为记进度建播放器。
        val player = playerOrNull ?: return
        ticker = scope.launch {
            while (isActive) {
                val position = player.currentPosition.coerceAtLeast(0)
                val duration = if (player.duration > 0) player.duration
                else _state.value.durationMs
                val lyricIndex = LrcParser.indexAt(
                    _state.value.lyricLines,
                    position + repository.library.lyricSettings.offsetMs)
                // 播完本曲渐弱：距曲终 30 秒内按同一曲线降音量；
                // 时长未知不渐弱，只在曲终停（onEnded）。
                if (_state.value.sleepMode == MusicSleepMode.END_OF_TRACK) {
                    MusicSleepTimerRules.endOfTrackRemainMs(position, duration)
                        ?.let {
                            sleepVolumeFactor =
                                MusicDetailRules.sleepVolumeFactor(it)
                            applyVolume()
                        }
                }
                val cur = _state.value
                // 暂停且位置未变时不写新状态：旧版每 250ms 无条件 copy，
                // 所有收集者（详情/圆钮/迷你条）整夜重组耗电。
                if (cur.positionMs != position || cur.durationMs != duration ||
                    cur.lyricIndex != lyricIndex ||
                    cur.isPlaying != player.isPlaying) {
                    _state.value = cur.copy(
                        positionMs = position, durationMs = duration,
                        lyricIndex = lyricIndex, isPlaying = player.isPlaying)
                }
                delay(250)
            }
        }
    }

    fun release() {
        clearSleepTimer()
        playGeneration++
        ticker?.cancel(); resolveJob?.cancel()
        // 先释放均衡器再释放播放器：会话随播放器销毁，顺序反了
        // 部分机型 release 抛错/泄漏音频效果句柄。
        runCatching { equalizer?.release() }
        equalizer = null; equalizerSessionId = 0; preampDb = 0.0
        equalizerFailedSessionId = 0
        playerOrNull?.release()
        playerOrNull = null
        // 优化23：httpClient 派生自 SharedHttp，dispatcher 全 App 共享，
        // cancelAll 会误杀图片/接口在途异步请求；音乐分片随 player
        // release 自行收尾，不清共享调度器（同 ExoKernel 口径）。
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
