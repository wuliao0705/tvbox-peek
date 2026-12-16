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
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: MusicRepeatMode = MusicRepeatMode.SEQUENCE,
    val lyricLines: List<LyricLine> = emptyList(),
    val lyricIndex: Int = -1,
    /** 洛雪 pic 动作兜底封面（歌曲自带封面为空时）。 */
    val coverUrl: String = "",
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
    // 直链播不出（403/过期/格式不支持）时同曲换源重试：排除已失败 URL
    // 重新取链，最多 2 次，仍失败才自动下一首。
    private var streamRetries = 0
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
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    consecutiveFailures = 0
                    streamRetries = 0
                    failedUrls.clear()
                    _state.value = _state.value.copy(
                        isLoading = false,
                        durationMs = if (player.duration > 0) player.duration else _state.value.durationMs)
                } else if (playbackState == Player.STATE_ENDED) {
                    onEnded()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                val state = _state.value
                if (state.current != null && streamRetries < 2 &&
                    lastMediaUrl.isNotBlank()) {
                    streamRetries++
                    failedUrls += lastMediaUrl
                    _state.value = state.copy(
                        error = "直链播放失败，换源重试中（$streamRetries/2）")
                    playAtInternal(state.index)
                } else {
                    onFailure("播放失败：${error.errorCodeName}")
                }
            }
        })
    }

    fun playQueue(songs: List<MusicSong>, startIndex: Int) {
        if (songs.isEmpty()) return
        consecutiveFailures = 0
        _state.value = _state.value.copy(queue = songs, error = "")
        playAt(startIndex.coerceIn(songs.indices))
    }

    fun playAt(index: Int) {
        streamRetries = 0
        failedUrls.clear()
        playAtInternal(index)
    }

    private fun playAtInternal(index: Int) {
        val song = _state.value.queue.getOrNull(index) ?: return
        resolveJob?.cancel()
        player.stop()
        _state.value = _state.value.copy(
            index = index, isLoading = true, isPlaying = false, positionMs = 0L,
            durationMs = song.durationSec * 1000L, lyricLines = emptyList(),
            lyricIndex = -1, coverUrl = "", quality = "",
            error = if (streamRetries > 0) _state.value.error else "")
        resolveJob = scope.launch {
            try {
                val media = repository.mediaSource(
                    song, repository.library.preferredQuality,
                    excludeUrls = failedUrls.toSet())
                if (_state.value.current?.key != song.key) return@launch
                val okHttpFactory = OkHttpDataSource.Factory(httpClient)
                    .setUserAgent(USER_AGENT)
                    .setDefaultRequestProperties(media.headers.filterKeys { it.isNotBlank() })
                val factory = DefaultDataSource.Factory(appContext, okHttpFactory)
                val item = MediaItem.Builder().setUri(media.url).setMediaId(song.key)
                    .setMediaMetadata(MediaMetadata.Builder()
                        .setTitle(song.title).setArtist(song.artist)
                        .setAlbumTitle(song.album).build())
                    .build()
                player.setMediaSource(
                    DefaultMediaSourceFactory(factory).createMediaSource(item))
                player.prepare()
                player.playWhenReady = true
                player.play()
                lastMediaUrl = media.url
                _state.value = _state.value.copy(quality = media.quality, error = "")
                repository.library.recordPlayed(song)
                startTicker()
                launch {
                    if (song.cover.isBlank()) {
                        val pic = runCatching { repository.pic(song) }.getOrDefault("")
                        if (_state.value.current?.key == song.key && pic.isNotBlank()) {
                            _state.value = _state.value.copy(coverUrl = pic)
                        }
                    }
                    val lyric = runCatching { repository.lyric(song) }.getOrDefault("")
                    if (_state.value.current?.key == song.key && lyric.isNotBlank()) {
                        _state.value = _state.value.copy(lyricLines = LrcParser.parse(lyric))
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                onFailure(e.message ?: "取链失败")
            }
        }
    }

    private fun onFailure(message: String) {
        consecutiveFailures++
        val state = _state.value
        if (consecutiveFailures >= 3 || state.queue.size <= 1) {
            _state.value = state.copy(isLoading = false, isPlaying = false,
                error = message)
            return
        }
        _state.value = state.copy(error = "$message，已自动下一首")
        next(auto = true)
    }

    private fun onEnded() {
        when (_state.value.repeatMode) {
            MusicRepeatMode.ONE -> {
                player.seekTo(0); player.play()
            }
            else -> next(auto = true)
        }
    }

    /** 小圆框「暂停」：只暂停不丢队列与位置。 */
    fun pause() {
        if (player.isPlaying) player.pause()
    }

    /** 小圆框「继续播放」：暂停处续播；已结束/空闲则重播当前首。 */
    fun resume() {
        if (_state.value.current == null || player.isPlaying) return
        if (player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED) {
            playAt(_state.value.index)
        } else player.play()
    }

    fun togglePlay() {
        if (_state.value.current == null) return
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED) {
                playAt(_state.value.index)
            } else player.play()
        }
    }

    fun next(auto: Boolean = false) {
        val state = _state.value
        if (state.queue.isEmpty()) return
        val nextIndex = when {
            state.repeatMode == MusicRepeatMode.SHUFFLE && state.queue.size > 1 -> {
                var candidate = Random.nextInt(state.queue.size)
                if (candidate == state.index) candidate = (candidate + 1) % state.queue.size
                candidate
            }
            state.index + 1 < state.queue.size -> state.index + 1
            auto -> { // 顺序播完停在最后一首
                _state.value = state.copy(isPlaying = false, isLoading = false)
                return
            }
            else -> 0
        }
        playAt(nextIndex)
    }

    fun previous() {
        val state = _state.value
        if (state.queue.isEmpty()) return
        if (player.currentPosition > 3000) { player.seekTo(0); return }
        playAt(if (state.index - 1 >= 0) state.index - 1 else state.queue.lastIndex)
    }

    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0)
        player.seekTo(target)
        _state.value = _state.value.copy(
            positionMs = target,
            lyricIndex = LrcParser.indexAt(_state.value.lyricLines, target))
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
                val lyricIndex = LrcParser.indexAt(_state.value.lyricLines, position)
                _state.value = _state.value.copy(
                    positionMs = position, durationMs = duration,
                    lyricIndex = lyricIndex, isPlaying = player.isPlaying)
                delay(500)
            }
        }
    }

    fun release() {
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
