package dev.yingzhou.app.player.kernel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.yingzhou.app.player.VideoKernel

/** The playback page owns only a view; stop policy is managed by its page session. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun KernelVideoSurface(kernel: VideoKernel, modifier: Modifier = Modifier,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    options: dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions = dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions(),
    // 优化05：竖屏内联时遮罩透明，宽银幕黑边区透出下方背景图溶接，
    // 不再是纯黑空隙；全屏/PiP/短剧保持默认黑遮罩。
    transparentShutter: Boolean = false) {
    key(kernel) {
        AndroidView(modifier = modifier, factory = { context ->
            (android.view.LayoutInflater.from(context).inflate(dev.yingzhou.app.R.layout.yingzhou_video_surface, null, false) as? PlayerView
                ?: PlayerView(context)).apply {
                useController = false
                player = kernel.exoPlayer()
                this.resizeMode = resizeMode
                if (transparentShutter) {
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                }
            }
        }, update = { view ->
            // 重组后确保 PlayerView 仍绑当前内核的 Player：绑定动作
            // 触发适配层把 Surface 喂给内核，换核后新内核的
            // prepare 正等这个面（面到才 prepareAsync，见 IjkKernel）。
            if (view.player !== kernel.exoPlayer()) view.player = kernel.exoPlayer()
            view.resizeMode = resizeMode
            view.setShutterBackgroundColor(
                if (transparentShutter) android.graphics.Color.TRANSPARENT
                else android.graphics.Color.BLACK)
            view.setBackgroundColor(
                if (transparentShutter) android.graphics.Color.TRANSPARENT
                else android.graphics.Color.BLACK)
            view.videoSurfaceView?.apply { scaleX = if (options.mirrorX) -1f else 1f; scaleY = if (options.mirrorY) -1f else 1f }
            view.subtitleView?.let { dev.yingzhou.app.player.advanced.PlaybackSubtitleStyle.apply(it, options) }
        }, onRelease = { it.player = null })
    }
}
