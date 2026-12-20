package dev.yingzhou.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 全局无痕/隐私模式（学 Nova Private mode + Mihon Incognito）。
 *
 * 会话级开关：纯内存态、不写 SharedPreferences，进程被杀/App 重启后
 * 随对象重建自动回到关闭——不会出现「上次开着无痕、这次忘了关/忘了开」
 * 的跨会话残留，也不用启动时再做重置清理。播放服务与 UI 同进程
 * （AndroidManifest 未给 PlaybackService 单独 process），内存态足够
 * 覆盖视频/阅读/音乐三处写入点。
 *
 * 开启期间各写入点统一跳过：不记历史与进度（视频历史/播放进度/
 * 上次线路、阅读进度、音乐最近播放）。关闭只恢复记录，不清已有历史；
 * 收藏等用户显式操作不受影响。
 */
object IncognitoMode {
    private val _enabled = MutableStateFlow(false)

    /** 供 UI 观察（设置页开关与「已开启」标识）。 */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    val isEnabled: Boolean get() = _enabled.value

    /** 写入点统一判定：无痕开着就不落盘。 */
    val shouldRecord: Boolean get() = !_enabled.value

    fun setEnabled(value: Boolean) {
        _enabled.value = value
    }

    fun toggle(): Boolean {
        _enabled.value = !_enabled.value
        return _enabled.value
    }
}
