package dev.yingzhou.app.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 画中画（PiP）：API 26+ 且设备声明支持时可用；API 31+ 设置 autoEnter，
 * 播放中切后台自动进入小窗。播放器仍由 PlaybackService 持有，
 * 进出 PiP 不重建播放器、不停播。minSdk 24/25 隐藏入口。
 */
object PictureInPictureSupport {
    // 17 小窗修复：PiP 进出状态单一事实源。MainActivity 的
    // onPictureInPictureModeChanged 回调写入，播放页据此只留画面、
    // 不再强改方向/系统栏。进程内状态，进出小窗不重建 Activity
    // （Manifest 已声明 smallestScreenSize），导航栈与播放页不丢。
    private val _inPip = MutableStateFlow(false)
    val inPip: StateFlow<Boolean> = _inPip.asStateFlow()
    fun onModeChanged(inPictureInPicture: Boolean) { _inPip.value = inPictureInPicture }

    fun isSupported(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    fun params(videoWidth: Int, videoHeight: Int, autoEnter: Boolean): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val (w, h) = DownloadCachePolicy.pipAspect(videoWidth, videoHeight)
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(w, h))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(autoEnter)
        return builder.build()
    }

    /** 手动进入画中画；不支持或失败返回 false（调用方提示，不假装成功）。 */
    fun enter(activity: Activity, videoWidth: Int, videoHeight: Int): Boolean {
        if (!isSupported(activity)) return false
        val params = params(videoWidth, videoHeight, autoEnter = true) ?: return false
        return runCatching { activity.enterPictureInPictureMode(params) }.getOrDefault(false)
    }

    /** 播放状态变化时同步参数：播放中允许自动进入，暂停时不自动进入。 */
    fun syncAutoEnter(activity: Activity, videoWidth: Int, videoHeight: Int, playing: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isSupported(activity)) return
        params(videoWidth, videoHeight, autoEnter = playing)?.let { params ->
            runCatching { activity.setPictureInPictureParams(params) }
        }
    }
}
