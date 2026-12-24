package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 优化25：插槽注册/权限校验/示例插件全链路逻辑单测（未本地运行，随打包跑）。
class PluginSlotsTest {
    private fun plugin(id: String, enabled: Boolean, slots: List<PluginSlotDecl>) =
        InstalledPlugin(
            YzPluginManifest(id = id, name = id, version = "1.0.0", author = "映舟",
                type = YzPluginType.FEATURE, capabilities = setOf("open"),
                permissions = setOf("storage"), slots = slots),
            enabled, 0L, "")

    @Test fun enabledSlotsAppearDisabledDisappear() {
        val demo = plugin("com.yingzhou.demo.reader", true, listOf(
            PluginSlotDecl("bottom_bar", "阅读", "book", 50),
            PluginSlotDecl("home_card", "继续阅读", "book", 50)))
        assertEquals(1, PluginSlots.visible(listOf(demo), "bottom_bar").size)
        assertEquals("阅读", PluginSlots.visible(listOf(demo), "bottom_bar")[0].title)
        val off = demo.copy(enabled = false)
        assertTrue(PluginSlots.visible(listOf(off), "bottom_bar").isEmpty())
        assertEquals(0, PluginSlots.totalCount(listOf(off)))
    }

    @Test fun slotOrderAndBottomBarLimit() {
        val many = (1..6).map {
            plugin("com.demo.p$it", true,
                listOf(PluginSlotDecl("bottom_bar", "入口$it", "plug", it * 10)))
        }
        val visible = PluginSlots.visible(many, "bottom_bar")
        // 重置后 bottom_bar 上限 5（五区块满栏）。
        assertEquals(5, visible.size)
        assertEquals("入口1", visible[0].title)
    }

    @Test fun permissionAndSlotValidation() {
        val base = YzPluginManifest(id = "com.demo.tool", name = "工具", version = "1.0.0",
            author = "映舟", type = YzPluginType.TOOL, capabilities = setOf("open"))
        assertTrue(YzPluginManifestRules.validate(
            base.copy(permissions = setOf("root")), "0.16.36").any { "未知权限" in it })
        assertTrue(YzPluginManifestRules.validate(
            base.copy(networkDomains = listOf("example.com")), "0.16.36")
            .any { "network" in it })
        assertTrue(YzPluginManifestRules.validate(
            base.copy(slots = listOf(PluginSlotDecl("nowhere", "入口"))), "0.16.36")
            .any { "未知插槽" in it })
        assertTrue(YzPluginManifestRules.validate(base.copy(
            permissions = setOf("network"), networkDomains = listOf("example.com"),
            slots = listOf(PluginSlotDecl("settings", "工具"))), "0.16.36").isEmpty())
    }

    @Test fun exampleReadingPluginParsesAndRegisters() {
        val pkg = PluginPackage.read(
            PluginExamples.readingDemoJson().toByteArray(Charsets.UTF_8), "0.16.36")
        assertEquals(YzPluginType.FEATURE, pkg.manifest.type)
        assertEquals(setOf("storage", "inter_plugin"), pkg.manifest.permissions)
        val installed = InstalledPlugin(pkg.manifest, true, 0L, pkg.scriptSha256)
        // 示例插件六宿主位（底栏含区块去重）：底栏/首页卡/首页货架/
        // 设置/详情动作/播放动作，启停即时增删同一注册表。
        assertEquals(6, PluginSlots.totalCount(listOf(installed)))
        assertEquals(0, PluginSlots.totalCount(listOf(installed.copy(enabled = false))))
        assertTrue(pkg.script.contains("function open"))
    }
}
