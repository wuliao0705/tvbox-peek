package dev.yingzhou.app.player

/**
 * 播放慢/起播慢/中途卡的纯决策（可单测，不编数据）：
 *
 * 审计结论（2026-12-24）：
 * - 中途卡此前只有「缓冲超 8 秒」提示，不自愈；换线只在报错时
 *   由播放页触发，CDN 半死（不断流也不报错）时永远卡住。
 * - 起播取链每条线最长等 60 秒才换线，有备选线时首线慢等于
 *   整整一分钟黑屏；无备选时才需要给足网盘转码时间。
 * - 详情页默认线路只看 lineRank，不看 LineHealth 历史成功率，
 *   上次刚失败的线下次还被选作首线。
 * 本文件只产决策，执行在 PlaybackService / PlayerViewModel /
 * DetailViewModel，全部有界、尊重用户自动换线开关与手动选择。
 */
object StallHealRules {
    const val HINT_MS = 8_000L
    const val HEAL_MS_VOD = 15_000L
    const val HEAL_MS_LIVE = 10_000L
    /** 同一集最多自愈 2 次（换线/重备），防来回折腾打断观看。 */
    const val MAX_HEAL_ATTEMPTS = 2

    enum class Action { WAIT, HINT, SWITCH_LINE, REPREPARE_SAME, GIVE_UP }

    fun healMs(live: Boolean): Long = if (live) HEAL_MS_LIVE else HEAL_MS_VOD

    /**
     * @param stallMs 本轮连续 BUFFERING 时长（真实计时，非估算）
     * @param healAttempts 本集已自愈次数
     * @param hasAlternate 目标集在其他线路可播（真实 groups 判定）
     * @param autoSwitch 用户「自动换线」开关
     */
    fun decide(
        stallMs: Long,
        live: Boolean,
        playWhenReady: Boolean,
        healAttempts: Int,
        hasAlternate: Boolean,
        autoSwitch: Boolean,
        manualSelection: Boolean,
        transitioning: Boolean,
    ): Action {
        if (!playWhenReady || manualSelection || transitioning) return Action.WAIT
        if (stallMs < HINT_MS) return Action.WAIT
        if (stallMs < healMs(live)) return Action.HINT
        if (healAttempts >= MAX_HEAL_ATTEMPTS) return Action.GIVE_UP
        // 有备选且用户允许自动换线：换线优先（半死 CDN 重备同线无益）；
        // 无备选/关自动换线：同线重备一次重建连接，第二轮还卡就停手提示。
        return if (autoSwitch && hasAlternate) Action.SWITCH_LINE
        else if (healAttempts == 0) Action.REPREPARE_SAME
        else Action.GIVE_UP
    }
}

object StartupBudgetRules {
    /** 有备选线且允许自动换线时首线取链预算：慢线快速让位。 */
    const val RESOLVE_MS_WITH_ALTERNATE = 20_000L
    /** 无备选/网盘线：给足转码与慢源时间（旧口径）。 */
    const val RESOLVE_MS_SOLO = 60_000L

    fun resolveTimeoutMs(
        hasAlternate: Boolean,
        autoSwitch: Boolean,
        panLine: Boolean,
    ): Long = if (hasAlternate && autoSwitch && !panLine)
        RESOLVE_MS_WITH_ALTERNATE else RESOLVE_MS_SOLO
}

object StartupLineRules {
    /** 记住的上次线路近期成功率低于此值且最近失败过：不再优先。 */
    const val REMEMBERED_MIN_SUCCESS_RATE = 0.35

    fun rememberedUsable(
        successRate: Double?,
        lastFailedAtMs: Long,
        nowMs: Long,
    ): Boolean {
        if (successRate == null) return true // 无样本不惩罚
        if (successRate >= REMEMBERED_MIN_SUCCESS_RATE) return true
        // 低成功率但失败是很久以前：给恢复机会（健康窗口本会过期重计）。
        return lastFailedAtMs <= 0L || nowMs - lastFailedAtMs > 7L * 24 * 3600 * 1000
    }
}
