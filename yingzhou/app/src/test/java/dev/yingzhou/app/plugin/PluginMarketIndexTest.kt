package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 路6 Koreplay 对照吸收：插件市场索引格式单测（未本地运行，随打包跑全量）。
class PluginMarketIndexTest {
    private val sha = "c".repeat(64)

    private fun indexJson() = """
        {"schema":1,"repo":{"id":"yingzhou-official","name":"映舟官方仓",
         "homepage":"https://example.com/repo"},
         "sequence":7,"generatedAt":1000,"expiresAt":9999999999,
         "plugins":[
          {"id":"com.yingzhou.demo.reader","name":"阅读插件","version":"1.2.0",
           "versionCode":12,"author":"映舟","description":"导入后有阅读入口",
           "type":"feature","capabilities":["open"],"permissions":["storage"],
           "minAppVersion":"0.16.0","url":"https://example.com/reader.yzp",
           "sha256":"$sha","sizeBytes":12345},
          {"id":"com.demo.net","name":"网络工具","version":"0.1.0","type":"tool",
           "capabilities":["open"],"permissions":["network","notify"],
           "url":"https://example.com/net.yzp","sha256":"$sha","revoked":true}
         ]}
    """.trimIndent()

    @Test fun parseAndMapToCatalogPolicy() {
        val result = PluginMarketIndex.parse(indexJson())
        assertTrue(result.errors.toString(), result.ok)
        val index = result.index!!
        assertEquals("yingzhou-official", index.repo.id)
        assertEquals(2, index.entries.size)
        val reader = index.entries.first { it.pluginId.endsWith("reader") }
        assertTrue(reader.dangerousPermissions.isEmpty())
        val net = index.entries.first { it.pluginId.endsWith("net") }
        assertEquals(setOf("network", "notify"), net.dangerousPermissions)
        assertTrue(net.revoked)
        // 映射到已有仓库策略：撤销条目被 REJECT，新装条目可下载
        val revokedVerdict = PluginCatalogPolicy.plan(
            index.toCatalogEntry(net), null, null, emptySet(),
            acceptedSequence = 7, appVersion = "0.16.38", nowMs = 2000)
        assertEquals(PluginCatalogPolicy.Decision.REJECT, revokedVerdict.decision)
        val okVerdict = PluginCatalogPolicy.plan(
            index.toCatalogEntry(reader), null, null, emptySet(),
            acceptedSequence = 7, appVersion = "0.16.38", nowMs = 2000)
        assertEquals(PluginCatalogPolicy.Decision.ALLOW_DOWNLOAD, okVerdict.decision)
    }

    @Test fun searchFiltersAndSortsRevokedLast() {
        val index = PluginMarketIndex.parse(indexJson()).index!!
        assertEquals(1, index.search("阅读").size)
        assertEquals(1, index.search("", type = "tool").size)
        assertEquals("com.yingzhou.demo.reader", index.search("").first().pluginId)
        assertTrue(index.search("不存在的词").isEmpty())
    }

    @Test fun parseRejectsBadEntries() {
        assertFalse(PluginMarketIndex.parse("""{"schema":1,"sequence":1,"plugins":[]}""").ok)
        // 未知权限拒绝（防索引声明宿主不认识的权限蒙混过关）
        val badPerm = indexJson().replace("\"storage\"", "\"root\"")
        assertFalse(PluginMarketIndex.parse(badPerm).ok)
        // 超 4MiB 包拒绝
        val big = indexJson().replace("12345", "99999999")
        assertFalse(PluginMarketIndex.parse(big).ok)
        // 重复 id 拒绝
        val dup = indexJson().replace("com.demo.net", "com.yingzhou.demo.reader")
        assertFalse(PluginMarketIndex.parse(dup).ok)
    }
}
