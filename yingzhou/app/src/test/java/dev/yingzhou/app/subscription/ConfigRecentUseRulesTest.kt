package dev.yingzhou.app.subscription

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** 配置最近使用排序单测。无 JDK 环境未实际执行。 */
class ConfigRecentUseRulesTest {
    private fun config(id: String) =
        SubscriptionConfig(id, "https://example.com/$id.json", id, 0L, emptyList(), JSONObject())

    private val configs = listOf(config("a"), config("b"), config("c"), config("d"))

    @Test fun recentlyUsedFirstNeverUsedKeepImportOrder() {
        val sorted = ConfigRecentUseRules.sorted(configs, mapOf("c" to 100L, "a" to 300L))
        assertEquals(listOf("a", "c", "b", "d"), sorted.map { it.id })
    }

    @Test fun noStampsKeepsImportOrder() {
        assertEquals(listOf("a", "b", "c", "d"),
            ConfigRecentUseRules.sorted(configs, emptyMap()).map { it.id })
    }

    @Test fun touchIsMonotonicWithinSameMillisecondAndClockRollback() {
        var used = ConfigRecentUseRules.touched(emptyMap(), "a", 1_000L)
        used = ConfigRecentUseRules.touched(used, "b", 1_000L)
        used = ConfigRecentUseRules.touched(used, "c", 500L)
        assertEquals(listOf("c", "b", "a", "d"),
            ConfigRecentUseRules.sorted(configs, used).map { it.id })
    }

    @Test fun touchIgnoresLocalAndBlank() {
        val used = mapOf("a" to 10L)
        assertEquals(used, ConfigRecentUseRules.touched(used, "local", 99L))
        assertEquals(used, ConfigRecentUseRules.touched(used, "", 99L))
    }

    @Test fun prunedDropsDeletedAndNonPositive() {
        assertEquals(mapOf("a" to 10L),
            ConfigRecentUseRules.pruned(mapOf("a" to 10L, "gone" to 20L, "b" to 0L), setOf("a", "b")))
    }
}
