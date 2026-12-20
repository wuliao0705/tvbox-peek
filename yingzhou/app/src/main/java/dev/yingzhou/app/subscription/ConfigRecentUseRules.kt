package dev.yingzhou.app.subscription

/**
 * 配置（接口）最近使用排序纯规则：切换接口时最近用过的排最前，
 * 不用在一长串导入顺序里翻找（学 webhtv 一类播放器的 MRU 思路，独立实现）。
 *
 * - 只记「用过」的配置：切换到某配置、选中其站点、新导入（视为刚要用）才打戳；
 *   更新/改名一个没在用的配置不打戳，避免它越过当前配置。
 * - 没打过戳的配置排在所有用过的之后，彼此保持原导入顺序（稳定序）。
 * - 打戳单调递增：同一毫秒连切、或系统时钟回拨时，后切的仍严格排在前面。
 */
object ConfigRecentUseRules {

    /** 本地自定义站源不是导入配置，不参与最近使用排序。 */
    const val LOCAL_ID = "local"

    fun sorted(configs: List<SubscriptionConfig>, lastUsedAt: Map<String, Long>): List<SubscriptionConfig> =
        configs.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<SubscriptionConfig>> { (lastUsedAt[it.value.id] ?: 0L) > 0L }
                    .thenByDescending { lastUsedAt[it.value.id] ?: 0L }
                    .thenBy { it.index },
            )
            .map { it.value }

    /** 给 [configId] 打最近使用戳；空 id / 本地源原样返回。 */
    fun touched(lastUsedAt: Map<String, Long>, configId: String, now: Long): Map<String, Long> {
        if (configId.isBlank() || configId == LOCAL_ID) return lastUsedAt
        val stamp = maxOf(now, (lastUsedAt.values.maxOrNull() ?: 0L) + 1L)
        return lastUsedAt + (configId to stamp)
    }

    /** 只保留仍存在的配置且戳为正数，防索引里留孤儿条目无限增长。 */
    fun pruned(lastUsedAt: Map<String, Long>, validIds: Set<String>): Map<String, Long> =
        lastUsedAt.filter { (id, stamp) -> id in validIds && stamp > 0L }
}

/** 切换/管理列表统一走这个顺序，底层 configs 导入顺序不动。 */
fun SubscriptionState.configsByRecentUse(): List<SubscriptionConfig> =
    ConfigRecentUseRules.sorted(configs, lastUsedAt)
