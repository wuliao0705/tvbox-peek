package dev.yingzhou.app.gapfix

/**
 * 崩溃环守卫（纯逻辑）。
 *
 * 背景：已有崩溃记录（SessionDiagnostics），但若崩溃源于某个插件/主题/
 * py 源在启动时加载，用户会陷入「打开就崩、进不去设置关掉它」的死环。
 * 本对象根据最近崩溃时间戳判定是否进入安全模式：安全模式下应跳过
 * 插件/主题/py 源自动加载，只进最简首页让用户能关掉肇事项。
 * 调用方负责持久化时间戳与执行跳过，本对象只做判定。
 */
object CrashLoopGuard {

    const val WINDOW_MS = 10L * 60 * 1000   // 10 分钟窗口
    const val THRESHOLD = 3                  // 窗口内崩 3 次进安全模式
    const val KEEP = 20                      // 最多保留的时间戳数

    data class Decision(
        val safeMode: Boolean,
        val crashesInWindow: Int,
        val reason: String,
    )

    /**
     * @param crashTimestamps 历史崩溃时间（毫秒），顺序不限。
     * @param now 当前时间。未来时间戳（时钟回拨）忽略不计，避免误判。
     * @param lastSuccessfulStartAt 上次成功进入首页的时间，>0 时其之前的崩溃不计。
     */
    fun decide(
        crashTimestamps: List<Long>,
        now: Long,
        lastSuccessfulStartAt: Long = 0,
    ): Decision {
        val inWindow = crashTimestamps.count { ts ->
            ts in (now - WINDOW_MS)..now && ts > lastSuccessfulStartAt
        }
        return if (inWindow >= THRESHOLD) {
            Decision(true, inWindow, "10 分钟内崩溃 $inWindow 次，进入安全模式（跳过插件/主题/py 源自动加载）")
        } else {
            Decision(false, inWindow, "正常启动")
        }
    }

    /** 追加一次崩溃并修剪到最近 [KEEP] 条，防列表无限增长。 */
    fun record(crashTimestamps: List<Long>, at: Long): List<Long> =
        (crashTimestamps + at).sorted().takeLast(KEEP)
}
