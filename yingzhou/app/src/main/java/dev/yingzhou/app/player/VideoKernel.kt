package dev.yingzhou.app.player

import androidx.media3.common.Player
import dev.yingzhou.app.data.PlayerData

/** Service-owned renderer. exoPlayer keeps its historic name but is a generic Media3 controller. */
interface VideoKernel {

    /** 内核标识，用于日志/诊断展示。 */
    val id: String

    /** 内核是否在当前设备可用（缺失 native 库时应返回 false 而不是崩溃）。 */
    fun isAvailable(): Boolean

    /** 绑定播放数据；返回是否成功接受。 */
    fun prepare(data: PlayerData)
    fun prepare(data: PlayerData, mediaId: String, title: String, episode: String, resumeMs: Long)
    fun exoPlayer(): Player
    fun attachSurface(surface: android.view.Surface?) { exoPlayer().setVideoSurface(surface) }
    /** Returns false when no subtitle renderer is connected. */
    fun setSubtitlesEnabled(enabled: Boolean): Boolean = false

    /** 内核带宽估计 bps；不提供估计的内核返回 null，UI 明说不编数字。 */
    fun estimatedBandwidthBps(): Long? = null

    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    /** Explicit user/session stop; page detachment is not a stop. */
    fun stop()
    /** Only the owning playback service releases the kernel. */
    fun release()

    val positionMs: Long
    val durationMs: Long
    val isPlaying: Boolean

    /** 播放状态监听器：由 UI 层设置，内核负责转发底层事件。 */
    var listener: Player.Listener?
}
