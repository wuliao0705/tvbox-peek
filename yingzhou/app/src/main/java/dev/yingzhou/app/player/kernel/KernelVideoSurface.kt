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
    options: dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions = dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions()) {
    key(kernel) {
        AndroidView(modifier = modifier, factory = { context ->
            (android.view.LayoutInflater.from(context).inflate(dev.yingzhou.app.R.layout.yingzhou_video_surface, null, false) as PlayerView).apply {
                useController = false
                player = kernel.exoPlayer()
                this.resizeMode = resizeMode
            }
        }, update = { view ->
            view.resizeMode = resizeMode
            view.videoSurfaceView?.apply { scaleX = if (options.mirrorX) -1f else 1f; scaleY = if (options.mirrorY) -1f else 1f }
            view.subtitleView?.let { dev.yingzhou.app.player.advanced.PlaybackSubtitleStyle.apply(it, options) }
        }, onRelease = { it.player = null })
    }
}
