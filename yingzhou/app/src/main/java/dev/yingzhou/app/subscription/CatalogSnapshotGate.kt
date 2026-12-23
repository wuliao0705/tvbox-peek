package dev.yingzhou.app.subscription

/**
 * 全量目录快照发布保护纯逻辑。
 * 思路参考 yhc7scorpio/tv-sources（源自动择优）与 tvbox-checker-app（源可用性检测），
 * 只借鉴口径，不复制代码，不主动扫描第三方源。
 * 只判断「新目录有没有资格替换旧目录」，不抓取、不落盘、不做差异计算
 * （差异仍归 RssEpisodeDiffEngine / FollowedSeriesDeltaPolicy）。
 */
object CatalogSnapshotGate {

    /** 旧条目保留率下限（百分比），只适用于本应相对稳定的全量目录。 */
    const val MIN_RETENTION_PERCENT = 70L

    data class Snapshot(
        val scope: String,
        val generation: Long,
        val complete: Boolean,
        val itemIds: Set<String>,
    )

    enum class Decision {
        PUBLISH,
        IGNORE_STALE,
        KEEP_INCOMPLETE,
        KEEP_EMPTY,
        REVIEW_IDENTITY,
        REVIEW_CONTENT_LOSS,
    }

    /**
     * 规则：作用域不一致不跨目录发布；只有最新一轮刷新可发布（乱序结果忽略）；
     * 解析不完整/空目录不覆盖旧快照；条目缺稳定标识进复核；
     * 旧条目保留率低于阈值进复核（数量暴增但原内容消失同样拦）；
     * 首次无基线且自身完整非空才发布；基线异常不拿它当比较标准。
     */
    fun decide(
        expectedScope: String,
        latestGeneration: Long,
        current: Snapshot?,
        candidate: Snapshot,
    ): Decision {
        if (expectedScope.isBlank() || candidate.scope != expectedScope ||
            (current != null && current.scope != expectedScope)
        ) {
            return Decision.REVIEW_IDENTITY
        }
        if (candidate.generation != latestGeneration ||
            (current != null && candidate.generation <= current.generation)
        ) {
            return Decision.IGNORE_STALE
        }
        if (!candidate.complete) return Decision.KEEP_INCOMPLETE
        if (candidate.itemIds.isEmpty()) return Decision.KEEP_EMPTY
        if (candidate.itemIds.any { it.isBlank() }) return Decision.REVIEW_IDENTITY
        if (current == null) return Decision.PUBLISH
        if (!current.complete || current.itemIds.isEmpty() ||
            current.itemIds.any { it.isBlank() }
        ) {
            return Decision.REVIEW_IDENTITY
        }
        val retained = current.itemIds.count { it in candidate.itemIds }
        val enough = retained.toLong() * 100L >=
            current.itemIds.size.toLong() * MIN_RETENTION_PERCENT
        return if (enough) Decision.PUBLISH else Decision.REVIEW_CONTENT_LOSS
    }
}
