package dev.yingzhou.app.player.kernel

import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * IJK / MPV 内核的 Media3 Player 适配层。
 *
 * 上层（PlaybackService / PlayerView / MediaSession）只认 Media3 Player，
 * 非 Exo 内核把自身状态写进这里的字段并 invalidate，命令经回调转发给内核。
 * 位置用 PositionSupplier 实时读内核，不靠轮询刷状态。
 */
@OptIn(UnstableApi::class)
class KernelPlayerAdapter(
    private val onPlayWhenReady: (Boolean) -> Unit,
    private val onSeek: (Long) -> Unit,
    private val onStop: () -> Unit,
    private val onRelease: () -> Unit,
    private val onSpeed: (Float) -> Unit,
    private val onSurface: (Surface?) -> Unit,
    private val positionSupplier: () -> Long,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    @Volatile var kernelPlaybackState: Int = Player.STATE_IDLE
    @Volatile var kernelPlayWhenReady: Boolean = false
    @Volatile var durationMs: Long = 0
    @Volatile var bufferedMs: Long = 0
    @Volatile var speed: Float = 1f
    @Volatile var error: PlaybackException? = null
    @Volatile var kernelVideoSize: VideoSize = VideoSize.UNKNOWN
    @Volatile var kernelMediaItem: MediaItem? = null
    @Volatile var metadata: MediaMetadata = MediaMetadata.EMPTY
    @Volatile var firstFrame: Boolean = false

    // TextureView 路径自建的 Surface 包装由本层持有：换面/解绑时先通知
    // 内核切走，再 release 旧包装。只建不放会泄漏 native window 引用，
    // 旧 SurfaceTexture 销毁后内核仍可能对失效窗口出帧（原生崩溃源之一）。
    private var ownedSurface: Surface? = null

    fun refresh() {
        if (Looper.myLooper() == Looper.getMainLooper()) invalidateState()
        else android.os.Handler(Looper.getMainLooper()).post { invalidateState() }
    }

    override fun getState(): State {
        val item = kernelMediaItem
        val playlist = if (item == null) emptyList() else listOf(
            MediaItemData.Builder(item.mediaId.ifBlank { "kernel-item" })
                .setMediaItem(item)
                .setDurationUs(if (durationMs > 0) durationMs * 1000 else C.TIME_UNSET)
                .setIsSeekable(durationMs > 0)
                .setIsDynamic(durationMs <= 0)
                .build()
        )
        return State.Builder()
            .setAvailableCommands(
                Player.Commands.Builder().addAll(
                    Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_BACK,
                    Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SET_SPEED_AND_PITCH,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE,
                    Player.COMMAND_GET_METADATA, Player.COMMAND_SET_VIDEO_SURFACE,
                    Player.COMMAND_RELEASE,
                ).build()
            )
            .setPlaylist(playlist)
            .setPlaylistMetadata(metadata)
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(kernelPlaybackState)
            .setPlayWhenReady(kernelPlayWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs(PositionSupplier { positionSupplier().coerceAtLeast(0) })
            .setContentBufferedPositionMs(PositionSupplier { bufferedMs.coerceAtLeast(0) })
            .setPlaybackParameters(PlaybackParameters(speed))
            .setPlayerError(error)
            .setVideoSize(kernelVideoSize)
            .setNewlyRenderedFirstFrame(firstFrame)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        this.kernelPlayWhenReady = playWhenReady
        onPlayWhenReady(playWhenReady)
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        onStop()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        onRelease()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int, positionMs: Long, seekCommand: Int,
    ): ListenableFuture<*> {
        onSeek(positionMs.coerceAtLeast(0))
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(
        playbackParameters: PlaybackParameters,
    ): ListenableFuture<*> {
        speed = playbackParameters.speed
        onSpeed(playbackParameters.speed)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        // TextureView 已挂载但 SurfaceTexture 还没就绪：不要把内核
        // 现有面解绑成 null（旧版这么做，PlayerView 之后未必再回调，
        // 内核就永久无面黑屏）。保留旧面，等 texture 就绪的下一次
        // 回调再换；内核 prepare 侧另有等面/超时兜底。
        val textureView = videoOutput as? TextureView
        if (textureView != null && textureView.surfaceTexture == null) {
            return Futures.immediateVoidFuture()
        }
        val owned = textureView?.surfaceTexture?.let { Surface(it) }
        val surface = owned ?: when (videoOutput) {
            is Surface -> videoOutput
            is SurfaceHolder -> videoOutput.surface
            is SurfaceView -> videoOutput.holder.surface
            else -> null
        }
        // 顺序：先把新面交给内核绑定，再 release 旧包装面，
        // 内核渲染线程任何时刻都不会对已释放的面出帧。
        onSurface(surface?.takeIf { it.isValid })
        if (ownedSurface !== owned) {
            ownedSurface?.release()
            ownedSurface = owned
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        // 先通知内核解绑，再 release 包装面（顺序不可反）。
        onSurface(null)
        ownedSurface?.release()
        ownedSurface = null
        return Futures.immediateVoidFuture()
    }
}
