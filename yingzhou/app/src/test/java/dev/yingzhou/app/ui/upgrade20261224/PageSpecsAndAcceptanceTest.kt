package dev.yingzhou.app.ui.upgrade20261224

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSpecsAndAcceptanceTest {

    // ---- 底栏统一 + 返回主页 ----

    @Test fun allBottomBars64dp() {
        ModulePageKind.entries.forEach { module ->
            assertEquals(64, PageSpecs.bottomBarSpec(module).heightDp)
        }
    }

    @Test fun submoduleBarsEndWithReturnHome() {
        val submodules = ModulePageKind.entries.filter { it != ModulePageKind.HOME }
        submodules.forEach { module ->
            val spec = PageSpecs.bottomBarSpec(module)
            assertTrue("$module must have return home", spec.hasReturnHome)
            assertEquals("返回主页", spec.slots.last())
        }
    }

    @Test fun homeBarHasNoReturnHomeSlot() {
        val spec = PageSpecs.bottomBarSpec(ModulePageKind.HOME)
        assertFalse(spec.hasReturnHome)
        assertFalse(spec.slots.contains("返回主页"))
    }

    @Test fun readerBarFourKeysFinal() {
        // 优化定稿：阅读底栏四键 书架/发现/书源管理/返回主页，不叠全局底栏
        val spec = PageSpecs.bottomBarSpec(ModulePageKind.READER)
        assertEquals(listOf("书架", "发现", "书源管理", "返回主页"), spec.slots)
        assertEquals(4, spec.slots.size)
    }

    @Test fun returnHomePopsToExistingHome() {
        assertEquals(ReturnHomeBehavior.POP_TO_EXISTING_HOME, PageSpecs.returnHomeBehavior())
    }

    @Test fun immersiveClearanceAndReturnHomeReachability() {
        assertEquals(0, PageSpecs.bottomBarClearanceDp(immersive = true, controlsVisible = false))
        assertEquals(64, PageSpecs.bottomBarClearanceDp(immersive = true, controlsVisible = true))
        assertEquals(64, PageSpecs.bottomBarClearanceDp(immersive = false, controlsVisible = false))
        assertFalse(PageSpecs.returnHomeReachable(immersive = true, controlsVisible = false))
        assertTrue(PageSpecs.returnHomeReachable(immersive = true, controlsVisible = true))
        assertTrue(PageSpecs.returnHomeReachable(immersive = false, controlsVisible = false))
    }

    // ---- 首页定稿不回退 ----

    @Test fun homeFourGridNoContinueWatchingSynopsisTwoLines() {
        val spec = PageSpecs.homeSpec()
        assertEquals(PageSpecs.FunctionPanelKind.FOUR_GRID, spec.functionPanel)
        assertFalse(spec.showContinueWatching)
        assertEquals(2, spec.synopsisMaxLines)
    }

    // ---- 搜索 / 插件中心 / 设置 / 主题 ----

    @Test fun searchIndependentPageGroupedBySource() {
        val spec = PageSpecs.searchSpec()
        assertTrue(spec.independentPage)
        assertTrue(spec.groupBySource)
        assertEquals(64, spec.searchZoneDp)
        assertEquals(52, spec.inputDp)
        assertTrue(spec.bottomBarFollowsIme)
    }

    @Test fun pluginCenterSeparatesManagementHostOwnsShell() {
        val spec = PageSpecs.pluginCenterSpec()
        assertTrue(spec.separatesContentAndManagement)
        assertFalse(spec.pluginOwnsNavigation)
        assertTrue(spec.hostOwnsBack)
        assertTrue(spec.hostOwnsErrorState)
        assertTrue(spec.hostOwnsPermissions)
    }

    @Test fun settingsGroupedWithAppearanceHub() {
        val spec = PageSpecs.settingsSpec()
        assertTrue(spec.grouped)
        assertTrue(spec.appearanceHubEntry)
        assertTrue(spec.rowMinDp >= UiTokens20261224.MIN_TOUCH_DP)
    }

    @Test fun themePreviewBeforeApplyWithRollback() {
        val spec = PageSpecs.themeSpec()
        assertTrue(spec.previewBeforeApply)
        assertTrue(spec.rollbackAvailable)
        assertTrue(spec.migrateUserConfigWithPreview)
    }

    // ---- 导航策略：哥哥拍板直达起播，取代优化54 ----

    @Test fun navigationDefaultIsDirectToPlayer() {
        assertEquals(VideoTapNavigation.DIRECT_TO_PLAYER, NavigationPolicy20261224.defaultPolicy)
        assertEquals(
            VideoTapNavigation.DIRECT_TO_PLAYER,
            NavigationPolicy20261224.resolve(decided = null),
        )
        assertFalse(
            NavigationPolicy20261224.hasForcedDetailTransit(VideoTapNavigation.DIRECT_TO_PLAYER),
        )
    }

    @Test fun navigationConflictDecidedAndWiringChanged() {
        assertFalse(NavigationPolicy20261224.CONFLICT_PENDING_DECISION)
        assertTrue(NavigationPolicy20261224.DECISION_NOTE.contains("优化54"))
        assertTrue(NavigationPolicy20261224.DECISION_NOTE.contains("详情预览保留"))
        assertTrue(NavigationPolicy20261224.wiringChangedInThisRound())
        assertTrue(NavigationPolicy20261224.detailPreviewEntryRetained())
    }

    @Test fun directTapAutoplaysPreviewStillNeedsExplicitPlay() {
        assertFalse(
            NavigationPolicy20261224.requiresExplicitPlayToStart(VideoTapNavigation.DIRECT_TO_PLAYER),
        )
        assertTrue(NavigationPolicy20261224.autoplayOnTap(VideoTapNavigation.DIRECT_TO_PLAYER))
        assertTrue(
            NavigationPolicy20261224.requiresExplicitPlayToStart(VideoTapNavigation.PREVIEW_FIRST),
        )
        assertFalse(NavigationPolicy20261224.autoplayOnTap(VideoTapNavigation.PREVIEW_FIRST))
    }

    // ---- 去色可认验收 ----

    @Test fun grayscalePassWhenAllRecognizable() {
        val verdict = GrayscaleAcceptance.evaluate(
            GrayscaleAcceptance.GrayscaleSignals(
                hasTitleText = true,
                hasSourceLabel = true,
                hasEpisodeLabel = true,
                hasPrimaryActionLabel = true,
            ),
        )
        assertTrue(verdict.pass)
        assertTrue(verdict.missing.isEmpty())
    }

    @Test fun grayscaleFailsWithMissingListed() {
        val verdict = GrayscaleAcceptance.evaluate(
            GrayscaleAcceptance.GrayscaleSignals(
                hasTitleText = true,
                hasSourceLabel = false,
                hasEpisodeLabel = false,
                hasPrimaryActionLabel = true,
                reliesOnColorOnly = true,
            ),
        )
        assertFalse(verdict.pass)
        assertEquals(3, verdict.missing.size)
    }

    @Test fun grayscaleChecklistAndEpisodeSlotKinds() {
        assertTrue(GrayscaleAcceptance.checklist().size >= 5)
        assertEquals("集号", GrayscaleAcceptance.episodeSlotLabelKind(PlaybackForm.SHORT_DRAMA))
        assertEquals("频道名", GrayscaleAcceptance.episodeSlotLabelKind(PlaybackForm.LIVE))
        assertEquals("曲名", GrayscaleAcceptance.episodeSlotLabelKind(PlaybackForm.MUSIC))
    }
}
