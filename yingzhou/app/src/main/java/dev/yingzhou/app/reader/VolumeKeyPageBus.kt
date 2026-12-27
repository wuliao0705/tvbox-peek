package dev.yingzhou.app.reader

/**
 * 音量键翻页总线：MainActivity.dispatchKeyEvent 先问这里，
 * 当前阅读页（py 小说/漫画）注册了处理器且消费了才拦截，
 * 否则音量键照常调系统音量。方向：+1 下一页，-1 上一页。
 * 注册/注销按实例身份：旧页 dispose 不清掉新页刚注册的处理器。
 */
object VolumeKeyPageBus {
    @Volatile
    private var handler: ((Int) -> Boolean)? = null

    @Synchronized
    fun register(handler: (Int) -> Boolean) { this.handler = handler }

    @Synchronized
    fun unregister(handler: (Int) -> Boolean) {
        if (this.handler === handler) this.handler = null
    }

    fun dispatch(direction: Int): Boolean =
        runCatching { handler?.invoke(direction) == true }.getOrDefault(false)
}

/** 长按音量键连续翻页节流：首次立即翻，重复事件至少间隔 220ms。 */
object VolumeKeyRepeatRules {
    const val REPEAT_INTERVAL_MS = 220L
    fun shouldTurn(repeatCount: Int, nowMs: Long, lastTurnMs: Long): Boolean =
        repeatCount == 0 || nowMs - lastTurnMs >= REPEAT_INTERVAL_MS
}
