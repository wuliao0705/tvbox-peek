package dev.yingzhou.app.player

/**
 * 操作控件与弹幕隔离规则（哥哥定）：调控件显隐、拖进度、切倍速
 * 都不重新加载弹幕、不重建弹幕层。弹幕数据只在换集/手动重载时重拉，
 * 在飞弹幕只在字号变化（须重测宽）或开关弹幕时重排。
 */
object DanmakuControlRules {

    /** configure 变化处置：IGNORE 不动 / APPLY_IN_PLACE 原地生效 / RESTART 重排在飞弹幕。 */
    enum class ConfigureAction { IGNORE, APPLY_IN_PLACE, RESTART }

    fun configureAction(prev: PlaybackDisplayOptions, next: PlaybackDisplayOptions): ConfigureAction {
        if (prev == next) return ConfigureAction.IGNORE
        // 开关弹幕、字号变化须重排（隐藏清空 / 文本重测宽）；
        // 速度/透明度/颜色/区域/密度/类型开关/过滤一律原地生效，
        // 不清在飞弹幕、不重拉数据。
        if (prev.showDanmaku != next.showDanmaku || prev.danmakuTextSp != next.danmakuTextSp)
            return ConfigureAction.RESTART
        return ConfigureAction.APPLY_IN_PLACE
    }

    /**
     * 播放位置跳变是否需要按新位置重定位弹幕索引（内存内二分，
     * 不重拉网络）：小幅拖动/倍速造成的漂移不重定位，在飞弹幕
     * 随位置自然推进；大幅跳变才重定位到新时刻的弹幕。
     */
    fun shouldRelocate(lastTimeMs: Long, nowMs: Long): Boolean =
        lastTimeMs < 0 || nowMs < lastTimeMs - 250 || nowMs - lastTimeMs > 2_000

    /** 类型开关关闭后，在飞弹幕是否应立即撤下（其余保留不重建）。 */
    fun flightVisible(mode: Int, options: PlaybackDisplayOptions): Boolean = when (mode) {
        4 -> options.showBottom
        5 -> options.showTop
        else -> options.showScrolling
    }
}
