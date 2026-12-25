package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 优化40 全 App 插件化单测（只写不运行，随打包跑全量）：
// 内核注册为插件形态（启停/选择/回退走注册表、Exo 宿主核心不可停）、
// 区块/接口/导入源/搜索源/主题/玩功能进同一统一注册表、形态如实区分。
class UnifiedRegistryTest {
    private val allKernels = setOf("exo", "ijk", "mpv")

    private fun plugin(
        id: String, enabled: Boolean = true,
        type: YzPluginType = YzPluginType.FEATURE,
        slots: List<PluginSlotDecl> = emptyList(),
        content: PluginContentDecl? = null,
    ) = InstalledPlugin(
        YzPluginManifest(id = id, name = id, version = "1.0.0", author = "映舟",
            type = type, capabilities = setOf("open", "search"),
            permissions = setOf("network"), slots = slots, content = content),
        enabled, 0L, "")

    // ---- 内核插件声明与启停 ----

    @Test fun kernelsRegisteredAsPluginForms() {
        assertEquals(listOf("exo", "ijk", "mpv"),
            KernelPlugins.DECLARATIONS.map { it.kernelId })
        val exo = KernelPlugins.decl("exo")
        assertTrue(exo.hostCore)
        assertEquals("builtin:kernel:exo", exo.pluginId)
        KernelPlugins.DECLARATIONS.filter { it.kernelId != "exo" }
            .forEach { assertFalse(it.hostCore) }
        // 随包原生件如实写清，不冒充已拆包。
        assertTrue(KernelPlugins.decl("ijk").bundledNative.contains(".so"))
        assertTrue(KernelPlugins.decl("mpv").bundledNative.contains(".so"))
    }

    @Test fun exoCannotBeDisabled() {
        assertEquals(emptySet<String>(),
            KernelPlugins.toggle(emptySet(), "exo", enabled = false))
        // 停用集里混进 exo/未知 id 归一后不生效。
        assertEquals(setOf("ijk"),
            KernelPlugins.normalizeDisabled(setOf("exo", "ijk", "bogus")))
        assertTrue(KernelPlugins.isEnabled("exo", setOf("exo", "ijk", "mpv")))
    }

    @Test fun kernelToggleRoundTrip() {
        var disabled = KernelPlugins.toggle(emptySet(), "ijk", enabled = false)
        assertEquals(setOf("ijk"), disabled)
        assertFalse(KernelPlugins.isEnabled("ijk", disabled))
        disabled = KernelPlugins.toggle(disabled, "ijk", enabled = true)
        assertTrue(disabled.isEmpty())
        assertTrue(KernelPlugins.isEnabled("ijk", disabled))
    }

    @Test fun resolvePreferredSkipsDisabledAndUnavailable() {
        // 首选启用且可用：用首选。
        assertEquals("mpv", KernelPlugins.resolvePreferred(
            "mpv", emptySet(), allKernels))
        // 首选停用：落基准序第一个启用可用核（Exo）。
        assertEquals("exo", KernelPlugins.resolvePreferred(
            "ijk", setOf("ijk"), allKernels))
        // 首选不可用且 Exo 也不可用（极端）：落 IJK。
        assertEquals("ijk", KernelPlugins.resolvePreferred(
            "mpv", emptySet(), setOf("ijk")))
        // 全不可用：Exo 宿主核心最后防线，不静默无核。
        assertEquals("exo", KernelPlugins.resolvePreferred(
            "ijk", setOf("ijk", "mpv"), emptySet()))
        // 未知首选归 Exo。
        assertEquals("exo", KernelPlugins.resolvePreferred(
            "bogus", emptySet(), allKernels))
    }

    @Test fun fallbackChainRespectsDisabled() {
        assertEquals(listOf("ijk", "mpv"), KernelPlugins.fallbackChain(
            "exo", emptySet(), allKernels))
        assertEquals(listOf("mpv"), KernelPlugins.fallbackChain(
            "exo", setOf("ijk"), allKernels))
        assertEquals(emptyList<String>(), KernelPlugins.fallbackChain(
            "exo", setOf("ijk", "mpv"), allKernels))
        // IJK 失败先回 Exo 再 MPV；已试过跳过，链有界。
        assertEquals(listOf("exo", "mpv"), KernelPlugins.fallbackChain(
            "ijk", emptySet(), allKernels))
        assertEquals(listOf("mpv"), KernelPlugins.fallbackChain(
            "ijk", emptySet(), allKernels, tried = setOf("exo", "ijk")))
        // 不可用不进链。
        assertEquals(listOf("ijk"), KernelPlugins.fallbackChain(
            "exo", emptySet(), setOf("exo", "ijk")))
    }

    @Test fun selectionErrorExplainsDisabledAndUnavailable() {
        assertNull(KernelPlugins.selectionError("ijk", emptySet(), allKernels))
        assertTrue(KernelPlugins.selectionError("ijk", setOf("ijk"), allKernels)!!
            .contains("已停用"))
        assertTrue(KernelPlugins.selectionError("mpv", emptySet(), setOf("exo"))!!
            .contains("不可用"))
        // Exo 永可选（可用时）。
        assertNull(KernelPlugins.selectionError("exo", setOf("ijk", "mpv"), allKernels))
    }

    // ---- 统一注册表 ----

    @Test fun unifiedRegistryCoversAllCategories() {
        val plugins = listOf(
            plugin("com.example.iface", type = YzPluginType.INTERFACE,
                content = PluginContentDecl(kind = "site",
                    configUrl = "https://example.com/c.json",
                    siteKeys = listOf("a"))),
            plugin("com.example.search", slots = listOf(
                PluginSlotDecl("search_source", "示例搜索"))),
            plugin("com.example.play", enabled = false, slots = listOf(
                PluginSlotDecl("home_shelf", "货架"),
                PluginSlotDecl("player_action", "玩法"))),
        )
        val entries = UnifiedRegistry.build(
            zones = ZoneModules.registry("0.16.38", setOf("live"), plugins),
            kernelDisabled = setOf("mpv"),
            kernelAvailable = allKernels,
            kernelPreferred = "ijk",
            plugins = plugins,
            themes = listOf(
                ThemeRegistryInput("theme-1", "午夜", "1.0.0",
                    active = true, builtin = true),
                ThemeRegistryInput("theme-2", "自制", "2.0.0",
                    active = false, builtin = false)),
            importSources = ImportSourceInput(
                customCount = 3, customSelectedName = "我的源",
                interfacePluginCount = 1, interfaceEnabledCount = 1),
        )
        val grouped = UnifiedRegistry.grouped(entries)
        // 七个方面全登记，无主地带。
        assertEquals(RegistryCategory.entries.toSet(), grouped.keys)
        // 内核：Exo 宿主核心不可停、MPV 停用、IJK 首选标记。
        val kernels = grouped.getValue(RegistryCategory.KERNEL)
            .associateBy { it.ownerId }
        assertEquals(RegistryForm.HOST_CORE, kernels.getValue("exo").form)
        assertFalse(kernels.getValue("exo").canToggle)
        assertTrue(kernels.getValue("exo").enabled)
        assertFalse(kernels.getValue("mpv").enabled)
        assertTrue(kernels.getValue("ijk").selected)
        assertEquals(RegistryForm.NATIVE_MODULE, kernels.getValue("ijk").form)
        // 区块：删插件模式后直播原生直达，存量停用集（live）忽略、
        // 恒启用且不可切换；主页核心同样不可停。
        val zones = grouped.getValue(RegistryCategory.ZONE)
            .associateBy { it.ownerId }
        assertTrue(zones.getValue("builtin:live").enabled)
        assertFalse(zones.getValue("builtin:live").canToggle)
        assertFalse(zones.getValue("builtin:home").canToggle)
        // 接口包/搜索源/玩功能按方面登记，启停作用于归属插件。
        assertEquals("com.example.iface",
            grouped.getValue(RegistryCategory.INTERFACE_SITE).single().ownerId)
        assertEquals("com.example.search",
            grouped.getValue(RegistryCategory.SEARCH_SOURCE).single().ownerId)
        val feature = grouped.getValue(RegistryCategory.FEATURE).single()
        assertEquals("com.example.play", feature.ownerId)
        assertFalse(feature.enabled)
        assertTrue(feature.detail.contains("首页货架"))
        // 主题：当前=启用+选中，导入主题如实标注。
        val themes = grouped.getValue(RegistryCategory.THEME)
            .associateBy { it.ownerId }
        assertTrue(themes.getValue("theme-1").selected)
        assertTrue(themes.getValue("theme-2").detail.contains("导入主题包"))
        // 导入源：真值计数进 detail，不摆假开关。
        val imports = grouped.getValue(RegistryCategory.IMPORT_SOURCE)
        assertTrue(imports.none { it.canToggle })
        assertTrue(imports.first { it.entryId == "import:custom" }
            .detail.contains("已导入 3 条"))
        // 总览行含各类别真值。
        assertTrue(UnifiedRegistry.summaryLine(entries).contains("播放器内核 2/3"))
    }

    @Test fun aspectsTableHasNoUncoveredAspect() {
        // 状态表口径：非宿主核心方面都有扩展点或明确非插件理由。
        assertTrue(PluginAspects.uncovered().isEmpty())
        val kernel = PluginAspects.ALL.first { it.id == "player_kernel" }
        assertTrue(kernel.nonPluginReason.contains("内核插件"))
        assertTrue(kernel.nonPluginReason.contains(".so 仍随包"))
    }
}
