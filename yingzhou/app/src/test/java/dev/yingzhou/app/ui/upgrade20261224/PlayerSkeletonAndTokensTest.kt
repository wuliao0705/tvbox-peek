package dev.yingzhou.app.ui.upgrade20261224

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSkeletonAndTokensTest {

    // ---- 尺寸令牌 ----

    @Test fun touchTargetFloorIs48() {
        assertEquals(48, UiTokens20261224.touchTargetDp(32))
        assertEquals(48, UiTokens20261224.touchTargetDp(48))
        assertEquals(64, UiTokens20261224.touchTargetDp(64))
    }

    @Test fun primaryActionClamped56To64() {
        assertEquals(56, UiTokens20261224.primaryActionHeightDp(40))
        assertEquals(60, UiTokens20261224.primaryActionHeightDp(60))
        assertEquals(64, UiTokens20261224.primaryActionHeightDp(80))
    }

    @Test fun bottomBarAndTopBarTokens() {
        assertEquals(64, UiTokens20261224.BOTTOM_BAR_DP)
        assertEquals(56, UiTokens20261224.TOP_BAR_DP)
        assertEquals(2, UiTokens20261224.SYNOPSIS_MAX_LINES)
    }

    @Test fun pageMarginSmallScreen() {
        assertEquals(12, UiTokens20261224.pageMarginDp(320))
        assertEquals(16, UiTokens20261224.pageMarginDp(393))
        assertEquals(16, UiTokens20261224.pageMarginDp(0))
    }

    @Test fun panelHeightCappedBelowFullScreen() {
        // 请求 900 / 可用 852：钳到 72%
        assertEquals((852 * 0.72f).toInt(), UiTokens20261224.clampPanelHeightDp(900, 852))
        assertEquals(300, UiTokens20261224.clampPanelHeightDp(300, 852))
        assertEquals(0, UiTokens20261224.clampPanelHeightDp(0, 852))
        assertEquals(0, UiTokens20261224.clampPanelHeightDp(300, 0))
        assertFalse(
            UiTokens20261224.panelTopsFullScreen(
                UiTokens20261224.clampPanelHeightDp(900, 852), 852,
            ),
        )
        assertTrue(UiTokens20261224.panelTopsFullScreen(852, 852))
    }

    @Test fun simplePanelWithin45To56Percent() {
        val h = UiTokens20261224.simplePanelHeightDp(800)
        assertTrue(h >= (800 * 0.45f).toInt())
        assertTrue(h <= (800 * 0.56f).toInt())
        assertEquals(0, UiTokens20261224.simplePanelHeightDp(0))
    }

    // ---- 统一骨架 ----

    @Test fun skeletonOrderUnifiedAcrossForms() {
        val expected = listOf(
            SkeletonSlot.TOP_BAR, SkeletonSlot.CANVAS, SkeletonSlot.TITLE_INFO,
            SkeletonSlot.SOURCE_RAIL, SkeletonSlot.EPISODE_ROW,
            SkeletonSlot.PRIMARY_ACTIONS, SkeletonSlot.BOTTOM_BAR,
        )
        PlaybackForms.allForms.forEach { form ->
            assertEquals(expected, PlayerSkeleton.skeletonOrder(form))
        }
    }

    @Test fun primaryActionsInThumbZone() {
        val offset = PlayerSkeleton.primaryActionBottomOffsetDp()
        assertEquals(UiTokens20261224.BOTTOM_BAR_DP, offset)
        assertTrue(PlayerSkeleton.inThumbZone(offset, UiTokens20261224.PRIMARY_ACTION_MIN_DP))
        assertFalse(PlayerSkeleton.inThumbZone(400, 56))
    }

    // ---- 选集一行 + 选集页 ----

    @Test fun episodeRowWindowCentersCurrent() {
        val w = PlayerSkeleton.episodeRowWindow(total = 40, currentIndex = 20, visibleCount = 6)
        assertEquals(17, w.startIndex)
        assertEquals(23, w.endIndexExclusive)
        assertTrue(w.showMoreEntry)
    }

    @Test fun episodeRowWindowClampsAtEdges() {
        val head = PlayerSkeleton.episodeRowWindow(total = 40, currentIndex = 0, visibleCount = 6)
        assertEquals(0, head.startIndex)
        assertEquals(6, head.endIndexExclusive)
        val tail = PlayerSkeleton.episodeRowWindow(total = 40, currentIndex = 39, visibleCount = 6)
        assertEquals(34, tail.startIndex)
        assertEquals(40, tail.endIndexExclusive)
    }

    @Test fun episodeRowWindowAllFitNoMoreEntry() {
        val w = PlayerSkeleton.episodeRowWindow(total = 5, currentIndex = 2, visibleCount = 6)
        assertEquals(0, w.startIndex)
        assertEquals(5, w.endIndexExclusive)
        assertFalse(w.showMoreEntry)
        val empty = PlayerSkeleton.episodeRowWindow(total = 0, currentIndex = 0, visibleCount = 6)
        assertEquals(0, empty.endIndexExclusive)
        assertFalse(empty.showMoreEntry)
    }

    @Test fun episodePageColumnsDramaDenser() {
        val normal = PlayerSkeleton.episodePageColumns(393, PlaybackForm.LONG_VIDEO_NATIVE)
        val drama = PlayerSkeleton.episodePageColumns(393, PlaybackForm.SHORT_DRAMA)
        assertTrue(drama > normal)
        assertTrue(normal in 3..8)
        assertTrue(PlayerSkeleton.episodePageColumns(320, PlaybackForm.LONG_VIDEO_NATIVE) >= 3)
    }

    @Test fun episodeCellHeightsAboveTouchFloor() {
        assertEquals(56, PlayerSkeleton.episodeCellHeightDp(PlaybackForm.LONG_VIDEO_RICH))
        assertEquals(52, PlayerSkeleton.episodeCellHeightDp(PlaybackForm.SHORT_DRAMA))
        PlaybackForms.allForms.forEach { form ->
            assertTrue(PlayerSkeleton.episodeCellHeightDp(form) >= UiTokens20261224.MIN_TOUCH_DP)
        }
    }

    @Test fun currentEpisodeHighlightByIndex() {
        assertTrue(PlayerSkeleton.isCurrentEpisode(3, 3))
        assertFalse(PlayerSkeleton.isCurrentEpisode(2, 3))
        assertFalse(PlayerSkeleton.isCurrentEpisode(-1, -1))
    }

    // ---- 播放源横滑 + 面板 ----

    @Test fun sourceRailWindowAndPanelEntry() {
        val w = PlayerSkeleton.sourceRailWindow(total = 12, selectedIndex = 10, visibleCount = 4)
        assertEquals(8, w.startIndex)
        assertEquals(12, w.endIndexExclusive)
        assertTrue(w.showPanelEntry)
        assertTrue(PlayerSkeleton.sourcePanelNeeded(total = 12, visibleCount = 4))
        assertFalse(PlayerSkeleton.sourcePanelNeeded(total = 4, visibleCount = 4))
        val fit = PlayerSkeleton.sourceRailWindow(total = 3, selectedIndex = 1, visibleCount = 4)
        assertFalse(fit.showPanelEntry)
    }

    @Test fun sourcePanelHeightCapped() {
        val h = PlayerSkeleton.sourcePanelHeightDp(requestedDp = 1000, availableDp = 852)
        assertTrue(h < 852)
        assertEquals((852 * 0.72f).toInt(), h)
    }

    // ---- 上下集大按钮 ----

    @Test fun prevNextBoundariesDisabledNotHidden() {
        val first = PlayerSkeleton.prevNext(currentIndex = 0, total = 12)
        assertFalse(first.prevEnabled)
        assertTrue(first.nextEnabled)
        assertEquals("上一集", first.prevLabel)
        assertEquals("下一集 第2集", first.nextLabel)

        val last = PlayerSkeleton.prevNext(currentIndex = 11, total = 12)
        assertTrue(last.prevEnabled)
        assertFalse(last.nextEnabled)
        assertEquals("上一集 第11集", last.prevLabel)
        assertEquals("下一集", last.nextLabel)
    }

    @Test fun prevNextMiddleAndDegenerate() {
        val mid = PlayerSkeleton.prevNext(currentIndex = 5, total = 12)
        assertTrue(mid.prevEnabled && mid.nextEnabled)
        assertEquals("上一集 第5集", mid.prevLabel)
        assertEquals("下一集 第7集", mid.nextLabel)

        val none = PlayerSkeleton.prevNext(currentIndex = 0, total = 0)
        assertFalse(none.prevEnabled)
        assertFalse(none.nextEnabled)

        val single = PlayerSkeleton.prevNext(currentIndex = 0, total = 1)
        assertFalse(single.prevEnabled)
        assertFalse(single.nextEnabled)
    }

    @Test fun prevNextHeightsPortraitLandscape() {
        assertEquals(80, PlayerSkeleton.prevNextHeightDp(landscape = false))
        assertEquals(92, PlayerSkeleton.prevNextHeightDp(landscape = true))
    }
}
