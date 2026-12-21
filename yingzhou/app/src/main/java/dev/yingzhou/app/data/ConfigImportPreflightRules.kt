package dev.yingzhou.app.data

/**
 * 配置导入预检规则（2026-12-21 续学轮 Top1，学 WebHomeTV/FongMi 的
 * 「导入前预检、失败不覆盖、历史配置回滚」流程，只学思路自研）。
 *
 * 核心纪律：预检在内存完成，全部通过才允许写入正式配置；
 * 坏配置冲掉能用配置是盒子系最伤信任的事故，宁可拒绝导入也不能覆盖。
 * 纯逻辑，可单测；探活网络请求由调用方执行，本文件只做判定。
 */
object ConfigImportPreflightRules {

    enum class Step { FETCH, PARSE, PROBE }

    data class ProbeResult(
        /** 解析出的点播站点数。 */
        val siteCount: Int,
        /** 解析出的直播分组数。 */
        val liveGroupCount: Int,
        /** 抽样探活是否至少一处可达（首站或直播首组）。 */
        val sampleReachable: Boolean,
        /** 是否为直播-only 配置（无点播站、只有直播）。 */
        val liveOnly: Boolean = false,
    )

    sealed interface Verdict {
        /** 可写入正式配置；写入前须先存旧配置快照。 */
        data object Accept : Verdict
        /** 拒绝导入，旧配置原样保留；reason 为人话，UI 直接展示。 */
        data class Reject(val step: Step, val reason: String) : Verdict
    }

    fun judge(probe: ProbeResult): Verdict {
        if (probe.siteCount <= 0 && probe.liveGroupCount <= 0) {
            return Verdict.Reject(Step.PARSE, "配置里没有站点也没有直播分组，已保留原配置")
        }
        if (!probe.liveOnly && probe.siteCount <= 0) {
            return Verdict.Reject(Step.PARSE, "配置没有点播站点，已保留原配置")
        }
        if (!probe.sampleReachable) {
            return Verdict.Reject(Step.PROBE, "抽样站点连不上，可能是接口失效或网络问题，已保留原配置")
        }
        return Verdict.Accept
    }

    /** 快照保留策略：最近 [keep] 份，超出按时间最旧先删；回滚目标永不删。 */
    fun snapshotsToPrune(
        snapshotIdsOldestFirst: List<String>,
        keep: Int = 5,
        protectedId: String? = null,
    ): List<String> {
        if (keep < 1) return snapshotIdsOldestFirst.filter { it != protectedId }
        val excess = snapshotIdsOldestFirst.size - keep
        if (excess <= 0) return emptyList()
        return snapshotIdsOldestFirst.take(excess).filter { it != protectedId }
    }
}
