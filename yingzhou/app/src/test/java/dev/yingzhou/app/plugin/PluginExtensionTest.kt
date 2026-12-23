package dev.yingzhou.app.plugin

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

// 扩展点注册：首页货架/详情动作/播放动作/搜索源/底栏/设置同注册表、
// 插件间共享数据与事件总线、启停即时增删的纯逻辑单测（写好随打包跑）。
class PluginExtensionTest {
    private fun manifest(
        id: String = "com.demo.play",
        capabilities: Set<String> = setOf("open", "shelf", "search", "on_event"),
        permissions: Set<String> = setOf("storage", "inter_plugin"),
        slots: List<PluginSlotDecl> = emptyList(),
        sharedKeys: List<String> = emptyList(),
        publishes: List<String> = emptyList(),
        subscribes: List<String> = emptyList(),
    ) = YzPluginManifest(
        id = id, name = id, version = "1.0.0", author = "映舟",
        type = YzPluginType.TOOL, capabilities = capabilities,
        permissions = permissions, slots = slots, sharedKeys = sharedKeys,
        publishes = publishes, subscribes = subscribes)

    private fun installed(m: YzPluginManifest, enabled: Boolean = true) =
        InstalledPlugin(m, enabled, 0L, "")

    @Test fun allExtensionPointsRegisterAndToggleInstantly() {
        val slots = listOf(
            PluginSlotDecl("bottom_bar", "区块"), PluginSlotDecl("home_card", "卡片"),
            PluginSlotDecl("home_shelf", "货架"), PluginSlotDecl("settings", "设置"),
            PluginSlotDecl("detail_action", "详情"), PluginSlotDecl("player_action", "播放"),
            PluginSlotDecl("search_source", "搜索"))
        val plugin = installed(manifest(slots = slots))
        slots.forEach { slot ->
            assertEquals(slot.slot, 1,
                PluginSlots.visible(listOf(plugin), slot.slot).size)
            // 停用即消失（同一注册表重算，宿主 collect 版本流即时刷新）。
            assertTrue(slot.slot,
                PluginSlots.visible(listOf(plugin.copy(enabled = false)), slot.slot)
                    .isEmpty())
        }
        assertEquals(7, PluginSlots.totalCount(listOf(plugin)))
        // 货架/详情/播放限额 4，超额不渲染。
        val many = (1..6).map {
            installed(manifest(id = "com.demo.p$it",
                slots = listOf(PluginSlotDecl("home_shelf", "货架$it", "plug", it))))
        }
        assertEquals(4, PluginSlots.visible(many, "home_shelf").size)
    }

    @Test fun slotCapabilityAlignmentValidated() {
        // 货架没 shelf、搜索源没 search、详情动作没 open：装上是假入口，拒装。
        assertTrue(YzPluginManifestRules.validate(manifest(
            capabilities = setOf("open"),
            slots = listOf(PluginSlotDecl("home_shelf", "货架"))), "0.16.38")
            .any { "shelf" in it })
        assertTrue(YzPluginManifestRules.validate(manifest(
            capabilities = setOf("open"),
            slots = listOf(PluginSlotDecl("search_source", "搜索"))), "0.16.38")
            .any { "search" in it })
        assertTrue(YzPluginManifestRules.validate(manifest(
            capabilities = setOf("shelf"),
            slots = listOf(PluginSlotDecl("detail_action", "详情"))), "0.16.38")
            .any { "open" in it })
        // 货架条目点按调 open，只有 shelf 没 open 同样拒装。
        assertTrue(YzPluginManifestRules.validate(manifest(
            capabilities = setOf("shelf"),
            slots = listOf(PluginSlotDecl("home_shelf", "货架"))), "0.16.38")
            .any { "open" in it })
        assertTrue(YzPluginManifestRules.validate(manifest(
            slots = listOf(PluginSlotDecl("home_shelf", "货架"),
                PluginSlotDecl("search_source", "搜索"),
                PluginSlotDecl("detail_action", "详情"),
                PluginSlotDecl("player_action", "播放"))), "0.16.38").isEmpty())
    }

    @Test fun interopDeclarationValidated() {
        // 声明共享/事件没 inter_plugin 权限拒装；订阅没 on_event 拒装；
        // 主题/键格式与重复拒装。
        assertTrue(YzPluginManifestRules.validate(manifest(
            permissions = setOf("storage"), sharedKeys = listOf("play.score")),
            "0.16.38").any { "inter_plugin" in it })
        assertTrue(YzPluginManifestRules.validate(manifest(
            capabilities = setOf("open"), subscribes = listOf("play.score")),
            "0.16.38").any { "on_event" in it })
        assertTrue(YzPluginManifestRules.validate(manifest(
            publishes = listOf("Bad Topic!")), "0.16.38").any { "主题" in it })
        assertTrue(YzPluginManifestRules.validate(manifest(
            sharedKeys = listOf("play.score", "play.score")), "0.16.38")
            .any { "重复" in it })
        assertTrue(YzPluginManifestRules.validate(manifest(
            sharedKeys = listOf("play.score"), publishes = listOf("play.score"),
            subscribes = listOf("reading.opened")), "0.16.38").isEmpty())
    }

    @Test fun sharedDataOwnerWriteOthersRead() {
        val owner = manifest(id = "com.demo.owner", sharedKeys = listOf("play.score"))
        val reader = manifest(id = "com.demo.reader", sharedKeys = listOf("play.score"))
        val outsider = manifest(id = "com.demo.out", sharedKeys = listOf("other.key"))
        val entry = PluginSharedEntry(owner.id, "7")
        assertTrue(PluginExtensionRules.canReadShared(reader, "play.score"))
        assertFalse(PluginExtensionRules.canReadShared(outsider, "play.score"))
        assertTrue(PluginExtensionRules.canWriteShared(owner, "play.score", entry))
        assertTrue(PluginExtensionRules.canWriteShared(reader, "play.score", null))
        // 已有属主时他人只读不能覆盖。
        assertFalse(PluginExtensionRules.canWriteShared(reader, "play.score", entry))
        // 没权限连声明键也读不了。
        assertFalse(PluginExtensionRules.canReadShared(
            owner.copy(permissions = setOf("storage")), "play.score"))
    }

    @Test fun eventRoutingOnlyEnabledDeclaredSubscribers() {
        val event = PluginEvent("play.score", "{\"score\":3}", "com.demo.play")
        val sub = installed(manifest(id = "com.demo.sub",
            subscribes = listOf("play.score")))
        val disabled = installed(manifest(id = "com.demo.off",
            subscribes = listOf("play.score")), enabled = false)
        val self = installed(manifest(id = "com.demo.play",
            subscribes = listOf("play.score")))
        val noCap = installed(manifest(id = "com.demo.nocap",
            capabilities = setOf("open"), subscribes = listOf("play.score")))
        val otherTopic = installed(manifest(id = "com.demo.other",
            subscribes = listOf("reading.opened")))
        val routed = PluginExtensionRules.subscribers(
            listOf(sub, disabled, self, noCap, otherTopic), event)
        assertEquals(listOf("com.demo.sub"), routed.map { it.manifest.id })
        // 发布白名单。
        assertTrue(PluginExtensionRules.canPublish(
            manifest(publishes = listOf("play.score")), "play.score"))
        assertFalse(PluginExtensionRules.canPublish(
            manifest(publishes = listOf("play.score")), "reading.opened"))
        // on_event 入参带主题/载荷/来源/深度。
        val args = JSONObject(PluginExtensionRules.eventArgs(event, 1))
        assertEquals("play.score", args.getString("topic"))
        assertEquals(3, args.getJSONObject("payload").getInt("score"))
        assertEquals("com.demo.play", args.getString("from"))
    }

    @Test fun shelfAndSearchItemsParseClampAndSanitize() {
        val shelf = PluginExtensionRules.parseItems(
            """{"items":[{"id":"a","title":"玩法一","subtitle":"副题",
              "cover":"https://example.com/a.jpg","badge":"热"},
              {"title":"玩法二","cover":"file:///etc/passwd"},
              {"subtitle":"无标题丢弃"}]}""",
            PluginExtensionRules.MAX_SHELF_ITEMS)
        assertEquals(2, shelf.size)
        assertEquals("https://example.com/a.jpg", shelf[0].cover)
        assertEquals("", shelf[1].cover)
        val search = PluginExtensionRules.parseItems(
            """{"list":[{"id":"1","title":"片名","remark":"更新至 12 集"}]}""",
            PluginExtensionRules.MAX_SEARCH_ITEMS)
        assertEquals("更新至 12 集", search[0].subtitle)
        val sections = PluginExtensionRules.parseItems(
            """{"sections":[{"title":"组","list":[{"title":"条目"}]}]}""", 20)
        assertEquals(1, sections.size)
        assertTrue(PluginExtensionRules.parseItems("not json", 20).isEmpty())
        // 入参：搜索关键词钳制、上下文合并进 open/action。
        assertEquals(64, JSONObject(PluginExtensionRules.searchArgs("x".repeat(100)))
            .getString("keyword").length)
        val open = JSONObject(PluginPageRules.openArgs(
            "detail_action", """{"title":"某片"}"""))
        assertEquals("detail_action", open.getString("slot"))
        assertEquals("某片", open.getJSONObject("context").getString("title"))
    }

    @Test fun registryVersionBumpsForInstantToggle() {
        val before = PluginRegistry.version.value
        PluginRegistry.bump()
        assertEquals(before + 1, PluginRegistry.version.value)
    }

    @Test fun playDemoPluginHangsHomePlayerDetailAndInterop() {
        val pkg = PluginPackage.read(
            PluginExamples.playDemoJson().toByteArray(Charsets.UTF_8), "0.16.38")
        val plugin = installed(pkg.manifest)
        // 玩功能靠插件挂首页货架/播放动作/详情动作，不内置。
        assertEquals(1, PluginSlots.visible(listOf(plugin), "home_shelf").size)
        assertEquals(1, PluginSlots.visible(listOf(plugin), "player_action").size)
        assertEquals(1, PluginSlots.visible(listOf(plugin), "detail_action").size)
        assertTrue("inter_plugin" in pkg.manifest.permissions)
        assertEquals(listOf("play.score"), pkg.manifest.publishes)
        assertTrue(pkg.script.contains("yz.events.publish"))
        assertTrue(pkg.script.contains("function shelf"))
        // 清单往返不丢扩展点声明。
        val roundTrip = PluginPackage.parseManifest(
            PluginPackage.manifestJson(pkg.manifest))
        assertEquals(pkg.manifest.sharedKeys, roundTrip.sharedKeys)
        assertEquals(pkg.manifest.publishes, roundTrip.publishes)
        assertEquals(pkg.manifest.subscribes, roundTrip.subscribes)
        assertEquals(pkg.manifest.slots.map { it.slot },
            roundTrip.slots.map { it.slot })
    }

    @Test fun allAspectsPluginizedOrReasonedHostCoreOnly() {
        // 优化40：宿主只留核心，其余方面或已插件化、或有扩展点、
        // 或有明确非插件理由；方面 id 不重复。
        assertEquals(PluginAspects.ALL.size,
            PluginAspects.ALL.map { it.id }.distinct().size)
        assertTrue(PluginAspects.uncovered().isEmpty())
        val core = PluginAspects.byStatus(PluginAspectStatus.HOST_CORE)
            .map { it.id }.toSet()
        assertEquals(setOf("host_shell", "plugin_center", "sandbox",
            "playback_service", "storage_security"), core)
        // 导入源/直播/阅读/听歌为可启停内置区块；播放器内核为
        // 按需模块地基并写明原生件理由；玩功能靠货架/播放扩展点。
        assertEquals(PluginAspectStatus.BUILTIN_ZONE,
            PluginAspects.ALL.first { it.id == "import_source" }.status)
        val kernel = PluginAspects.ALL.first { it.id == "player_kernel" }
        assertEquals(PluginAspectStatus.MODULE_FOUNDATION, kernel.status)
        assertTrue(kernel.nonPluginReason.contains(".so"))
        val play = PluginAspects.ALL.first { it.id == "home_shelf_play" }
        assertTrue("home_shelf" in play.extensionPoints &&
            "player_action" in play.extensionPoints)
    }

    @Test fun signaturePayloadCoversInteropDeclaration() {
        val base = manifest()
        val withInterop = manifest(sharedKeys = listOf("play.score"),
            publishes = listOf("play.score"))
        // 无声明时载荷与旧版一致（旧签名不误失效）；加声明载荷变化。
        assertFalse(PluginSignature.canonicalPayload(base, "abc")
            .contains("sharedKeys"))
        assertTrue(PluginSignature.canonicalPayload(withInterop, "abc")
            .contains("sharedKeys:play.score"))
        assertNotEquals(PluginSignature.canonicalPayload(base, "abc"),
            PluginSignature.canonicalPayload(withInterop, "abc"))
    }
}
