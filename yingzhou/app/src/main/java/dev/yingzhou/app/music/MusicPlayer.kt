package dev.yingzhou.app.music

import android.content.Context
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
    private val _state = MutableStateFlow(MusicPlayerState())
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

    private val httpClient = dev.yingzhou.app.net.SharedHttp.builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true).build()

    private val player: ExoPlayer = ExoPlayer.Builder(appContext).build().apply {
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
                    _state.value = _state.value.copy(
                        isLoading = false,
                        durationMs = if (player.duration > 0) player.duration else _state.value.durationMs)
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
        player.stop()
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
        when (_state.value.repeatMode) {
            MusicRepeatMode.ONE -> {
                player.seekTo(0)
                if (_state.value.wantPlay) player.play()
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
        player.playWhenReady = false
        player.pause()
    }

    /** 继续播放：暂停处续播；已结束/空闲则重播当前首。 */
    fun resume() {
        if (_state.value.current == null) return
        _state.value = _state.value.copy(wantPlay = true)
        if (player.isPlaying) return
        // 取链进行中恢复：等当前请求，备好后按 wantPlay 自动播，
        // 不取消重取链（旧实现 IDLE 分支会 playAt 重来一遍）。
        if (_state.value.isLoading && resolveJob?.isActive == true) return
        if (player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED) {
            playAt(_state.value.index)
        } else {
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
        playAt(nextIndex)
    }

    fun previous() {
        val state = _state.value
        if (state.queue.isEmpty()) return
        if (player.currentPosition > 3000) { player.seekTo(0); return }
        playAt(MusicQueueNav.previousIndex(state.queue.size, state.index))
    }

    fun seekTo(positionMs: Long) {
        val dur = _state.value.durationMs
        val target = positionMs.coerceAtLeast(0)
            .let { if (dur > 0) it.coerceAtMost(dur) else it }
        player.seekTo(target)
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

    fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            MusicRepeatMode.SEQUENCE -> MusicRepeatMode.SHUFFLE
            MusicRepeatMode.SHUFFLE -> MusicRepeatMode.ONE
            MusicRepeatMode.ONE -> MusicRepeatMode.SEQUENCE
        }
        _state.value = _state.value.copy(repeatMode = next)
    }

    fun stop() {
        playGeneration++
        resolveJob?.cancel(); ticker?.cancel()
        streamRetries = 0; failedUrls.clear(); lastMediaUrl = ""
        player.stop(); player.clearMediaItems()
        _state.value = MusicPlayerState(repeatMode = _state.value.repeatMode)
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val position = player.currentPosition.coerceAtLeast(0)
                val duration = if (player.duration > 0) player.duration
                else _state.value.durationMs
                val lyricIndex = LrcParser.indexAt(
                    _state.value.lyricLines,
                    position + repository.library.lyricSettings.offsetMs)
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
        playGeneration++
        ticker?.cancel(); resolveJob?.cancel()
        player.release()
        httpClient.dispatcher.cancelAll()
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
