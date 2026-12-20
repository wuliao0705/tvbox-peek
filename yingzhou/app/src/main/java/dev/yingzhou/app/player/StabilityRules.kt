package dev.yingzhou.app.player

// 作者：无聊
/**
 * 稳定性纯逻辑（2026-12-18 审计）：播放自动恢复决策、弹幕静默口径、
 * 不可信弹幕时间/请求头校验、有界记忆表。无 Android 依赖，可单测。
 *
 * 背景真问题：旧恢复逻辑只以「错误文本 + 集身份」为 effect 键。
 * 取址重试失败后 session.error 文本不变、身份不变，effect 不再重跑，
 * recoveryNotice 永久停在「正在自动重试…」，且它非空时诊断遮罩被压住，
 * 用户既看不到失败原因也没有重试/换线按钮（无限重试假象 + 弹窗挡路）。
 * 决策抽到这里后，调用方必须把 resolving 也纳入 effect 键，
 * resolving 翻转即重跑决策，GIVE_UP 时清提示让诊断浮出。
 */
object PlaybackRecoveryRules {
    enum class Action { NO_ACTION, WAIT, RETRY_SAME_LINE, SWITCH_LINE, GIVE_UP }

    /** 同线自动重取址次数（签名过期/瞬时断网）。 */
    const val MAX_SAME_LINE_RETRIES = 1

    /** 自动换线最多条数，已试坏线不重复试（由调用方维护 tried 集合）。 */
    const val MAX_LINE_SWITCHES = 3

    /** 恢复记忆表上限：长看多集不无限涨（每集一条 attempt/tried）。 */
    const val MAX_REMEMBERED_EPISODES = 32

    /**
     * @param attempt 本集已执行的自动恢复步数（0=还没恢复过）。
     * 任何输入下步数都有界：attempt 超过 1+3 必 GIVE_UP，不存在无限重试。
     */
    fun decide(
        attempt: Int,
        resolving: Boolean,
        hasProblem: Boolean,
        autoSwitchSource: Boolean,
        hasAlternativeLine: Boolean,
    ): Action = when {
        !hasProblem -> Action.NO_ACTION
        resolving -> Action.WAIT
        attempt < MAX_SAME_LINE_RETRIES -> Action.RETRY_SAME_LINE
        attempt < MAX_SAME_LINE_RETRIES + MAX_LINE_SWITCHES &&
            autoSwitchSource && hasAlternativeLine -> Action.SWITCH_LINE
        else -> Action.GIVE_UP
    }

    /** 恢复动作前等待（给瞬时故障留喘息，也避免失败风暴连打源站）。 */
    fun delayMs(action: Action): Long = when (action) {
        Action.RETRY_SAME_LINE -> 1_200L
        Action.SWITCH_LINE -> 800L
        else -> 0L
    }

    /** NO_ACTION/GIVE_UP 必须清掉「正在自动重试」提示，否则诊断被永久压住。 */
    fun shouldClearNotice(action: Action): Boolean =
        action == Action.NO_ACTION || action == Action.GIVE_UP

    /** 按插入序淘汰最旧条目，把记忆表压回上限内（LinkedHashMap 语义）。 */
    fun <K, V> trimEldest(map: MutableMap<K, V>, limit: Int = MAX_REMEMBERED_EPISODES) {
        if (limit <= 0) {
            map.clear()
            return
        }
        while (map.size > limit) {
            val eldest = map.keys.firstOrNull() ?: break
            map.remove(eldest)
        }
    }
}

/**
 * 弹幕静默口径：弹幕是锦上添花，匹配不到/未配置/加载失败一律静默，
 * 只在功能面板里留一行状态，绝不弹窗、不进播放反馈条、不挡播放。
 * （核查结论：TMDB 详情「未匹配」是详情页内联卡，弹幕状态只在功能面板；
 * 播放页底部条是播放失败/下一集/磁力状态，与弹幕无关。）
 */
object DanmakuStabilityRules {
    /** 来源弹幕整链预算：超时放弃弹幕，播放不受影响。 */
    const val SOURCE_BUDGET_MS = 30_000L

    /** 弹幕服务匹配整链预算（候选查询 + 最多 3 条候选拉取共享）。
     *  31 回归修复：12s 太紧，本机 danmu-api 首次匹配要现查上游源，
     *  常超 12s 被静默超时吞掉表现为「弹幕播放不了」；放宽到 45s，
     *  弹幕迟到仍可上屏，不挡播放。 */
    const val SERVICE_BUDGET_MS = 45_000L

    /**
     * 自动加载单轮预算（GoodBoy 思路）：放宽到 18s 给本机 danmu-api
     * 首次现查上游留时间，又不让一轮挂死几十秒；失败后按
     * [AUTO_RETRY_DELAYS_MS] 再试三轮，后轮多半命中上游缓存。
     * 手动重载不走此预算，仍用上面的整链全预算。首帧让路在调用方
     * （等首帧/READY 再拉），预算放宽不抢首帧。
     */
    const val AUTO_BUDGET_MS = 18_000L

    /** 自动加载失败后的重试间隔：3s / 8s / 20s 共三轮，之后静默放弃。 */
    val AUTO_RETRY_DELAYS_MS: List<Long> = listOf(3_000L, 8_000L, 20_000L)

    /** 第 [retryIndex] 轮重试（0 起）前等待；超出三轮返回 null 表示不再重试。 */
    fun autoRetryDelayMs(retryIndex: Int): Long? = AUTO_RETRY_DELAYS_MS.getOrNull(retryIndex)

    /**
     * 是否值得自动重试：已加载到（过滤前）或根本没可重试的来源
     * （无来源弹幕且聚合关/未配置服务）时不重试——重试也不会变出配置。
     * 判定看过滤前结果，防用户过滤规则把弹幕滤空被误判加载失败反复重搜。
     */
    fun shouldAutoRetry(
        retryIndex: Int,
        loadedEmpty: Boolean,
        hasSourceDanmaku: Boolean,
        aggregateEnabled: Boolean,
        hasServiceBase: Boolean,
    ): Boolean = loadedEmpty && autoRetryDelayMs(retryIndex) != null &&
        (hasSourceDanmaku || (aggregateEnabled && hasServiceBase))

    /** 起点宽容：源站弹幕时间略早于 0（片头对齐误差）时钳到 0 而不是丢弃。 */
    const val START_TOLERANCE_MS = 2_000L

    /** 单条弹幕时间上限（12 小时）：超限视为脏数据丢弃。 */
    const val MAX_TIME_MS = 12L * 3_600_000L

    /** 弹幕相关状态永不以弹窗/遮罩形式出现。 */
    fun surfaceAsPopup(status: String): Boolean = false

    /** 秒（Double，可能 NaN/Infinity/负数/天文数字）→ 合法毫秒或 null。
     *  起点 2 秒宽容：[-2s, 0) 钳到 0（对齐误差），更早仍是脏数据。 */
    fun validTimeMs(seconds: Double): Long? {
        if (!seconds.isFinite()) return null
        val ms = (seconds * 1000.0).toLong()
        return validTimeMsValue(ms)
    }

    /** 已是毫秒的时间值校验（progress 字段可能为 Long.MAX_VALUE 等脏值）。
     *  同样带起点 2 秒宽容：[-2000, 0) 钳到 0。 */
    fun validTimeMsValue(ms: Long): Long? = when {
        ms in -START_TOLERANCE_MS until 0L -> 0L
        ms in 0..MAX_TIME_MS -> ms
        else -> null
    }

    /**
     * 请求头白名单校验：源站给的 header 名/值不可信，
     * 含 CRLF/冒号/空格的名会让 OkHttp 抛 IllegalArgumentException，
     * 含 CRLF 的值有请求走私风险，一律丢弃该头而不是整链失败。
     */
    fun headerAllowed(name: String, value: String): Boolean {
        if (name.isEmpty() || name.length > 128) return false
        if (!name.all { it in HEADER_NAME_CHARS }) return false
        return value.none { it == '\r' || it == '\n' || it == '\u0000' }
    }

    private val HEADER_NAME_CHARS: Set<Char> =
        (('a'..'z') + ('A'..'Z') + ('0'..'9') + "!#$%&'*+-.^_`|~".toList()).toSet()
}
