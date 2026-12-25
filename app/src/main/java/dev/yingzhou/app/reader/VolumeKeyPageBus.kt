package dev.yingzhou.app.reader

/**
 * 音量键翻页总线：MainActivity.dispatchKeyEvent 先问这里，
 * 当前阅读页（py 小说/漫画）注册了处理器且消费了才拦截，
 * 否则音量键照常调系统音量。方向：+1 下一页，-1 上一页。
 */
object VolumeKeyPageBus {
    @Volatile
    var handler: ((Int) -> Boolean)? = null

    fun dispatch(direction: Int): Boolean =
        runCatching { handler?.invoke(direction) == true }.getOrDefault(false)
}
