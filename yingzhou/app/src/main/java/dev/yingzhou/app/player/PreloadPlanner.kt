package dev.yingzhou.app.player

/**
 * 预载三层统一决策（纯逻辑，不做 IO）：开关 + 网络 + 省流 + 电量 +
 * 缓存空间 -> 每层「做不做、配额多少、为什么」。
 *
 * 此前 [PreloadPolicy] 只有单测在用、生产未接线，下一集预取是
 * 无条件立即执行（与当前集首帧抢带宽、移动流量也下）。本对象把
 * 三层都收口到一处，调用方（PreloadCoordinator / PlayerViewModel /
 * DetailViewModel）只负责执行与取消。
 */
object PreloadPlanner {

    private const val MB = 1024L * 1024L

    data class Decision(
        val enabled: Boolean,
        /** 媒体头部预载配额（详情/下一集层）；全局层为 0。 */
        val headBytes: Long = 0L,
        /** 全局层预热条目数；其余层为 0。 */
        val warmCount: Int = 0,
        /** 是否同时预热海报（全局层）。 */
        val warmPosters: Boolean = false,
        val reason: String,
    )

    private fun denied(reason: String) = Decision(false, reason = reason)

    private fun commonGate(
        layer: PreloadLayer,
        settings: PreloadSettings,
        env: NetworkEnv.Snapshot,
    ): String? = when {
        !settings.master -> "预载总开关已关闭"
        !settings.layerEnabled(layer) -> "该层预载开关已关闭"
        env.network == PreloadPolicy.Network.OFFLINE -> "当前无网络，不预载"
        env.dataSaver -> "系统省流已开启，不预载"
        !env.charging && env.batteryPercent in 0..15 -> "电量低，不预载"
        else -> null
    }

    /**
     * 详情页预载：详情已打开、用户大概率点播放，预取选中集取链 +
     * 头部。计量网络按策略：WIFI_ONLY 不做，SMALL 小头部，ANY 全配额。
     */
    fun detail(settings: PreloadSettings, env: NetworkEnv.Snapshot, cacheFreeBytes: Long): Decision {
        commonGate(PreloadLayer.DETAIL, settings, env)?.let { return denied(it) }
        if (cacheFreeBytes < 4 * MB) return denied("预载缓存空间不足或未知，不预载")
        val head = when (env.network) {
            PreloadPolicy.Network.WIFI -> 8 * MB
            PreloadPolicy.Network.UNKNOWN -> 4 * MB
            PreloadPolicy.Network.METERED -> when (settings.meteredPolicy) {
                PreloadSettings.MeteredPolicy.WIFI_ONLY -> return denied("计量网络未允许预载")
                PreloadSettings.MeteredPolicy.METERED_SMALL -> 2 * MB
                PreloadSettings.MeteredPolicy.ANY -> 8 * MB
            }
            PreloadPolicy.Network.OFFLINE -> return denied("当前无网络，不预载")
        }
        return Decision(true, headBytes = minOf(head, cacheFreeBytes), reason = "详情页预载选中集取链与头部")
    }

    /**
     * 下一集预载：复用 [PreloadPolicy] 的剩余时长窗口/短剧配额，
     * 只把计量放行与开关翻译进去。remainingMs<=0=时长未知，
     * 调用方须先避开首帧窗口（延迟执行）再问本决策。
     */
    fun nextEpisode(
        settings: PreloadSettings,
        env: NetworkEnv.Snapshot,
        cacheFreeBytes: Long,
        remainingMs: Long,
        upcomingCount: Int,
        shortDrama: Boolean = false,
    ): Decision {
        commonGate(PreloadLayer.NEXT_EPISODE, settings, env)?.let { return denied(it) }
        val inner = PreloadPolicy.decide(
            PreloadPolicy.Input(
                network = env.network,
                allowMetered = settings.meteredPolicy != PreloadSettings.MeteredPolicy.WIFI_ONLY,
                dataSaver = env.dataSaver,
                batteryPercent = env.batteryPercent,
                charging = env.charging,
                remainingMs = remainingMs,
                upcomingCount = upcomingCount,
                cacheFreeBytes = cacheFreeBytes,
                shortDrama = shortDrama,
            ),
        )
        if (!inner.enabled) return denied(inner.reason)
        // 计量小配额策略下再压一档：下一集头部 12MB -> 4MB，够首分片即可。
        val head = if (env.network == PreloadPolicy.Network.METERED &&
            settings.meteredPolicy == PreloadSettings.MeteredPolicy.METERED_SMALL
        ) minOf(inner.maxBytesEach, 4 * MB) else inner.maxBytesEach
        return Decision(true, headBytes = head, warmCount = inner.count, reason = inner.reason)
    }

    /**
     * 全局预载：空闲预热历史/收藏详情与海报。详情预热只走 Wi-Fi
     * （条目多、收益不确定）；ANY 策略下计量网络只预热海报不拉详情。
     */
    fun global(settings: PreloadSettings, env: NetworkEnv.Snapshot): Decision {
        commonGate(PreloadLayer.GLOBAL, settings, env)?.let { return denied(it) }
        return when (env.network) {
            PreloadPolicy.Network.WIFI ->
                Decision(true, warmCount = 8, warmPosters = true, reason = "Wi-Fi 全局预热详情与海报")
            PreloadPolicy.Network.UNKNOWN ->
                Decision(true, warmCount = 3, warmPosters = true, reason = "网络未知，保守预热 3 条")
            PreloadPolicy.Network.METERED -> when (settings.meteredPolicy) {
                PreloadSettings.MeteredPolicy.ANY ->
                    Decision(true, warmCount = 0, warmPosters = true, reason = "计量网络只预热海报")
                else -> denied("计量网络不做全局预载")
            }
            PreloadPolicy.Network.OFFLINE -> denied("当前无网络，不预载")
        }
    }
}

/**
 * 起播计时（纯逻辑 + 进程级单例打点）：详情 -> 取链 -> prepare ->
 * 首帧各段耗时，超预算标红。没有这把尺子，「起播慢」只能靠感觉；
 * 打点只写内存与日志，不卡主线程（调用方在各自线程 mark 即可）。
 */
object StartupTimer {

    /**
     * budgetMs 为自起点累计截止线（非单阶段增量）：取详情 1.5s 内、
     * 取链 3s 内、prepare 在取链截止后 0.5s 内即 3.5s 内、首帧 5s 内。
     * 若按增量判，取链累计超线时 prepare 增量再小也会被误标。
     */
    enum class Stage(val label: String, val budgetMs: Long) {
        DETAIL("取详情", 1_500),
        RESOLVE("取链解析", 3_000),
        PREPARE("内核 prepare", 3_500),
        FIRST_FRAME("首帧", 5_000),
    }

    data class Report(
        val totalMs: Long,
        /** 阶段 -> 自起点累计耗时（只含已打点阶段）。 */
        val cumulativeMs: Map<Stage, Long>,
        val overBudget: List<Stage>,
    ) {
        fun summary(): String {
            val parts = cumulativeMs.entries.joinToString(" · ") { (stage, ms) ->
                "${stage.label} ${ms}ms" + if (stage in overBudget) "(超预算)" else ""
            }
            return "起播总耗时 ${totalMs}ms" + if (parts.isBlank()) "" else "（$parts）"
        }
    }

    /** 可注入时钟的计时器本体（单测用假时钟）。 */
    class Timer(private val clockMs: () -> Long) {
        private var startedAt: Long = -1L
        private val marks = linkedMapOf<Stage, Long>()

        @Synchronized
        fun start() {
            startedAt = clockMs()
            marks.clear()
        }

        @Synchronized
        fun mark(stage: Stage) {
            if (startedAt < 0) startedAt = clockMs()
            // 同阶段重复打点（换线重试）保留最后一次，反映真实完成时刻。
            marks[stage] = clockMs() - startedAt
        }

        @Synchronized
        fun report(nowMs: Long = clockMs()): Report {
            val total = marks[Stage.FIRST_FRAME]
                ?: if (startedAt >= 0) nowMs - startedAt else 0L
            // 预算是自起点累计截止线（取链 3s 内完成），按累计耗时判超预算。
            val over = marks.entries.filter { (stage, ms) -> ms > stage.budgetMs }.map { it.key }
            return Report(total, LinkedHashMap(marks), over)
        }

        @Synchronized
        fun reset() {
            startedAt = -1L
            marks.clear()
        }
    }

    private val process = Timer { System.currentTimeMillis() }

    fun start() = process.start()
    fun mark(stage: Stage) = process.mark(stage)
    fun report(): Report = process.report()

    /** 首帧打点并落日志（ExoKernel 渲染首帧时调用），返回报告供上层展示。 */
    fun markFirstFrameAndLog(): Report {
        process.mark(Stage.FIRST_FRAME)
        val report = process.report()
        runCatching {
            dev.yingzhou.app.diagnostics.AppLog.record(
                "播放", "起播计时",
                if (report.overBudget.isEmpty()) "INFO" else "WARN",
                report.summary(),
            )
        }
        return report
    }
}
