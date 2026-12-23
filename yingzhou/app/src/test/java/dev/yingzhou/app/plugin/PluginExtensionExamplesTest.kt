package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 玩功能扩展示例单测（写好随打包跑）：观影挑战卡只扩展 player_action、
// 今晚看什么随机选片只扩展 home_card；玩功能靠插件长、不内置。
// 覆盖：可安装解析、版本协商拒装、单插槽隔离、启停显隐、
// Rhino 真跑 open/action 的页面描述与私有存储状态。
class PluginExtensionExamplesTest {
    private fun read(json: String, appVersion: String = "0.16.38") =
        PluginPackage.read(json.toByteArray(Charsets.UTF_8), appVersion)

    private fun installed(pkg: PluginPackage, enabled: Boolean = true) =
        InstalledPlugin(pkg.manifest, enabled, 0L, pkg.scriptSha256)

    @Test fun watchChallengeExtendsOnlyPlayerAction() {
        val pkg = read(PluginExamples.watchChallengeDemoJson())
        assertEquals("com.yingzhou.demo.watch_challenge", pkg.manifest.id)
        assertEquals(YzPluginType.TOOL, pkg.manifest.type)
        assertEquals(setOf("open", "action"), pkg.manifest.capabilities)
        assertEquals(setOf("storage"), pkg.manifest.permissions)
        assertNull(pkg.manifest.zone)
        assertEquals(listOf("player_action"), pkg.manifest.slots.map { it.slot })
        assertFalse(pkg.script.contains("yz.httpGet"))
        val on = installed(pkg)
        assertEquals(1, PluginSlots.visible(listOf(on), "player_action").size)
        assertEquals("观影挑战",
            PluginSlots.visible(listOf(on), "player_action")[0].title)
        for (slot in listOf("bottom_bar", "home_card", "settings", "search_source"))
            assertTrue(slot, PluginSlots.visible(listOf(on), slot).isEmpty())
        assertTrue(PluginSlots.visible(
            listOf(installed(pkg, enabled = false)), "player_action").isEmpty())
    }

    @Test fun randomPickExtendsOnlyHomeShelf() {
        val pkg = read(PluginExamples.randomPickDemoJson())
        assertEquals("com.yingzhou.demo.random_pick", pkg.manifest.id)
        assertEquals(YzPluginType.TOOL, pkg.manifest.type)
        assertEquals(setOf("open", "action"), pkg.manifest.capabilities)
        assertEquals(setOf("storage"), pkg.manifest.permissions)
        assertNull(pkg.manifest.zone)
        assertEquals(listOf("home_card"), pkg.manifest.slots.map { it.slot })
        assertFalse(pkg.script.contains("yz.httpGet"))
        val on = installed(pkg)
        assertEquals(1, PluginSlots.visible(listOf(on), "home_card").size)
        assertEquals("今晚看什么",
            PluginSlots.visible(listOf(on), "home_card")[0].title)
        for (slot in listOf("bottom_bar", "player_action", "settings", "search_source"))
            assertTrue(slot, PluginSlots.visible(listOf(on), slot).isEmpty())
        assertTrue(PluginSlots.visible(
            listOf(installed(pkg, enabled = false)), "home_card").isEmpty())
    }

    @Test fun bothPlayPluginsCoexistWithoutPollutingBottomBar() {
        val both = listOf(
            installed(read(PluginExamples.watchChallengeDemoJson())),
            installed(read(PluginExamples.randomPickDemoJson())))
        assertEquals(2, PluginSlots.totalCount(both))
        assertTrue(PluginSlots.visible(both, "bottom_bar").isEmpty())
        assertEquals(1, PluginSlots.visible(both, "player_action").size)
        assertEquals(1, PluginSlots.visible(both, "home_card").size)
    }

    @Test fun versionNegotiationRejectsOlderHost() {
        // minAppVersion=0.16.38：旧宿主拒装并明示所需版本，新宿主放行。
        for (json in listOf(PluginExamples.watchChallengeDemoJson(),
                PluginExamples.randomPickDemoJson())) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                read(json, "0.16.37")
            }
            assertTrue(error.message.orEmpty().contains("需要映舟 0.16.38"))
            assertEquals("0.16.38", read(json, "0.16.38").manifest.minAppVersion)
            read(json, "0.17.0")
        }
    }

    @Test fun watchChallengeDrawAndScoreThroughRuntime() {
        val pkg = read(PluginExamples.watchChallengeDemoJson())
        val plugin = installed(pkg)
        val kv = mutableMapOf<String, String>()
        fun call(capability: String, args: String) = PluginPageRules.parse(
            PluginRuntime.call(plugin, pkg.script, capability, args, kv, {}),
            "观影挑战")
        val opened = call("open", PluginPageRules.openArgs("player_action"))
        assertEquals("观影挑战卡", opened.title)
        assertEquals(listOf("draw", "done", "reset"), opened.actions.map { it.id })
        // 未抽卡计分不加分。
        call("action", PluginPageRules.actionArgs("player_action", "done"))
        assertEquals("0", kv["score"] ?: "0")
        val drawn = call("action",
            PluginPageRules.actionArgs("player_action", "draw"))
        assertTrue(kv["card"].orEmpty().isNotBlank())
        assertEquals("1", kv["draws"])
        assertEquals(kv["card"], drawn.items[0].title)
        val scored = call("action",
            PluginPageRules.actionArgs("player_action", "done"))
        assertEquals("1", kv["score"])
        assertEquals("", kv["card"])
        assertTrue(scored.items.any { it.badge == "1 分" })
        call("action", PluginPageRules.actionArgs("player_action", "reset"))
        assertEquals("0", kv["score"])
        assertEquals("0", kv["draws"])
    }

    @Test fun randomPickSpinAndHistoryThroughRuntime() {
        val pkg = read(PluginExamples.randomPickDemoJson())
        val plugin = installed(pkg)
        val kv = mutableMapOf<String, String>()
        fun call(capability: String, args: String) = PluginPageRules.parse(
            PluginRuntime.call(plugin, pkg.script, capability, args, kv, {}),
            "今晚看什么")
        val opened = call("open", PluginPageRules.openArgs("home_card"))
        assertEquals("今晚看什么", opened.title)
        assertEquals(listOf("spin", "again", "reset"), opened.actions.map { it.id })
        val spun = call("action", PluginPageRules.actionArgs("home_card", "spin"))
        assertTrue(kv["pick"].orEmpty().startsWith("示例·"))
        assertEquals(kv["pick"], spun.items[0].title)
        assertEquals("今晚看它", spun.items[0].badge)
        call("action", PluginPageRules.actionArgs("home_card", "again"))
        assertTrue(kv["history"].orEmpty().contains("示例·"))
        val cleared = call("action",
            PluginPageRules.actionArgs("home_card", "reset"))
        assertEquals("", kv["pick"])
        assertEquals("[]", kv["history"])
        assertEquals("还没选", cleared.items[0].title)
    }
}
