package dev.yingzhou.app.plugin.modules

import org.junit.Assert.*
import org.junit.Test

// P0-5 路D：四模块描述符单测（只写不构建，随打包跑全量）。
class ModuleSplitDescriptorsTest {

    @Test fun catalogHasFourModulesInSplitOrder() {
        assertEquals(
            listOf(BusinessModuleId.LIVE, BusinessModuleId.MUSIC,
                BusinessModuleId.SHORT_DRAMA, BusinessModuleId.READING),
            ModuleSplitCatalog.descriptors.map { it.module })
        assertTrue(ModuleSplitCatalog.validateCatalog().isEmpty())
    }

    @Test fun eachDescriptorDeclaresPluginAndHostResponsibilities() {
        ModuleSplitCatalog.descriptors.forEach { d ->
            assertTrue(d.title, d.pluginResponsibilities.isNotEmpty())
            assertTrue(d.title, d.hostResponsibilities.isNotEmpty())
            assertTrue(d.title,
                (d.pluginResponsibilities.toSet() intersect
                    d.hostResponsibilities.toSet()).isEmpty())
        }
    }

    @Test fun readingBottomBarIsExactlyFourKeys() {
        val reading = ModuleSplitCatalog.byModule(BusinessModuleId.READING)
        assertEquals(listOf("书架", "发现", "书源管理", "返回主页"),
            reading.bottomBar.fullTabs)
    }

    @Test fun allBottomBarsEndWithHostReturnHome() {
        ModuleSplitCatalog.descriptors.forEach { d ->
            assertEquals(d.title, "返回主页", d.bottomBar.fullTabs.last())
            assertTrue(d.title, d.bottomBar.hostAppendsReturnHome)
            assertFalse(d.title, "返回主页" in d.bottomBar.tabs)
            assertTrue(d.title, d.bottomBar.tabCount in 4..5)
        }
    }

    @Test fun absentStateShowsNoZoneEntry() {
        val state = ModuleVisibilityState(
            installed = false, enabled = false,
            homeVisible = false, pinnedToBottomBar = false)
        assertEquals(ModulePresence.ABSENT, ModuleSplitCatalog.presence(state))
        assertFalse(ModuleSplitCatalog.shouldShowZoneEntry(state))
        assertFalse(ModuleSplitCatalog.shouldRegisterContributions(state))
        assertFalse(ModuleSplitCatalog.canOpen(state))
    }

    @Test fun installedEnabledVisibleShowsZoneAndOpens() {
        val state = ModuleVisibilityState(true, true, true, false)
        assertEquals(ModulePresence.VISIBLE, ModuleSplitCatalog.presence(state))
        assertTrue(ModuleSplitCatalog.shouldShowZoneEntry(state))
        assertTrue(ModuleSplitCatalog.shouldRegisterContributions(state))
        assertTrue(ModuleSplitCatalog.canOpen(state))
    }

    @Test fun disabledRemovesEntriesButKeepsDataDeclaration() {
        val state = ModuleVisibilityState(true, false, true, true)
        assertEquals(ModulePresence.DISABLED, ModuleSplitCatalog.presence(state))
        assertFalse(ModuleSplitCatalog.shouldShowZoneEntry(state))
        assertFalse(ModuleSplitCatalog.shouldRegisterContributions(state))
        assertFalse(ModuleSplitCatalog.shouldPinToBottomBar(state))
        ModuleSplitCatalog.descriptors.forEach { d ->
            assertTrue(d.userDataRetainedOnDisable)
            assertTrue(d.userDataRetainedOnUninstall)
        }
    }

    @Test fun hiddenStaysEnabledOpenableAndRegistered() {
        val state = ModuleVisibilityState(true, true, false, false)
        assertEquals(ModulePresence.HIDDEN, ModuleSplitCatalog.presence(state))
        assertFalse(ModuleSplitCatalog.shouldShowZoneEntry(state))
        // 隐藏≠停用：搜索/设置贡献仍注册，可从插件中心打开。
        assertTrue(ModuleSplitCatalog.shouldRegisterContributions(state))
        assertTrue(ModuleSplitCatalog.canOpen(state))
    }

    @Test fun allModulesCanHideAndEnableDisable() {
        ModuleSplitCatalog.descriptors.forEach { d ->
            assertTrue(d.title, d.canHide)
            assertTrue(d.title, d.canEnableDisable)
        }
    }

    @Test fun absentAndInstalledBehaviorDeclared() {
        ModuleSplitCatalog.descriptors.forEach { d ->
            assertTrue(d.title, d.absentBehavior.contains("无"))
            assertTrue(d.title, d.installedBehavior.isNotBlank())
            assertTrue(d.title, d.minimalClosedLoop.isNotBlank())
        }
    }

    @Test fun fakePluginDescriptorIsRejected() {
        val live = ModuleSplitCatalog.byModule(BusinessModuleId.LIVE)
        val fake = live.copy(pluginResponsibilities = emptyList())
        assertTrue(ModuleSplitCatalog.validate(fake)
            .any { it.contains("假插件化") })
    }

    @Test fun pluginDeclaredReturnHomeIsRejected() {
        val music = ModuleSplitCatalog.byModule(BusinessModuleId.MUSIC)
        val bad = music.copy(bottomBar = ModuleZoneBottomBarSpec(
            tabs = listOf("发现", "返回主页", "歌单")))
        assertTrue(ModuleSplitCatalog.validate(bad)
            .any { it.contains("不得自声明返回主页") })
    }

    @Test fun readingWrongTabsRejected() {
        val reading = ModuleSplitCatalog.byModule(BusinessModuleId.READING)
        val bad = reading.copy(bottomBar = ModuleZoneBottomBarSpec(
            tabs = listOf("书架", "发现", "记录")))
        assertTrue(ModuleSplitCatalog.validate(bad)
            .any { it.contains("四键") })
    }

    @Test fun pluginIdsAndZoneIdsUniqueAndLookupWorks() {
        val ids = ModuleSplitCatalog.descriptors.map { it.pluginId }
        assertEquals(ids.size, ids.distinct().size)
        assertEquals(BusinessModuleId.READING,
            ModuleSplitCatalog.byPluginId("com.yingzhou.reader")?.module)
        assertNull(ModuleSplitCatalog.byPluginId("com.example.unknown"))
    }
}
